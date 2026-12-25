package com.therafsh.dboard.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** One copied text. [time] is when it was last copied (wall clock, ms). */
class Clip(val text: String, val time: Long, val pinned: Boolean) {
    /** the codes, numbers and links in it, worked out when they are first asked for */
    val finds: List<Find> by lazy { Finds.of(text) }
}

/**
 * The clipboard history: the texts copied on this phone, kept in the app's private storage (never backed up, never sent
 * anywhere). Android lets the current keyboard read the clipboard, so copies are noticed while the service runs, and the
 * latest one is picked up by [sync] when the keyboard opens. Used on the main thread only; the file is written on its own.
 */
class ClipboardStore(context: Context) {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private val file = AtomicFile(File(context.filesDir, "clipboard.json"))
    private val writer = Executors.newSingleThreadExecutor()
    private var entries: List<Clip> = emptyList()

    /** the system clip last looked at: one the user deleted from the history must not come back while it is still the current one */
    private var seen = 0L

    /** called after every change of the history */
    var onChange: (() -> Unit)? = null

    init { load() }

    /** pinned first, then the newest first */
    val clips: List<Clip> get() = entries

    /** the text copied last */
    val latest: Clip? get() = entries.maxByOrNull { it.time }

    /** Takes over the system's current clip if it is a new one; with the history off ([record] = false) it is only passed over. */
    fun sync(record: Boolean) {
        try {
            val about = manager?.primaryClipDescription ?: return
            if (about.timestamp == seen) return
            if (record && isWanted(about)) {
                val clip = manager.primaryClip ?: return
                // the clip may have been replaced since its description was read
                if (isWanted(clip.description)) {
                    add((0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text }.joinToString("\n"), about.timestamp)
                }
            }
            seen = about.timestamp
            save()
        } catch (e: RuntimeException) {   // a clip too large for the binder, or access refused
            Log.w("dboard", "could not read the clipboard", e)
        }
    }

    /** text only, and nothing its app marked as secret (password managers do) */
    private fun isWanted(d: ClipDescription) =
        d.hasMimeType("text/*") && d.extras?.getBoolean(IS_SENSITIVE) != true

    /** [copied]: when, by the system; it may have been long before the keyboard opened and saw it */
    private fun add(text: String, copied: Long) {
        if (text.isBlank() || text.length > MAX_CHARS) return
        val pinned = entries.any { it.text == text && it.pinned }
        val now = System.currentTimeMillis()
        update(entries.filter { it.text != text } + Clip(text, if (copied in 1..now) copied else now, pinned))
    }

    fun setPinned(clip: Clip, pinned: Boolean) =
        update(entries.map { if (it === clip) Clip(it.text, it.time, pinned) else it })

    fun delete(clip: Clip) = update(entries.filter { it !== clip })

    /** everything but the pinned clips */
    fun clear() = update(entries.filter { it.pinned })

    private fun update(list: List<Clip>) {
        val (pinned, others) = list.sortedByDescending { it.time }.partition { it.pinned }
        entries = pinned + others.take(KEEP)
        save()
        onChange?.invoke()
    }

    private fun load() {
        try {
            val root = JSONObject(String(file.readFully(), Charsets.UTF_8))
            seen = root.optLong("seen")
            val list = root.getJSONArray("clips")
            entries = List(list.length()) { i ->
                list.getJSONObject(i).let { Clip(it.getString("text"), it.getLong("time"), it.optBoolean("pinned")) }
            }
        } catch (_: java.io.FileNotFoundException) {
            // nothing copied yet
        } catch (e: Exception) {
            Log.w("dboard", "could not read the clipboard history", e)
        }
    }

    private fun save() {
        val list = entries
        val last = seen
        writer.execute {
            val array = JSONArray()
            for (c in list) array.put(JSONObject().put("text", c.text).put("time", c.time).put("pinned", c.pinned))
            val bytes = JSONObject().put("seen", last).put("clips", array).toString().toByteArray(Charsets.UTF_8)
            try {
                val out = file.startWrite()
                try {
                    out.write(bytes)
                    file.finishWrite(out)
                } catch (e: java.io.IOException) {
                    file.failWrite(out)
                    throw e
                }
            } catch (e: java.io.IOException) {
                Log.w("dboard", "could not save the clipboard history", e)
            }
        }
    }

    /** the service is going away: what is still to be written is written */
    fun close() {
        onChange = null
        writer.shutdown()
    }

    private companion object {
        /** clips kept besides the pinned ones */
        const val KEEP = 50
        const val MAX_CHARS = 50_000
        /** ClipDescription.EXTRA_IS_SENSITIVE (a constant of Android 13, but apps set it on older versions too) */
        const val IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
