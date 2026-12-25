package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.VelocityTracker
import android.widget.OverScroller
import com.therafsh.dboard.R
import com.therafsh.dboard.clipboard.Clip
import com.therafsh.dboard.clipboard.ClipboardStore
import com.therafsh.dboard.clipboard.Find
import kotlin.math.abs
import kotlin.math.max

/**
 * The clipboard history in place of the letter keys: a header (back, title, "Clear") over a scrolling list of cards. A tap on
 * a card types it; its two buttons pin it (pinned clips stay on top and survive "Clear") and delete it. The dock stays below.
 * Geometry in points from the keyboard's top edge.
 */
internal class ClipboardPanel(private val view: KeyboardView) {
    var store: ClipboardStore? = null

    private enum class Zone { BACK, CLEAR, CARD, PIN, DELETE, LIST }

    private class Touch(val id: Int, val zone: Zone, val clip: Clip?, val x: Float, val y: Float, val chip: Find? = null) {
        var lastY = y
        var scrolling = false
    }

    /** a clip laid out: [y] is its top in the list, pixels */
    private class Card(val clip: Clip, val text: StaticLayout, val age: String, val y: Float, val h: Float, val chips: List<Chip>)

    /** a code, number or link in the clip that can be typed by itself; [x] is its leading edge, points */
    private class Chip(val find: Find, val x: Float, val w: Float)

    private fun chipsOf(clip: Clip): List<Chip> {
        var at = MARGIN + PAD
        val end = width - MARGIN - 2 * BUTTON
        return clip.finds.filter { it.value != clip.text.trim() }.mapNotNull { f ->
            val w = view.uiPaint(f.label, 14f, 0).measureText(f.label) / s + 2 * CHIP_PAD
            if (at + w > end) null else Chip(f, at, w).also { at += w + 6f }
        }
    }

    private var touch: Touch? = null
    private var cards: List<Card> = emptyList()
    private var stale = true
    private val scroller = OverScroller(view.context)
    private var scroll = 0f
    private var confirmClear = false
    private val unconfirm = Runnable { confirmClear = false; view.invalidate() }

    private var s = 1f
    private var top = 0f
    private var width = 402f
    private var bottom = 259f
    /** the panel is mirrored when its texts are Persian */
    private var rtl = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val source = PorterDuffXfermode(PorterDuff.Mode.SRC)
    private val path = Path()

    fun setGeometry(scale: Float, topPx: Float, widthPt: Float, bottomPt: Float) {
        s = scale; top = topPx; width = widthPt; bottom = bottomPt
        rtl = SlotLabel.isArabic(str(R.string.clipboard_title))
        stale = true
    }

    fun open() {
        reset()
        scroll = 0f
        stale = true
    }

    /** the history has changed */
    fun changed() { stale = true; view.invalidate() }

    /** drops the finger and the pending "Clear" (the panel is closing) */
    fun reset() {
        touch = null
        confirmClear = false
        view.removeCallbacks(unconfirm)
        scroller.forceFinished(true)
    }

    private fun str(id: Int) = view.resources.getString(id)

    // ---- layout -----------------------------------------------------------------------------------------------------
    private fun layOut() {
        if (!stale) return
        stale = false
        val now = System.currentTimeMillis()
        var y = GAP * s
        cards = store?.clips.orEmpty().map { clip ->
            // two lines are shown: the start of a long text is enough to lay out
            val preview = clip.text.trim().take(PREVIEW)
            val w = ((width - 2 * MARGIN - PAD - 2 * BUTTON) * s).toInt().coerceAtLeast(1)
            val text = StaticLayout.Builder.obtain(preview, 0, preview.length, view.uiPaint(preview, 15.5f, Color.BLACK), w)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()
            val age = if (now - clip.time < DateUtils.MINUTE_IN_MILLIS) str(R.string.clipboard_now)
            else DateUtils.getRelativeTimeSpanString(clip.time, now, DateUtils.MINUTE_IN_MILLIS).toString()
            val chips = chipsOf(clip)
            Card(clip, text, age, y, text.height + (2 * PAD_Y + AGE_H + if (chips.isEmpty()) 0f else CHIP_ROW) * s, chips).also { y += it.h + GAP * s }
        }
        content = y
        scroll = scroll.coerceIn(0f, limit())
    }

    private var content = 0f
    private fun listTop() = top + HEADER * s
    private fun limit() = max(0f, content - (bottom - HEADER) * s)

    // ---- touch ------------------------------------------------------------------------------------------------------
    fun claims(y: Float) = y < top + bottom * s
    fun owns(id: Int) = touch?.id == id

