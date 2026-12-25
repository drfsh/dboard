package com.therafsh.dboard.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** A letter key as the touch model sees it: its letter (lower case), its middle and the distance to the next key, in points. */
class KeyTarget(val letter: Char, val cx: Float, val cy: Float, val stepX: Float, val stepY: Float) {
    /** where a touch is from the key's middle; 1 = the next key */
    fun dx(x: Float) = (x - cx) / stepX
    fun dy(y: Float) = (y - cy) / stepY
}

/**
 * Where your finger lands when it means a key: how far from the key's middle, on the whole and for each letter, and how
 * widely the touches scatter. It starts from a neutral finger and moves only as far as your own touches bear it out.
 */
class TouchModel {
    private class Sum { var n = 0f; var x = 0f; var y = 0f }

    private val all = Sum()
    private val keys = HashMap<Char, Sum>()
    private var varN = 0f
    private var varX = 0f
    private var varY = 0f
    var dirty = false
        private set

    private fun offset(c: Char, vertical: Boolean): Float {
        val g = (if (vertical) all.y else all.x) / (all.n + SHY_ALL)
        val s = keys[c]
        val own = if (s == null) g else ((if (vertical) s.y else s.x) + g * SHY_KEY) / (s.n + SHY_KEY)
        return own.coerceIn(-MOST, MOST)
    }

    private fun spread(vertical: Boolean): Float {
        val start = if (vertical) Tune.touchY else Tune.touchX
        return sqrt((start * start * SHY_VAR + (if (vertical) varY else varX)) / (SHY_VAR + varN)).coerceIn(0.14f, 0.34f)
    }

    /** ln of how likely a touch at [x], [y] is when [t] is meant (up to a constant) */
    fun fit(t: KeyTarget, x: Float, y: Float): Float {
        val a = (t.dx(x) - offset(t.letter, false)) / spread(false)
        val b = (t.dy(y) - offset(t.letter, true)) / spread(true)
        return -(a * a + b * b) / 2f
    }

    /** a touch at [x], [y] turned out to mean [t] */
    fun learn(t: KeyTarget, x: Float, y: Float) {
        val dx = t.dx(x)
        val dy = t.dy(y)
        if (abs(dx) > FAR || abs(dy) > FAR) return   // that was another key, not a wide touch of this one
        val ex = dx - offset(t.letter, false)
        val ey = dy - offset(t.letter, true)
        if (varN >= KEEP) { val f = (KEEP - 1) / KEEP; varN *= f; varX *= f; varY *= f }
        varN += 1f; varX += ex * ex; varY += ey * ey
        add(all, dx, dy, KEEP)
        add(keys.getOrPut(t.letter) { Sum() }, dx, dy, KEEP_KEY)
        dirty = true
    }

    private fun add(s: Sum, dx: Float, dy: Float, keep: Float) {
        if (s.n >= keep) { val f = (keep - 1) / keep; s.n *= f; s.x *= f; s.y *= f }
        s.n += 1f; s.x += dx; s.y += dy
    }

    fun save(): String {
        dirty = false
        val sb = StringBuilder("$varN,$varX,$varY;${all.n},${all.x},${all.y}")
        for ((c, s) in keys) sb.append(";$c,${s.n},${s.x},${s.y}")
        return sb.toString()
    }

    fun load(text: String) {
        val parts = text.split(';')
        if (parts.size < 2) return
        val v = parts[0].split(',').map { it.toFloatOrNull() ?: return }
        val g = parts[1].split(',').map { it.toFloatOrNull() ?: return }
        if (v.size != 3 || g.size != 3 || !(v + g).all { it.isFinite() }) return
        varN = v[0]; varX = v[1]; varY = v[2]
        all.n = g[0]; all.x = g[1]; all.y = g[2]
        for (i in 2 until parts.size) {
            val q = parts[i].split(',')
            if (q.size != 4 || q[0].length != 1) continue
            val f = q.drop(1).map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: Float.NaN }
            if (f.any { it.isNaN() }) continue
            keys[q[0][0]] = Sum().also { it.n = f[0]; it.x = f[1]; it.y = f[2] }
        }
    }

    companion object {
        /**
         * The letter a touch means. [hit] is the key under the finger; it stays when the finger is well inside it, and a
         * neighbour takes over only near their common edge and when it is clearly the likelier one.
         */
        fun pick(model: TouchModel, hit: KeyTarget, targets: List<KeyTarget>, x: Float, y: Float, odds: (CharArray) -> DoubleArray?): KeyTarget {
            if (abs(hit.dx(x)) < Tune.coreX && abs(hit.dy(y)) < Tune.coreY) return hit
            val near = ArrayList<KeyTarget>(4)
            near += hit
            for (t in targets) if (t !== hit && abs(t.dx(x)) < Tune.reachX && abs(t.dy(y)) < Tune.reachY) near += t
            if (near.size == 1) return hit
            val p = odds(CharArray(near.size) { near[it].letter }) ?: return hit
            fun score(i: Int) = model.fit(near[i], x, y) + Tune.letters * Math.log(max(p[i], 1e-5)).toFloat()
            var best = 0
            var top = score(0) + Tune.stay
            for (i in 1 until near.size) { val s = score(i); if (s > top) { top = s; best = i } }
            return near[best]
        }

        /** how many touches the neutral finger is worth against yours: for the common offset, a single key's, the scatter */
        private const val SHY_ALL = 30f
        private const val SHY_KEY = 15f
        private const val SHY_VAR = 100f
        /** older touches fade beyond so many */
        private const val KEEP = 2000f
        private const val KEEP_KEY = 200f
        /** the furthest an offset may go, and a touch may be from a key and still count as one of it */
        private const val MOST = 0.3f
        private const val FAR = 0.85f
    }
}
