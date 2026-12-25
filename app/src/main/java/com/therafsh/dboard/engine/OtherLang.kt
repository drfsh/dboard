package com.therafsh.dboard.engine

import com.therafsh.dboard.Lang
import java.util.Locale

/** What the typed text says when it is read in the other language. */
class Reading(
    val lang: Lang,
    /** what stands in the text now, and what it reads as */
    val typed: String,
    val word: String,
    /** Persian in Latin letters ("salam"), rather than typed with the wrong layout showing ("sghl") */
    val latin: Boolean,
    /** sure enough to be shown; otherwise it only counts together with a sure word beside it ("man" in "man khobam") */
    val sure: Boolean,
)

/** What tapping the suggestion in [slot] does to text of the wrong language: [from] becomes [to]. */
class Swap(val slot: Int, val from: String, val to: String, val lang: Lang, val latin: Boolean)

/** A touch of the word being typed, in points; [letter] is false for the shift key, which typed nothing. */
class Touch(val x: Float, val y: Float, val letter: Boolean)

/**
 * Notices that a word was typed in the wrong language. There are three ways to do that:
 *  - the finger went where the letters are on the *other* layout. The two layouts have different numbers of keys, so the letters
 *    that come out mean nothing by themselves ("سلام" comes out as "afgk"); the touches are read again on the other layout;
 *  - the same with the letters of a computer keyboard ("sghl");
 *  - Persian written in Latin letters ("salam").
 * Each reading is weighed against the best the word can be in the language being typed: that word, the beginning of one, a slip
 * of one, or a word the list lacks. Everything is worked out on the phone from the two word lists.
 */
object OtherLang {
    /** by how much (ln) the other reading has to win: wrong layout / Latin letters, and more where the word is one already */
    @JvmField var layout = 0.5f
    @JvmField var latin = 2f
    @JvmField var known = 5f
    /** a word in the other script right before makes it likelier, one in this script less so */
    @JvmField var beside = 4f

    /**
     * @param before the text before the cursor, [word] the last word of it
     * @param touches the touches that typed it, null when they are not known
     * @param here the letter keys of the layout showing, [there] those of the other one
     * @param last the reading of the word before this one, if that one looked wrong too
     */
    fun read(
        cur: Lexicon, other: Lexicon, before: CharSequence, word: String,
        touches: List<Touch>?, here: List<KeyTarget>, there: List<KeyTarget>, last: Reading?,
    ): Reading? {
        if (word.isEmpty() || word.length > 20 || cur.keptPlain(word.lowercase(Locale.ROOT))) return null
        val fa = other.lang == Lang.FA
        if (word.any { it == Suggestions.ZWNJ || it == '\'' && !fa }) return null
        val beforeWord = before.subSequence(0, before.length - word.length)
        val prevScript = scriptBefore(beforeWord)
        val near = if (last != null) last.sure else prevScript == other.lang
        if (word.length < 2 && !near) return null
        val kind = last?.takeIf { it.sure }   // the words of one run went wrong the same way
        // the words before, in the other language, for its context
        val ctx: Pair<String?, String?> = when {
            last != null -> Pair(last.word, null)
            !fa -> Pair(null, null)
            prevScript == Lang.FA -> Suggestions.contextFa(beforeWord)
            Suggestions.isSentenceStart(beforeWord) -> Pair(Lexicon.START_WORD, null)
            else -> Pair(null, null)
        }
        val ways = other.reader(ctx.first, ctx.second)
        val lower = word.lowercase(Locale.ROOT)
        val stands = cur.evidence(lower)
        val builtin = cur.lnP(lower) != null

        var margin = if (near) -beside else if (prevScript == cur.lang) 2f else 0f
        if (builtin) margin += if (near) known / 2 else known

        // how well the touches fit the letters that came out; read again on this layout they may be a slip of a word of it
        val typedTouches = touches?.filter { it.letter }?.takeIf { it.size == word.length }
        val real = typedTouches != null
        val at = typedTouches ?: lower.map { c -> here.firstOrNull { it.letter == c }?.let { Touch(it.cx, it.cy, true) } }
        var fit = 0f
        for (i in at.indices) { val t = at[i] ?: continue; here.firstOrNull { it.letter == lower[i] }?.let { fit += miss(it, t) } }
        var stay = stands - fit
        if (real) cur.reader(null, null).touched(at.map { options(here, it!!, !fa) })?.let { stay = maxOf(stay, it.score) }

        // a touch of the shift key that made no capital was probably a letter
        val shifted = fa && real && touches!!.any { !it.letter } && word == lower
        if (shifted) stay -= SHIFT

        // ---- the wrong layout
        var best: Way? = null
        var lead = NONE
        if (kind == null || !kind.latin) {
            fun consider(w: Way?, extra: Float) {
                if (w == null) return
                val l = w.score - extra - stay
                if (l > lead) { lead = l; best = w }
            }
            if (at.none { it == null }) consider(ways.touched(at.map { t -> options(there, t!!, fa) }), (if (real) 0f else 1f) + if (shifted) SHIFT else 0f)
            // ط and ظ lie where the English layout has its shift key
            if (shifted) consider(ways.touched(touches!!.map { t -> options(there, t, true) }), 0f)
            val pc = lower.map { c -> (if (fa) PC_FA[c] else PC_EN[c])?.map { Option(it, if (it in RARE) 1.5f else 0f) } }
            if (pc.none { it == null }) ways.touched(pc.map { it!! })?.let { w -> val l = w.score - PC - fit - stay - if (shifted) SHIFT else 0f; if (l > lead) { lead = l; best = w } }
            // two letters fit something in any language
            if ((best?.word?.length ?: 0) <= 2) lead -= if (near) 1f else 3f
            lead -= layout + margin
        }

        // ---- Persian in Latin letters
        var isLatin = false
        if (fa && (kind == null || kind.latin) && !(word.length > 1 && word.all { it.isUpperCase() })) {
            val w = ways.latin(lower)
            if (w != null) {
                var l = w.score - fit - stay - latin - margin - if (shifted) SHIFT else 0f
                if (word.length <= 2) l -= 1f
                if (l > lead) { lead = l; best = w; isLatin = true }
            }
        }
        val b = best ?: return null
        if (lead < (if (isLatin) WEAK_LATIN else WEAK)) return null
        return Reading(other.lang, word, spell(b.word, other, beforeWord), isLatin, lead >= 0f)
    }