    /** distance from the leading / trailing edge, points */
    private fun lead(x: Float) = if (rtl) width - x / s else x / s
    private fun trail(x: Float) = width - lead(x)

    private fun hit(x: Float, y: Float): Pair<Zone, Clip?> {
        layOut()
        if (y < listTop()) return when {
            lead(x) < BACK_ZONE -> Zone.BACK
            trail(x) < clearWidth() -> Zone.CLEAR
            else -> Zone.LIST
        } to null
        val at = y - listTop() + scroll
        val card = cards.firstOrNull { at >= it.y && at < it.y + it.h } ?: return Zone.LIST to null
        val zone = when {
            trail(x) < MARGIN + BUTTON -> Zone.DELETE
            trail(x) < MARGIN + 2 * BUTTON -> Zone.PIN
            else -> Zone.CARD
        }
        return zone to card.clip
    }

    private fun chipAt(x: Float, y: Float): Find? {
        val at = y - listTop() + scroll
        val card = cards.firstOrNull { at >= it.y && at < it.y + it.h } ?: return null
        val row = card.y + card.text.height + PAD_Y * s
        if (at < row || at > row + CHIP_ROW * s) return null
        return card.chips.firstOrNull { lead(x) >= it.x - 3f && lead(x) < it.x + it.w + 3f }?.find
    }

    private fun canClear() = store?.clips?.any { !it.pinned } == true
    private fun clearLabel() = str(if (confirmClear) R.string.clipboard_clear_confirm else R.string.clipboard_clear)
    private fun clearWidth() = if (!canClear()) 0f else clearLabel().let { view.uiPaint(it, 15f, 0).measureText(it) } / s + 2 * 14f

    fun down(id: Int, x: Float, y: Float) {
        if (touch != null) return
        val caught = !scroller.isFinished
        scroller.forceFinished(true)
        // a finger that stops the moving list chooses nothing
        val (zone, clip) = if (caught && y >= listTop()) Zone.LIST to null else hit(x, y)
        touch = Touch(id, zone, clip, x, y, if (zone == Zone.CARD) chipAt(x, y) else null)
        if (zone != Zone.LIST && zone != Zone.CARD) view.feedback()
        view.invalidate()
    }

    fun move(y: Float) {
        val t = touch ?: return
        if (t.y < listTop()) return
        if (!t.scrolling && abs(y - t.y) > SLOP * s) { t.scrolling = true; t.lastY = y }
        if (!t.scrolling) return
        scroll = (scroll + t.lastY - y).coerceIn(0f, limit())
        t.lastY = y
        view.invalidate()
    }

    fun up(x: Float, y: Float, cancel: Boolean, velocity: VelocityTracker?) {
        val t = touch ?: return
        touch = null
        view.invalidate()
        if (cancel) return
        if (t.scrolling) {
            velocity?.computeCurrentVelocity(1000)
            val v = velocity?.getYVelocity(t.id) ?: 0f
            scroller.fling(0, scroll.toInt(), 0, -v.toInt(), 0, 0, 0, limit().toInt())
            return
        }
        val (zone, clip) = hit(x, y)
        if (zone != t.zone || clip !== t.clip) return
        when (zone) {
            Zone.BACK -> view.showLetters()
            Zone.CLEAR -> {
                view.removeCallbacks(unconfirm)
                if (confirmClear) { confirmClear = false; store?.clear() }
                else { confirmClear = true; view.postDelayed(unconfirm, CONFIRM_MS) }
            }
            Zone.PIN -> clip?.let { store?.setPinned(it, !it.pinned) }
            Zone.DELETE -> clip?.let { store?.delete(it) }
            Zone.CARD -> clip?.let {
                val chip = chipAt(x, y)
                if (chip === t.chip) { view.feedback(); view.listener?.onClipPicked(chip?.value ?: it.text) }
            }
            Zone.LIST -> {}
        }
    }

    // ---- drawing ----------------------------------------------------------------------------------------------------
    /** true while another frame is needed */
    fun draw(c: Canvas, t: Theme, glass: GlassPalette?): Boolean {
        layOut()
        val moving = scroller.computeScrollOffset()
        if (moving) scroll = scroller.currY.toFloat().coerceIn(0f, limit())
        drawHeader(c, t)
        c.save()
        c.clipRect(0f, listTop(), width * s, top + bottom * s)
        if (cards.isEmpty()) drawEmpty(c, t)
        for (card in cards) {
            val y = listTop() + card.y - scroll
            if (y + card.h > listTop() && y < top + bottom * s) drawCard(c, t, glass, card, y)
        }
        c.restore()
        return moving
    }

    private fun x(lead: Float) = (if (rtl) width - lead else lead) * s

