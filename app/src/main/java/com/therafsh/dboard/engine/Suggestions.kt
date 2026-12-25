package com.therafsh.dboard.engine

import com.therafsh.dboard.Lang
import java.util.Locale

/**
 * What the QuickType bar shows for a given text context.
 *
 * [texts] are the three slot labels; [inserts] is what replaces the current word when a slot is tapped (null = nothing).
 * [autoReplacement] is the word that a space / punctuation will swap in (autocorrect), shown in a pill in [pill].
 */
class BarContent(
    val texts: Array<String>,
    val inserts: Array<String?>,
    val pill: Int,
    val autoReplacement: String?,
    val word: String,
    /** what [autoReplacement] (and the slot [pill]) takes the place of: [word], or "کتاب ها" when it joins two words */
    val span: String = word,
    /** the replacement only puts a half-space where it belongs; the letters stay as they were typed */
    val spacing: Boolean = false,
    /** what the word says in the other language, and the suggestions that put it (and the words before it) right */
    val reading: Reading? = null,
    val swaps: List<Swap> = emptyList(),
    /** one of the user's own texts, a result or a date: a tap puts it in the place of what was typed for it */
    val answers: List<Answer> = emptyList(),
) {
    /** with the user's own text [full] for [typed] in the middle; the short word is meant, so nothing corrects it */
    fun withShortcut(typed: String, full: String): BarContent {
        val line = full.replace(Regex("\\s+"), " ")
        val label = if (line.length > SHOWN) line.take(SHOWN).trimEnd() + "…" else line
        return BarContent(
            arrayOf(texts[0], label, if (pill == 1) "" else texts[1]), arrayOf(inserts[0], full, if (pill == 1) null else inserts[1]),
            -1, null, word, word, false, null, emptyList(), listOf(Answer(1, typed, full, label)),
        )
    }

    /** with a result in the middle, or a date in the last slot, where it leaves the suggestions for the word alone */
    fun withAnswer(a: Answer): BarContent {
        if (swaps.any { it.slot == a.slot }) return this
        val t = texts.copyOf()
        val i = inserts.copyOf()
        t[a.slot] = a.label; i[a.slot] = a.full
        return BarContent(t, i, pill, autoReplacement, word, span, spacing, reading, swaps, answers.filter { it.slot != a.slot } + a)
    }

    companion object {
        /** letters of a longer text that fit a slot of the bar */
        private const val SHOWN = 11
        val EMPTY = BarContent(arrayOf("", "", ""), arrayOfNulls(3), -1, null, "")
    }
}

/** Pure functions: text before the cursor → bar content. */
object Suggestions {
    const val OPEN = '“'
    const val CLOSE = '”'
    const val APOSTROPHE = '’'

    /** measured empty / sentence-start set */
    val DEFAULTS = arrayOf("I", "The", "I’m")

    /** Persian: the most common sentence openers of chat text (counted from the corpus the word list comes from) */
    val DEFAULTS_FA = arrayOf("من", "تو", "این")

    const val ZWNJ = '\u200c'

    private fun isWordChar(c: Char, fa: Boolean = false) =
        c.isLetter() || c == ZWNJ || (!fa && (c == '\'' || c == APOSTROPHE))

    /** The word being typed (letters and apostrophes right before the cursor), or "". */
    fun wordBefore(before: CharSequence, lang: Lang = Lang.EN): String {
        val fa = lang == Lang.FA
        var i = before.length
        while (i > 0 && isWordChar(before[i - 1], fa)) i--
        var w = before.subSequence(i, before.length).toString()
        // a stray opening quote (or a leading half-space) is not part of the word
        w = w.trimStart('\'', APOSTROPHE, ZWNJ)
        if (w.isEmpty()) return ""
        val start = before.length - w.length
        // digits glued to the word ("3pm", "x2") or an address ("a@b", "/path") are not ordinary words
        if (start > 0 && (before[start - 1].isDigit() || before[start - 1] == '@' || before[start - 1] == '/')) return ""
        return w.replace(APOSTROPHE, '\'')
    }

