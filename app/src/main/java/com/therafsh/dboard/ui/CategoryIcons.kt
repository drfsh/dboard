package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * The nine icons of the emoji category bar, drawn by hand (original artwork) in the style measured on iOS 26.5:
 * 16 pt boxes, thin outlines in the light theme, mostly filled shapes in the dark one.
 * Coordinates are points relative to the icon's centre.
 */
object CategoryIcons {
    private const val SW = 1.25f

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    /** punches holes (eyes, the gap around the burger) through to whatever is behind the keyboard */
    private val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 7.6f }

    /**
     * [index]: 0 recents, 1 people, 2 nature, 3 food, 4 activity, 5 travel, 6 objects, 7 symbols, 8 flags.
     * The alpha of [color] applies to the icon as a whole (its strokes may overlap), so it is drawn into a layer.
     */
    fun draw(c: Canvas, index: Int, cx: Float, cy: Float, s: Float, color: Int, filled: Boolean) {
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        c.saveLayerAlpha(-10f, -10f, 10f, 10f, color ushr 24)
        val ink = color or 0xFF000000.toInt()
        stroke.color = ink
        stroke.strokeWidth = SW
        fill.color = ink
        text.color = ink
        when (index) {
            0 -> clock(c)
            1 -> smiley(c, filled)
            2 -> bear(c, filled)
            3 -> food(c, filled)
            4 -> ball(c)
            5 -> city(c)
            6 -> bulb(c, filled)
            7 -> symbols(c)
            else -> flag(c, filled)
        }
        c.restore()
        c.restore()
    }

    private fun clock(c: Canvas) {
        c.drawCircle(0f, 0f, 7.4f, stroke)
        c.drawLine(0f, -4.4f, 0f, 0f, stroke)
        c.drawLine(0f, 0f, -3.9f, 0f, stroke)
    }

    private val mouth = Path().apply {
        moveTo(-4.6f, 0.9f)
        quadTo(0f, 2.3f, 4.6f, 0.9f)
        cubicTo(3.9f, 6.6f, -3.9f, 6.6f, -4.6f, 0.9f)
        close()
    }

    private fun smiley(c: Canvas, filled: Boolean) {
        if (filled) c.drawCircle(0f, 0f, 8f, fill) else c.drawCircle(0f, 0f, 7.4f, stroke)
        val face = if (filled) cut else fill
        c.drawOval(RectF(-3.6f, -3.9f, -1.8f, -1.2f), face)
        c.drawOval(RectF(1.8f, -3.9f, 3.6f, -1.2f), face)
        c.drawPath(mouth, face)
    }

    private val head = Path().also { p ->
        val face = Path().apply { addOval(RectF(-7f, -5.6f, 7f, 7.4f), Path.Direction.CW) }
        val ears = Path().apply {
            addCircle(-5f, -4.6f, 2.9f, Path.Direction.CW)
            addCircle(5f, -4.6f, 2.9f, Path.Direction.CW)
        }
        p.op(face, ears, Path.Op.UNION)
    }

    private fun bear(c: Canvas, filled: Boolean) {
        c.drawPath(head, if (filled) fill else stroke)
        val face = if (filled) cut else fill
        c.drawOval(RectF(-3.7f, -1.4f, -2.1f, 0.9f), face)
        c.drawOval(RectF(2.1f, -1.4f, 3.7f, 0.9f), face)
        c.drawOval(RectF(-1.7f, 2.1f, 1.7f, 4.1f), face)
        c.drawRect(-0.45f, 3.8f, 0.45f, 5.3f, face)
    }

    private fun food(c: Canvas, filled: Boolean) {
        // cup with a straw
        val cup = Path().apply { moveTo(-7.6f, -3.6f); lineTo(1.6f, -3.6f); lineTo(0.4f, 7.4f); lineTo(-6.4f, 7.4f); close() }
        c.drawPath(cup, if (filled) fill else stroke)
        c.drawLine(-2.2f, -3.6f, -1.2f, -7.4f, stroke)
        c.drawLine(-1.2f, -7.4f, 2.4f, -6.6f, stroke)
        // burger in front of it, cut free from the cup
        c.drawRoundRect(RectF(-3.4f, -0.6f, 8.6f, 8.6f), 4f, 4f, cut)
        val bun = Path().apply { moveTo(-2.4f, 3f); cubicTo(-2.4f, -0.8f, 7.6f, -0.8f, 7.6f, 3f); close() }
        c.drawPath(bun, if (filled) fill else stroke)
        c.drawLine(-2.4f, 4.9f, 7.6f, 4.9f, stroke)
        val base = RectF(-2.2f, 6.3f, 7.4f, 7.7f)
        if (filled) c.drawRoundRect(base, 0.9f, 0.9f, fill) else c.drawRoundRect(base, 0.7f, 0.7f, stroke)
    }

    private fun ball(c: Canvas) {
        c.drawCircle(0f, 0f, 7.4f, stroke)
        val p = Path()
        fun x(r: Float, deg: Double) = (r * cos(Math.toRadians(deg))).toFloat()
        fun y(r: Float, deg: Double) = (r * sin(Math.toRadians(deg))).toFloat()
        for (i in 0 until 5) {
            val a = -90.0 + i * 72.0
            if (i == 0) p.moveTo(x(3.1f, a), y(3.1f, a)) else p.lineTo(x(3.1f, a), y(3.1f, a))
        }
        p.close()
        c.drawPath(p, fill)
        stroke.strokeWidth = 0.9f
        for (i in 0 until 5) {
            val a = -90.0 + i * 72.0
            c.drawLine(x(3.1f, a), y(3.1f, a), x(5.6f, a), y(5.6f, a), stroke)
            // a part of the next pentagon at the rim
            val q = Path().apply {
                moveTo(x(5.4f, a), y(5.4f, a))
                lineTo(x(7.2f, a - 16.0), y(7.2f, a - 16.0))
                lineTo(x(7.2f, a + 16.0), y(7.2f, a + 16.0))
                close()
            }
            c.drawPath(q, fill)
        }
        stroke.strokeWidth = SW
    }

    private fun city(c: Canvas) {
        stroke.strokeWidth = 1.15f
        val skyline = Path().apply {
            moveTo(-7.6f, 7.4f); lineTo(-7.6f, -2.2f); lineTo(-4.2f, -2.2f); lineTo(-4.2f, -7.4f)
            lineTo(2.6f, -7.4f); lineTo(2.6f, -3.8f); lineTo(7.6f, -3.8f); lineTo(7.6f, 7.4f)
        }
        c.drawPath(skyline, stroke)
        for ((x, y) in listOf(-2.4f to -5.6f, 0f to -5.6f, -2.4f to -3.4f, 0f to -3.4f, -5.9f to -0.2f, 5.6f to -1.8f)) {
            c.drawRect(x, y, x + 1.1f, y + 1.1f, fill)
        }
        // the car in front
        val body = RectF(-5f, 2.6f, 5f, 6.4f)
        c.drawRoundRect(RectF(-5.8f, -0.8f, 5.8f, 8.2f), 3f, 3f, cut)
        val roof = Path().apply { moveTo(-3.8f, 2.6f); cubicTo(-3f, -1.4f, 3f, -1.4f, 3.8f, 2.6f) }
        c.drawPath(roof, stroke)
        c.drawRoundRect(body, 1.2f, 1.2f, stroke)
        c.drawCircle(-3f, 4.5f, 0.8f, fill)
        c.drawCircle(3f, 4.5f, 0.8f, fill)
        c.drawRect(-4.2f, 6.4f, -2.6f, 8f, fill)
        c.drawRect(2.6f, 6.4f, 4.2f, 8f, fill)
        stroke.strokeWidth = SW
    }

    private val glass = Path().apply {
        moveTo(-2.6f, 4.2f)
        cubicTo(-2.8f, 1.6f, -5.6f, 0.6f, -5.6f, -2.6f)
        cubicTo(-5.6f, -5.7f, -3.1f, -8f, 0f, -8f)
        cubicTo(3.1f, -8f, 5.6f, -5.7f, 5.6f, -2.6f)
        cubicTo(5.6f, 0.6f, 2.8f, 1.6f, 2.6f, 4.2f)
        close()
    }

    private fun bulb(c: Canvas, filled: Boolean) {
        c.drawPath(glass, if (filled) fill else stroke)
        if (!filled) {
            stroke.strokeWidth = 0.9f
            c.drawLine(-1.7f, -1.6f, 0f, 0.4f, stroke)
            c.drawLine(1.7f, -1.6f, 0f, 0.4f, stroke)
            c.drawLine(0f, 0.4f, 0f, 4.2f, stroke)
            stroke.strokeWidth = SW
        }
        c.drawRoundRect(RectF(-2.6f, 4.6f, 2.6f, 7.6f), 1.2f, 1.2f, stroke)
        c.drawLine(-2.4f, 6.1f, 2.4f, 6.1f, stroke)
    }

    private fun symbols(c: Canvas) {
        // top left: a bar over a "T"; top right: a note; bottom: "&%"
        c.drawLine(-7.4f, -7f, -1.6f, -7f, stroke)
        c.drawLine(-7.4f, -4.6f, -1.6f, -4.6f, stroke)
        c.drawLine(-4.5f, -4.6f, -4.5f, -0.8f, stroke)
        c.drawOval(RectF(1.4f, -3f, 5f, -0.6f), fill)
        c.drawLine(4.7f, -1.9f, 4.7f, -7.4f, stroke)
        val tail = Path().apply { moveTo(4.7f, -7.4f); quadTo(5.4f, -5.8f, 7.2f, -5f); quadTo(8f, -4f, 7.2f, -2.8f) }
        c.drawPath(tail, stroke)
        c.drawText("&", -4.2f, 7.4f, text)
        c.drawText("%", 4f, 7.4f, text)
    }

    private val cloth = Path().apply {
        moveTo(-5.6f, -6.2f)
        cubicTo(-2.4f, -8.2f, 0.6f, -4.2f, 6.4f, -6.2f)
        lineTo(6.4f, 1.4f)
        cubicTo(0.6f, 3.4f, -2.4f, -0.6f, -5.6f, 1.4f)
        close()
    }

    private fun flag(c: Canvas, filled: Boolean) {
        c.drawLine(-5.6f, -6.6f, -5.6f, 7.8f, stroke)
        if (filled) c.drawPath(cloth, fill)
        c.drawPath(cloth, stroke)
    }
}
