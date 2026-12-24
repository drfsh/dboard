package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.min

/**
 * One QuickType slot. Every character is its own layer with its own opacity and x position, which is how the
 * iOS suggestion bar animates (measured from 60 Hz recordings of the simulator, see tools/ios-reference/SPEC.md):
 *
 *  - APPEAR   slot was empty:  glyphs fade in left→right, ~200 ms each, ~40 ms apart.
 *  - DISAPPEAR text → empty:   glyphs fade out right→left, ~90 ms each, ~min(30, 90/n) ms apart.
 *  - TYPE     text → text while typing: glyphs that survive a longest-common-subsequence diff stay and slide
 *             to their new centred position (ease-out, ~290 ms); others fade out fast while new ones fade in.
 *  - SWAP     whole candidate set replaced (space, tap, punctuation): new text pops in within ~40 ms while the
 *             old text fades out over ~150 ms along a measured curve.
 *
 * Arabic script (Persian) is joined up, so its layers follow the shaping: lam and alef (one ligature) are one layer;
 * the letters that survive are the common start of the word; a letter whose form changes (final → medial when
 * another is typed after it) cross-fades into the new form; and letters that arrive or leave travel with their
 * neighbours, so the word never comes apart or runs into itself. At rest the word is drawn in one piece, exactly as
 * the system shapes it. (Order "left→right" above reads right→left there.)
 */
class SlotLabel {
    enum class Mode { TYPE, SWAP }

    private class Tween(var v: Float) {
        var from = v
        var to = v
        var t0 = 0L
        var delay = 0L
        var dur = 1L
        var curve: Curve = Curve.OUT_QUAD

        fun at(now: Long): Float {
            val x = (now - t0 - delay).toFloat() / dur
            if (x <= 0f) return from
            if (x >= 1f) return to
            return from + (to - from) * curve.f(x)
        }

        fun go(now: Long, target: Float, delayMs: Long, durMs: Long, c: Curve = Curve.OUT_QUAD) {
            from = at(now); to = target; t0 = now
            delay = (delayMs * timeScale).toLong(); dur = max(1L, (durMs * timeScale).toLong()); curve = c
        }

        fun set(value: Float) { from = value; to = value; t0 = 0; delay = 0; dur = 1 }
        fun finished(now: Long) = now - t0 - delay >= dur
    }

    /** a text cut into layers and measured: each layer's left edge (from the slot centre) and advance */
    private class Line(val text: String, val layers: List<String>, val joined: Boolean) {
        val x = FloatArray(layers.size)
        val width = FloatArray(layers.size)
        /** Arabic-script text is drawn with the Persian paint */
        val fa = isArabic(text)
    }

    private class Glyph(val ch: String) {
        val alpha = Tween(0f)
        /** left edge, relative to the slot centre */
        val x = Tween(0f)
        var width = 0f
        var dying = false
        /** the string this layer is a part of (Arabic letters are shaped by their neighbours), and where it sits */
        var ctx = ""
        var idx = 0
        /** joined-up text: drawn as part of [ctx], and which neighbours it connects to there (its shape) */
        var joined = false
        var form = 0
        var fa = false
    }

    private val glyphs = ArrayList<Glyph>()
    var text: String = ""
        private set

    fun clear() { glyphs.clear(); text = "" }

    fun isAnimating(now: Long): Boolean {
        for (g in glyphs) if (!g.alpha.finished(now) || !g.x.finished(now)) return true
        return false
    }

    /** Sets the slot's text. [paint] must already have the final text size / typeface; x positions are measured with it. */
    fun setText(newText: String, now: Long, mode: Mode, paint: Paint) {
        if (newText == text) return
        val oldAlive = glyphs.filter { !it.dying }
        val line = shape(newText, paint)

        if (line.layers.isEmpty()) {
            disappear(oldAlive, now)
        } else if (oldAlive.isEmpty()) {
            appear(line, now)
        } else if (mode == Mode.SWAP) {
            for (g in oldAlive) fadeOutSwap(g, now)
            for (i in line.layers.indices) {
                val g = fresh(line, i); g.x.set(line.x[i]); g.alpha.go(now, 1f, 0, 40, Curve.LINEAR); glyphs += g
            }
        } else {
            morph(oldAlive, line, now)
        }
        text = newText
        glyphs.removeAll { it.dying && it.alpha.finished(now) && it.alpha.to == 0f }
    }

    /** Re-measures x targets without changing text (e.g. after a font-size change). Slides under way carry on. */
    fun relayout(now: Long, paint: Paint) {
        val line = shape(text, paint)
        val alive = glyphs.filter { !it.dying }
        if (alive.size != line.layers.size) return
        for ((i, g) in alive.withIndex()) {
            if (g.x.to != line.x[i]) g.x.set(line.x[i])
            g.width = line.width[i]
        }
    }

