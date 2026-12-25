package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Hand-drawn vector icons (original artwork, not Apple's SF Symbols), sized to the glyph boxes
 * measured on the iOS keyboard. Coordinates are in points inside each icon's own box.
 */
enum class Icon(val w: Float, val h: Float) {
    SHIFT(20.0f, 17.3f),
    SHIFT_FILLED(20.0f, 17.3f),
    CAPSLOCK(20.0f, 17.3f),
    DELETE(20.4f, 17.1f),
    RETURN(19.7f, 16.3f),
    EMOJI(27.0f, 27.0f),
    MIC(18.7f, 28.3f),
    ARROW_RIGHT(19.0f, 15.0f),
    ARROW_UP(15.5f, 19.0f),
    SEARCH(18.5f, 18.5f),
    CHECK(18.5f, 16.5f),
    CHEVRON(9.5f, 16.5f),
    PHONE(19.5f, 19.5f),
    GLOBE(26.5f, 26.5f),
    /** half-space (zero-width non-joiner): a triangle over a dotted line */
    ZWNJ(8.2f, 19.3f),
    /** fathatan over a dotted circle (the diacritics key of the Persian number pages) */
    HARAKAT(12.0f, 21.0f),
    CLIPBOARD(17.0f, 21.0f),
    /** two arrows, there and back */
    TRANSLATE(20.0f, 17.0f),
    /** three sliders */
    SETTINGS(20.0f, 18.0f),
    KEYBOARD(22.0f, 15.0f),
    /** a short line that becomes long ones */
    SHORTCUTS(20.0f, 17.0f),
    PIN(13.0f, 20.0f),
    TRASH(16.0f, 19.0f),
}

object Icons {
    private const val SW = 1.65f // stroke width (pt) of the thin line icons

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /**
     * Draws [icon] centred at ([cx], [cy]) (pixels). [s] = pixels per point.
     * [cutout] is the colour behind the icon, used for the "teeth" of the emoji face.
     */
    fun draw(c: Canvas, icon: Icon, cx: Float, cy: Float, s: Float, color: Int, cutout: Int, filled: Boolean = false, mirror: Boolean = false) {
        c.save()
        c.translate(cx - icon.w * s / 2f, cy - icon.h * s / 2f)
        c.scale(s, s)
        if (mirror) { c.translate(icon.w, 0f); c.scale(-1f, 1f) }
        stroke.color = color
        stroke.strokeWidth = SW
        stroke.pathEffect = null
        fill.color = color
        when (icon) {
            Icon.SHIFT -> shift(c, false)
            Icon.SHIFT_FILLED -> shift(c, true)
            Icon.CAPSLOCK -> capsLock(c)
            Icon.DELETE -> delete(c)
            Icon.RETURN -> returnArrow(c)
            Icon.EMOJI -> emoji(c, color, cutout, filled)
            Icon.MIC -> mic(c, filled)
            Icon.ARROW_RIGHT -> arrowRight(c)
            Icon.ARROW_UP -> arrowUp(c)
            Icon.SEARCH -> search(c)
            Icon.CHECK -> check(c)
            Icon.CHEVRON -> chevron(c)
            Icon.PHONE -> phone(c)
            Icon.GLOBE -> globe(c)
            Icon.ZWNJ -> zwnj(c)
            Icon.HARAKAT -> harakat(c)
            Icon.CLIPBOARD -> clipboard(c)
            Icon.TRANSLATE -> translate(c)
            Icon.SETTINGS -> settings(c, cutout)
            Icon.KEYBOARD -> keyboard(c)
            Icon.SHORTCUTS -> shortcuts(c)
            Icon.PIN -> pin(c, filled)
            Icon.TRASH -> trash(c)
        }
        c.restore()
    }

    private val shiftPath = Path().apply {
        moveTo(10.0f, 0.4f)
        lineTo(19.7f, 10.2f)
        lineTo(14.2f, 10.2f)
        lineTo(14.2f, 16.9f)
        lineTo(5.8f, 16.9f)
        lineTo(5.8f, 10.2f)
        lineTo(0.3f, 10.2f)
        close()
    }

    private fun shift(c: Canvas, filled: Boolean) {
        stroke.pathEffect = CornerPathEffect(1.3f)
        if (filled) { fill.pathEffect = CornerPathEffect(1.3f); c.drawPath(shiftPath, fill); fill.pathEffect = null }
        c.drawPath(shiftPath, stroke)
    }

    /** filled arrow lifted a little with a bar underneath (caps lock) */
    private fun capsLock(c: Canvas) {
        c.save()
        c.translate(0f, -1.6f)
        c.scale(1f, 0.86f)
        stroke.pathEffect = CornerPathEffect(1.3f)
        fill.pathEffect = CornerPathEffect(1.3f)
        c.drawPath(shiftPath, fill)
        c.drawPath(shiftPath, stroke)
        fill.pathEffect = null
        c.restore()
        c.drawRoundRect(RectF(5.9f, 15.0f, 14.1f, 17.3f), 1.1f, 1.1f, fill)
    }

    private val deletePath = Path().apply {
        moveTo(0.5f, 8.55f)
        lineTo(6.9f, 0.75f)
        lineTo(17.4f, 0.75f)
        quadTo(19.9f, 0.75f, 19.9f, 3.2f)
        lineTo(19.9f, 13.9f)
        quadTo(19.9f, 16.35f, 17.4f, 16.35f)
        lineTo(6.9f, 16.35f)
        close()
    }

    private fun delete(c: Canvas) {
        stroke.pathEffect = CornerPathEffect(1.0f)
        c.drawPath(deletePath, stroke)
        stroke.pathEffect = null
        val cx = 13.0f
        val cy = 8.55f
        val r = 3.0f
        c.drawLine(cx - r, cy - r, cx + r, cy + r, stroke)
        c.drawLine(cx - r, cy + r, cx + r, cy - r, stroke)
    }

    private val returnPath = Path().apply {
        moveTo(11.5f, 0.85f)
        lineTo(16.7f, 0.85f)
        quadTo(18.85f, 0.85f, 18.85f, 3.0f)
        lineTo(18.85f, 8.1f)
        quadTo(18.85f, 10.3f, 16.65f, 10.3f)
        lineTo(1.0f, 10.3f)
        moveTo(6.4f, 5.1f)
        lineTo(1.0f, 10.3f)
        lineTo(6.4f, 15.5f)
    }

    private fun returnArrow(c: Canvas) = c.drawPath(returnPath, stroke)

    /** [filled]: the dark-theme variant — a solid disc with the features cut out, i.e. the light one with colours swapped */
    private fun emoji(c: Canvas, color: Int, cutout: Int, filled: Boolean) {
        val r = 13.5f
        val face = if (filled) cutout else color    // colour of eyes and mouth
        val teethColor = if (filled) color else cutout
        if (filled) {
            fill.color = color
            c.drawCircle(r, r, r, fill)
        } else {
            // outer ring: stroke ~1.9pt, outer diameter 27
            stroke.strokeWidth = 1.95f
            c.drawCircle(r, r, r - 0.98f, stroke)
        }
        fill.color = face
        // eyes
        c.drawOval(RectF(r - 3.9f - 1.05f, r - 3.1f - 1.35f, r - 3.9f + 1.05f, r - 3.1f + 1.35f), fill)
        c.drawOval(RectF(r + 3.9f - 1.05f, r - 3.1f - 1.35f, r + 3.9f + 1.05f, r - 3.1f + 1.35f), fill)
        // open mouth with a "teeth" band
        val my = r + 1.6f
        val mouth = Path().apply {
            moveTo(r - 8.4f, my)
            cubicTo(r - 4.2f, my + 1.3f, r + 4.2f, my + 1.3f, r + 8.4f, my)
            cubicTo(r + 7.6f, my + 6.4f, r + 3.6f, my + 8.2f, r, my + 8.2f)
            cubicTo(r - 3.6f, my + 8.2f, r - 7.6f, my + 6.4f, r - 8.4f, my)
            close()
        }
        c.drawPath(mouth, fill)
        val teeth = Path().apply {
            moveTo(r - 6.9f, my + 1.0f)
            cubicTo(r - 3.8f, my + 2.0f, r + 3.8f, my + 2.0f, r + 6.9f, my + 1.0f)
            cubicTo(r + 6.2f, my + 3.2f, r + 3.4f, my + 4.0f, r, my + 4.0f)
            cubicTo(r - 3.4f, my + 4.0f, r - 6.2f, my + 3.2f, r - 6.9f, my + 1.0f)
            close()
        }
        fill.color = teethColor
        c.drawPath(teeth, fill)
        fill.color = color
        stroke.strokeWidth = SW
    }

    private fun mic(c: Canvas, filled: Boolean) {
        stroke.strokeWidth = 1.75f
        val cx = 9.35f
        if (filled) c.drawRoundRect(RectF(cx - 4.2f, 0.1f, cx + 4.2f, 17.4f), 4.2f, 4.2f, fill)
        else c.drawRoundRect(RectF(cx - 3.8f, 0.9f, cx + 3.8f, 16.6f), 3.8f, 3.8f, stroke)
        val u = Path().apply {
            moveTo(0.9f, 10.6f)
            lineTo(0.9f, 14.1f)
            cubicTo(0.9f, 19.3f, 4.6f, 23.0f, cx, 23.0f)
            cubicTo(14.1f, 23.0f, 17.8f, 19.3f, 17.8f, 14.1f)
            lineTo(17.8f, 10.6f)
        }
        c.drawPath(u, stroke)
        c.drawLine(cx, 23.0f, cx, 27.3f, stroke)
        c.drawLine(2.9f, 27.3f, 15.8f, 27.3f, stroke)
        stroke.strokeWidth = SW
    }

    private fun arrowRight(c: Canvas) {
        stroke.strokeWidth = 1.8f
        c.drawLine(1.0f, 7.5f, 17.8f, 7.5f, stroke)
        val p = Path().apply { moveTo(11.2f, 1.2f); lineTo(17.8f, 7.5f); lineTo(11.2f, 13.8f) }
        c.drawPath(p, stroke)
    }

    private fun arrowUp(c: Canvas) {
        stroke.strokeWidth = 1.8f
        c.drawLine(7.75f, 18.0f, 7.75f, 1.0f, stroke)
        val p = Path().apply { moveTo(1.2f, 7.5f); lineTo(7.75f, 1.0f); lineTo(14.3f, 7.5f) }
        c.drawPath(p, stroke)
    }

    private fun search(c: Canvas) {
        stroke.strokeWidth = 1.9f
        c.drawCircle(7.6f, 7.6f, 6.6f, stroke)
        c.drawLine(12.5f, 12.5f, 17.6f, 17.6f, stroke)
    }

    private fun check(c: Canvas) {
        stroke.strokeWidth = 1.9f
        val p = Path().apply { moveTo(1.0f, 9.3f); lineTo(6.4f, 15.2f); lineTo(17.5f, 1.2f) }
        c.drawPath(p, stroke)
    }

    private fun chevron(c: Canvas) {
        stroke.strokeWidth = 1.9f
        val p = Path().apply { moveTo(1.2f, 1.2f); lineTo(8.2f, 8.25f); lineTo(1.2f, 15.3f) }
        c.drawPath(p, stroke)
    }

    private fun phone(c: Canvas) {
        stroke.strokeWidth = 1.8f
        val p = Path().apply {
            moveTo(3.2f, 1.6f)
            cubicTo(1.6f, 1.8f, 1.0f, 3.6f, 1.6f, 6.2f)
            cubicTo(2.8f, 10.6f, 8.8f, 16.8f, 13.2f, 17.9f)
            cubicTo(15.8f, 18.5f, 17.6f, 17.9f, 17.8f, 16.3f)
            lineTo(17.6f, 14.4f)
            lineTo(14.0f, 12.4f)
            lineTo(12.2f, 14.0f)
            cubicTo(10.0f, 12.8f, 6.8f, 9.6f, 5.6f, 7.4f)
            lineTo(7.2f, 5.6f)
            lineTo(5.2f, 2.0f)
            close()
        }
        stroke.pathEffect = CornerPathEffect(1.2f)
        c.drawPath(p, stroke)
        stroke.pathEffect = null
    }

    /** outer circle, a narrow meridian ellipse, the central meridian, the equator and two latitude arcs */
    private fun globe(c: Canvas) {
        val r = 13.25f
        val cx = 13.25f
        stroke.strokeWidth = 1.9f
        c.drawCircle(cx, cx, r - 0.95f, stroke)
        stroke.strokeWidth = 1.75f
        c.drawOval(RectF(cx - 0.46f * r, 0.9f, cx + 0.46f * r, 2f * r - 0.9f), stroke)
        c.drawLine(cx, 0.9f, cx, 2f * r - 0.9f, stroke)
        c.drawLine(1.1f, cx, 2f * r - 1.1f, cx, stroke)
        for (sign in intArrayOf(-1, 1)) {
            val y = cx + sign * 0.52f * r
            val bow = cx + sign * 0.30f * r
            val half = kotlin.math.sqrt(r * r - (y - cx) * (y - cx)) - 0.5f
            val p = Path().apply { moveTo(cx - half, y); quadTo(cx, 2f * bow - y, cx + half, y) }
            c.drawPath(p, stroke)
        }
        stroke.strokeWidth = SW
    }

    private fun clipboard(c: Canvas) {
        c.drawRoundRect(RectF(0.9f, 3.0f, 16.1f, 20.1f), 3f, 3f, stroke)
        c.drawRoundRect(RectF(4.9f, 0.6f, 12.1f, 5.2f), 1.8f, 1.8f, fill)
        c.drawLine(4.8f, 10.0f, 12.2f, 10.0f, stroke)
        c.drawLine(4.8f, 14.2f, 9.8f, 14.2f, stroke)
    }

    private fun translate(c: Canvas) {
        c.drawLine(0.9f, 4.7f, 18.8f, 4.7f, stroke)
        c.drawPath(Path().apply { moveTo(15.2f, 0.9f); lineTo(19.1f, 4.7f); lineTo(15.2f, 8.5f) }, stroke)
        c.drawLine(1.2f, 12.3f, 19.1f, 12.3f, stroke)
        c.drawPath(Path().apply { moveTo(4.8f, 8.5f); lineTo(0.9f, 12.3f); lineTo(4.8f, 16.1f) }, stroke)
    }

    private fun shortcuts(c: Canvas) {
        c.drawLine(0.9f, 2.2f, 7.4f, 2.2f, stroke)
        for (y in floatArrayOf(8.5f, 14.8f)) c.drawLine(0.9f, y, 19.1f, y, stroke)
        c.drawLine(12.2f, 2.2f, 19.1f, 2.2f, stroke)
        c.drawPath(Path().apply { moveTo(16.9f, 0.2f); lineTo(19.1f, 2.2f); lineTo(16.9f, 4.2f) }, stroke)
    }

    private fun settings(c: Canvas, cutout: Int) {
        val knobs = floatArrayOf(14f, 6f, 12f)
        for (i in 0 until 3) {
            val y = 2.8f + i * 6.2f
            c.drawLine(0.9f, y, 19.1f, y, stroke)
            fill.color = cutout
            c.drawCircle(knobs[i], y, 2.1f, fill)
            c.drawCircle(knobs[i], y, 2.1f, stroke)
        }
    }

    private fun keyboard(c: Canvas) {
        c.drawRoundRect(RectF(0.9f, 0.9f, 21.1f, 14.1f), 3f, 3f, stroke)
        for (row in 0..1) for (i in 0 until 5) c.drawCircle(4.6f + i * 3.2f, 4.5f + row * 3.2f, 0.95f, fill)
        c.drawLine(7.2f, 11.1f, 14.8f, 11.1f, stroke)
    }

    private fun pin(c: Canvas, filled: Boolean) {
        val p = Path().apply {
            moveTo(3.4f, 0.9f); lineTo(9.6f, 0.9f)
            lineTo(9.0f, 7.2f)
            lineTo(12.1f, 11.6f); lineTo(0.9f, 11.6f)
            lineTo(4.0f, 7.2f)
            close()
        }
        if (filled) c.drawPath(p, fill)
        c.drawPath(p, stroke)
        c.drawLine(6.5f, 11.6f, 6.5f, 19.1f, stroke)
    }

    private fun trash(c: Canvas) {
        c.drawLine(0.9f, 3.7f, 15.1f, 3.7f, stroke)
        val lid = Path().apply { moveTo(5.2f, 3.5f); lineTo(5.6f, 0.9f); lineTo(10.4f, 0.9f); lineTo(10.8f, 3.5f) }
        c.drawPath(lid, stroke)
        val can = Path().apply { moveTo(2.4f, 3.9f); lineTo(3.4f, 18.1f); lineTo(12.6f, 18.1f); lineTo(13.6f, 3.9f) }
        c.drawPath(can, stroke)
        c.drawLine(6.3f, 7.6f, 6.6f, 14.4f, stroke)
        c.drawLine(9.7f, 7.6f, 9.4f, 14.4f, stroke)
    }

    private fun zwnj(c: Canvas) {
        val tri = Path().apply { moveTo(0f, 0.2f); lineTo(8.2f, 0.2f); lineTo(4.1f, 3.8f); close() }
        c.drawPath(tri, fill)
        for (i in 0 until 5) c.drawCircle(4.1f, 6.5f + i * 3.0f, 0.85f, fill)
    }

    private fun harakat(c: Canvas) {
        // the mark (fathatan): two short dashes rising to the right, 5 × 4.7 pt (measured)
        stroke.strokeWidth = 1.3f
        stroke.strokeCap = Paint.Cap.BUTT
        for (yb in floatArrayOf(1.7f, 4.2f)) c.drawLine(3.5f, yb + 0.55f, 8.5f, yb - 0.55f, stroke)
        stroke.strokeCap = Paint.Cap.ROUND
        // the dotted circle: 16 dots, 11.3 pt across
        val cx = 6.0f
        val cy = 15.0f
        for (i in 0 until 16) {
            val a = (i / 16.0) * 2.0 * Math.PI
            c.drawCircle(cx + (4.82 * kotlin.math.cos(a)).toFloat(), cy + (4.82 * kotlin.math.sin(a)).toFloat(), 0.68f, fill)
        }
    }
}
