package com.therafsh.dboard.emoji

import android.content.Context

/** What the panel remembers: how much each emoji is used ("Frequently Used") and the chosen skin tones. */
class EmojiMemory(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("emoji", Context.MODE_PRIVATE)

    private val scores: LinkedHashMap<String, Float> by lazy {
        val m = LinkedHashMap<String, Float>()
        for (line in sp.getString("scores", "")!!.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab > 0) m[line.substring(0, tab)] = line.substring(tab + 1).toFloatOrNull() ?: continue
        }
        m
    }

    private val tones: HashMap<String, String> by lazy {
        val m = HashMap<String, String>()
        for (line in sp.getString("tones", "")!!.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab > 0) m[line.substring(0, tab)] = line.substring(tab + 1)
        }
        m
    }

    /** One more use of [emoji]: recent uses weigh more, so the list follows what is used now. */
    fun use(emoji: String) {
        for (e in scores.entries) e.setValue(e.value * DECAY)
        scores[emoji] = (scores[emoji] ?: 0f) + 1f
        if (scores.size > KEEP) {
            for (k in scores.entries.sortedBy { it.value }.take(scores.size - KEEP).map { it.key }) scores.remove(k)
        }
        sp.edit().putString("scores", scores.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    /** the [limit] entries of "Frequently Used": the user's own, filled up with [defaults] in their order */
    fun frequent(defaults: List<String>, limit: Int = 30): List<String> {
        val all = LinkedHashMap<String, Float>()
        defaults.forEachIndexed { i, e -> all[e] = (defaults.size - i) * 0.001f }
        for ((e, v) in scores) all[e] = v + (all[e] ?: 0f)
        return all.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** what the user has really used, most used first */
    fun used(): List<String> = scores.entries.sortedByDescending { it.value }.map { it.key }

    /** the variant chosen for [base], or null for the yellow one */
    fun tone(base: String): String? = tones[base]

    fun setTone(base: String, variant: String?) {
        if (variant == null || variant == base) tones.remove(base) else tones[base] = variant
        sp.edit().putString("tones", tones.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    private companion object {
        const val DECAY = 0.97f
        const val KEEP = 64
    }
}