    private fun spell(w: String, other: Lexicon, beforeWord: CharSequence): String {
        if (other.lang == Lang.FA) return w
        val s = Lexicon.CONTRACTIONS[w] ?: w
        return if (Suggestions.isSentenceStart(beforeWord)) s.replaceFirstChar { it.uppercase(Locale.ROOT) } else s
    }

    /** the last words of [run] that still stand right before the word at the end of [before] */
    fun standing(run: List<Reading>, before: CharSequence, word: String): List<Reading> {
        val lead = before.subSequence(0, before.length - word.length)
        for (n in run.size downTo 1) {
            val r = run.subList(run.size - n, run.size)
            if (lead.endsWith(typed(r))) return r
        }
        // the last word is being edited again: the ones before it may still count
        return if (run.isEmpty()) run else standing(run.subList(0, run.size - 1), before, word)
    }

    private fun typed(run: List<Reading>) = run.joinToString("") { it.typed + " " }

    /** [c] with what the text says in the other language: the word [now], and together with the wrong words [run] before it. */
    fun offer(c: BarContent, now: Reading?, run: List<Reading>, other: Lexicon, halfSpaces: Boolean): BarContent {
        val sure = now?.sure == true
        val all = if (now != null) run + now else if (c.word.isEmpty()) run else emptyList()
        if (all.none { it.sure }) return if (now == null) c else BarContent(c.texts, c.inserts, c.pill, c.autoReplacement, c.word, c.span, c.spacing, now)
        fun swap(l: List<Reading>, slot: Int): Swap {
            var to = ""
            for (r in l) {
                val prev = to.substringAfterLast(' ')
                val join = if (halfSpaces && prev.isNotEmpty()) other.joined(prev, r.word) else null
                to = if (join != null) to.dropLast(prev.length) + join
                    else (if (to.isEmpty()) "" else "$to ") + if (halfSpaces) other.spaced(r.word) else r.word
            }
            val from = if (now == null) typed(l) else typed(l.dropLast(1)) + l.last().typed
            return Swap(slot, from, to, l.first().lang, l.last { it.sure }.latin)
        }
        val swaps = ArrayList<Swap>(2)
        swaps += swap(all, 1)
        if (all.size > 1 && sure) swaps += swap(listOf(now!!), 2)
        val texts = c.texts.copyOf()
        val inserts = c.inserts.copyOf()
        // the best of the usual ones moves over
        if (swaps.size == 1) { texts[2] = c.texts[1]; inserts[2] = c.inserts[1] }
        for (s in swaps) { texts[s.slot] = if (s.to.length > SHOWN) "…" + s.to.takeLast(SHOWN).substringAfter(' ') else s.to; inserts[s.slot] = s.to }
        return BarContent(texts, inserts, -1, null, c.word, c.word, false, now, swaps)
    }