    fun isSentenceStart(before: CharSequence): Boolean {
        var i = before.length
        var sawSpace = false
        while (i > 0 && (before[i - 1] == ' ' || before[i - 1] == '\t')) { i--; sawSpace = true }
        if (i == 0) return true
        val c = before[i - 1]
        if (c == '\n') return true
        if ((c == '.' || c == '!' || c == '?' || c == '؟') && sawSpace) return true
        return false
    }

    /** Where the word before the trailing whitespace starts and ends (only when the cursor follows whitespace). */
    private fun previousSpan(before: CharSequence, fa: Boolean): IntArray? {
        var i = before.length
        var sawSpace = false
        while (i > 0 && (before[i - 1] == ' ' || before[i - 1] == '\t')) { i--; sawSpace = true }
        if (!sawSpace) return null
        // a Persian comma does not end the sentence the words belong to
        if (fa && i > 0 && (before[i - 1] == '،' || before[i - 1] == ',')) i--
        var j = i
        while (j > 0 && isWordChar(before[j - 1], fa)) j--
        if (j == i) return null
        return intArrayOf(j, i)
    }

    /** The word before the trailing whitespace (only when the cursor follows whitespace). */
    fun previousWord(before: CharSequence, lang: Lang = Lang.EN): String? {
        val sp = previousSpan(before, lang == Lang.FA) ?: return null
        return before.subSequence(sp[0], sp[1]).toString().trimStart('\'', APOSTROPHE, ZWNJ).replace(APOSTROPHE, '\'').ifEmpty { null }
    }

    /**
     * (Persian) the two words before the word being typed, as the n-gram tables want them: the last one first, and
     * [Lexicon.START_WORD] standing for the start of a sentence.
     */
    /** (Persian) the last word before the cursor and the one before it, for learning which words you put together; null unless the cursor follows a word and a space */
    fun lastTwoWords(before: CharSequence): Pair<String?, String>? {
        val (last, prev) = contextWords(before, false)
        return if (last == null) null else Pair(prev, last)
    }

    /** The word being typed and the words before it as the letter model wants them; null where letters are no ordinary word ("x2", an address). */
    internal fun letterContext(before: CharSequence, lang: Lang): Triple<String, String?, String?>? {
        val fa = lang == Lang.FA
        val word = wordBefore(before, lang)
        if (word.isEmpty() && before.isNotEmpty() && before.last().let { it.isLetterOrDigit() || it == '@' || it == '/' }) return null
        val lead = before.subSequence(0, before.length - word.length)
        if (!fa) return Triple(word, previousWord(lead, lang), null)
        val (prev, prev2) = contextWords(lead, isSentenceStart(lead))
        return Triple(word, prev, prev2)
    }

    /** the last two Persian words of the text, for the n-gram tables */
    internal fun contextFa(beforeWord: CharSequence) = contextWords(beforeWord, isSentenceStart(beforeWord))

    private fun contextWords(beforeWord: CharSequence, sentenceStart: Boolean): Pair<String?, String?> {
        if (sentenceStart) return Pair(Lexicon.START_WORD, null)
        val sp = previousSpan(beforeWord, true) ?: return Pair(null, null)
        val prev = beforeWord.subSequence(sp[0], sp[1]).toString().trimStart(ZWNJ).ifEmpty { null } ?: return Pair(null, null)
        val before2 = beforeWord.subSequence(0, sp[0])
        val prev2 = if (isSentenceStart(before2)) Lexicon.START_WORD else previousWord(before2, Lang.FA)
        return Pair(prev, prev2)
    }