    // ---- layers ------------------------------------------------------------------------------------------------------
    private fun shape(s: String, paint: Paint): Line {
        val rtl = s.any { isRtl(it) }
        // digits and left-to-right letters inside it are left to the system's bidi: the whole string is then one layer
        val joined = rtl && s.all { isPlainRtl(it) }
        val layers = when {
            joined -> clusters(s)
            rtl -> listOf(s)
            else -> codePoints(s)
        }
        val line = Line(s, layers, joined)
        val n = s.length
        if (joined) {
            val total = paint.getRunAdvance(s, 0, n, 0, n, true, n)
            var end = 0
            var before = 0f
            for (i in layers.indices) {
                end += layers[i].length
                val after = paint.getRunAdvance(s, 0, n, 0, n, true, end)
                line.x[i] = total - after - total / 2f
                line.width[i] = after - before
                before = after
            }
        } else {
            val total = paint.measureText(s)
            var start = 0
            for (i in layers.indices) {
                val end = start + layers[i].length
                line.x[i] = paint.measureText(s, 0, start) - total / 2f
                line.width[i] = paint.measureText(s, start, end)
                start = end
            }
        }
        return line
    }

    private fun codePoints(s: String): List<String> {
        val out = ArrayList<String>(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val n = Character.charCount(cp)
            out += s.substring(i, i + n)
            i += n
        }
        return out
    }

    /** the layers of Arabic-script text: each letter with its marks, and lam with its alef */
    private fun clusters(s: String): List<String> {
        val out = ArrayList<String>(s.length)
        for (ch in codePoints(s)) {
            val c = ch[0]
            val last = out.lastOrNull()
            val joinsLast = last != null && (isMark(c) || c in ALEFS && last[0] == LAM && last.drop(1).all { isMark(it) })
            if (joinsLast) out[out.size - 1] = last + ch else out += ch
        }
        return out
    }

    private fun isMark(c: Char) = Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    private fun isRtl(c: Char): Boolean {
        val d = Character.getDirectionality(c)
        return d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    /** letters, marks, the half-space and punctuation such as « » – nothing that runs left to right */
    private fun isPlainRtl(c: Char): Boolean = isRtl(c) || when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_NONSPACING_MARK, Character.DIRECTIONALITY_BOUNDARY_NEUTRAL,
        Character.DIRECTIONALITY_OTHER_NEUTRALS, Character.DIRECTIONALITY_WHITESPACE -> true
        else -> false
    }

    /** bit 1: joined to the letter before, bit 2: to the one after – which of its four shapes a letter takes */
    private fun formAt(layers: List<String>, i: Int): Int {
        var form = 0
        if (i > 0 && joinsOn(layers[i - 1]) && joinsBack(layers[i])) form = 1
        if (i < layers.size - 1 && joinsOn(layers[i]) && joinsBack(layers[i + 1])) form = form or 2
        return form
    }

    private fun joinsBack(layer: String) = layer[0] in DUAL_JOINING || layer[0] in RIGHT_JOINING
    private fun joinsOn(layer: String) = layer[0] in DUAL_JOINING && layer.none { it in ALEFS }

    private fun fresh(line: Line, i: Int): Glyph {
        val g = Glyph(line.layers[i])
        var off = 0
        for (k in 0 until i) off += line.layers[k].length
        g.ctx = line.text; g.idx = off; g.joined = line.joined; g.fa = line.fa
        g.form = if (line.joined) formAt(line.layers, i) else 0
        g.width = line.width[i]
        return g
    }

    // ---- transitions -------------------------------------------------------------------------------------------------
    private fun appear(line: Line, now: Long) {
        val ns = line.layers
        val n = ns.size
        val step = min(40L, (130L / max(1, n - 1)))
        for (i in 0 until n) {
            val g = fresh(line, i); g.x.set(line.x[i])
            var delay = i * step
            if (i == n - 1 && n > 2 && (ns[i] == "”" || ns[i] == "»")) delay += 30
            g.alpha.go(now, 1f, delay, 200)
            glyphs += g
        }
    }

    private fun disappear(alive: List<Glyph>, now: Long) {
        val n = alive.size
        val step = min(30L, 90L / max(1, n))
        for ((idx, g) in alive.withIndex()) {
            val k = n - 1 - idx
            g.dying = true
            g.alpha.go(now, 0f, 8 + k * step, 90)
        }
    }

    private fun fadeOutSwap(g: Glyph, now: Long) {
        g.dying = true
        g.alpha.go(now, 0f, 0, 175, Curve.SWAP_OUT)
    }