    /** the script of the last word before the cursor */
    private fun scriptBefore(t: CharSequence): Lang? {
        var i = t.length
        while (i > 0 && t[i - 1] == ' ') i--
        val c = if (i > 0) t[i - 1] else return null
        return if (!c.isLetter()) null else if (c in '\u0600'..'\u06FF') Lang.FA else Lang.EN
    }

    /** what a touch costs (-ln) when [t] was meant */
    private fun miss(t: KeyTarget, at: Touch): Float {
        val a = t.dx(at.x) / Tune.touchX
        val b = t.dy(at.y) / Tune.touchY
        return (a * a + b * b) / 2f
    }

    private fun options(keys: List<KeyTarget>, at: Touch, fa: Boolean): List<Option> {
        val out = ArrayList<Option>(6)
        for (k in keys) {
            val m = miss(k, at)
            if (m > 9f) continue
            out += Option(k.letter, m)
            if (fa && k.letter == 'ا') out += Option('آ', m + 1f)   // a long press, or left to the correction
        }
        return out
    }

    const val NONE = -1000f
    /** letters of a phrase that fit a slot of the bar */
    private const val SHOWN = 15
    /** how far below [Reading.sure] a reading still counts beside a sure one */
    private const val WEAK = -5f
    private const val WEAK_LATIN = -7f
    /** the letters of a computer keyboard are the rarer mistake on a phone */
    private const val PC = 1.5f
    private const val SHIFT = 3.5f
    private const val RARE = "آژئ"

    /** the Persian keyboard of a computer: what lies on each Latin key, and the other way round */
    private val PC_FA: Map<Char, String> = mapOf(
        'q' to "ض", 'w' to "ص", 'e' to "ث", 'r' to "ق", 't' to "ف", 'y' to "غ", 'u' to "ع", 'i' to "ه", 'o' to "خ", 'p' to "ح",
        'a' to "ش", 's' to "س", 'd' to "ی", 'f' to "ب", 'g' to "ل", 'h' to "اآ", 'j' to "ت", 'k' to "ن", 'l' to "م",
        'z' to "ظ", 'x' to "ط", 'c' to "زژ", 'v' to "ر", 'b' to "ذ", 'n' to "د", 'm' to "پئ",
    )
    private val PC_EN: Map<Char, String> = HashMap<Char, String>().also { m -> for ((k, v) in PC_FA) for (c in v) m[c] = k.toString() }
}

/** a letter that may have been meant, and what that costs (-ln) */
internal class Option(val letter: Char, val cost: Float)

/** a word found, and how likely it is with everything it took */
internal class Way(val word: String, val score: Float)

