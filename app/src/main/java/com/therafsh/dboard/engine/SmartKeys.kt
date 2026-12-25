package com.therafsh.dboard.engine

import com.therafsh.dboard.Lang

/**
 * Picks the letter you meant when the finger lands near the edge of two keys (key-target resizing): your way of hitting the
 * keys ([TouchModel]) times what is likely to come next ([LetterModel]). It learns from words you completed and kept, never
 * from its own guesses, and all of it stays on the phone. Main thread only.
 *
 * @param read gives a stored text, [write] stores one
 */
class SmartKeys(private val read: (String) -> String?, private val write: (Map<String, String>) -> Unit) {

    /** one touch that typed a letter */
    class Tap(val target: KeyTarget, val x: Float, val y: Float, val targets: List<KeyTarget>) {
        /** the touch that was deleted before this one took its place */
        internal var before: Tap? = null
    }

    /** letters may be chosen by likelihood in this field / this field may be learned from */
    var on = false
    var learning = false
    var lang = Lang.EN
    var landscape = false
    var lexicon: Lexicon? = null
    /** the text before the cursor, null when it is not known (a selection) */
    var text: CharSequence? = null

    private val models = HashMap<String, TouchModel>()
    private val key get() = "touch_" + lang.code + if (landscape) "_wide" else ""
    private val model get() = models.getOrPut(key) { TouchModel().also { m -> read(key)?.let(m::load) } }

    /** the touches of the word being typed, letter by letter (null: typed some other way) */
    private val taps = ArrayList<Tap?>()
    private var deleted: Tap? = null

    /** where the finger went for the word being typed, whether or not anything is learned here; null: a letter typed some other way */
    private val where = ArrayList<Touch?>()

    /** the touches of the last word if they are all known (and those of the shift key among them) */
    fun lastTouches(): List<Touch>? = where.filterNotNull().takeIf { it.isNotEmpty() && it.size == where.size }

    /** the shift key was touched: where another layout has letters */
    fun shifted(x: Float, y: Float) { where += Touch(x, y, false) }
    private var exact = false

    /** [pending]: letters pressed but not released yet, so not in [text] either */
    fun pick(hit: KeyTarget, targets: List<KeyTarget>, x: Float, y: Float, pending: String): KeyTarget {
        // a letter was just deleted: what is typed in its place is what the finger is on
        if (!on || exact) return hit
        val lex = lexicon ?: return hit
        val before = text ?: return hit
        return TouchModel.pick(model, hit, targets, x, y) { letters -> lex.nextLetters(before.toString() + pending, letters) }
    }

    /** [s] was typed, by [tap] when it was a plain touch of a letter key */
    fun typed(s: String, tap: Tap?) {
        where += if (tap != null && s.length == 1) Touch(tap.x, tap.y, true) else null
        if (!learning) return forgetTaps()
        if (s.length != 1) return forgetTaps()
        tap?.before = if (exact) deleted else null
        taps += tap
        exact = false
        deleted = null
    }

    fun deletedOne(repeat: Boolean) {
        while (where.isNotEmpty() && where.last()?.letter == false) where.removeAt(where.size - 1)
        if (repeat) where.clear() else if (where.isNotEmpty()) where.removeAt(where.size - 1)
        deleted = if (taps.isEmpty() || repeat) null else taps.removeAt(taps.size - 1)
        if (repeat) taps.clear()
        exact = true
    }

    /** the text was changed or the cursor moved some other way */
    fun reset() { forgetTaps(); where.clear() }

    private fun forgetTaps() { taps.clear(); deleted = null; exact = false }

    /** The word [typed] is finished and stands as [kept] in the text (the same, or what auto-correction made of it). */
    fun wordDone(typed: String, kept: String) {
        val lex = lexicon
        if (learning && lex != null && typed.isNotEmpty() && lex.isWord(kept)) {
            if (typed.length == taps.size && kept.length == typed.length) {
                for (i in kept.indices) {
                    var t = taps[i] ?: continue
                    if (t.target.letter != typed[i].lowercaseChar()) continue
                    while (true) {
                        val c = kept[i].lowercaseChar()
                        t.targets.firstOrNull { it.letter == c }?.let { model.learn(it, t.x, t.y) }
                        t = t.before ?: break
                    }
                }
            }
            lex.noteWord(kept)
        }
        reset()
    }

    /** the correction to [kept] was undone: that word was not meant */
    fun undone(kept: String) { if (learning) lexicon?.noteWord(kept, -1) }

    fun save() {
        val out = models.filter { it.value.dirty }.mapValues { it.value.save() }
        if (out.isNotEmpty()) write(out)
    }

    fun forget() { models.clear(); reset() }
}
