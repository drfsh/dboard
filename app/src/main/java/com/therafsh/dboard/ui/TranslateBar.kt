package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import com.therafsh.dboard.R
import com.therafsh.dboard.translate.Translator
import kotlin.math.ceil

/**
 * The strip above the suggestions while translating: the direction (a tap turns it round), the text being typed, and the
 * close button. Geometry in points from the keyboard's top edge.
 */
internal class TranslateBar(private val view: KeyboardView) {
    var translator: Translator? = null

    private enum class Zone { DIRECTION, TEXT, CLOSE }

    private var finger = -1
    private var zone = Zone.TEXT
    private var s = 1f
    private var top = 0f
    private var width = 402f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private var line: StaticLayout? = null
    /** where [line]'s left edge is, pixels */
    private var lineX = 0f

    fun setGeometry(scale: Float, topPx: Float, widthPt: Float) { s = scale; top = topPx; width = widthPt }

    fun claims(y: Float) = translator != null && y < top + HEIGHT * s
    fun owns(id: Int) = id == finger
    fun reset() { finger = -1 }

    private fun zoneAt(x: Float) = when {
        x < TEXT_L * s -> Zone.DIRECTION
        x > (width - CLOSE_W) * s -> Zone.CLOSE
        else -> Zone.TEXT
    }

    fun down(id: Int, x: Float) {
        if (finger != -1) return
        finger = id
        zone = zoneAt(x)
        if (zone != Zone.TEXT) view.feedback()
    }

    fun up(x: Float, y: Float, cancel: Boolean) {
        finger = -1
        if (cancel || !claims(y) || zoneAt(x) != zone) return
        when (zone) {
            Zone.DIRECTION -> view.listener?.onTranslateSwap()
            Zone.CLOSE -> view.listener?.onTranslateClose()
            Zone.TEXT -> {
                val t = translator ?: return
                val l = line ?: return
                if (t.source.text.isNotEmpty()) l.getOffsetForHorizontal(0, x - lineX).let { t.source.setSelection(it, it) }
            }
        }
    }

    fun draw(c: Canvas, t: Theme) {
        val tr = translator ?: return
        val cy = top + (FIELD_T + FIELD_B) / 2f * s
        path.reset()
        Smooth.addRect(path, TEXT_L * s, top + FIELD_T * s, (width - CLOSE_W) * s, top + FIELD_B * s, 12f * s, 0.6f)
        fill.color = t.keyFill
        c.drawPath(path, fill)

        val way = "${tr.from.code.uppercase()} → ${tr.target.code.uppercase()}"
        centred(c, way, TEXT_L / 2f * s, cy, 14f, t.blue)

        val x = (width - CLOSE_W / 2f) * s
        val d = 5.5f * s
        fill.color = t.keyGlyph
        fill.strokeWidth = 1.8f * s
        fill.strokeCap = Paint.Cap.ROUND
        c.drawLine(x - d, cy - d, x + d, cy + d, fill)
        c.drawLine(x - d, cy + d, x + d, cy - d, fill)

        val problem = when (tr.problem) {
            Translator.Problem.OFFLINE -> R.string.translate_offline
            Translator.Problem.QUOTA -> R.string.translate_quota
            Translator.Problem.FAILED -> R.string.translate_failed
            Translator.Problem.TOO_LONG -> R.string.translate_too_long
            null -> null
        }
        drawText(c, t, tr, if (problem == null) cy else cy - 6f * s)
        if (problem != null) {
            centred(c, view.resources.getString(problem), (TEXT_L + width - CLOSE_W) / 2f * s, top + (FIELD_B - 8f) * s, 11f, RED)
        }
    }

    private fun centred(c: Canvas, text: String, x: Float, cy: Float, size: Float, color: Int) {
        val p = view.uiPaint(text, size, color)
        p.textAlign = Paint.Align.CENTER
        val m = p.fontMetrics
        c.drawText(text, x, cy - (m.ascent + m.descent) / 2f, p)
    }

    /** a turning arc while a translation is on its way; [edge] is the outer end of its place */
    private fun drawSpinner(c: Canvas, t: Theme, tr: Translator, edge: Float, atLeft: Boolean) {
        val since = tr.waitingSince
        if (since == 0L) return
        val age = SystemClock.uptimeMillis() - since
        // an answer that is there at once needs no spinner
        if (age >= SPINNER_AFTER_MS) {
            val r = 7f * s
            val cx = if (atLeft) edge + r else edge - r
            val cy = top + (FIELD_T + FIELD_B) / 2f * s
            ring.strokeWidth = 2f * s
            ring.color = (t.blue and 0xFFFFFF) or (50 shl 24)
            c.drawCircle(cx, cy, r, ring)
            ring.color = t.blue
            c.drawArc(cx - r, cy - r, cx + r, cy + r, age % SPINNER_TURN_MS * 360f / SPINNER_TURN_MS, 100f, false, ring)
        }
        view.postInvalidateDelayed(FRAME_MS)
    }

    /** one line that follows the cursor; right-to-left text starts at the right */
    private fun drawText(c: Canvas, t: Theme, tr: Translator, cy: Float) {
        val typed = tr.source.text.toString().replace('\n', ' ')
        val shown = typed.ifEmpty { view.resources.getString(R.string.translate_hint) }
        val rtl = if (typed.isEmpty()) SlotLabel.isArabic(shown) else TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(typed, 0, typed.length)
        val paint = view.uiPaint(shown, if (typed.isEmpty()) 14f else 17f, if (typed.isEmpty()) t.suggestion else t.keyGlyph)
        val w = ceil(paint.measureText(shown)).toInt() + 2
        val l = StaticLayout.Builder.obtain(shown, 0, shown.length, paint, w)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .setMaxLines(1)
            .build()
        // the end of the line is kept free for the spinner, so that the text does not jump when it comes and goes
        val left = (TEXT_L + PAD + if (rtl) SPINNER_W else 0f) * s
        val right = (width - CLOSE_W - PAD - if (rtl) 0f else SPINNER_W) * s
        drawSpinner(c, t, tr, if (rtl) left - SPINNER_W * s else right + SPINNER_W * s, rtl)
        val caret = if (typed.isEmpty()) (if (rtl) w.toFloat() else 0f) else l.getPrimaryHorizontal(tr.source.cursor)
        var x = if (rtl) right - w else left
        // a text longer than the field is moved until the cursor is inside
        if (w > right - left) x = if (rtl) maxOf(x, left - caret) else minOf(x, right - caret)
        line = l
        lineX = x
        c.save()
        c.clipRect(left - 3f * s, top + FIELD_T * s, right + 3f * s, top + FIELD_B * s)
        c.translate(x, cy - l.height / 2f)
        l.draw(c)
        c.restore()
        fill.color = t.blue
        c.drawRect(x + caret - s, cy - 11f * s, x + caret + s, cy + 11f * s, fill)
    }

    companion object {
        const val HEIGHT = 53f
        private const val TEXT_L = 78f
        private const val CLOSE_W = 42f
        private const val FIELD_T = 9f
        private const val FIELD_B = 50f
        private const val PAD = 12f
        private const val SPINNER_W = 22f
        private const val SPINNER_AFTER_MS = 100L
        private const val SPINNER_TURN_MS = 900L
        /** 30 frames a second, like the voice meter: every frame also re-blurs the glass */
        private const val FRAME_MS = 33L
        private val RED = Color.rgb(255, 59, 48)
    }
}
