package com.therafsh.dboard.shortcuts

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/** A few letters ([trigger]) that stand for a longer [text]: "آدرسم" for the whole address. */
class Shortcut(val trigger: String, val text: String)

/**
 * The user's own texts, kept in the app's private storage (never backed up, never sent anywhere). The settings screen and
 * the keyboard run in one process and share this one. Changed on the main thread; [all] may be read on any.
 */
class Shortcuts private constructor(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "shortcuts.json"))

    @Volatile var all: List<Shortcut> = load()
        private set

    /** Puts [new] in, in the place of [old] if there is one; false if it could not be stored. */
    fun put(old: Shortcut?, new: Shortcut): Boolean =
        save(if (old != null && old in all) all.map { if (it === old) new else it } else all + new)

    fun delete(s: Shortcut): Boolean = save(all.filter { it !== s })

    fun find(trigger: String): Shortcut? = key(trigger).let { k -> all.firstOrNull { key(it.trigger) == k } }

    private fun load(): List<Shortcut> = try {
        val list = JSONArray(String(file.readFully(), Charsets.UTF_8))
        List(list.length()) { i -> list.getJSONObject(i).let { Shortcut(it.getString("trigger"), it.getString("text")) } }
    } catch (_: java.io.FileNotFoundException) {
        emptyList()
    } catch (e: Exception) {
        Log.w("dboard", "could not read the shortcuts", e)
        emptyList()
    }

    private fun save(list: List<Shortcut>): Boolean {
        val array = JSONArray()
        for (s in list) array.put(JSONObject().put("trigger", s.trigger).put("text", s.text))
        try {
            val out = file.startWrite()
            try {
                out.write(array.toString().toByteArray(Charsets.UTF_8))
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Log.w("dboard", "could not save the shortcuts", e)
            return false
        }
        all = list
        return true
    }

    companion object {
        const val MAX_TRIGGER = 30
        const val MAX_TEXT = 2000

        @Volatile private var instance: Shortcuts? = null

        fun get(context: Context): Shortcuts =
            instance ?: synchronized(this) { instance ?: Shortcuts(context.applicationContext).also { instance = it } }

        /** the same letters however they were typed: capitals, half-spaces, the hat of آ and the Arabic yeh and kaf make no difference */
        private fun key(s: String) = s.lowercase(Locale.ROOT).replace("\u200c", "").replace('\u064A', '\u06CC').replace('\u0643', '\u06A9')
            .replace('آ', 'ا').replace('أ', 'ا').replace('إ', 'ا')

        /** What stands right before the cursor and is one of [list], with the shortcut it is. */
        fun match(list: List<Shortcut>, before: CharSequence): Pair<String, Shortcut>? {
            if (list.isEmpty()) return null
            var i = before.length
            while (i > 0 && !before[i - 1].isWhitespace()) i--
            // the whole of it, or what follows a bracket or a quote
            while (i < before.length) {
                val typed = before.subSequence(i, before.length).toString()
                val k = key(typed)
                list.firstOrNull { key(it.trigger) == k }?.let { return Pair(typed, it) }
                if (before[i] !in "([{«»\"'“”‘’") return null
                i++
            }
            return null
        }
    }
}
