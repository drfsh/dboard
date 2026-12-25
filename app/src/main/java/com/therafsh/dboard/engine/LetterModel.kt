package com.therafsh.dboard.engine

import java.util.TreeMap

/**
 * Which letter comes next: the words of the list, those that follow the words before, and the words you type yourself,
 * read letter by letter. A pattern of three letters stands in where no word is known, so names keep sensible odds too.
 *
 * @param words the word list; [sorted] its ids in alphabetical order, [p] the probability of each word on its own
 */
class LetterModel(private val words: Array<String>, private val sorted: IntArray, private val p: FloatArray) {

    /** a source of words for this position: how likely it makes the words that begin with a given text */
    fun interface Source { fun mass(prefix: String): Double }

    /** [cum] i = the probability of the first i words of the alphabet: what begins with a prefix is one subtraction */
    private val cum = DoubleArray(sorted.size + 1).also { c -> for (i in sorted.indices) c[i + 1] = c[i] + p[sorted[i]] }

    private fun lower(s: String): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (words[sorted[mid]] < s) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun listMass(prefix: String) = if (prefix.isEmpty()) cum[sorted.size] else cum[lower(prefix + LAST)] - cum[lower(prefix)]

    // ---- the words you type ---------------------------------------------------------------------------------------------
    private val own = TreeMap<String, Int>()
    private var ownTotal = 0
    var dirty = false
        private set

    fun loadOwn(text: String) {
        for (e in text.split(';')) {
            val i = e.lastIndexOf(':')
            val n = e.substring(i + 1).toIntOrNull() ?: continue
            if (i > 0 && n > 0) { own[e.substring(0, i)] = n; ownTotal += n }
        }
    }

    fun saveOwn(): String { dirty = false; return own.entries.joinToString(";") { "${it.key}:${it.value}" } }

    /** you typed [w] once more ([by] = -1: it was not what you meant after all) */
    fun note(w: String, by: Int = 1) {
        if (w.isEmpty()) return
        val n = (own[w] ?: 0) + by
        if (n > 0) own[w] = n else if (own.remove(w) == null) return
        ownTotal += by
        dirty = true
        if (ownTotal > MAX_TOTAL || own.size > MAX_WORDS) fade()
    }

    /** older habits weigh half; words typed once are forgotten */
    private fun fade() {
        val it = own.entries.iterator()
        ownTotal = 0
        while (it.hasNext()) {
            val e = it.next()
            val n = e.value / 2
            if (n == 0) it.remove() else { e.setValue(n); ownTotal += n }
        }
    }

    fun forget() { own.clear(); ownTotal = 0; dirty = false }

    private fun ownMass(prefix: String): Double {
        if (ownTotal == 0) return 0.0
        var n = 0
        for (v in own.subMap(prefix, prefix + LAST).values) n += v
        return n.toDouble() / ownTotal
    }

    // ---- three letters in a row -----------------------------------------------------------------------------------------
    /** letter -> 1…; 0 is the start of a word. Letters without a key of their own count as the key they are held on. */
    private val code = HashMap<Char, Int>().also { m ->
        for (w in words) for (c in w) m.getOrPut(fold(c)) { m.size + 1 }
    }
    private val k = code.size + 1
    private val tri = FloatArray(k * k * k)
    private val triSum = FloatArray(k * k)
    private val bi = FloatArray(k * k)
    private val biSum = FloatArray(k)

    init {
        for (i in words.indices) {
            val f = Math.sqrt(p[i].toDouble()).toFloat()   // between counting a word once and as often as it is used
            var a = 0
            var b = 0
            for (ch in words[i]) {
                val c = code[fold(ch)]!!
                tri[(a * k + b) * k + c] += f; triSum[a * k + b] += f
                bi[b * k + c] += f; biSum[b] += f
                a = b; b = c
            }
        }
    }

    private fun pattern(prefix: String, c: Char): Double {
        val x = code[c] ?: return FLOOR
        val b = if (prefix.isEmpty()) 0 else code[fold(prefix[prefix.length - 1])] ?: return FLOOR
        val a = if (prefix.length < 2) 0 else code[fold(prefix[prefix.length - 2])] ?: return FLOOR
        val two = (bi[b * k + x] + FEW * FLOOR) / (biSum[b] + FEW)
        return (tri[(a * k + b) * k + x] + FEW * two) / (triSum[a * k + b] + FEW)
    }

    /**
     * How likely each of [letters] is after [prefix] (the letters of the word so far, spelled as the list spells them).
     * [context] is what the words before say, trusted to the share [trust].
     */
    fun next(prefix: String, letters: CharArray, context: Source?, trust: Float): DoubleArray {
        val mine = if (ownTotal == 0) 0.0 else OWN_MOST * ownTotal / (ownTotal + OWN_HALF)
        fun mass(s: String): Double {
            var m = listMass(s)
            if (context != null) m = m * (1 - trust) + context.mass(s) * trust
            return m * (1 - mine) + ownMass(s) * mine
        }
        val all = mass(prefix)
        // a prefix only a rare word has is more likely a word the list lacks: the pattern counts for more
        val known = SURE * all / (all + RARE)
        return DoubleArray(letters.size) { i ->
            val c = letters[i]
            var m = 0.0
            if (all > 0) {
                m = mass(prefix + c)
                for (alt in HELD[c] ?: "") m += mass(prefix + alt)
                m /= all
            }
            known * m + (1 - known) * pattern(prefix, c)
        }
    }

    companion object {
        private const val LAST = '\uffff'
        private const val FLOOR = 0.004
        private const val FEW = 0.002f
        private const val MAX_WORDS = 4000
        private const val MAX_TOTAL = 40_000
        /** the most your own words count for against the list, and after how many words they count for half of that */
        private const val OWN_MOST = 0.6
        private const val OWN_HALF = 400.0
        private const val SURE = 0.93
        private const val RARE = 2e-6

        /** Persian letters typed by holding another key */
        private val HELD = mapOf('ا' to "آأإء", 'ی' to "ئي", 'ه' to "ةۂ", 'و' to "ؤ", 'ک' to "ك")
        private val FOLD = HashMap<Char, Char>().also { m -> for ((key, held) in HELD) for (c in held) m[c] = key }
        private fun fold(c: Char): Char = FOLD[c] ?: c
    }
}
