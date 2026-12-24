package com.therafsh.dboard.emoji

import android.content.Context
import android.graphics.Paint
import java.util.Locale

/** One emoji of the panel: [text] is what it types, [tones] its skin-tone variants (5, or 25 for couples). */
class Emoji(
    val text: String,
    val tones: Array<String>?,
    /** normalised search words; the first [nameWords] of them come from the English name */
    val words: Array<String>,
    val nameWords: Int,
)

class EmojiCategory(val id: String, val emoji: List<Emoji>)

/**
 * The emoji of `assets/emoji.txt` (order, categories and variants as on iOS 26.5, see tools/emoji), limited to what the
 * phone's emoji font can draw.
 */
class EmojiData private constructor(val categories: List<EmojiCategory>, val defaultRecents: List<String>) {

    /** every emoji and every tone variant → its entry */
    private val byText = HashMap<String, Emoji>(4096).also { m ->
        for (c in categories) for (e in c.emoji) { m[e.text] = e; e.tones?.forEach { m[it] = e } }
    }

    fun entry(text: String): Emoji? = byText[text]

    /**
     * Emoji matching every word of [query] (a word matches the beginning of an English name, keyword or Persian keyword),
     * best matches first: exact words, words of the name and the first Persian word rank highest, then the [preferred]
     * (much used) ones, then the order of the panel.
     */
    fun search(query: String, preferred: List<String> = emptyList(), limit: Int = 60): List<Emoji> {
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val popular = preferred.mapNotNullTo(HashSet()) { entry(it) }
        val found = ArrayList<Pair<Int, Emoji>>()
        for (c in categories) for (e in c.emoji) {
            var total = 0
            for (t in tokens) {
                var best = 0
                for (i in e.words.indices) {
                    val w = e.words[i]
                    if (!w.startsWith(t)) continue
                    var score = if (w.length == t.length) 6 else 3
                    if (i < e.nameWords) score += if (i == 0) 3 else 2
                    else if (i == e.nameWords) score += 2
                    if (score > best) best = score
                }
                if (best == 0) { total = 0; break }
                total += best
            }
            if (total > 0) found.add((if (e in popular) total + 2 else total) to e)
        }
        found.sortByDescending { it.first }   // stable: equal scores keep the panel's order
        return found.take(limit).map { it.second }
    }

    companion object {
        @Volatile private var cached: EmojiData? = null

        /** Loads once (reads the asset and asks the font about ~2000 emoji); safe to call from any thread. */
        fun get(context: Context): EmojiData =
            cached ?: synchronized(this) { cached ?: load(context.applicationContext).also { cached = it } }

        fun peek(): EmojiData? = cached

        /** lower case, one Persian/Arabic spelling, no diacritics; ZWNJ is kept (handled when words are split) */
        fun normalize(s: String): String {
            val out = StringBuilder(s.length)
            for (ch in s.lowercase(Locale.ROOT)) {
                when (ch) {
                    'ي', 'ى' -> out.append('ی')
                    'ك' -> out.append('ک')
                    'ة', 'ۀ' -> out.append('ه')
                    'آ', 'أ', 'إ' -> out.append('ا')
                    'ؤ' -> out.append('و')
                    in '۰'..'۹' -> out.append('0' + (ch - '۰'))
                    in '٠'..'٩' -> out.append('0' + (ch - '٠'))
                    in 'ً'..'ٟ', 'ٰ' -> {}
                    '‌' -> out.append(ch)
                    else -> out.append(if (ch.isWhitespace()) ' ' else ch)
                }
            }
            return out.toString()
        }

        /** the words of [s]; a word joined with ZWNJ ("خنده‌دار") is also found as one word and by its parts */
        private fun words(s: String, into: MutableList<String>) {
            for (w in normalize(s).split(' ')) {
                if (w.isEmpty()) continue
                if ('‌' !in w) { into.add(w); continue }
                into.add(w.replace("‌", ""))
                into.addAll(w.split('‌').filter { it.length > 1 })
            }
        }

        private val FLAG_WORDS = mapOf(
            "🏁" to "مسابقه شطرنجی", "🚩" to "قرمز", "🎌" to "ژاپن", "🏴" to "سیاه", "🏳️" to "سفید تسلیم",
            "🏳️‍🌈" to "رنگین‌کمان", "🏳️‍⚧️" to "تراجنسیتی", "🏴‍☠️" to "دزد دریایی",
            "🏴󠁧󠁢󠁥󠁮󠁧󠁿" to "انگلیس", "🏴󠁧󠁢󠁳󠁣󠁴󠁿" to "اسکاتلند", "🏴󠁧󠁢󠁷󠁬󠁳󠁿" to "ولز",
        )

        /** "IR" for 🇮🇷, null for anything that is not a two-letter flag */
        private fun countryCode(flag: String): String? {
            val cps = flag.codePoints().toArray()
            if (cps.size != 2 || cps.any { it !in 0x1F1E6..0x1F1FF }) return null
            return String(charArrayOf('A' + (cps[0] - 0x1F1E6), 'A' + (cps[1] - 0x1F1E6)))
        }

        private fun load(context: Context): EmojiData {
            val paint = Paint()
            val fa = Locale("fa")
            var recents = emptyList<String>()
            val categories = ArrayList<EmojiCategory>()
            var id = ""
            var list = ArrayList<Emoji>()
            fun close() { if (id.isNotEmpty()) categories.add(EmojiCategory(id, list)) }
            context.assets.open("emoji.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("=recent ")) { recents = line.substring(8).split(' '); continue }
                    if (line.startsWith("#") && '\t' !in line) {
                        close()
                        id = line.substring(1)
                        list = ArrayList()
                        continue
                    }
                    val f = line.split('\t')
                    if (f.size < 4 || !paint.hasGlyph(f[0])) continue
                    val tones = if (f[3].isEmpty()) null else f[3].split(' ').toTypedArray()
                        .takeIf { t -> t.all { paint.hasGlyph(it) } }
                    val words = ArrayList<String>()
                    words(f[1], words)
                    val nameWords = words.size
                    words(f[2], words)
                    if (id == "flags") {
                        words.add("پرچم")
                        countryCode(f[0])?.let { code ->
                            val name = Locale("", code).getDisplayCountry(fa)
                            if (name != code) words(name, words)
                        }
                        FLAG_WORDS[f[0]]?.let { words(it, words) }
                    }
                    list.add(Emoji(f[0], tones, words.toTypedArray(), nameWords))
                }
            }
            close()
            return EmojiData(categories, recents.filter { paint.hasGlyph(it) })
        }
    }
}
