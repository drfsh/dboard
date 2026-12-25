package com.therafsh.dboard.stt

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.therafsh.dboard.Lang
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Fetches the speech models from Vosk's own site, one language at a time and only when the user asks for it. An
 * interrupted download goes on where it stopped, and nothing is unpacked whose SHA-256 is not the expected one.
 * [start], [cancel] and [percent] are for the main thread, where the [Listener]s are called too.
 */
object ModelDownload {

    enum class Failure { CONNECTION, SPACE }

    interface Listener {
        fun onDownloadProgress(lang: Lang)
        /** [failure] is null when the model is there now */
        fun onDownloadEnd(lang: Lang, failure: Failure?)
    }

    val listeners = CopyOnWriteArraySet<Listener>()

    private class Job(val lang: Lang) {
        @Volatile var cancelled = false
        @Volatile var percent = 0
        lateinit var thread: Thread
    }

    private class NoSpace : IOException()

    private const val TAG = "ModelDownload"
    private const val TRIES = 4
    private val main = Handler(Looper.getMainLooper())
    private val jobs = HashMap<Lang, Job>()
    /** the last thread of each language: a new one waits for it, as both use the same file */
    private val threads = HashMap<Lang, Thread>()

    /** 0..100 while the model is being downloaded, else null */
    fun percent(lang: Lang): Int? = jobs[lang]?.percent

    fun start(context: Context, lang: Lang) {
        if (jobs.containsKey(lang) || SpeechModel.isReady(context, lang)) return
        val app = context.applicationContext
        val job = Job(lang)
        val before = threads[lang]
        jobs[lang] = job
        job.thread = Thread({
            before?.join()
            run(app, job)
        }, "model-download")
        threads[lang] = job.thread
        job.thread.start()
        for (l in listeners) l.onDownloadProgress(lang)
    }

    /** gives up and removes what has come so far */
    fun cancel(lang: Lang) {
        val job = jobs.remove(lang) ?: return
        job.cancelled = true
        for (l in listeners) l.onDownloadProgress(lang)
    }

    private fun run(context: Context, job: Job) {
        val source = SpeechModel.source(job.lang)
        val part = File(context.filesDir, "stt/${source.name}.zip.part")
        var failure: Failure? = null
        try {
            part.parentFile?.mkdirs()
            fetch(source, part, job)
            if (!job.cancelled) SpeechModel.install(context, job.lang, part)
            if (job.cancelled) SpeechModel.delete(context, job.lang)
        } catch (e: NoSpace) {
            failure = Failure.SPACE
        } catch (e: Exception) {
            Log.w(TAG, "${source.name} failed", e)
            failure = Failure.CONNECTION
        }
        if (job.cancelled || failure == null) part.delete()
        main.post {
            if (jobs[job.lang] !== job) return@post   // cancelled
            jobs.remove(job.lang)
            for (l in listeners) l.onDownloadEnd(job.lang, failure)
        }
    }

    private fun fetch(source: SpeechModel.Source, part: File, job: Job) {
        if (part.length() > source.zipBytes) part.delete()
        val dir = part.parentFile ?: throw IOException("no folder")
        if (dir.usableSpace < source.zipBytes - part.length() + source.unpackedBytes + SPARE) throw NoSpace()
        var tries = 0
        while (part.length() < source.zipBytes && !job.cancelled) {
            val had = part.length()
            try {
                transfer(source, part, job)
            } catch (e: IOException) {
                if (part.length() > had) tries = 0   // it did get on: a weak connection, not a missing one
                if (++tries >= TRIES) throw e
                Log.d(TAG, "again after ${e.message}")
                Thread.sleep(1500)
            }
        }
        if (job.cancelled) return
        if (sha256(part) != source.sha256) {
            part.delete()
            throw IOException("not the expected file")
        }
    }

    private fun transfer(source: SpeechModel.Source, part: File, job: Job) {
        val from = part.length()
        val c = URL(source.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            // the bytes as they are, so that the count is right
            c.setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            val code = c.responseCode
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            val resumed = code == 206
            var at = if (resumed) from else 0L
            FileOutputStream(part, resumed).use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    while (!job.cancelled) {
                        val n = input.read(buf)
                        if (n < 0) break
                        at += n
                        if (at > source.zipBytes) throw IOException("too long")
                        out.write(buf, 0, n)
                        progress(job, (at * 99 / source.zipBytes).toInt())   // the last one is the unpacking
                    }
                }
            }
            if (at < source.zipBytes && !job.cancelled) throw IOException("ended early")
        } finally {
            c.disconnect()
        }
    }

    private fun progress(job: Job, percent: Int) {
        if (percent == job.percent) return
        job.percent = percent
        main.post { if (jobs[job.lang] === job) for (l in listeners) l.onDownloadProgress(job.lang) }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private const val SPARE = 20_000_000L
}