/** Finds the likeliest word of a list for letters that are not certain. [lnP] is the ln probability of a word in its context. */
internal class Reader(
    private val words: Array<String>,
    private val sorted: IntArray,
    private val ends: Endings?,
    private val usable: (Int) -> Boolean,
    private val lnP: (Int) -> Float,
) {
    /** the endings a Persian word may take, sorted, with what each costs */
    class Endings(list: Array<String>, weights: FloatArray) {
        val order = list.indices.sortedBy { list[it] }.toIntArray()
        val texts = list
        val cost = weights
    }

    private var best: String? = null
    private var top = OtherLang.NONE
    private var cap = 0f

    private fun offer(w: String, score: Float) { if (score > top) { top = score; best = w } }
    private fun result() = best?.let { Way(it, top) }

    private fun text(i: Int, stem: Int) = if (stem < 0) words[sorted[i]] else ends!!.texts[ends.order[i]]

    /** the part of lo until hi whose letter at [d] is [c], packed; they all have the same first [d] letters */
    private fun narrow(lo: Int, hi: Int, d: Int, c: Char, stem: Int): Long {
        fun bound(k: Int): Int {
            var a = lo
            var b = hi
            while (a < b) {
                val m = (a + b) ushr 1
                val t = text(m, stem)
                if ((if (t.length <= d) -1 else t[d].code) < k) a = m + 1 else b = m
            }
            return a
        }
        val from = bound(c.code)
        return from.toLong() shl 32 or bound(c.code + 1).toLong()
    }

    /** a word ends here: finish it, or go on with an ending. [go] continues the walk among the endings. */
    private inline fun atWord(lo: Int, hi: Int, d: Int, stem: Int, cost: Float, done: Boolean, go: (Int) -> Unit) {
        if (lo >= hi || d == 0 || text(lo, stem).length != d) return
        if (stem >= 0) {
            if (!done) return
            val e = ends!!.order[lo]
            val w = words[stem]
            val end = ends.texts[e]
            if (end.length == 1 && w.last() == end[0]) return
            offer(w + end, lnP(stem) + ends.cost[e] - cost)
            return
        }
        val id = sorted[lo]
        if (!usable(id)) return
        if (done) offer(words[id], lnP(id) - cost) else if (ends != null && d >= 3) go(id)
    }

    /** one letter for every place */
    fun touched(places: List<List<Option>>): Way? {
        best = null; top = OtherLang.NONE
        cap = 6f + 1.6f * places.size
        walk(places, 0, 0, sorted.size, 0, -1, 0f)
        return result()
    }

    private fun walk(p: List<List<Option>>, i: Int, lo: Int, hi: Int, d: Int, stem: Int, cost: Float) {
        if (cost > cap || lo >= hi) return
        atWord(lo, hi, d, stem, cost, i == p.size) { id -> walk(p, i, 0, ends!!.order.size, 0, id, cost) }
        if (i == p.size) return
        for (o in p[i]) {
            val r = narrow(lo, hi, d, o.letter, stem)
            walk(p, i + 1, (r ushr 32).toInt(), r.toInt(), d + 1, stem, cost + o.cost)
        }
    }

    /** Persian spelled with Latin letters */
    fun latin(s: String): Way? {
        best = null; top = OtherLang.NONE
        cap = 3f + 0.7f * s.length
        spell(s, 0, 0, sorted.size, 0, -1, 0f, 0)
        return result()
    }

    private fun spell(s: String, i: Int, lo: Int, hi: Int, d: Int, stem: Int, cost: Float, added: Int) {
        if (cost > cap || lo >= hi) return
        atWord(lo, hi, d, stem, cost, i == s.length) { id -> spell(s, i, 0, ends!!.order.size, 0, id, cost, added) }
        if (i == s.length) return
        val place = if (i == 0) START else MIDDLE
        for (len in 1..2) {
            if (i + len > s.length) break
            val key = s.substring(i, i + len)
            val end = i + len == s.length
            // a doubled consonant is one letter
            if (len == 2 && key[0] == key[1] && key[0] !in "aeiou") { put(s, i + 2, lo, hi, d, stem, cost, added, LATIN[key.substring(1)], place, end); continue }
            put(s, i + len, lo, hi, d, stem, cost, added, LATIN[key], place, end)
        }
        // "slm": a long vowel left out
        if (i > 0 && added < 2) for (v in "اوی") {
            val r = narrow(lo, hi, d, v, stem)
            spell(s, i, (r ushr 32).toInt(), r.toInt(), d + 1, stem, cost + LEFT_OUT, added + 1)
        }
    }

    private fun put(s: String, next: Int, lo: Int, hi: Int, d: Int, stem: Int, cost: Float, added: Int, ways: List<Spelling>?, place: Int, end: Boolean) {
        if (ways == null) return
        for (w in ways) {
            val at = if (place == START) START else if (end) END else MIDDLE
            if (w.where and at == 0) continue
            var a = lo
            var b = hi
            var k = d
            for (c in w.letters) {
                val r = narrow(a, b, k, c, stem)
                a = (r ushr 32).toInt(); b = r.toInt(); k++
                if (a >= b) break
            }
            if (a < b) spell(s, next, a, b, k, stem, cost + w.cost, added)
        }
    }

    private class Spelling(val letters: String, val cost: Float, val where: Int)

    private companion object {
        const val START = 1
        const val MIDDLE = 2
        const val END = 4
        const val LEFT_OUT = 2.2f

        /**
         * Latin letters → the Persian ones they stand for, with their cost: "letters cost", after "^" only at the start of the
         * word, "~" only inside, "$" only at the end, "-" for no letter at all (short vowels are not written).
         */
        val LATIN: Map<String, List<Spelling>> = mapOf(
            "b" to "ب 0", "p" to "پ 0", "t" to "ت 0, ط 1", "s" to "س 0, ص 1, ث 1.6", "j" to "ج 0, ژ 2", "h" to "ه 0.2, ح 0.6",
            "d" to "د 0", "z" to "ز 0, ض 1, ذ 1, ظ 1.2", "r" to "ر 0", "f" to "ف 0", "k" to "ک 0, خ 3", "g" to "گ 0, ق 2.5", "l" to "ل 0",
            "m" to "م 0", "n" to "ن 0", "v" to "و 0", "w" to "و 0.3", "y" to "ی 0.1", "q" to "ق 0, غ 0.7", "x" to "خ 0.7, کس 1.5",
            "c" to "س 1.5, ک 1.5", "ci" to "سی 0.3", "ce" to "س 0.5, \$سه 0.7", "'" to "ع 0, ئ 0.5, - 0.5",
            "kh" to "خ 0, خو 1.5", "sh" to "ش 0", "ch" to "چ 0", "gh" to "ق 0, غ 0.4", "zh" to "ژ 0", "ph" to "ف 0.5", "ck" to "ک 0.3",
            "a" to "^ا 0.3, ^آ 0.3, ^ع 0.8, ^عا 1, ~ا 0.3, ~- 0.4, ~ع 1.5, ~عا 1.5, ~آ 2, \$ا 0.2, \$ه 1.2, \$- 2, \$اع 2.5, \$ع 2.5",
            "ai" to "\$ایی 0.3, \$ای 0.5, ~ای 0.2, ~ی 1.2",
            "an" to "\$ا 1",
            "aa" to "^آ 0, ^عا 0.5, ~ا 0, ~اع 0.7, \$ا 0",
            "e" to "^ا 0.3, ^ع 0.8, ^ای 1.8, ~- 0.3, ~ی 1.4, ~ه 2.5, ~ع 1.8, \$ه 0.2, \$- 0.8, \$ع 3, \$عه 0.6, \$ی 2.5",
            "eh" to "\$ه 0", "ee" to "^ای 0, ~ی 0, \$ی 0", "ei" to "^ای 0.3, ~ی 0.2, \$ی 0.5", "ey" to "^ای 0.3, ^عی 0.8, ~ی 0.2, \$ی 0.3",
            "i" to "^ای 0.2, ^ا 1.5, ^عی 1, ~ی 0, ~- 2.5, ~ئ 1.5, ~عی 1.8, \$ی 0, \$ئی 1.5, \$یی 0.8, \$عی 1.5",
            "ii" to "~ی 0.2, \$ی 0.2, \$یی 0",
            "o" to "^ا 0.4, ^او 0.4, ^ع 0.9, ~- 0.4, ~و 0.4, ~ع 2, ~عو 2.2, \$و 0.1, \$- 1.5, \$ا 2.5",
            "oo" to "^او 0, ~و 0, \$و 0", "ou" to "^او 0.2, ~و 0, \$و 0", "ow" to "~و 0.2, \$و 0.1",
            "u" to "^او 0.1, ^ا 1.5, ~و 0, ~- 1.8, \$و 0", "ie" to "~ی 1, \$یه 0.2, \$ی 1", "ia" to "~یا 0, \$یا 0",
        ).mapValues { (_, v) ->
            v.split(", ").map {
                val (l, c) = it.split(' ')
                val where = when (l[0]) { '^' -> START; '~' -> MIDDLE; '$' -> END; else -> START or MIDDLE or END }
                Spelling(l.trimStart('^', '~', '$').replace("-", ""), c.toFloat(), where)
            }
        }
    }
}