    /**
     * The Persian word list is spelled without half-spaces ("میخواهم") and the lexicon looks words up without them, so a word
     * typed the proper way ("می‌خواهم") is matched half-space-free; a suggestion built on it gets the typed half-spaces back at the
     * same positions – but only where the suggestion still agrees with what was typed up to there (a correction may have changed
     * the letters before it), and never twice.
     */
    internal fun restoreZwnj(typed: String, cand: String): String {
        if (typed.indexOf(ZWNJ) < 0) return cand
        val half = ZWNJ.toString()
        val bare = cand.replace(half, "")
        val plain = typed.replace(half, "")
        val at = HashSet<Int>()
        var n = 0
        for (c in typed) if (c == ZWNJ) at += n else n++
        val sb = StringBuilder(bare.length + at.size)
        for (i in bare.indices) {
            if (i > 0 && i in at && bare.regionMatches(0, plain, 0, i)) sb.append(ZWNJ)
            sb.append(bare[i])
        }
        return sb.toString()
    }

    fun matchCase(typed: String, cand: String): String {
        if (cand.any { it.isUpperCase() }) return cand
        val letters = typed.filter { it.isLetter() }
        if (letters.length >= 2 && letters.all { it.isUpperCase() }) return cand.uppercase(Locale.ROOT)
        if (typed.isNotEmpty() && typed[0].isUpperCase()) return cand.replaceFirstChar { it.uppercase(Locale.ROOT) }
        return cand
    }

    private fun display(w: String): String = w.replace('\'', APOSTROPHE)

    private fun pronoun(w: String): String = when {
        w == "i" -> "I"
        w.startsWith("i'") -> "I" + w.substring(1)
        else -> w
    }