    /** [text] with its vertical middle at [cy]; [lead] is the distance of its near edge from the leading (or [end]: trailing) edge */
    private fun label(c: Canvas, text: String, lead: Float, cy: Float, size: Float, color: Int, end: Boolean = false) {
        val p = view.uiPaint(text, size, color)
        p.textAlign = if (rtl != end) Paint.Align.RIGHT else Paint.Align.LEFT
        val m = p.fontMetrics
        c.drawText(text, x(if (end) width - lead else lead), cy - (m.ascent + m.descent) / 2f, p)
    }

    private fun drawHeader(c: Canvas, t: Theme) {
        val cy = top + 25f * s
        Icons.draw(c, Icon.CHEVRON, x(22f), cy, s, t.blue, t.background, mirror = !rtl)
        label(c, str(R.string.clipboard_title), BACK_ZONE, cy, 17f, t.keyGlyph)
        if (canClear()) label(c, clearLabel(), 14f, cy, 15f, if (confirmClear) RED else t.blue, end = true)
    }

    private fun drawEmpty(c: Canvas, t: Theme) {
        val text = str(if (view.clipboardOn) R.string.clipboard_empty else R.string.clipboard_off)
        val w = ((width - 80f) * s).toInt()
        val l = StaticLayout.Builder.obtain(text, 0, text.length, view.uiPaint(text, 15f, t.suggestion), w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        c.save()
        c.translate(40f * s, (listTop() + top + bottom * s - l.height) / 2f)
        l.draw(c)
        c.restore()
    }

    private fun drawCard(c: Canvas, t: Theme, glass: GlassPalette?, card: Card, y: Float) {
        val held = touch?.let { it.zone == Zone.CARD && it.clip === card.clip && it.chip == null && !it.scrolling } == true
        path.reset()
        Smooth.addRect(path, MARGIN * s, y, (width - MARGIN) * s, y + card.h, 11f * s, 0.6f)
        fill.color = if (held) glass?.keyPressed ?: t.keyFillPressed else glass?.key ?: t.keyFill
        // like the key caps: with glass a card replaces the container's tint
        fill.xfermode = if (glass != null) source else null
        c.drawPath(path, fill)
        fill.xfermode = null

        card.text.paint.color = t.keyGlyph
        c.save()
        c.translate((if (rtl) MARGIN + 2 * BUTTON else MARGIN + PAD) * s, y + PAD_Y * s)
        card.text.draw(c)
        c.restore()
        for (chip in card.chips) {
            val a = x(chip.x)
            val b = x(chip.x + chip.w)
            val mid = y + PAD_Y * s + card.text.height + (CHIP_ROW / 2f + 1f) * s
            path.reset()
            Smooth.addRect(path, minOf(a, b), mid - CHIP_H / 2f * s, maxOf(a, b), mid + CHIP_H / 2f * s, CHIP_H / 2f * s, 0f)
            val on = touch?.let { it.chip === chip.find && !it.scrolling } == true
            fill.color = if (on) t.blue else Color.argb(36, Color.red(t.blue), Color.green(t.blue), Color.blue(t.blue))
            c.drawPath(path, fill)
            val p = view.uiPaint(chip.find.label, 14f, if (on) t.blueGlyph else t.blue)
            p.textAlign = Paint.Align.CENTER
            val m = p.fontMetrics
            c.drawText(chip.find.label, (a + b) / 2f, mid - (m.ascent + m.descent) / 2f, p)
        }
        label(c, card.age, MARGIN + PAD, y + card.h - (PAD_Y + AGE_H / 2f - 2f) * s, 11.5f, t.suggestion)

        val cy = y + card.h / 2f
        val pinned = card.clip.pinned
        Icons.draw(c, Icon.PIN, x(width - MARGIN - 1.5f * BUTTON), cy, s, if (pinned) t.blue else t.suggestion, t.keyFill, filled = pinned)
        Icons.draw(c, Icon.TRASH, x(width - MARGIN - 0.5f * BUTTON), cy, s, t.suggestion, t.keyFill)
    }

    private companion object {
        const val HEADER = 46f
        const val BACK_ZONE = 40f
        const val MARGIN = 6.5f
        const val GAP = 6f
        const val PAD = 13f
        const val PAD_Y = 8f
        const val AGE_H = 17f
        const val CHIP_ROW = 34f
        const val CHIP_H = 26f
        const val CHIP_PAD = 11f
        /** width of each of a card's two buttons */
        const val BUTTON = 42f
        const val SLOP = 8f
        const val PREVIEW = 300
        const val CONFIRM_MS = 3000L
        val RED = Color.rgb(255, 59, 48)
    }
}
