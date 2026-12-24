package com.therafsh.dboard.engine

import android.content.Context
import com.therafsh.dboard.Lang

/**
 * Spell checking for the text fields of other apps (see [com.therafsh.dboard.DboardSpellChecker]); it uses the same word lists
 * as the keyboard. It is deliberately cautious: a word is marked only when it is not known *and* is one slip away from a common
 * word. Names, jargon and new words that merely are not in the list stay unmarked – an underline under a correct word is worse
 * than a missed typo. The language is taken from the word's script, not from the field's locale, so Persian is checked as Persian
 * even in a field the system believes to be English.
 */
object Spell {
    /** the attribute bits of android.view.textservice.SuggestionsInfo */
    const val IN_DICTIONARY = 0x0001
    const val LOOKS_LIKE_TYPO = 0x0002
    const val HAS_RECOMMENDED_SUGGESTIONS = 0x0004

    class Verdict(val attrs: Int, val suggestions: List<String>)

    private val UNMARKED = Verdict(0, emptyList())
    private val KNOWN = Verdict(IN_DICTIONARY, emptyList())

    fun check(context: Context, raw: String, limit: Int): Verdict {
        var w = raw.trim().trim('\'', '’', '"', '“', '”', '«', '»', '(', ')', '[', ']', '.', ',', '!', '?', ':', ';', '،', '؛', '؟')
        if (w.length < 2) return UNMARKED
        var arabic = false
        var latin = false
        for (c in w) {
            when {
                c == '\u200c' -> {}
                c.code in 0x0600..0x06FF -> arabic = true
                c in 'a'..'z' || c in 'A'..'Z' -> latin = true
                c == '\'' || c == '’' || c == '-' -> {}
                // digits, addresses, code, abbreviations, other scripts
                else -> return UNMARKED
            }
        }
        if (arabic == latin) return UNMARKED          // mixed or neither
        val lang = if (arabic) Lang.FA else Lang.EN
        if (arabic) w = normalizeFa(w)
        if (w.length < 2) return UNMARKED
        val lex = Lexicon.get(context, lang)
        if (lex.isWord(w)) return KNOWN
        if (!arabic) {
            // names, acronyms and camel case in English
            if (w[0].isUpperCase() || w.drop(1).any { it.isUpperCase() }) return if (lex.isWord(w.lowercase())) KNOWN else UNMARKED
            if (w.contains('-')) return UNMARKED
        }
        val cands = lex.corrections(w, 6)
        // A typo is one slip away from a word people really use (a long word may be two slips away). Anything further is more
        // likely a name or a word that is simply not in the list than a mistake – and so is a listed word with endings on it.
        val out = ArrayList<String>(limit)
        var first: Candidate? = null
        for (c in cands) {
            if (out.size >= limit.coerceAtLeast(1)) break
            if (c.freq < MIN_FREQ) continue
            if (arabic) { if (!lex.withinReach(w, c)) continue } else if (lex.editCost(w, c.word) > (if (w.length <= 7) 1.3f else 2.05f)) continue
            if (first == null) {
                if (arabic && lex.derivedBeats(w, c)) return KNOWN
                first = c
            } else if (c.score < first.score - 5f) break
            var s = Suggestions.matchCase(w, c.word)
            if (arabic && w.indexOf('\u200c') >= 0) s = Suggestions.restoreZwnj(w, s)
            if (s !in out) out += s
        }
        if (first == null) return if (arabic && lex.derivedEvidence(w) > Lexicon.NONE) KNOWN else UNMARKED
        return Verdict(LOOKS_LIKE_TYPO or (if (out.isEmpty()) 0 else HAS_RECOMMENDED_SUGGESTIONS), out)
    }

    /** Persian text as the word list spells it: Persian yeh / kaf, no tatweel, no vowel marks */
    private fun normalizeFa(w: String): String {
        val sb = StringBuilder(w.length)
        for (c in w) {
            when {
                c == 'ي' || c == 'ى' -> sb.append('ی')
                c == 'ك' -> sb.append('ک')
                c == 'ـ' || c.code in 0x064B..0x065F || c == 'ٰ' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private const val MIN_FREQ = 15f
}
