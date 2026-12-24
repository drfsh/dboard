package com.therafsh.dboard.stt

import android.content.Context
import android.util.Log
import com.therafsh.dboard.Lang
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/**
 * The on-device speech models (Vosk, Apache 2.0): `vosk-model-small-fa-0.42` for Persian, as in the Rasa app, and
 * `vosk-model-small-en-us-0.15` for English.
 *
 * Each ships zipped in the APK's assets and is unpacked once into `filesDir` on first use; Vosk then needs a real
 * directory to read from. Loading takes a second or two and up to about 300 MB of memory, so it happens when a dictation
 * starts, only one language's model is kept, and it is freed after the keyboard has been away for a while ([trim]).
 */
object SpeechModel {

    private const val TAG = "SpeechModel"

    /** Written last: a folder without it is a half-unpacked one (the app was killed mid-way) and is redone. */
    private const val READY_MARK = ".ready"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "speech-model").apply { isDaemon = true } }

    private class Slot(val name: String) {
        val asset = "stt/$name.zip"
        @Volatile var pending: CompletableFuture<Model>? = null
        /** Dictations using the model now; it is only freed when none is. */
        var users = 0
        var trimWanted = false
    }

    private val slots = mapOf(Lang.FA to Slot("vosk-model-small-fa-0.42"), Lang.EN to Slot("vosk-model-small-en-us-0.15"))

    /** The app carries a model for this language (else the system's voice input is used). */
    fun isBundled(context: Context, lang: Lang): Boolean {
        val asset = slots[lang]?.asset ?: return false
        return runCatching { context.assets.open(asset).close(); true }.getOrDefault(false)
    }

    /**
     * The model, loading it if needed; the other language's is let go first. A failed load is forgotten, so the next
     * call tries again.
     */
    fun get(context: Context, lang: Lang): CompletableFuture<Model> {
        val slot = slots.getValue(lang)
        for (other in slots.values) if (other !== slot) trim(other)
        synchronized(this) {
            slot.trimWanted = false
            slot.pending?.let { if (!it.isCompletedExceptionally) return it }
            val app = context.applicationContext
            val f = CompletableFuture.supplyAsync({ load(app, slot) }, worker)
            slot.pending = f
            return f
        }
    }

    /** A dictation starts / stops using the model ([trim] waits for the last one). */
    @Synchronized fun acquire(lang: Lang) { slots.getValue(lang).users++ }

    fun release(lang: Lang) {
        val slot = slots.getValue(lang)
        synchronized(this) { slot.users-- }
        maybeFree(slot)
    }

    /** Frees the models as soon as no dictation uses them. The next one loads again (the unpacked files stay). */
    fun trim() = slots.values.forEach { trim(it) }

    private fun trim(slot: Slot) {
        synchronized(this) { slot.trimWanted = true }
        maybeFree(slot)
    }

    private fun maybeFree(slot: Slot) {
        val f: CompletableFuture<Model>
        synchronized(this) {
            if (!slot.trimWanted || slot.users > 0) return
            f = slot.pending ?: return
            slot.pending = null
            slot.trimWanted = false
        }
        f.thenAccept { runCatching { it.close() } }
    }

    private fun load(context: Context, slot: Slot): Model {
        val dir = File(context.filesDir, "stt/${slot.name}")
        if (!File(dir, READY_MARK).exists()) unpack(context, slot, dir)
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        val t0 = System.currentTimeMillis()
        val model = Model(dir.absolutePath)
        Log.d(TAG, "${slot.name} loaded in ${System.currentTimeMillis() - t0} ms")
        return model
    }

    private fun unpack(context: Context, slot: Slot, dir: File) {
        val t0 = System.currentTimeMillis()
        dir.deleteRecursively()
        dir.mkdirs()
        val root = dir.canonicalPath + File.separator
        ZipInputStream(context.assets.open(slot.asset).buffered(1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                // Entries are "<model name>/am/final.mdl"…: drop the top folder, and the sample audio in test/.
                val rel = entry.name.substringAfter('/', "")
                if (rel.isEmpty() || rel.startsWith("test/")) continue
                val out = File(dir, rel)
                // A zip path that climbs out of the folder is refused (zip slip).
                require(out.canonicalPath.startsWith(root)) { "Bad entry ${entry.name}" }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().buffered(1 shl 16).use { zip.copyTo(it, 1 shl 16) }
                }
            }
        }
        File(dir, READY_MARK).writeText(slot.name)
        Log.d(TAG, "${slot.name} unpacked in ${System.currentTimeMillis() - t0} ms")
    }
}
