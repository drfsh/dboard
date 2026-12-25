package com.therafsh.dboard.ui

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.therafsh.dboard.R
import kotlin.math.hypot
import kotlin.math.max

/** What the held globe key offers, top to bottom. A new feature of the keyboard gets its line here. */
enum class MenuItem(internal val icon: Icon, internal val label: Int) {
    CLIPBOARD(Icon.CLIPBOARD, R.string.menu_clipboard),
    TRANSLATE(Icon.TRANSLATE, R.string.menu_translate),
    SHORTCUTS(Icon.SHORTCUTS, R.string.menu_shortcuts),
    SETTINGS(Icon.SETTINGS, R.string.menu_settings),
    CHANGE_KEYBOARD(Icon.KEYBOARD, R.string.menu_change_keyboard),
}

/**
 * The menu above the held globe key. Slide onto a line and let go to choose it, or let go straight away: the menu then stays
 * open for a tap, and a tap outside closes it. It stays inside the keyboard (touches above it belong to the app).
 */
internal class GlobeMenu(private val view: KeyboardView) {
    var open = false
        private set
    /** the finger that is choosing (-1: none) */
    private var finger = NONE
    private var selected = NONE
    /** where the globe was pressed; the finger that opened the menu chooses nothing until it has left that place */
    private var pressX = 0f
    private var pressY = 0f
    private var waiting = false
    private var shown = 0f
    private var anim: ValueAnimator? = null

    private var s = 1f
    private var top = 0f
    /** pixels */
    private val rect = RectF()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var items: List<MenuItem> = emptyList()
    private var bottom = 0f

    /** [bottomPt]: where the menu ends, in points below the keyboard's top edge at [topPx] */
    fun setGeometry(scale: Float, topPx: Float, bottomPt: Float) {
        s = scale; top = topPx
        bottom = top + bottomPt * s
        place()
    }

    private fun place() {
        rect.set(LEFT * s, bottom - items.size * ROW * s, (LEFT + WIDTH) * s, bottom)
    }

    /** opens under the finger [id] that holds the globe at ([x], [y]) */
    fun show(id: Int, x: Float, y: Float) {
        // the lock screen has a keyboard too: whoever holds the locked phone must not read what was copied
        val locked = view.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        items = MenuItem.values().filter { !(locked && (it == MenuItem.CLIPBOARD || it == MenuItem.SHORTCUTS)) && !((locked || !view.canTranslate) && it == MenuItem.TRANSLATE) }
        place()
        pressX = x; pressY = y
        waiting = true
        open = true
        finger = id
        selected = NONE
        anim?.cancel()
        shown = 0f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 140
            addUpdateListener { shown = it.animatedValue as Float; view.invalidate() }
            start()
        }
        view.invalidate()
    }

    fun close() {
        if (!open) return
        open = false
        finger = NONE
        anim?.cancel()
        view.invalidate()
    }

    fun owns(id: Int) = open && id == finger

    fun down(id: Int, x: Float, y: Float) {
        if (finger != NONE) return
        val i = itemAt(x, y)
        if (i == NONE) { close(); return }
        finger = id
        waiting = false
        selected = i
        view.feedback()
        view.invalidate()
    }

    fun move(x: Float, y: Float) {
        if (waiting && hypot(x - pressX, y - pressY) < SLOP * s) return
        waiting = false
        val i = itemAt(x, y)
        if (i == selected) return
        selected = i
        if (i != NONE) view.tick()
        view.invalidate()
    }

    fun up(x: Float, y: Float, cancel: Boolean) {
        val i = if (waiting) NONE else itemAt(x, y)
        finger = NONE
        selected = NONE
        if (cancel) { close(); return }
        if (i != NONE) {
            close()
            view.listener?.onMenuItem(items[i])
        }
        view.invalidate()
    }

    private fun itemAt(x: Float, y: Float): Int =
        if (!rect.contains(x, y)) NONE else ((y - rect.top) / (ROW * s)).toInt().coerceIn(items.indices)

    /** [keyboard]: the outline of the keyboard, which is dimmed behind the menu */
    fun draw(c: Canvas, t: Theme, keyboard: Path) {
        if (!open) return
        fill.color = Color.argb(((if (t.dark) 0.45f else 0.22f) * 255 * shown).toInt(), 0, 0, 0)
        c.drawPath(keyboard, fill)
        c.saveLayerAlpha(rect, (255 * shown).toInt())
        val k = 0.9f + 0.1f * shown
        c.scale(k, k, rect.left, rect.bottom)
        path.reset()
        Smooth.addRect(path, rect.left, rect.top, rect.right, rect.bottom, RADIUS * s, 0.6f)
        c.clipPath(path)
        val level = t.panelLevels.last()
        val back = Color.rgb(level, level, level)
        c.drawColor(back)
        for ((i, item) in items.withIndex()) {
            val y = rect.top + i * ROW * s
            val on = i == selected
            if (on) {
                fill.color = t.blue
                c.drawRect(rect.left, y, rect.right, y + ROW * s, fill)
            } else if (i > 0 && i - 1 != selected) {
                fill.color = if (t.dark) Color.argb(40, 255, 255, 255) else Color.argb(30, 0, 0, 0)
                c.drawRect(rect.left, y, rect.right, y + max(1f, s / 3f), fill)
            }
            val ink = if (on) t.blueGlyph else t.keyGlyph
            val label = view.resources.getString(item.label)
            val rtl = SlotLabel.isArabic(label)
            val cy = y + ROW * s / 2f
            Icons.draw(c, item.icon, if (rtl) rect.right - ICON_X * s else rect.left + ICON_X * s, cy, s, ink, if (on) t.blue else back)
            val p = view.uiPaint(label, 16f, ink)
            p.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val m = p.fontMetrics
            c.drawText(label, if (rtl) rect.right - TEXT_X * s else rect.left + TEXT_X * s, cy - (m.ascent + m.descent) / 2f, p)
        }
        c.restore()
    }

    private companion object {
        const val NONE = -1
        const val SLOP = 8f
        const val LEFT = 8f
        const val WIDTH = 232f
        const val ROW = 48f
        const val RADIUS = 16f
        const val ICON_X = 26f
        const val TEXT_X = 50f
    }
}
