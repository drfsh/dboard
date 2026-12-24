package com.therafsh.dboard.ui

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Rounded rectangles with "continuous" (squircle-like) corners, the shape iOS uses for keys and panels.
 * The construction is the Figma corner-smoothing algorithm (smoothing 0 = circular arc, 0.6 = iOS-like).
 * Fitted against the simulator's key outline: radius 7.83 pt, smoothing 0.6, RMS error 0.2 px.
 */
object Smooth {
    /** Adds a closed smooth rounded rect to [path]. Radii may differ per corner (tl, tr, br, bl). */
    fun addRect(
        path: Path, l: Float, t: Float, r: Float, b: Float,
        tl: Float, tr: Float, br: Float, bl: Float, smoothing: Float = 0.6f,
    ) {
        val w = r - l
        val h = b - t
        if (w <= 0f || h <= 0f) return
        val budget = min(w, h) / 2f
        val params = arrayOf(tr, br, bl, tl).map { corner(it, smoothing, budget) }
        // corner k has its vertex at: TR, BR, BL, TL
        val vx = floatArrayOf(r, r, l, l)
        val vy = floatArrayOf(t, b, b, t)
        var first = true
        for (k in 0 until 4) {
            val c = params[k]
            // canonical corner (top-right frame): travels +x along the top edge, turns, continues +y down the right edge
            val pts = c.points() // list of local points: start, c1a,c1b,c1end, arcC1,arcC2,arcEnd, c2a,c2b,c2end
            val gp = Array(pts.size) { i -> rot(pts[i].first, pts[i].second, k, vx[k], vy[k]) }
            if (first) { path.moveTo(gp[0].first, gp[0].second); first = false } else path.lineTo(gp[0].first, gp[0].second)
            if (c.radius <= 0f) continue
            path.cubicTo(gp[1].first, gp[1].second, gp[2].first, gp[2].second, gp[3].first, gp[3].second)
            path.cubicTo(gp[4].first, gp[4].second, gp[5].first, gp[5].second, gp[6].first, gp[6].second)
            path.cubicTo(gp[7].first, gp[7].second, gp[8].first, gp[8].second, gp[9].first, gp[9].second)
        }
        path.close()
    }

    fun addRect(path: Path, l: Float, t: Float, r: Float, b: Float, radius: Float, smoothing: Float = 0.6f) =
        addRect(path, l, t, r, b, radius, radius, radius, radius, smoothing)

    fun rect(l: Float, t: Float, r: Float, b: Float, radius: Float, smoothing: Float = 0.6f): Path =
        Path().also { addRect(it, l, t, r, b, radius, smoothing) }

    // 90° clockwise rotation steps (screen coordinates): (x, y) -> (-y, x)
    private fun rot(x: Float, y: Float, k: Int, vx: Float, vy: Float): Pair<Float, Float> {
        var px = x
        var py = y
        repeat(k) { val nx = -py; val ny = px; px = nx; py = ny }
        return Pair(vx + px, vy + py)
    }

    private class Corner(
        val radius: Float, val p: Float, val a: Float, val b: Float, val c: Float, val d: Float,
        val arcLen: Float, val arcMeasure: Float, val beta: Float,
    ) {
        fun points(): List<Pair<Float, Float>> {
            if (radius <= 0f) return listOf(Pair(0f, 0f), Pair(0f, 0f))
            val s = Pair(-p, 0f)
            val c1a = Pair(-p + a, 0f)
            val c1b = Pair(-p + a + b, 0f)
            val c1e = Pair(-p + a + b + c, d)
            // circular arc from c1e, turning by arcMeasure degrees, ending at c1e + (arcLen, arcLen)
            val m = Math.toRadians(arcMeasure.toDouble())
            val h = (4.0 / 3.0 * tan(m / 4.0) * radius).toFloat()
            val b0 = Math.toRadians(beta.toDouble())
            val arcEnd = Pair(c1e.first + arcLen, c1e.second + arcLen)
            val ac1 = Pair(c1e.first + h * cos(b0).toFloat(), c1e.second + h * sin(b0).toFloat())
            val ac2 = Pair(arcEnd.first - h * cos(b0 + m).toFloat(), arcEnd.second - h * sin(b0 + m).toFloat())
            val c2a = Pair(arcEnd.first + d, arcEnd.second + c)
            val c2b = Pair(arcEnd.first + d, arcEnd.second + b + c)
            val c2e = Pair(0f, p)
            return listOf(s, c1a, c1b, c1e, ac1, ac2, arcEnd, c2a, c2b, c2e)
        }
    }

    private fun corner(radius: Float, smoothingIn: Float, budget: Float): Corner {
        if (radius <= 0f) return Corner(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        var smoothing = smoothingIn
        var rad = radius
        var p = (1f + smoothing) * rad
        // not enough room: lower smoothing first, then radius (what Figma does)
        smoothing = min(smoothing, budget / rad - 1f).coerceAtLeast(0f)
        if (budget < rad) { rad = budget; smoothing = 0f }
        p = min((1f + smoothing) * rad, budget)
        val arcMeasure = 90f * (1f - smoothing)
        val arcLen = (sin(Math.toRadians(arcMeasure / 2.0)) * rad * sqrt(2.0)).toFloat()
        val alpha = (90f - arcMeasure) / 2f
        val p3p4 = (rad * tan(Math.toRadians(alpha / 2.0))).toFloat()
        val beta = 45f * smoothing
        val c = (p3p4 * cos(Math.toRadians(beta.toDouble()))).toFloat()
        val d = (c * tan(Math.toRadians(beta.toDouble()))).toFloat()
        val b = (p - arcLen - c - d) / 3f
        val a = 2f * b
        return Corner(rad, p, a, b, c, d, arcLen, arcMeasure, beta)
    }

    @Suppress("unused")
    private const val TWO_PI = 2 * PI
}