    /**
     * @param suppressed a word whose autocorrection the user just rejected (never auto-correct it again)
     */
    fun compute(
        lex: Lexicon?,
        before: CharSequence,
        autocorrect: Boolean,
        predict: Boolean,
        suppressed: String?,
        lang: Lang = Lang.EN,
        halfSpaces: Boolean = false,
    ): BarContent {
        val fa = lang == Lang.FA
        val hs = fa && halfSpaces && lex != null
        if (!predict) {
            // the bar stays empty, but the half-spaces are a setting of their own
            if (!hs) return BarContent.EMPTY
            val c = compute(lex, before, false, true, suppressed, lang, true)
            return if (!c.spacing) BarContent.EMPTY
            else BarContent(arrayOf("", "", ""), arrayOfNulls(3), -1, c.autoReplacement, c.word, c.span, true)
        }
        val word = wordBefore(before, lang)
        val sentenceStart = isSentenceStart(before.let { if (word.isEmpty()) it else it.subSequence(0, it.length - word.length) })

        if (word.isEmpty()) {
            val defaults = if (fa) DEFAULTS_FA else DEFAULTS
            val set: Array<String> = if (lex == null || (sentenceStart && !fa)) {
                defaults
            } else if (fa) {
                val (c1, c2) = contextWords(before, sentenceStart)
                lex.nextWords(c1, 3, c2).map { if (hs) lex.spaced(it) else it }.toTypedArray()
            } else {
                val prev = previousWord(before, lang)
                if (prev == null || !lex.hasFollowers(prev)) defaults
                else lex.nextWords(prev, 3).map { if (fa) it else display(pronoun(it)) }.toTypedArray()
            }
            return BarContent(set.copyOf(), Array(3) { set[it].replace(APOSTROPHE, '\'') }, -1, null, "")
        }

        val literal = if (fa) "«$word»" else "$OPEN${display(word)}$CLOSE"
        if (lex == null) return BarContent(arrayOf(literal, "", ""), arrayOf(word, null, null), -1, null, word)

        val beforeWord = before.subSequence(0, before.length - word.length)
        val priorWord = previousWord(beforeWord, lang)
        val (ctx1, ctx2) = if (fa) contextWords(beforeWord, sentenceStart) else Pair(priorWord?.lowercase(Locale.ROOT), null)
        val lower = word.lowercase(Locale.ROOT)
        // "میپیچونم" may be missing from the list and is still a verb, not a slip of another word
        val spaced = if (hs) lex.spaced(word) else word
        val isWord = lex.isWord(word) || spaced.startsWith("می$ZWNJ") || spaced.startsWith("نمی$ZWNJ")
        val halfSpaced = fa && word.indexOf(ZWNJ) >= 0
        fun spell(w: String): String {
            val typed = if (halfSpaced) restoreZwnj(word, w) else w
            return if (hs) lex.spaced(typed) else typed
        }
        fun typedSpelling(l: List<Candidate>) =
            if (halfSpaced || hs) l.map { Candidate(spell(it.word), it.score, it.freq, it.correction) } else l
        val completions = typedSpelling(lex.completions(word, 3, ctx1, sentenceStart, ctx2))
        // a lone "i" and apostrophe-less contractions are fixed even though "i"/"cant" are words
        val contraction = if (fa) null else Lexicon.CONTRACTIONS[lower]?.takeIf { !it.equals(word, ignoreCase = false) }
        val corrections = when {
            contraction != null -> listOf(Candidate(contraction, 99f, 20f, true))
            !isWord -> typedSpelling(lex.corrections(word, 3, ctx1, ctx2))
            else -> emptyList()
        }

        var pillWord: String? = null
        val best = corrections.firstOrNull()
        if (best != null) {
            val prefixOfCommon = contraction == null && !(fa && Tune.prefixOk > 0f) && lex.bestPrefixFreq(word) >= 15.5f
            // Persian: only a slip of one letter (a longer word may have two) is corrected on its own; a word that is further
            // from every listed word is more likely a name or a form the list lacks than a mistake
            val persianOk = !fa || contraction != null || (lex.withinReach(word, best) && !lex.derivedBeats(word, best))
            val good = best.score >= 10f && best.freq >= 13f && persianOk
            if (contraction != null || (good && !prefixOfCommon)) pillWord = best.word
        }
        if (suppressed != null && suppressed.equals(word, ignoreCase = true)) pillWord = null

        // a missing half-space: inside the word, or where a space stands between it and the word before
        var span = word
        var spacing = false
        if (hs) {
            val join = joinBefore(lex, beforeWord, word)
            if (join != null && join.first != suppressed && !lex.keptPlain(join.first)) {
                span = join.first; pillWord = join.second; spacing = true
            } else if (pillWord == null && spaced != word && word != suppressed && !lex.keptPlain(word)) {
                pillWord = spaced; spacing = true
            }
        }

        val slotWords = ArrayList<String>(2)
        if (pillWord != null) {
            slotWords += pillWord
            for (c in corrections) if (slotWords.size < 2 && !c.word.equals(pillWord, true)) slotWords += c.word
            for (c in completions) if (slotWords.size < 2 && slotWords.none { it.equals(c.word, true) }) slotWords += c.word
        } else {
            for (c in completions) if (slotWords.size < 2) slotWords += c.word
            for (c in corrections) if (slotWords.size < 2 && slotWords.none { it.equals(c.word, true) }) slotWords += c.word
        }
        val cased = slotWords.map { matchCase(word, it) }
        val show: (String) -> String = if (fa) { w -> w } else ::display
        val texts = arrayOf(literal, cased.getOrElse(0) { "" }.let(show), cased.getOrElse(1) { "" }.let(show))
        val inserts = arrayOf<String?>(word, cased.getOrNull(0), cased.getOrNull(1))
        val auto = if (pillWord != null && (autocorrect || spacing)) matchCase(word, pillWord) else null
        return BarContent(texts, inserts, if (auto != null) 1 else -1, auto, word, span, spacing)
    }

    /** (Persian) When [word] belongs to the word before it, one space earlier: what stands there now, and the one word it ought to be. */
    fun joinBefore(lex: Lexicon, beforeWord: CharSequence, word: String): Pair<String, String>? {
        if (!beforeWord.endsWith(" ")) return null
        val prev = wordBefore(beforeWord.subSequence(0, beforeWord.length - 1), Lang.FA)
        if (prev.isEmpty()) return null
        return lex.joined(prev, word)?.let { Pair("$prev $word", it) }
    }
}