    /** which old layer each new one continues (-1: none) */
    private fun match(old: List<Glyph>, line: Line): IntArray {
        val ns = line.layers
        val m = old.size
        val n = ns.size
        val from = IntArray(n) { -1 }
        if (line.joined) {
            // joined-up words change at their end: only the common start stays. (A closing » is not kept either: the word
            // and the mark move in opposite directions as the word grows, and they would run through each other.)
            var head = 0
            while (head < m && head < n && old[head].ch == ns[head]) { from[head] = head; head++ }
            return from
        }
        // longest common subsequence on characters
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) for (j in n - 1 downTo 0) {
            dp[i][j] = if (old[i].ch == ns[j]) dp[i + 1][j + 1] + 1 else max(dp[i + 1][j], dp[i][j + 1])
        }
        var i = 0
        var j = 0
        while (i < m && j < n) {
            if (old[i].ch == ns[j]) { from[j] = i; i++; j++ }
            else if (dp[i + 1][j] >= dp[i][j + 1]) i++ else j++
        }
        return from
    }

    private fun morph(old: List<Glyph>, line: Line, now: Long) {
        val m = old.size
        val n = line.layers.size
        val from = match(old, line)
        val to = IntArray(m) { -1 }
        for (j in 0 until n) if (from[j] >= 0) to[from[j]] = j
        // joined-up text moves as one word: how far the right edge of each surviving letter (where it joins the letter
        // before it) has to travel, and every letter without a partner keeps pace with the survivor before (or after) it
        val travel = FloatArray(n)
        if (line.joined) for (j in 0 until n) {
            val i = from[j]
            if (i >= 0) travel[j] = line.x[j] + line.width[j] - (old[i].x.at(now) + old[i].width)
        }
        fun paceOfNew(j: Int): Float {
            for (k in j - 1 downTo 0) if (from[k] >= 0) return travel[k]
            for (k in j + 1 until n) if (from[k] >= 0) return travel[k]
            return 0f
        }
        fun paceOfOld(i: Int): Float {
            for (k in i - 1 downTo 0) if (to[k] >= 0) return travel[to[k]]
            for (k in i + 1 until m) if (to[k] >= 0) return travel[to[k]]
            return 0f
        }
        // unmatched old glyphs vanish quickly, right→left
        val dead = (0 until m).filter { to[it] < 0 }
        for ((r, i) in dead.withIndex()) {
            val g = old[i]
            g.dying = true
            g.alpha.go(now, 0f, (dead.size - 1 - r) * 12L, 70)
            if (line.joined) g.x.go(now, g.x.at(now) + paceOfOld(i), SLIDE_DELAY, SLIDE)
        }
        var fresh = 0
        val freshCount = from.count { it < 0 }
        val step = min(48L, 150L / max(1, freshCount))
        val newGlyphs = ArrayList<Glyph>(n)
        for (j in 0 until n) {
            val keep = if (from[j] >= 0) old[from[j]] else null
            if (keep == null) {
                val g = fresh(line, j)
                if (line.joined) { g.x.set(line.x[j] - paceOfNew(j)); g.x.go(now, line.x[j], SLIDE_DELAY, SLIDE) }
                else g.x.set(line.x[j])
                g.alpha.go(now, 1f, 10 + fresh * step, 140)
                fresh++
                newGlyphs += g
            } else if (line.joined && keep.form != formAt(line.layers, j)) {
                // the same letter in another of its shapes: the two cross-fade while they slide together
                keep.dying = true
                keep.alpha.go(now, 0f, 0, RESHAPE, Curve.LINEAR)
                keep.x.go(now, line.x[j] + line.width[j] - keep.width, SLIDE_DELAY, SLIDE)
                val g = fresh(line, j)
                g.x.set(line.x[j] - travel[j]); g.x.go(now, line.x[j], SLIDE_DELAY, SLIDE)
                g.alpha.go(now, 1f, 0, RESHAPE, Curve.LINEAR)
                newGlyphs += g
            } else {
                if (keep.x.to != line.x[j] || line.joined) keep.x.go(now, line.x[j], SLIDE_DELAY, SLIDE)
                val f = fresh(line, j)
                keep.ctx = f.ctx; keep.idx = f.idx; keep.joined = f.joined; keep.fa = f.fa; keep.width = f.width
                newGlyphs += keep
            }
        }
        val dying = glyphs.filter { it.dying }
        glyphs.clear()
        glyphs.addAll(dying)
        glyphs.addAll(newGlyphs)
    }

    // ---- drawing -----------------------------------------------------------------------------------------------------
    /**
     * Draws the slot with its centre at [cx]; the paint's own colour alpha is multiplied by each glyph's opacity.
     * Arabic-script glyphs take [faPaint] on [faBaseline], also while they fade out of a slot that no longer has any.
     */
    fun draw(c: Canvas, cx: Float, baseline: Float, paint: Paint, faBaseline: Float, faPaint: Paint, now: Long, baseAlpha: Int = 255) {
        glyphs.removeAll { it.dying && it.alpha.finished(now) && it.alpha.to == 0f }
        if (glyphs.isEmpty()) return
        // glyph x positions are left edges (prefix widths), so draw left-aligned whatever the caller's paint uses
        val align = paint.textAlign
        val faAlign = faPaint.textAlign
        paint.textAlign = Paint.Align.LEFT
        faPaint.textAlign = Paint.Align.LEFT
        val last = glyphs[glyphs.size - 1]
        if (last.joined && atRest(now)) {
            // one piece, as the system shapes it; the last letter is the leftmost
            faPaint.alpha = baseAlpha
            c.drawTextRun(last.ctx, 0, last.ctx.length, 0, last.ctx.length, cx + last.x.to, faBaseline, true, faPaint)
        } else {
            for (g in glyphs) {
                val a = g.alpha.at(now)
                if (a <= 0.004f) continue
                val p = if (g.fa) faPaint else paint
                val y = if (g.fa) faBaseline else baseline
                p.alpha = (a.coerceIn(0f, 1f) * baseAlpha).toInt()
                if (g.joined) c.drawTextRun(g.ctx, g.idx, g.idx + g.ch.length, 0, g.ctx.length, cx + g.x.at(now), y, true, p)
                else c.drawText(g.ch, cx + g.x.at(now), y, p)
            }
        }
        paint.alpha = 255
        faPaint.alpha = 255
        paint.textAlign = align
        faPaint.textAlign = faAlign
    }

    private fun atRest(now: Long) = glyphs.all {
        !it.dying && it.alpha.to == 1f && it.alpha.finished(now) && it.x.finished(now) && it.ctx == text
    }

    /** Fade curves */
    enum class Curve(val f: (Float) -> Float) {
        LINEAR({ it }),
        OUT_QUAD({ 1f - (1f - it) * (1f - it) }),
        /** measured: how the old candidate text fades when the whole set is swapped (see SPEC) */
        SWAP_OUT({ swapOut(it) }),
    }

    companion object {
        /** the system's "animator duration scale" (0 = animations removed, 1 = normal); set by the keyboard view */
        @Volatile var timeScale = 1f

        /** does [s] need the Persian typeface? (“ ” ’ lie above the Arabic block: a plain code-point test is wrong) */
        fun isArabic(s: String) = s.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFE' }

        private const val SLIDE_DELAY = 15L
        private const val SLIDE = 290L
        /** a letter changing its form */
        private const val RESHAPE = 90L

        private const val LAM = '\u0644'
        private const val ALEFS = "\u0627\u0622\u0623\u0625\u0671"
        /** Arabic-script letters that connect on both sides (and the tatweel), and those that connect only backwards */
        private const val DUAL_JOINING = "\u0626\u0628\u062A\u062B\u062C\u062D\u062E\u0633\u0634\u0635\u0636\u0637\u0638\u0639\u063A" +
            "\u0640\u0641\u0642\u0643\u0644\u0645\u0646\u0647\u0649\u064A\u067E\u0686\u06A9\u06AF\u06BE\u06C1\u06CC"
        private const val RIGHT_JOINING = "\u0622\u0623\u0624\u0625\u0627\u0629\u062F\u0630\u0631\u0632\u0648\u0671\u0698\u06C0\u06C2\u06D5"

        // time (ms after the swap starts) → remaining opacity, from the recording; normalised to 175 ms
        private val T = floatArrayOf(0f, 8f, 23f, 43f, 57f, 73f, 90f, 107f, 123f, 140f, 157f, 175f)
        private val A = floatArrayOf(1f, 1f, 0.89f, 0.74f, 0.56f, 0.40f, 0.24f, 0.13f, 0.056f, 0.023f, 0.005f, 0f)

        /** progress p in 0..1 of the fade; returns the *progress* (1 - opacity) so Tween interpolates from 1 down to 0 */
        fun swapOut(p: Float): Float {
            val t = p * 175f
            var i = 1
            while (i < T.size - 1 && t > T[i]) i++
            val k = ((t - T[i - 1]) / (T[i] - T[i - 1])).coerceIn(0f, 1f)
            return 1f - (A[i - 1] + (A[i] - A[i - 1]) * k)
        }
    }
}
