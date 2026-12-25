package com.therafsh.dboard.engine

import android.content.Context
import android.content.SharedPreferences
import com.therafsh.dboard.Lang
import com.therafsh.dboard.PERSIAN_ROWS
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * A scored suggestion. [freq] is ln(corpus count) of the word; [score] additionally folds in how far the word is from
 * what was typed (edit cost / unseen letters) and the context, and is what candidates are ranked by.
 */
class Candidate(val word: String, val score: Float, val freq: Float, val correction: Boolean)

/**
 * English word list + next-word table + a tiny personal dictionary. Everything is loaded from assets/ (see NOTICE);
 * nothing is ever sent anywhere.
 */
class Lexicon private constructor(
    private val words: Array<String>,
    private val freqs: FloatArray,
    /** false for tokens that are valid but must never be an autocorrect target (abbreviations, numerals) */
    private val target: BooleanArray,
    private val sorted: IntArray,
    private val index: HashMap<String, Int>,
    private val byLen: Array<IntArray>,
    private val bigrams: HashMap<String, Array<String>>,
    /** Persian: which words follow which one or two words */
    private val ngram: Ngram?,
    private val prefs: SharedPreferences,
    val lang: Lang,
) {
    private val en = lang == Lang.EN

    /** the probability of every word on its own, on the scale of the n-gram tables (ln count = freq - 8.5) */
    private val pUni: FloatArray = FloatArray(words.size).also { p ->
        var total = 0.0
        for (f in freqs) total += Math.exp((f - 8.5f).toDouble())
        for (i in p.indices) p[i] = (Math.exp((freqs[i] - 8.5f).toDouble()) / total).toFloat()
    }

    /**
     * The spelling words are looked up and remembered in: lowercase and, for Persian, without half-spaces (U+200C) –
     * the word list is spelled without them ("میخواهم"), so "می‌خواهم" must find the same entry, and a word you typed
     * with a half-space is kept without it (the suggestions put your half-spaces back, see Suggestions.restoreZwnj).
     */
    private fun norm(w: String): String = if (en) w.lowercase(Locale.ROOT) else w.replace(ZWNJ, "").lowercase(Locale.ROOT)
    private val userKey = KEY_USER + if (en) "" else "_" + lang.code
    private val user = HashMap<String, Int>()

    /** (Persian) the pairs of words you typed one after the other: previous word -> (word -> how often), kept in the order they were first seen */
    private val userFollow = LinkedHashMap<String, HashMap<String, Int>>()
    private val userBiKey = "user_bigrams_" + lang.code
    private var userBiSize = 0
    private var userBiDirty = 0

    /** what you typed without a half-space and wanted left that way -> how often you said so */
    private val plain = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val plainKey = "plain_" + lang.code

    private fun userSnapshot(): List<Map.Entry<String, Int>> = synchronized(user) { user.entries.map { java.util.AbstractMap.SimpleEntry(it.key, it.value) } }

    init {
        prefs.getString(userKey, "")?.split(';')?.forEach {
            val p = it.split(':')
            if (p.size == 2) p[1].toIntOrNull()?.let { n -> val k = norm(p[0]); user[k] = maxOf(user[k] ?: 0, n) }
        }
        prefs.getString(plainKey, "")?.split(';')?.forEach {
            val p = it.split(':')
            if (p.size == 2) p[1].toIntOrNull()?.let { n -> plain[p[0]] = n }
        }
        if (!en) prefs.getString(userBiKey, "")?.split(';')?.forEach {
            val p = it.split(':')
            val pair = p.getOrNull(0)?.split('|')
            val n = p.getOrNull(1)?.toIntOrNull()
            if (pair != null && pair.size == 2 && n != null) {
                userFollow.getOrPut(pair[0]) { HashMap() }[pair[1]] = n
                userBiSize++
            }
        }
    }

    // ---- the next letter (for SmartKeys) ----------------------------------------------------------------------------------
    private val letters by lazy { LetterModel(words, sorted, pUni).also { m -> prefs.getString(ownKey, null)?.let(m::loadOwn) } }
    private val ownKey = "own_words_" + lang.code

    /** How likely each of [next] follows the text [before] the cursor; null where that text is no ordinary word. */
    fun nextLetters(before: CharSequence, next: CharArray): DoubleArray? {
        val (word, prev, prev2) = Suggestions.letterContext(before, lang) ?: return null
        val prefix = norm(word)
        if (en) {
            val follow = prev?.let { bigrams[norm(it)] } ?: return letters.next(prefix, next, null, 0f)
            // the table has the likeliest followers in order, without counts
            var total = 0.0
            for (i in follow.indices) total += 1.0 / (i + 2)
            return letters.next(prefix, next, { p ->
                var m = 0.0
                for (i in follow.indices) if (follow[i].startsWith(p)) m += 1.0 / (i + 2)
                m / total
            }, 0.25f)
        }
        val q = query(prev, prev2) ?: return letters.next(prefix, next, null, 0f)
        val mine = q.mine?.values?.sum() ?: 0
        // pairs of words of your own: a few of them count as much as the table
        val lm = if (mine > 0) 0.5 * mine / (mine + 3) else 0.0
        val lt = (q.l2 + q.l3).toDouble()
        val trust = lt + (1 - lt) * lm
        if (trust <= 0) return letters.next(prefix, next, null, 0f)
        return letters.next(prefix, next, { p ->
            var m = 0.0
            for ((f, l) in arrayOf(q.f2 to q.l2, q.f3 to q.l3)) if (f != null) {
                for (i in 0 until f.size) { val id = f.idAt(i); if (id < words.size && words[id].startsWith(p)) m += f.probAt(i) * l.toDouble() }
            }
            m *= 1 - lm
            if (mine > 0) for ((w, n) in q.mine!!) if (w.startsWith(p)) m += lm * n / mine
            m / trust
        }, trust.toFloat())
    }

    // ---- half-spaces ------------------------------------------------------------------------------------------------------
    private val halfSpace = if (en) null else HalfSpace(::freqOf)

    /** (Persian) [w] with the half-space it takes, or as it is */
    fun spaced(w: String): String = halfSpace?.word(w) ?: w

    /** (Persian) the one word that "[prev] [w]" ought to be, null when they are two */
    fun joined(prev: String, w: String): String? = halfSpace?.join(prev, w)

    fun keptPlain(typed: String) = (plain[typed] ?: 0) >= 2

    /** You took back the half-space put into [typed]; the second time, or when you [chose] the plain spelling, it stays away. */
    fun keepPlain(typed: String, chose: Boolean) {
        if (plain.size >= 500 && !plain.containsKey(typed)) plain.keys.firstOrNull()?.let { plain.remove(it) }
        plain[typed] = if (chose) 2 else (plain[typed] ?: 0) + 1
        prefs.edit().putString(plainKey, plain.entries.joinToString(";") { "${it.key}:${it.value}" }).apply()
    }

    /** you completed the word [w] ([by] = -1: and took it back) */
    fun noteWord(w: String, by: Int = 1) = letters.note(norm(w), by)

    /** Forgets every word and pair of words learned from your typing. */
    fun forgetAll() {
        synchronized(user) { user.clear() }
        synchronized(userFollow) { userFollow.clear(); userBiSize = 0; userBiDirty = 0 }
        letters.forget()
        plain.clear()
        prefs.edit().remove(plainKey).remove(userKey).remove(userBiKey).remove(ownKey).apply()
    }

    /**
     * (Persian) You typed [w] right after [prev] ([START_WORD] for the first word of a sentence): the next time those words come
     * up in that order they are ranked higher. Stored on the phone only, like the words themselves.
     */
    fun noteBigram(prev: String?, w: String) {
        if (en || prev == null) return
        val a = if (prev == START_WORD) prev else norm(prev)
        val b = norm(w)
        if (a.isEmpty() || b.length < 2) return
        synchronized(userFollow) {
            val m = userFollow.getOrPut(a) { HashMap() }
            val old = m[b]
            m[b] = (old ?: 0) + 1
            if (old == null) userBiSize++
            if (userBiSize > MAX_USER_BIGRAMS) trimUserBigrams()
            userBiDirty++
        }
        if (userBiDirty >= 25) flushBigrams()
    }

    private fun trimUserBigrams() {
        // forget the pairs seen once, oldest first, until there is room again
        val it = userFollow.entries.iterator()
        while (it.hasNext() && userBiSize > MAX_USER_BIGRAMS * 3 / 4) {
            val e = it.next()
            val inner = e.value.entries.iterator()
            while (inner.hasNext()) if (inner.next().value <= 1) { inner.remove(); userBiSize-- }
            if (e.value.isEmpty()) it.remove()
        }
    }

    /** writes the pairs you typed since the last time; the keyboard calls it when you leave a field */
    fun flushBigrams() {
        if (letters.dirty) prefs.edit().putString(ownKey, letters.saveOwn()).apply()
        if (en) return
        val text = synchronized(userFollow) {
            userBiDirty = 0
            val sb = StringBuilder()
            for ((a, m) in userFollow) for ((b, n) in m) { if (sb.isNotEmpty()) sb.append(';'); sb.append(a).append('|').append(b).append(':').append(n) }
            sb.toString()
        }
        prefs.edit().putString(userBiKey, text).apply()
    }

    fun isWord(w: String): Boolean {
        val l = norm(w)
        return index.containsKey(l) || (en && (l in EXTRA || l in CONTRACTION_FORMS)) || synchronized(user) { (user[l] ?: 0) >= 2 }
    }

    fun freqOf(w: String): Float? = index[norm(w)]?.let { freqs[it] }

    // ---- words in the wrong language (see OtherLang) ------------------------------------------------------------------------
    /** ln of all the counts: freq - [lnTotal] is the ln probability of a word */
    private val lnTotal: Float = freqs.sumOf { Math.exp(it.toDouble()) }.let { Math.log(it).toFloat() }

    /** ln probability of a listed word (null: not listed; your own words do not count) */
    fun lnP(w: String): Float? = index[norm(w)]?.let { freqs[it] - lnTotal } ?: if (en && norm(w) in EXTRA) -11f else null

    /** ln of the likeliest thing [w] is in this language: a word, the beginning of one, a word with endings, a slip, or one the list lacks */
    internal fun evidence(w: String): Float {
        val n = norm(w)
        var best = UNLISTED - UNLISTED_LETTER * n.length
        if (n.length < 2) return maxOf(best, lnP(n) ?: best)
        lnP(n)?.let { best = maxOf(best, it) }
        var mass = 0.0
        var i = lowerBound(n)
        while (i < sorted.size && words[sorted[i]].startsWith(n)) mass += pUni[sorted[i++]]
        if (mass > 0) best = maxOf(best, Math.log(mass).toFloat() - 0.5f)
        if (!en) derivedEvidence(n).let { if (it > NONE) best = maxOf(best, it - lnTotal) }
        if (en && n in CONTRACTIONS) best = maxOf(best, -6f)
        for (c in corrections(n, 3)) best = maxOf(best, c.freq - lnTotal - SLIP * editCost(n, c.word))
        return best
    }

    private val endings = if (en) null else Reader.Endings(FA_SUFFIXES, FA_SUFFIX_WEIGHT)

    /** Finds this language's words in uncertain letters, after the words [prev] and [prev2]. */
    internal fun reader(prev: String?, prev2: String?): Reader {
        val q = if (en) null else query(prev, prev2)
        return Reader(words, sorted, endings, { !en || target[it] }) { freqs[it] - lnTotal + Tune.cb * boost(q, it) }
    }

    /**
     * (Persian) How likely [w] is a listed word with endings on it – "کتاب" + "ها" + "ی" – or a verb whose sibling with another
     * person ending is listed, on the same scale as a word's frequency; [NONE] when it is neither. The list holds the common
     * words of chat text, not every form of them, and a form that is merely missing from it is no mistake: it must neither be
     * underlined nor be "corrected" into some other word – unless a slip of a very common word explains it better.
     */
    fun derivedEvidence(w: String): Float = if (en) NONE else derivedEvidence(norm(w), 3)

    private fun derivedEvidence(w: String, depth: Int): Float {
        var best = NONE
        for (i in FA_SUFFIXES.indices) {
            val suf = FA_SUFFIXES[i]
            val cut = w.length - suf.length
            if (cut < 2 || !w.endsWith(suf)) continue
            if (suf.length == 1 && suf in DOUBLED_NOT_OK && w[cut - 1] == suf[0]) continue   // "خیلیی", "ممنونن"
            val stem = w.substring(0, cut)
            val id = index[stem]
            val e = if (id != null) freqs[id] + FA_SUFFIX_WEIGHT[i]
            else if (depth > 1 && stem.length >= 3) derivedEvidence(stem, depth - 1) + FA_SUFFIX_WEIGHT[i]
            else NONE
            if (e > best) best = e
        }
        for (e1 in FA_VERB_ENDINGS) {
            val cut = w.length - e1.length
            if (cut < 3 || !w.endsWith(e1)) continue
            val stem = w.substring(0, cut)
            for (e2 in FA_VERB_ENDINGS) {
                if (e2 == e1) continue
                val id = index[stem + e2] ?: continue
                if (freqs[id] - 1.5f > best) best = freqs[id] - 1.5f
            }
        }
        return best
    }

    /** the evidence for [best] being what was meant by [typed]: how common it is, less a penalty for every slip */
    private fun slipEvidence(typed: String, best: Candidate) = best.freq - Tune.dw * editCost(typed, best.word)

    /** (Persian) [typed] is more likely a listed word with endings than a slip of [best] */
    fun derivedBeats(typed: String, best: Candidate): Boolean {
        val de = derivedEvidence(typed)
        return de > NONE && de >= slipEvidence(typed, best) - Tune.derivedMargin
    }

    /** (Persian) [best] is no more than one slip away (a long word may be two): further off, it is more likely a name or a missing form than a mistake */
    fun withinReach(typed: String, best: Candidate): Boolean =
        editCost(typed, best.word) <= (if (norm(typed).length <= 7) Tune.reach1 else Tune.reach2)

    /** Counts a word you typed that we do not know; the second time it is treated as a real word. */
    fun learn(w: String) {
        val l = norm(w)
        if (l.length < 2 || isKnownBuiltin(l)) return
        synchronized(user) { user[l] = (user[l] ?: 0) + 1 }
        saveUser()
    }

    /** You explicitly kept this spelling (tapped the quoted word, or undid an autocorrection). */
    fun learnNow(w: String) {
        val l = norm(w)
        if (l.length < 2 || isKnownBuiltin(l)) return
        synchronized(user) { user[l] = maxOf(2, user[l] ?: 0) }
        saveUser()
    }

    fun forget(w: String) {
        if (synchronized(user) { user.remove(norm(w)) } != null) saveUser()
    }

    private fun isKnownBuiltin(l: String) = index.containsKey(l) || (en && (l in EXTRA || l in CONTRACTION_FORMS))

    private fun saveUser() {
        val text = synchronized(user) {
            if (user.size > 2000) user.entries.minByOrNull { it.value }?.let { user.remove(it.key) }
            user.entries.joinToString(";") { "${it.key}:${it.value}" }
        }
        prefs.edit().putString(userKey, text).apply()
    }

    /** Highest frequency among words that start with [prefix] and are longer than it (0 if none). */
    fun bestPrefixFreq(prefix: String): Float {
        val p = norm(prefix)
        var best = 0f
        var i = lowerBound(p)
        var scanned = 0
        while (i < sorted.size && scanned < 30000) {
            val id = sorted[i]
            val w = words[id]
            if (!w.startsWith(p)) break
            if (w.length > p.length && freqs[id] > best) best = freqs[id]
            i++; scanned++
        }
        return best
    }

    private fun lowerBound(p: String): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (words[sorted[mid]] < p) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** What the words before the cursor say about the next one: the followers of the last word and of the last two words, and how much to trust each. */
    private class Query(val f2: Ngram.Followers?, val f3: Ngram.Followers?, val l1: Float, val l2: Float, val l3: Float, val mine: Map<String, Int>?, val prevId: Int)

    private fun idOf(w: String?, ng: Ngram): Int = when {
        w == null -> -1
        w == START_WORD -> ng.start
        else -> index[norm(w)] ?: -1
    }

    /** (Persian) [prev] is the word before the cursor, [prev2] the one before that; [START_WORD] stands for the beginning of a sentence. */
    private fun query(prev: String?, prev2: String?): Query? {
        val ng = ngram ?: return null
        val a = idOf(prev, ng)
        val mine = if (prev == null) null else synchronized(userFollow) { userFollow[if (prev == START_WORD) prev else norm(prev)]?.let { HashMap(it) } }
        if (a < 0) return if (mine == null) null else Query(null, null, 1f, 0f, 0f, mine, -1)
        val f2 = ng.bigram(a)
        val b = idOf(prev2, ng)
        val f3 = if (b >= 0) ng.trigram(b, a) else null
        if (f2 == null && f3 == null && mine == null) return null
        val l3 = if (f3 != null) Tune.l3 else 0f
        val l2 = if (f2 != null) Tune.l2 else 0f
        return Query(f2, f3, 1f - l2 - l3, l2, l3, mine, a)
    }

    /** ln of how much likelier the word is after these words than a word the context has never seen (0 for those, and without context) */
    private fun boost(q: Query?, id: Int): Float {
        if (q == null) return 0f
        val p2 = q.f2?.probOf(id) ?: 0f
        val p3 = q.f3?.probOf(id) ?: 0f
        val n = q.mine?.get(words[id])
        if (p2 == 0f && p3 == 0f && n == null) return 0f     // a word the context has never seen: the common case, and it costs nothing
        var b = 0f
        if (p2 != 0f || p3 != 0f) b = min(Tune.maxBoost, Math.log(1.0 + (q.l2 * p2 + q.l3 * p3) / (pUni[id] * q.l1)).toFloat())
        // what you typed after this word before counts for more than what the subtitles say
        if (n != null) b += min(Tune.mineMax, Tune.mine + Math.log(n.toDouble()).toFloat())
        return b
    }

    /**
     * Words that begin with [prefix] (and are longer), best first. [prev] is the word before (lowercase) for a context
     * boost; [sentenceStart] favours the words that open sentences. Persian also looks at [prev2], the word before that.
     */
    fun completions(prefix: String, max: Int, prev: String?, sentenceStart: Boolean, prev2: String? = null): List<Candidate> {
        val p = norm(prefix)
        if (p.isEmpty()) return emptyList()
        val follow = if (en) prev?.let { bigrams[norm(it)] } else null
        val q = if (en) null else query(prev, prev2)
        val top = ArrayList<Candidate>()
        var i = lowerBound(p)
        var scanned = 0
        while (i < sorted.size && scanned < 30000) {
            val id = sorted[i]
            val w = words[id]
            if (!w.startsWith(p)) break
            if (w.length > p.length) {
                var sc = freqs[id] - 0.18f * (w.length - p.length)
                if (follow != null && follow.contains(w)) sc += 3f
                if (en) { if (sentenceStart && w in STARTERS) sc += 1.6f }
                else if (q != null) sc += boost(q, id) - (if (id == q.prevId) 2f else 0f)
                else if (sentenceStart && w in STARTERS_FA) sc += 1.6f
                insert(top, Candidate(w, sc, freqs[id], false), max)
            }
            i++; scanned++
        }
        for (e in userSnapshot()) {
            val uw = e.key
            val n = e.value
            if (n >= 2 && uw.length > p.length && uw.startsWith(p)) insert(top, Candidate(uw, 15f + n * 0.3f, 15f, false), max)
        }
        return top
    }

    private fun insert(list: ArrayList<Candidate>, c: Candidate, max: Int) {
        var pos = list.size
        while (pos > 0 && list[pos - 1].score < c.score) pos--
        if (pos >= max) return
        list.add(pos, c)
        if (list.size > max) list.removeAt(list.size - 1)
    }

    /**
     * Spelling corrections for [typed]: words within a weighted edit cost (adjacent-key slips, transpositions and
     * doubled letters are cheap), best first.
     */
    fun corrections(typed: String, max: Int, prev: String? = null, prev2: String? = null): List<Candidate> {
        val t = norm(typed)
        if (en) CONTRACTIONS[t]?.let { return listOf(Candidate(it, 99f, 20f, true)) }
        if (t.length < 2) return emptyList()
        val q = if (en) null else query(prev, prev2)
        val limit = if (t.length <= 3) 1.25f else 2.05f
        val reach = if (t.length <= 3) 1 else 2
        val top = ArrayList<Candidate>()
        val lenLo = maxOf(2, t.length - reach)
        val lenHi = min(byLen.size - 1, t.length + reach)
        for (len in lenLo..lenHi) {
            for (id in byLen[len]) {
                if (!target[id]) continue
                val w = words[id]
                // cheap filter: slips almost never change both of the first two letters
                if (w[0] != t[0] && !(!en && alike(w[0], t[0])) && (t.length < 4 || w[1] != t[1])) continue
                val d = cost(t, w, limit)
                if (d in 0.01f..limit) {
                    val sc = if (en) freqs[id] - 3.0f * d + (if (w[0] == t[0]) 1.0f else 0f)
                    else freqs[id] + Tune.cb * boost(q, id) - Tune.dw * d + (if (w[0] == t[0]) Tune.fb else 0f)
                    insert(top, Candidate(w, sc, freqs[id], true), max)
                }
            }
        }
        for (e in userSnapshot()) {
            val uw = e.key
            val n = e.value
            if (n >= 2 && abs(uw.length - t.length) <= reach) {
                val d = cost(t, uw, limit)
                if (d in 0.01f..limit) insert(top, Candidate(uw, 15f + n * 0.3f - 3.0f * d, 15f, true), max)
            }
        }
        return top
    }

    /** The weighted edit cost the corrections use, between what was typed and a candidate (1 = one letter off; slips between neighbouring keys cost less). */
    fun editCost(typed: String, cand: String): Float = cost(norm(typed), norm(cand), 3f)

    /** Likely next words after [prev] (lowercase), best first; padded with very common words. */
    fun nextWords(prev: String?, max: Int, prev2: String? = null): List<String> {
        val out = ArrayList<String>()
        if (!en) {
            val q = query(prev, prev2)
            if (q != null) {
                val seen = HashSet<Int>()
                val scored = ArrayList<Pair<Int, Float>>()
                for (f in arrayOf(q.f3, q.f2)) {
                    if (f == null) continue
                    for (i in 0 until f.size) {
                        val id = f.idAt(i)
                        if (id >= words.size || id == q.prevId || !seen.add(id) || !target[id]) continue
                        val p = q.l1 * pUni[id] + q.l2 * (q.f2?.probOf(id) ?: 0f) + q.l3 * (q.f3?.probOf(id) ?: 0f)
                        scored += id to p
                    }
                }
                // words you typed after this one at least twice come first, ahead of the subtitles' guesses
                val mine = q.mine?.entries?.filter { it.value >= 2 }?.sortedByDescending { it.value }.orEmpty()
                for ((w, _) in mine) if (out.size < max && w.length >= 2) out += w
                scored.sortByDescending { it.second }
                for ((id, _) in scored) if (out.size < max && words[id] !in out) out += words[id]
            }
            for (w in FALLBACK_FA) if (out.size < max && w !in out) out += w
            return out
        }
        if (prev != null) bigrams[norm(prev)]?.forEach { if (out.size < max) out += it }
        for (w in (if (en) FALLBACK else FALLBACK_FA)) if (out.size < max && w !in out) out += w
        return out
    }

    fun hasFollowers(prev: String): Boolean = if (en) bigrams.containsKey(norm(prev)) else ngram != null

    /** Runs the slow paths once so the JIT has seen them before the first real keystroke. */
    fun warmUp() {
        val typos = if (en) arrayOf("recieve", "teh", "definately", "becuase", "wrld") else arrayOf("سلم", "ممنوم", "خیلی", "میخام", "چطور")
        val prefixes = if (en) arrayOf("th", "wo", "s") else arrayOf("سل", "می", "ب")
        nextLetters("", CharArray(1) { 'a' })
        for (w in typos) corrections(w, 3)
        for (w in prefixes) completions(w, 3, null, false)
    }

    // ---- weighted Damerau-Levenshtein -------------------------------------------------------------------------------

    private fun cost(a: String, b: String, limit: Float): Float {
        val n = a.length
        val m = b.length
        var prev2 = FloatArray(m + 1)
        var prev = FloatArray(m + 1)
        var cur = FloatArray(m + 1)
        for (j in 1..m) prev[j] = prev[j - 1] + insCost(b, j - 1)
        for (i in 1..n) {
            cur[0] = prev[0] + 1f
            var rowMin = cur[0]
            for (j in 1..m) {
                val sub = if (a[i - 1] == b[j - 1]) 0f else subCost(a[i - 1], b[j - 1])
                var v = prev[j - 1] + sub
                val del = prev[j] + delCost(a, i - 1) // typed an extra letter
                if (del < v) v = del
                val ins = cur[j - 1] + insCost(b, j - 1) // omitted a letter
                if (ins < v) v = ins
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    val tr = prev2[j - 2] + (if (en) 0.6f else Tune.swap)
                    if (tr < v) v = tr
                }
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return limit + 1f
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    /** the typed word is missing letter b[j]; cheap when it merely doubles the previous letter */
    private fun insCost(b: String, j: Int): Float = if (j > 0 && b[j] == b[j - 1]) 0.7f else if (en) 1f else Tune.ins
    private fun delCost(a: String, i: Int): Float = if (i > 0 && a[i] == a[i - 1]) 0.7f else if (en) 1f else Tune.del
    private fun subCost(x: Char, y: Char): Float = if (en) (if (adjacent(x, y)) 0.6f else 1.2f) else subCostFa(x, y)

    /**
     * Persian: the keys are not staggered, so a slip goes to the key beside, above or below, and less often to a diagonal one;
     * letters that sound alike (ز ذ ض ظ, س ص ث, ت ط, ق غ, ح ه) and ا / آ are what people really get wrong when they spell.
     */
    private fun subCostFa(x: Char, y: Char): Float {
        val i = x.code - 0x600
        val j = y.code - 0x600
        if (i !in 0..255 || j !in 0..255) return Tune.far
        return subFa[i shl 8 or j]
    }

    /** the substitution costs of all pairs of letters of the Arabic block, worked out once (the inner loop of the correction search runs this a million times) */
    private val subFa: FloatArray = if (en) FloatArray(0) else FloatArray(256 * 256).also { t ->
        for (i in 0 until 256) for (j in 0 until 256) {
            val x = (0x600 + i).toChar()
            val y = (0x600 + j).toChar()
            val p = KEY_POS_FA[x]
            val q = KEY_POS_FA[y]
            var c = if (alike(x, y)) Tune.homo else Tune.far
            if (p != null && q != null) {
                val dx = abs(p[0] - q[0])
                val dy = abs(p[1] - q[1])
                if (dy == 0f && dx == 1f) c = Tune.adjH
                else if (dx == 0f && dy == 1f) c = Tune.adjV
                else if (dx == 1f && dy == 1f) c = Tune.adjD
            }
            t[i shl 8 or j] = c
        }
    }

    companion object {
        private const val KEY_USER = "user_words"
        private const val ZWNJ = "\u200c"

        /** a word the list lacks: ln of how often that happens, and of each of its letters; what a slip costs beside them */
        private const val UNLISTED = -4f
        private const val UNLISTED_LETTER = 2.4f
        private const val SLIP = 5f

        /** the evidence of "no such form" */
        const val NONE = -1000f

        /** Persian endings, spelled without the half-space: plural, possessive and object clitics (colloquial ones too), comparative, copula */
        private val FA_SUFFIXES = arrayOf(
            "هایی", "های", "ها", "ترین", "تری", "تر", "مان", "تان", "شان", "مون", "تون", "شون", "ام", "ات", "اش", "ان", "ین",
            "ای", "ست", "یی", "ی", "ه", "م", "ت", "ش", "ا", "و", "ن",
        )
        /** ln of how often the ending follows a word (the medians over the listed pairs, rounded down), same order as [FA_SUFFIXES] */
        private val FA_SUFFIX_WEIGHT = floatArrayOf(
            -4.5f, -3.8f, -3.2f, -3.5f, -4f, -3.2f, -3.5f, -4f, -3.8f, -4.2f, -4.2f, -4.2f, -3.8f, -3f, -4f, -3f, -3f,
            -3.2f, -3.5f, -2.5f, -2.5f, -3f, -3f, -3.5f, -3.2f, -3f, -3.2f, -2.8f,
        )
        /** a single-letter ending that is never doubled: "خیلی" + "ی" is not a form of "خیلی" (م, ت, ش are: "اسمم", "دوستت", "گزارشش") */
        private val DOUBLED_NOT_OK = setOf("ی", "ه", "ن", "ا", "و")
        /** the person endings of a verb (colloquial ones included): "میرفتم" is fine when "میرفتیم" is listed */
        private val FA_VERB_ENDINGS = arrayOf("م", "ی", "د", "یم", "ید", "ند", "ن", "ه", "ین", "ام", "ای", "ایم", "اید", "اند")

        /** stands for "a sentence begins here" where a context word is expected */
        const val START_WORD = "<s>"
        private const val MAX_USER_BIGRAMS = 3000
        /** a name from names_fa.txt counts as a word seen about 50 times */
        private const val NAME_FREQ = 12.4f

        val FALLBACK = listOf("the", "to", "and")
        val FALLBACK_FA = listOf("که", "من", "به")

        /** words that open sentences in chat Persian; used only to rank completions there */
        val STARTERS_FA = hashSetOf(
            "من", "تو", "این", "اون", "یه", "نه", "آره", "سلام", "چی", "چرا", "خیلی", "ما", "شما", "اگه", "الان", "ببخشید",
        )

        /** words that read naturally at the start of a sentence; used only to rank completions there */
        val STARTERS = hashSetOf(
            "the", "this", "i", "it", "we", "you", "he", "she", "they", "there", "if", "so", "what", "when", "how",
            "in", "my", "but", "and", "our", "please", "thanks", "hi", "hello", "hey", "yes", "no", "ok", "okay",
        )

        /** informal words that are fine as typed */
        val EXTRA = hashSetOf(
            "lol", "omg", "btw", "thx", "pls", "plz", "tbh", "idk", "imo", "fyi", "asap", "ok", "u", "ur", "yep",
            "nope", "hmm", "haha", "hahaha", "lmao", "wtf", "gonna", "wanna", "gotta", "ya", "yo", "bro", "app", "apps",
            "wifi", "email", "emails", "online", "okay", "yeah", "hey", "hi", "bye", "thanks", "ty", "np", "irl", "dm",
            "rn", "jk", "ikr", "smh", "nvm", "tho", "cuz", "cus", "gg", "afk", "brb",
        )

        /** unambiguous apostrophe-less spellings that are always fixed */
        val CONTRACTIONS: Map<String, String> = mapOf(
            "im" to "I'm", "ive" to "I've", "dont" to "don't", "cant" to "can't", "wont" to "won't",
            "isnt" to "isn't", "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't", "hasnt" to "hasn't",
            "havent" to "haven't", "hadnt" to "hadn't", "doesnt" to "doesn't", "didnt" to "didn't",
            "couldnt" to "couldn't", "wouldnt" to "wouldn't", "shouldnt" to "shouldn't", "thats" to "that's",
            "whats" to "what's", "youre" to "you're", "theyre" to "they're", "weve" to "we've", "theyve" to "they've",
            "youve" to "you've", "youll" to "you'll", "theyll" to "they'll", "itll" to "it'll", "i" to "I",
            "i'm" to "I'm", "i've" to "I've", "i'll" to "I'll", "i'd" to "I'd",
        )

        private val CONTRACTION_FORMS: Set<String> = CONTRACTIONS.values.map { it.lowercase(Locale.ROOT) }.toHashSet()

        // ---- QWERTY neighbours (rows are staggered by half / one key) -----------------------------------------------
        private val KEY_POS: Map<Char, FloatArray> = HashMap<Char, FloatArray>().also { m ->
            val rows = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            val off = floatArrayOf(0f, 0.5f, 1.5f)
            for (r in rows.indices) for (c in rows[r].indices) m[rows[r][c]] = floatArrayOf(c + off[r], r.toFloat())
        }

        // the Persian layout has no stagger: three rows of 11 columns, the third one with ten letters
        private val KEY_POS_FA: Map<Char, FloatArray> = HashMap<Char, FloatArray>().also { m ->
            val rows = PERSIAN_ROWS
            for (r in rows.indices) for (c in rows[r].indices) m[rows[r][c]] = floatArrayOf(c.toFloat(), r.toFloat())
        }

        /** letters that are mixed up in spelling: they sound alike, or differ only by a mark (hamza, madda) */
        private val ALIKE: Array<String> = arrayOf("زذضظ", "سصث", "تط", "قغ", "حه", "اآأإ", "ویی", "هة", "یئ", "وؤ")
        /** bit g of an entry says the letter is in group g of [ALIKE] */
        private val ALIKE_MASK = IntArray(256).also { m ->
            for ((g, letters) in ALIKE.withIndex()) for (c in letters) m[c.code - 0x600] = m[c.code - 0x600] or (1 shl g)
        }

        fun alike(a: Char, b: Char): Boolean {
            val i = a.code - 0x600
            val j = b.code - 0x600
            if (a == b || i !in 0..255 || j !in 0..255) return false
            return ALIKE_MASK[i] and ALIKE_MASK[j] != 0
        }

        fun adjacentFa(a: Char, b: Char): Boolean {
            val p = KEY_POS_FA[a] ?: return false
            val q = KEY_POS_FA[b] ?: return false
            val dx = p[0] - q[0]
            val dy = p[1] - q[1]
            return dx * dx + dy * dy <= 1.45f
        }

        fun adjacent(a: Char, b: Char): Boolean {
            val p = KEY_POS[a] ?: return false
            val q = KEY_POS[b] ?: return false
            val dx = p[0] - q[0]
            val dy = p[1] - q[1]
            return dx * dx + dy * dy <= 1.45f
        }

        private val instances = arrayOfNulls<Lexicon>(Lang.values().size)

        /** what was learned in the languages that are not loaded */
        fun clearStored(context: Context) = context.getSharedPreferences("dboard_lexicon", Context.MODE_PRIVATE).edit().clear().apply()

        fun peek(lang: Lang = Lang.EN): Lexicon? = instances[lang.ordinal]

        fun get(context: Context, lang: Lang = Lang.EN): Lexicon {
            instances[lang.ordinal]?.let { return it }
            synchronized(this) {
                instances[lang.ordinal]?.let { return it }
                val l = load(context.applicationContext, lang)
                instances[lang.ordinal] = l
                return l
            }
        }

        private fun load(ctx: Context, lang: Lang): Lexicon {
            val en = lang == Lang.EN
            val wordsFile = if (en) "words.txt" else "words_${lang.code}.txt"
            val bigramsFile = "bigrams.txt"
            val ws = ArrayList<String>(52000)
            val fs = ArrayList<Float>(52000)
            val tg = ArrayList<Boolean>(52000)
            ctx.assets.open(wordsFile).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val sp = line.indexOf(' ')
                    if (sp <= 0) continue
                    val v = line.substring(sp + 1).toInt()
                    ws += line.substring(0, sp)
                    fs += abs(v) / 64f
                    tg += v > 0
                }
            }
            val listed = ws.size                      // the n-gram table counts its word ids over the words of the list
            val have = ws.toHashSet()
            if (en) for (c in CONTRACTION_FORMS) if (c.contains('\'') && c !in have) { ws += c; fs += 17f; tg += true }
            // Persian: cities, countries, given names and a few brands. The list of chat words has them only when they were
            // typed often enough in films; as plain valid words they are neither underlined nor corrected into something else.
            if (!en) ctx.assets.open("names_${lang.code}.txt").bufferedReader().useLines { lines ->
                for (line in lines) for (n in line.split(' ')) {
                    val w = n.replace(ZWNJ, "").lowercase(Locale.ROOT)
                    if (w.length >= 2 && have.add(w)) { ws += w; fs += NAME_FREQ; tg += false }
                }
            }
            val words = ws.toTypedArray()
            val freqs = fs.toFloatArray()
            val target = tg.toBooleanArray()
            val sorted = words.indices.sortedBy { words[it] }.toIntArray()
            val index = HashMap<String, Int>(words.size * 2)
            for (i in words.indices) index[words[i]] = i
            val maxLen = words.maxOf { it.length }
            val buckets = Array(maxLen + 1) { ArrayList<Int>() }
            for (i in words.indices) if (!words[i].contains('\'')) buckets[words[i].length] += i
            val byLen = Array(maxLen + 1) { buckets[it].toIntArray() }
            val bigrams = HashMap<String, Array<String>>(20000)
            val ngram = if (en) null else Ngram.load(ctx, "ngrams_${lang.code}.bin", listed)
            if (ngram == null && en) ctx.assets.open(bigramsFile).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val p = line.split(' ')
                    if (p.size >= 2) bigrams[p[0]] = p.subList(1, p.size).toTypedArray()
                }
            }
            val prefs = ctx.getSharedPreferences("dboard_lexicon", Context.MODE_PRIVATE)
            return Lexicon(words, freqs, target, sorted, index, byLen, bigrams, ngram, prefs, lang)
        }
    }
}
