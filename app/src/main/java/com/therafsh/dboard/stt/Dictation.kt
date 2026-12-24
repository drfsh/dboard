package com.therafsh.dboard.stt

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.therafsh.dboard.Lang
import org.json.JSONObject
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * One dictation, the engine of Rasa's LiveDictation: the microphone at 16 kHz mono, fed to the model of the keyboard's
 * language as it is heard. Nothing leaves the phone.
 *
 * The microphone starts at once, before the model is ready: what is said while it loads is kept and recognised as soon
 * as it is, so the first words are never lost. Events come on the main thread:
 *  - [Listener.onReady]: the model is loaded and words can come;
 *  - [Listener.onPartial]: the words of the phrase being spoken, not final yet (each replaces the previous);
 *  - [Listener.onCommit]: a phrase is over and these are its final words;
 *  - [Listener.onLevel]: the voice level, 0..1, about 20 times a second;
 *  - [Listener.onEnd]: after [stop] (the last words committed first) or on an error.
 */
class Dictation(context: Context, private val lang: Lang, private val listener: Listener) {

    interface Listener {
        fun onReady()
        fun onPartial(text: String)
        fun onCommit(text: String)
        fun onLevel(level: Float)
        /** [error] is null when it ended because it was asked to, else "mic", "model" or "audio". */
        fun onEnd(error: String?)
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopping = false
    @Volatile private var cancelled = false
    private var thread: Thread? = null

    fun start() {
        if (thread != null) return
        thread = Thread(::run, "dictation").apply { start() }
    }

    /** Stops listening; the words still in flight are committed, then [Listener.onEnd]. */
    fun stop() {
        stopping = true
    }

    /** Stops at once, with no more events at all. */
    fun cancel() {
        cancelled = true
        stopping = true
    }

    private fun post(block: () -> Unit) {
        main.post { if (!cancelled) block() }
    }

    /** where the samples come from: the microphone, or (debug builds only) a recording, to test without speaking */
    private interface Source {
        fun read(buf: ShortArray): Int
        fun close()
    }

    @SuppressLint("MissingPermission") // asked for by the caller before a dictation can start
    private fun microphone(): Source? {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, CHUNK * 2 * 4),
            )
        } catch (e: Exception) {
            null
        }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            return null
        }
        try {
            record.startRecording()
        } catch (e: Exception) {
            record.release()
            return null
        }
        return object : Source {
            override fun read(buf: ShortArray) = record.read(buf, 0, buf.size)
            override fun close() {
                runCatching { record.stop() }
                record.release()
            }
        }
    }

    /** `files/dictation_test.wav` (16 kHz mono PCM) is heard instead of the microphone, at its real pace. Debug builds. */
    private fun testRecording(): Source? {
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
        val file = File(app.filesDir, "dictation_test.wav")
        if (!file.exists()) return null
        val bytes = file.readBytes()
        var at = 12
        while (at + 8 <= bytes.size && String(bytes, at, 4) != "data") {
            at += 8 + ((bytes[at + 4].toInt() and 255) or ((bytes[at + 5].toInt() and 255) shl 8) or ((bytes[at + 6].toInt() and 255) shl 16))
        }
        var pos = at + 8
        return object : Source {
            override fun read(buf: ShortArray): Int {
                Thread.sleep(buf.size * 1000L / RATE)
                for (i in buf.indices) {
                    buf[i] = if (pos + 1 < bytes.size) ((bytes[pos].toInt() and 255) or (bytes[pos + 1].toInt() shl 8)).toShort() else 0
                    pos += 2
                }
                return buf.size
            }
            override fun close() {}
        }
    }

    private fun run() {
        val source = testRecording() ?: microphone()
        if (source == null) {
            post { listener.onEnd("mic") }
            return
        }
        SpeechModel.acquire(lang) // before get(): a trim in between must not free it under us
        val modelFuture = SpeechModel.get(app, lang)
        var recognizer: Recognizer? = null
        // Heard before the model was there: replayed into it once it is.
        val backlog = ArrayList<ShortArray>()
        var error: String? = null
        try {
            val buf = ShortArray(CHUNK)
            var lastPartial = ""
            while (!stopping) {
                val n = source.read(buf)
                if (n < 0) { error = "audio"; break }
                if (n == 0) continue
                val level = level(buf, n)
                post { listener.onLevel(level) }
                if (recognizer == null) {
                    backlog.add(buf.copyOf(n))
                    if (modelFuture.isDone) {
                        val model = try {
                            modelFuture.get()
                        } catch (e: Exception) {
                            Log.w(TAG, "model failed", e)
                            error = "model"
                            break
                        }
                        recognizer = Recognizer(model, RATE.toFloat())
                        post { listener.onReady() }
                        for (chunk in backlog) lastPartial = feed(recognizer, chunk, chunk.size, lastPartial)
                        backlog.clear()
                    } else if (backlog.size > MAX_BACKLOG) {
                        backlog.removeAt(0) // a very slow first load: keep the most recent speech
                    }
                    continue
                }
                lastPartial = feed(recognizer, buf, n, lastPartial)
            }
            if (!cancelled && error == null) {
                if (recognizer == null) {
                    // Stopped before the model was ready: wait for it a little, the speech so far still counts.
                    val model = runCatching { modelFuture.get(15, TimeUnit.SECONDS) }.getOrNull()
                    if (model != null && backlog.isNotEmpty()) {
                        recognizer = Recognizer(model, RATE.toFloat())
                        for (chunk in backlog) lastPartial = feed(recognizer, chunk, chunk.size, lastPartial)
                    }
                }
                recognizer?.let { r ->
                    val last = text(r.finalResult, "text")
                    if (last.isNotBlank()) post { listener.onCommit(last) }
                }
            }
        } catch (e: Throwable) { // also a native library that cannot load
            Log.w(TAG, "dictation failed", e)
            error = "audio"
        } finally {
            source.close()
            recognizer?.close()
            SpeechModel.release(lang)
        }
        val end = error
        post { listener.onEnd(end) }
    }

    /** Gives [n] samples to the recogniser; returns the partial it is showing now. */
    private fun feed(r: Recognizer, pcm: ShortArray, n: Int, lastPartial: String): String {
        return if (r.acceptWaveForm(pcm, n)) {
            val words = text(r.result, "text")
            if (words.isNotBlank()) post { listener.onCommit(words) }
            ""
        } else {
            val partial = text(r.partialResult, "partial")
            if (partial != lastPartial) post { listener.onPartial(partial) }
            partial
        }
    }

    private fun text(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key) }.getOrDefault("").trim()

    companion object {
        private const val TAG = "Dictation"
        private const val RATE = 16_000
        /** 50 ms of audio per read: the level meter's pace too. */
        private const val CHUNK = RATE / 20
        /** About 30 s of speech waiting for the model. */
        private const val MAX_BACKLOG = 600

        /** The loudness of [n] samples as 0..1: −50 dBFS (silence) .. −10 dBFS (a loud voice). */
        private fun level(pcm: ShortArray, n: Int): Float {
            var sum = 0.0
            for (i in 0 until n) {
                val s = pcm[i] / 32768.0
                sum += s * s
            }
            val rms = sqrt(sum / n)
            if (rms <= 1e-6) return 0f
            val db = 20 * log10(rms)
            return ((db + 50) / 40).toFloat().coerceIn(0f, 1f)
        }
    }
}
