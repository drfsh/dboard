package com.therafsh.dboard.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.VelocityTracker
import com.therafsh.dboard.Lang
import com.therafsh.dboard.R
import com.therafsh.dboard.emoji.Emoji
import com.therafsh.dboard.emoji.EmojiData
import com.therafsh.dboard.emoji.EmojiMemory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The emoji keyboard of iOS 26.5, drawn into [KeyboardView]'s canvas: the search field, the five-row grid that scrolls
 * sideways through the categories, the category bar with ABC and delete, and the skin-tone popover; in search mode the
 * field and the results row above the letter keys. Geometry in points from the keyboard's top edge (SPEC-26.5.md, "Emoji").
 */
internal class EmojiPanel(private val view: KeyboardView) {

    private class Item(var shown: String, val entry: Emoji?)

    private inner class Section(val title: String, var items: List<Item>) {
        var start = 0f                                   // centre of the first column, content coordinates
        val columns get() = (items.size + rows - 1) / rows
        val end get() = start + max(0, columns - 1) * COL_PITCH
    }

    /** a horizontally scrolling strip with iOS-like momentum and rubber-banding */
    private inner class Scroll {
        var pos = 0f
        var max = 0f
        private var velocity = 0f     // pt per second
        private var last = 0L
        var moving = false
            private set
        private var raw = 0f

        fun stop() { moving = false; velocity = 0f }
        fun grab() { stop(); raw = if (pos < 0f) pos * 2f else if (pos > max) max + (pos - max) * 2f else pos }
        fun dragBy(dx: Float) {
            raw += dx
            pos = when {
                raw < 0f -> -rubber(-raw)
                raw > max -> max + rubber(raw - max)
                else -> raw
            }
        }
        private fun rubber(d: Float) = (1f - 1f / (d * 0.55f / width + 1f)) * width
        fun release(v: Float) {
            velocity = if (abs(v) < 40f && pos in 0f..max) 0f else v.coerceIn(-6000f, 6000f)
            moving = velocity != 0f || pos < 0f || pos > max
            last = SystemClock.uptimeMillis()
        }
        fun jump(to: Float) { stop(); pos = to.coerceIn(0f, max) }

        /** advances the momentum; true while another frame is needed */
        fun step(now: Long): Boolean {
            if (!moving) return false
            var ms = (now - last).coerceIn(0L, 48L).toInt()
            last = now
            while (ms > 0) {
                val dt = min(ms, 4) / 1000f
                ms -= 4
                val bound = if (pos < 0f) 0f else if (pos > max) max else Float.NaN
                if (!bound.isNaN()) velocity += (-SPRING * (pos - bound) - DAMPING * velocity) * dt
                else velocity *= DECEL.pow(dt * 1000f)
                pos += velocity * dt
                if (!bound.isNaN() && (bound == 0f && pos >= 0f || bound != 0f && pos <= max) && abs(velocity) < 60f) {
                    pos = bound; stop(); break
                }
            }
            if (moving && pos >= -0.3f && pos <= max + 0.3f && abs(velocity) < 6f) { pos = pos.coerceIn(0f, max); stop() }
            return moving
        }
    }

    private enum class Zone { FIELD, GRID, RESULTS, ABC, CATEGORIES, DELETE, POPOVER, IGNORE }

    private class Touch(val id: Int, val zone: Zone) {
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var scrolling = false
        var caught = false                 // the finger stopped a moving strip: not a tap
        var item: Item? = null
        var itemX = 0f                     // centre of the item, pt
        var itemY = 0f
        var longPress: Runnable? = null
        var repeat: Runnable? = null
        var repeats = 0
        var openedPopover = false
    }

    private class Popover(val entry: Emoji, val couple: Boolean, val cx: Float, val cy: Float) {
        val rect = RectF()                 // pt
        var blockLeft = 0f                 // left edge of the row of cells
        var hover = NONE
        var left = -1                      // couples: chosen tone of each half
        var right = -1
    }

    private val memory = EmojiMemory(view.context)
    private var data: EmojiData? = null
    private var loading = false
    private var sections: List<Section> = emptyList()
    private var saved = FloatArray(0)
    private var selected = 0
    private val grid = Scroll()
    private val results = Scroll()
    private var resultItems: List<Item> = emptyList()
    private val query = StringBuilder()
    var searching = false
        private set
    private var popover: Popover? = null
    private val touches = HashMap<Int, Touch>()
    private var caretSince = 0L
    private val blink = Runnable { view.invalidate() }

    // geometry: pixels per point, the keyboard's top edge in pixels, its width in points
    private var s = 1f
    private var top = 0f
    private var width = 402f
    // five rows on a portrait screen (as on iOS); three in landscape, where the keyboard must stay as low as the letters
    private var rows = 5
    private var rowPitch = 38.5f
    private var gridBottom = 272f
    private var barBottom = 314f
    private var barCy = 293f

    fun setGeometry(scale: Float, topPx: Float, widthPt: Float, compact: Boolean) {
        s = scale; top = topPx; width = widthPt
        val n = if (compact) 3 else 5
        if (n != rows) {
            rows = n
            rowPitch = if (compact) 44f else 38.5f
            val up = if (compact) EXTRA_TOP else 0f
            gridBottom = 272f - up
            barBottom = 314f - up
            barCy = 293f - up
            place()
        }
        updateLimits()
    }

    /** puts the sections one after the other */
    private fun place() {
        var x = FIRST_CENTER
        for (sec in sections) { sec.start = x; x = sec.end + SECTION_STEP }
    }

    // ---- content ----------------------------------------------------------------------------------------------------

    /** Called each time the emoji keyboard is opened: "Frequently Used" is put in its new order. */
    fun open() {
        searching = false
        popover = null
        touches.clear()
        query.setLength(0)
        load()
        refresh()
    }

    private fun load() {
        if (data != null) return
        data = EmojiData.peek()
        if (data != null || loading) return
        loading = true
        val context = view.context.applicationContext
        Thread {
            val d = EmojiData.get(context)
            view.post { data = d; loading = false; refresh(); view.invalidate() }
        }.start()
    }

    private fun title(id: String): String {
        val res = when (id) {
            "recent" -> R.string.emoji_frequently_used
            "people" -> R.string.emoji_smileys
            "nature" -> R.string.emoji_animals
            "food" -> R.string.emoji_food
            "activity" -> R.string.emoji_activity
            "travel" -> R.string.emoji_travel
            "objects" -> R.string.emoji_objects
            "symbols" -> R.string.emoji_symbols
            else -> R.string.emoji_flags
        }
        return view.resources.getString(res).uppercase()
    }

    private fun shown(e: Emoji) = Item(memory.tone(e.text) ?: e.text, e)

    private fun refresh() {
        val d = data ?: return
        val recent = memory.frequent(d.defaultRecents).map { Item(it, d.entry(it)) }
        val list = ArrayList<Section>()
        list.add(Section(title("recent"), recent))
        for (c in d.categories) list.add(Section(title(c.id), c.emoji.map { shown(it) }))
        val first = sections.isEmpty()
        sections = list
        place()
        if (first || saved.size != list.size) saved = FloatArray(list.size)
        updateLimits()
        if (first) { grid.jump(0f); selected = 0 }
        if (searching) search()
    }

    private fun updateLimits() {
        val last = sections.lastOrNull() ?: return
        grid.max = max(0f, last.end + FIRST_CENTER - width)
        grid.pos = if (grid.moving) grid.pos else grid.pos.coerceIn(0f, grid.max)
    }

    // ---- search -----------------------------------------------------------------------------------------------------

    fun startSearch() {
        searching = true
        popover = null
        query.setLength(0)
        caretSince = SystemClock.uptimeMillis()
        search()
    }

    fun type(text: String) {
        if (query.length + text.length > 64) return
        query.append(text)
        search()
    }

    fun backspace() {
        if (query.isEmpty()) return
        val cut = query.offsetByCodePoints(query.length, -1)
        query.setLength(cut)
        search()
    }

    private fun search() {
        val d = data ?: return
        val q = query.toString()
        resultItems = if (q.isBlank()) {
            // what has been used, then the smileys from the start
            val used = memory.used().mapNotNull { e -> d.entry(e)?.let { Item(e, it) } }
            val seen = used.mapTo(HashSet()) { it.shown }
            used + d.categories.first().emoji.asSequence().map { shown(it) }.filter { it.shown !in seen }.take(40).toList()
        } else {
            d.search(q, memory.used() + d.defaultRecents).map { shown(it) }
        }
        results.jump(0f)
        results.max = max(0f, RESULT_FIRST * 2f + (resultItems.size - 1) * RESULT_PITCH - width)
        caretSince = SystemClock.uptimeMillis()
        view.invalidate()
    }

    // ---- scrolling and the selected category -------------------------------------------------------------------------

    /** the scroll position that puts the start of section [i] at the left */
    private fun target(i: Int): Float = if (i == 0) 0f else (sections[i].start - CELL / 2f - JUMP_INSET).coerceIn(0f, grid.max)

    private fun updateSelected() {
        if (sections.isEmpty()) return
        val lo = grid.pos + 4f
        val hi = grid.pos + width - 4f
        val cur = sections[selected]
        val left = sections.indexOfFirst { it.end + CELL / 2f > lo }.coerceAtLeast(0)
        // iOS keeps a category selected for as long as any of it is on screen
        if (!(cur.start - CELL / 2f < hi && cur.end + CELL / 2f > lo)) selected = left
        if (grid.pos >= target(left) - 0.5f) saved[left] = max(0f, grid.pos - target(left))
    }

    private fun jumpTo(i: Int) {
        if (i !in sections.indices) return
        selected = i
        grid.jump(target(i) + saved[i])
        view.invalidate()
    }

    // ---- touch ------------------------------------------------------------------------------------------------------

    /** whether a finger at ([x], [y]) pixels belongs to the panel rather than to the letter keys or the dock */
    fun claims(x: Float, y: Float): Boolean {
        if (popover != null) return true
        val yp = (y - top) / s
        return if (searching) yp < RESULTS_BOTTOM else yp < barBottom
    }

    private fun px(x: Float) = x / s
    private fun py(y: Float) = (y - top) / s

    fun down(id: Int, x: Float, y: Float) {
        val xp = px(x)
        val yp = py(y)
        val pop = popover
        if (pop != null) {
            if (pop.rect.contains(xp, yp)) {
                touches[id] = Touch(id, Zone.POPOVER)
                pop.hover = popoverHit(pop, xp, yp)
                view.feedback()
            } else {
                // a touch outside only closes the popover
                popover = null
                view.popoverChanged()
                touches[id] = Touch(id, Zone.IGNORE)
            }
            view.invalidate()
            return
        }
        val zone = when {
            yp < FIELD_ZONE -> Zone.FIELD
            searching -> Zone.RESULTS
            yp < gridBottom -> Zone.GRID
            xp < ABC_RIGHT -> Zone.ABC
            xp > width - ABC_RIGHT -> Zone.DELETE
            else -> Zone.CATEGORIES
        }
        val t = Touch(id, zone)
        t.downX = x; t.downY = y; t.lastX = x
        touches[id] = t
        when (zone) {
            Zone.GRID, Zone.RESULTS -> {
                val scroll = if (zone == Zone.GRID) grid else results
                t.caught = scroll.moving
                scroll.grab()
                if (!t.caught) {
                    if (zone == Zone.GRID) gridHit(t, xp, yp) else resultHit(t, xp, yp)
                    val entry = t.item?.entry
                    if (entry?.tones != null) {
                        val r = Runnable { t.longPress = null; openPopover(t) }
                        t.longPress = r
                        view.postDelayed(r, LONG_PRESS_MS)
                    }
                }
            }
            Zone.DELETE -> {
                view.feedback()
                view.listener?.onDelete(false, false)
                val r = object : Runnable {
                    override fun run() {
                        t.repeats++
                        view.listener?.onDelete(true, t.repeats > 14)
                        view.feedbackSoft()
                        view.postDelayed(this, if (t.repeats > 14) 130L else 75L)
                    }
                }
                t.repeat = r
                view.postDelayed(r, 420)
            }
            Zone.CATEGORIES -> { view.feedback(); jumpTo(categoryAt(xp)) }
            Zone.ABC -> view.feedback()
            else -> {}
        }
        view.invalidate()
    }

    fun move(id: Int, x: Float, y: Float) {
        val t = touches[id] ?: return
        val pop = popover
        if (pop != null && (t.zone == Zone.POPOVER || t.openedPopover)) {
            // sliding onto a tone highlights it (also straight after the long press that opened the popover)
            if (t.openedPopover && abs(x - t.downX) < SLOP * s && abs(y - t.downY) < SLOP * s) return
            val h = popoverHit(pop, px(x), py(y))
            if (h != pop.hover) { pop.hover = h; view.tick(); view.invalidate() }
            return
        }
        when (t.zone) {
            Zone.GRID, Zone.RESULTS -> {
                val scroll = if (t.zone == Zone.GRID) grid else results
                if (!t.scrolling && abs(x - t.downX) > SLOP * s) {
                    t.scrolling = true
                    cancelTimers(t)
                    t.item = null
                    t.lastX = x
                }
                if (t.scrolling) {
                    scroll.dragBy((t.lastX - x) / s)
                    t.lastX = x
                    if (t.zone == Zone.GRID) updateSelected()
                    view.invalidate()
                } else if (abs(y - t.downY) > 2f * SLOP * s && t.item != null) {
                    cancelTimers(t); t.item = null; view.invalidate()
                }
            }
            Zone.CATEGORIES -> {
                val i = categoryAt(px(x))
                if (i != selected) { view.tick(); jumpTo(i) }
            }
            else -> {}
        }
    }

    fun up(id: Int, x: Float, y: Float, cancel: Boolean, velocity: VelocityTracker?) {
        val t = touches.remove(id) ?: return
        cancelTimers(t)
        val pop = popover
        if (pop != null && (t.zone == Zone.POPOVER || t.openedPopover)) {
            if (!cancel && pop.hover != NONE && (t.zone == Zone.POPOVER || movedFrom(t, x, y))) activate(pop, pop.hover)
            view.invalidate()
            return
        }
        when (t.zone) {
            Zone.GRID, Zone.RESULTS -> {
                val scroll = if (t.zone == Zone.GRID) grid else results
                var v = 0f
                if (t.scrolling && !cancel && velocity != null) {
                    velocity.computeCurrentVelocity(1000)
                    v = -velocity.getXVelocity(id) / s
                }
                scroll.release(v)
                val item = t.item
                if (!cancel && !t.scrolling && item != null) { view.feedback(); pick(item.shown) }
            }
            Zone.FIELD -> if (!cancel && py(y) < FIELD_ZONE) {
                if (!searching) { view.feedback(); view.openEmojiSearch() }
                else if (query.isNotEmpty() && abs(px(x) - clearX()) < 20f) { view.feedback(); query.setLength(0); search() }
            }
            Zone.ABC -> if (!cancel && px(x) < ABC_RIGHT && py(y) >= gridBottom) view.showLetters()
            else -> {}
        }
        view.invalidate()
    }

    private fun movedFrom(t: Touch, x: Float, y: Float) = abs(x - t.downX) >= SLOP * s || abs(y - t.downY) >= SLOP * s

    private fun cancelTimers(t: Touch) {
        t.longPress?.let { view.removeCallbacks(it) }; t.longPress = null
        t.repeat?.let { view.removeCallbacks(it) }; t.repeat = null
    }

    /** whether the finger [id] went down on the panel */
    fun owns(id: Int) = touches.containsKey(id)

    fun cancelAll() {
        for (t in touches.values) cancelTimers(t)
        touches.clear()
    }

    /** drops every finger and the popover (the keyboard is going away) */
    fun reset() {
        cancelAll()
        popover = null
        grid.stop(); results.stop()
        view.removeCallbacks(blink)
    }

    private fun gridHit(t: Touch, xp: Float, yp: Float) {
        if (yp < ROW0 - rowPitch / 2f - 2f) return
        val row = ((yp - ROW0) / rowPitch).roundToInt().coerceIn(0, rows - 1)
        val cx = xp + grid.pos
        for (sec in sections) {
            if (cx > sec.end + COL_PITCH / 2f) continue
            val col = ((cx - sec.start) / COL_PITCH).roundToInt()
            if (col < 0 || col >= sec.columns) return
            t.item = sec.items.getOrNull(col * rows + row) ?: return
            t.itemX = sec.start + col * COL_PITCH - grid.pos
            t.itemY = ROW0 + row * rowPitch
            return
        }
    }

    private fun resultHit(t: Touch, xp: Float, yp: Float) {
        val i = ((xp + results.pos - RESULT_FIRST) / RESULT_PITCH).roundToInt()
        t.item = resultItems.getOrNull(i) ?: return
        t.itemX = RESULT_FIRST + i * RESULT_PITCH - results.pos
        t.itemY = RESULT_CY
    }

    private fun categoryAt(xp: Float): Int =
        ((xp - (width / 2f - 4f * CAT_PITCH)) / CAT_PITCH).roundToInt().coerceIn(0, 8)

    private fun pick(text: String) {
        memory.use(text)
        view.listener?.onEmojiPicked(text)
    }

    // ---- skin tones -------------------------------------------------------------------------------------------------

    private fun openPopover(t: Touch) {
        val entry = t.item?.entry ?: return
        val tones = entry.tones ?: return
        val couple = tones.size == 25
        val p = Popover(entry, couple, t.itemX, t.itemY)
        val bottom = p.cy - POP_GAP
        val chosen = memory.tone(entry.text)
        if (couple) {
            val l = (p.cx - COUPLE_W / 2f).coerceIn(1f, width - COUPLE_W - 1f)
            p.rect.set(l, bottom - COUPLE_H, l + COUPLE_W, bottom)
            p.blockLeft = l
            val k = tones.indexOf(chosen)
            if (k >= 0) { p.left = k / 5; p.right = k % 5 }
        } else {
            var l = p.cx - TONE_W / 2f
            var block = l + TONE_PAD
            var r = l + TONE_W
            if (l < 1f) { l = 1f; r = 1f + TONE_W + 5f; block = r - TONE_PAD - TONE_BLOCK }
            else if (r > width - 1f) { r = width - 1f; l = r - TONE_W - 5f; block = l + TONE_PAD }
            p.rect.set(l, bottom - TONE_H, r, bottom)
            p.blockLeft = block
            p.hover = if (chosen == null) 0 else tones.indexOf(chosen) + 1
        }
        // where there is not that much room above the keyboard (landscape), the panel moves down over the emoji
        val highest = -view.headroomPx / s + 2f
        if (p.rect.top < highest) p.rect.offset(0f, highest - p.rect.top)
        t.item = null
        t.openedPopover = true
        popover = p
        view.feedback(true)
        view.popoverChanged()
        view.invalidate()
    }

    /** single tone: 0 = yellow, 1…5 = tones; couples: 0…4 left half, 5…9 right half, 10 = yellow, 11 = preview */
    private fun popoverHit(p: Popover, x: Float, y: Float): Int {
        if (!p.rect.contains(x, y)) return NONE
        if (p.couple) {
            val rel = y - p.rect.top
            val i = ((x - p.rect.left - COUPLE_FIRST) / COUPLE_PITCH).roundToInt().coerceIn(0, 4)
            return when {
                rel < (COUPLE_ROW1 + COUPLE_ROW2) / 2f -> i
                rel < COUPLE_SEP -> 5 + i
                x < p.rect.left + COUPLE_W / 2f -> 10
                else -> 11
            }
        }
        val rel = x - p.blockLeft
        if (rel < TONE_CELL + TONE_SEP / 2f) return 0
        return 1 + ((rel - TONE_CELL - TONE_SEP) / TONE_CELL).toInt().coerceIn(0, 4)
    }

    private fun activate(p: Popover, i: Int) {
        val tones = p.entry.tones ?: return
        val base = p.entry.text
        val choice: String
        if (p.couple) {
            when {
                i < 5 -> p.left = i
                i < 10 -> p.right = i - 5
                i == 11 && (p.left < 0 || p.right < 0) -> return
            }
            if (i < 10) { view.tick(); return }
            choice = if (i == 10) base else tones[p.left * 5 + p.right]
        } else {
            choice = if (i == 0) base else tones[i - 1]
        }
        memory.setTone(base, choice)
        // the grid shows the chosen tone from now on ("Frequently Used" keeps what was typed)
        for (k in 1 until sections.size) for (item in sections[k].items) if (item.entry === p.entry) item.shown = choice
        if (searching) for (item in resultItems) if (item.entry === p.entry) item.shown = choice
        popover = null
        view.popoverChanged()
        view.feedback()
        pick(choice)
    }

    /** the area of the open popover in pixels (it may reach above the keyboard), or null */
    fun popoverBounds(): RectF? {
        val p = popover ?: return null
        return RectF(p.rect.left * s, top + p.rect.top * s, p.rect.right * s, top + max(p.rect.bottom, p.cy + STEM_BELOW) * s)
    }

    // ---- drawing ----------------------------------------------------------------------------------------------------

    private class Colors(
        val field: Int, val hint: Int, val text: Int, val header: Int,
        val icon: Int, val iconSelected: Int, val circle: Int, val abc: Int, val delete: Int,
        val popover: Int, val popoverLine: Int, val highlight: Int,
    )

    // field, category icons and the selection circle are translucent layers that give the measured iOS colours over the
    // plain keyboard background, and stay readable over whatever shows through the glass
    private val light = Colors(
        field = 0x73FFFFFF, hint = Color.rgb(137, 139, 143), text = Color.BLACK, header = Color.rgb(165, 166, 169),
        icon = 0x80000000.toInt(), iconSelected = Color.BLACK, circle = 0x2A10214A,
        abc = Color.rgb(22, 22, 23), delete = Color.rgb(43, 43, 44),
        popover = Color.WHITE, popoverLine = Color.rgb(222, 223, 226), highlight = Color.rgb(0, 136, 255),
    )
    private val dark = Colors(
        field = 0x1CFFFFFF, hint = Color.rgb(140, 140, 140), text = Color.WHITE, header = Color.rgb(165, 166, 169),
        icon = 0x47FFFFFF, iconSelected = 0x78FFFFFF, circle = 0x0FFFFFFF,
        abc = Color.rgb(220, 220, 220), delete = Color.rgb(190, 190, 190),
        popover = Color.rgb(74, 73, 70), popoverLine = Color.rgb(104, 103, 100), highlight = Color.rgb(0, 145, 255),
    )

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val inter = view.resources.getFont(R.font.inter)
    private fun interPaint(wght: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = inter
        fontVariationSettings = "'wght' $wght, 'opsz' $size"
    }
    private val headerPaint = interPaint(600, 14f)
    private val fieldPaint = interPaint(400, 17f)
    private val abcPaint = interPaint(400, 15f).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    /** draws [text] centred on ([x], [y]) points with the emoji font at [size] points */
    private fun emoji(c: Canvas, text: String, x: Float, y: Float, size: Float, paint: Paint = emojiPaint) {
        paint.textSize = size * s
        val fm = paint.fontMetrics
        c.drawText(text, x * s, top + y * s - (fm.ascent + fm.descent) / 2f, paint)
    }

    private fun rounded(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) {
        fill.shader = null
        fill.color = color
        path.reset()
        Smooth.addRect(path, l * s, top + t * s, r * s, top + b * s, radius * s, 0.6f)
        c.drawPath(path, fill)
    }

    /** emoji keyboard: field, grid and category bar; returns true while something is still moving */
    fun draw(c: Canvas, t: Theme, now: Long): Boolean {
        val col = if (t.dark) dark else light
        val moving = grid.step(now)
        if (moving) updateSelected()
        drawField(c, col, now)
        drawGrid(c, col)
        drawBar(c, t, col)
        return moving
    }

    /** search: field and results row (the letter keys below are the view's own) */
    fun drawSearch(c: Canvas, t: Theme, now: Long): Boolean {
        val col = if (t.dark) dark else light
        val moving = results.step(now)
        drawField(c, col, now)
        c.save()
        c.clipRect(0f, top + FIELD_ZONE * s, width * s, top + RESULTS_BOTTOM * s)
        for ((i, item) in resultItems.withIndex()) {
            val x = RESULT_FIRST + i * RESULT_PITCH - results.pos
            if (x < -RESULT_PITCH) continue
            if (x > width + RESULT_PITCH) break
            if (pressed(item)) glow(c, x, RESULT_CY, t.dark)
            emoji(c, item.shown, x, RESULT_CY, EMOJI_SIZE * RESULT_SCALE)
        }
        c.restore()
        // the caret blinks: one pending wake-up at a time
        view.removeCallbacks(blink)
        view.postDelayed(blink, CARET_BLINK_MS - (now - caretSince) % CARET_BLINK_MS)
        return moving
    }

    private fun clearX() = width - 24.3f

    private fun drawField(c: Canvas, col: Colors, now: Long) {
        rounded(c, FIELD_X, FIELD_TOP, width - FIELD_X, FIELD_BOTTOM, FIELD_RADIUS, col.field)
        val cy = (FIELD_TOP + FIELD_BOTTOM) / 2f
        Icons.draw(c, Icon.SEARCH, 36.3f * s, top + cy * s, s * 0.86f, col.hint, col.field)
        fieldPaint.textSize = 17f * s
        val base = top + (cy + 6.1f) * s
        val x0 = FIELD_TEXT_X * s
        if (query.isEmpty()) {
            fieldPaint.color = col.hint
            c.drawText(view.resources.getString(R.string.emoji_search), x0, base, fieldPaint)
        }
        if (!searching) return
        val room = (clearX() - 16f - FIELD_TEXT_X) * s
        val w = fieldPaint.measureText(query, 0, query.length)
        val shift = max(0f, w - room)
        if (query.isNotEmpty()) {
            c.save()
            c.clipRect(x0, top + FIELD_TOP * s, x0 + room + 1f, top + FIELD_BOTTOM * s)
            fieldPaint.color = col.text
            c.drawText(query, 0, query.length, x0 - shift, base, fieldPaint)
            c.restore()
            // clear button
            fill.shader = null
            fill.color = col.hint
            fill.alpha = 140
            c.drawCircle(clearX() * s, top + cy * s, 8.5f * s, fill)
            fill.color = if (col === dark) Color.rgb(48, 48, 48) else Color.rgb(239, 241, 245)
            fill.strokeWidth = 1.6f * s
            fill.strokeCap = Paint.Cap.ROUND
            val d = 3f * s
            val mx = clearX() * s
            val my = top + cy * s
            c.drawLine(mx - d, my - d, mx + d, my + d, fill)
            c.drawLine(mx - d, my + d, mx + d, my - d, fill)
        }
        if ((now - caretSince) / CARET_BLINK_MS % 2L == 0L) {
            fill.shader = null
            fill.color = col.highlight
            val x = x0 + w - shift
            c.drawRect(x, top + (cy - 11f) * s, x + 2f * s, top + (cy + 11f) * s, fill)
        }
    }

    private fun pressed(item: Item): Boolean = popover == null && touches.values.any { it.item === item && !it.scrolling }

    /** the soft light iOS puts under a held emoji */
    private fun glow(c: Canvas, x: Float, y: Float, isDark: Boolean) {
        val r = 26f * s
        fill.color = Color.BLACK
        fill.shader = RadialGradient(
            x * s, top + y * s, r,
            if (isDark) 0x30FFFFFF else 0x24000000, 0, Shader.TileMode.CLAMP,
        )
        c.drawCircle(x * s, top + y * s, r, fill)
        fill.shader = null
    }

    private fun drawGrid(c: Canvas, col: Colors) {
        headerPaint.textSize = HEADER_SIZE * s
        headerPaint.color = col.header
        c.save()
        c.clipRect(0f, top + FIELD_BOTTOM * s, width * s, top + gridBottom * s)
        val pos = grid.pos
        for ((k, sec) in sections.withIndex()) {
            if (sec.columns == 0) continue
            val left = sec.start - CELL / 2f - pos
            val right = sec.end + CELL / 2f - pos
            if (right < -COL_PITCH) continue
            if (left > width) break
            // the header stays at the left edge while its section is on screen and is pushed out by the section's end
            val w = headerPaint.measureText(sec.title) / s
            val pinned = if (k == 0) 12.3f else 16.3f
            val hx = min(max(left + 2.3f, pinned), right - 2.7f - w)
            c.drawText(sec.title, hx * s, top + HEADER_BASE * s, headerPaint)
            val first = max(0, ((pos - sec.start - CELL) / COL_PITCH).toInt())
            for (column in first until sec.columns) {
                val x = sec.start + column * COL_PITCH - pos
                if (x > width + CELL) break
                for (row in 0 until rows) {
                    val item = sec.items.getOrNull(column * rows + row) ?: break
                    val y = ROW0 + row * rowPitch
                    if (pressed(item)) glow(c, x, y, col === dark)
                    emoji(c, item.shown, x, y, EMOJI_SIZE)
                }
            }
        }
        c.restore()
    }

    private fun drawBar(c: Canvas, t: Theme, col: Colors) {
        val cy = barCy
        val y = top + cy * s
        if (view.lang == Lang.FA) view.drawPersianLabel(c, "ا‌ب‌ج", ABC_X * s, y, 15f, col.abc)
        else {
            abcPaint.textSize = 15f * s
            abcPaint.color = col.abc
            c.drawText("ABC", ABC_X * s, y + 5.4f * s, abcPaint)
        }
        for (i in 0 until 9) {
            val x = width / 2f + (i - 4) * CAT_PITCH
            val sel = i == selected
            if (sel) {
                fill.shader = null
                fill.color = col.circle
                c.drawCircle(x * s, y, 15f * s, fill)
            }
            CategoryIcons.draw(c, i, x * s, y, s, if (sel) col.iconSelected else col.icon, t.dark)
        }
        Icons.draw(c, Icon.DELETE, (width - 24.3f) * s, y, s, col.delete, t.background, false, view.lang.rtl)
    }

    fun drawPopover(c: Canvas, t: Theme) {
        val p = popover ?: return
        val tones = p.entry.tones ?: return
        val col = if (t.dark) dark else light
        val r = p.rect
        // the panel with its stem down over the pressed emoji, one outline
        val panel = Path()
        Smooth.addRect(panel, r.left * s, top + r.top * s, r.right * s, top + r.bottom * s, POP_R * s, 0.6f)
        val stemL = p.cx - STEM_W / 2f
        val stemR = p.cx + STEM_W / 2f
        val stem = Path()
        val stemBottom = p.cy + STEM_BELOW
        val stemmed = r.bottom < p.cy        // not when the panel had to move down over the emoji
        if (stemmed) {
            stem.addRoundRect(
                RectF(stemL * s, top + (r.bottom - 10f) * s, stemR * s, top + stemBottom * s),
                floatArrayOf(0f, 0f, 0f, 0f, 8f * s, 8f * s, 8f * s, 8f * s), Path.Direction.CW,
            )
            panel.op(stem, Path.Op.UNION)
        }
        // concave fillets where the stem leaves the panel
        for (side in if (stemmed) intArrayOf(-1, 1) else intArrayOf()) {
            val x = if (side < 0) stemL else stemR
            val room = if (side < 0) x - r.left else r.right - x
            val f = min(8f, room - 2f)
            if (f <= 0f) continue
            val fillet = Path()
            fillet.moveTo(x * s, top + (r.bottom - 0.5f) * s)
            fillet.lineTo((x + side * f) * s, top + (r.bottom - 0.5f) * s)
            fillet.quadTo(x * s, top + r.bottom * s, x * s, top + (r.bottom + f) * s)
            fillet.close()
            panel.op(fillet, Path.Op.UNION)
        }
        fill.shader = null
        fill.color = col.popover
        fill.setShadowLayer(14f * s, 0f, 4f * s, if (t.dark) 0x66000000 else 0x30000000)
        c.drawPath(panel, fill)
        fill.clearShadowLayer()
        // the pressed emoji shimmers through the stem, as through iOS's translucent panel
        fill.color = Color.BLACK
        fill.shader = RadialGradient(
            p.cx * s, top + p.cy * s, 30f * s, if (t.dark) 0x30FFC928 else 0x22FFD84D, 0, Shader.TileMode.CLAMP,
        )
        c.drawPath(panel, fill)
        fill.shader = null

        if (p.couple) drawCouple(c, p, tones, col) else {
            val cy = r.top + TONE_H / 2f
            for (i in 0..5) {
                val x = if (i == 0) p.blockLeft + TONE_CELL / 2f else p.blockLeft + TONE_CELL + TONE_SEP + (i - 0.5f) * TONE_CELL
                if (i == p.hover) rounded(c, x - 19f, cy - 19f, x + 19f, cy + 19f, 7f, col.highlight)
                emoji(c, if (i == 0) p.entry.text else tones[i - 1], x, cy, EMOJI_SIZE * 1.07f)
            }
            fill.shader = null
            fill.color = col.popoverLine
            val sx = (p.blockLeft + TONE_CELL + TONE_SEP / 2f) * s
            c.drawRect(sx - 0.5f * s, top + (r.top + 13f) * s, sx + 0.5f * s, top + (r.top + 43.5f) * s, fill)
        }
    }

    private val greyPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        alpha = 130
    }

    /** iOS's two-step picker for couples: a tone for each half, then the combination appears next to the yellow one */
    private fun drawCouple(c: Canvas, p: Popover, tones: Array<String>, col: Colors) {
        val r = p.rect
        val (first, second) = halves(p.entry.text)
        for (i in 0 until 5) {
            val x = r.left + COUPLE_FIRST + i * COUPLE_PITCH
            for ((row, half) in arrayOf(first, second).withIndex()) {
                val y = r.top + if (row == 0) COUPLE_ROW1 else COUPLE_ROW2
                val chosen = (if (row == 0) p.left else p.right) == i || p.hover == row * 5 + i
                if (chosen) rounded(c, x - 19f, y - 19f, x + 19f, y + 19f, 7f, col.highlight)
                val glyph = half + String(Character.toChars(0x1F3FB + i))
                emoji(c, if (emojiPaint.hasGlyph(glyph)) glyph else tones[i * 6], x, y, EMOJI_SIZE)
            }
        }
        fill.shader = null
        fill.color = col.popoverLine
        c.drawRect((r.left + 19f) * s, top + (r.top + COUPLE_SEP) * s, (r.right - 14f) * s, top + (r.top + COUPLE_SEP + 0.8f) * s, fill)
        val y = r.top + COUPLE_ROW3
        val bx = r.left + 74.7f
        val px = r.left + 185f
        if (p.hover == 10) rounded(c, bx - 26f, y - 24f, bx + 26f, y + 24f, 9f, col.highlight)
        emoji(c, p.entry.text, bx, y, EMOJI_SIZE * 1.35f)
        if (p.left >= 0 && p.right >= 0) {
            if (p.hover == 11) rounded(c, px - 26f, y - 24f, px + 26f, y + 24f, 9f, col.highlight)
            emoji(c, tones[p.left * 5 + p.right], px, y, EMOJI_SIZE * 1.35f)
        } else {
            emoji(c, p.entry.text, px, y, EMOJI_SIZE * 1.35f, greyPaint)
        }
    }

    /** the two people (or hands) of a couple emoji, for the two rows of tone choices */
    private fun halves(base: String): Pair<String, String> {
        val woman = "👩"
        val man = "👨"
        val person = "🧑"
        val cps = base.codePoints().toArray()
        return when (cps[0]) {
            0x1F91D -> "🫱" to "🫲"                                     // handshake
            0x1F46B -> woman to man
            0x1F46D -> woman to woman
            0x1F46C -> man to man
            0x1F469, 0x1F468 -> {                                        // couples written as sequences: first and last person
                val a = if (cps[0] == 0x1F469) woman else man
                a to if (cps.last() == 0x1F469) woman else man
            }
            else -> when {
                0x2640 in cps -> woman to woman                          // wrestling, bunny ears
                0x2642 in cps -> man to man
                else -> person to person
            }
        }
    }

    companion object {
        /** how much taller the keyboard is than the letter keyboard */
        const val EXTRA_TOP = 53f
        private const val NONE = -1
        private const val ROW0 = 99f
        private const val COL_PITCH = 46f
        private const val CELL = 32f
        private const val FIRST_CENTER = 26f
        /** from a section's last column to the next section's first */
        private const val SECTION_STEP = 60f
        private const val JUMP_INSET = 14f
        private const val EMOJI_SIZE = 27.5f
        private const val HEADER_SIZE = 13f
        private const val HEADER_BASE = 72.7f
        private const val FIELD_X = 9.33f
        private const val FIELD_TOP = 10f
        private const val FIELD_BOTTOM = 49.7f
        private const val FIELD_RADIUS = 12f
        private const val FIELD_TEXT_X = 52.7f
        private const val FIELD_ZONE = 53f
        private const val CAT_PITCH = 33.25f
        private const val ABC_X = 27.7f
        private const val ABC_RIGHT = 52f
        private const val RESULTS_BOTTOM = 100f
        private const val RESULT_CY = 76.7f
        private const val RESULT_FIRST = 28.3f
        private const val RESULT_PITCH = 53f
        private const val RESULT_SCALE = 1.2f
        private const val SLOP = 9f
        private const val LONG_PRESS_MS = 400L
        private const val CARET_BLINK_MS = 530L
        private const val DECEL = 0.998f
        private const val SPRING = 170f
        private const val DAMPING = 26f

        // skin-tone popover
        private const val POP_GAP = 33f        // from the emoji's centre up to the panel
        private const val POP_R = 12f
        private const val STEM_W = 35f
        private const val STEM_BELOW = 18f
        private const val TONE_CELL = 44f
        private const val TONE_SEP = 13f
        private const val TONE_PAD = 5f
        private const val TONE_BLOCK = TONE_CELL * 6 + TONE_SEP
        private const val TONE_W = TONE_BLOCK + 2 * TONE_PAD
        private const val TONE_H = 57f
        private const val COUPLE_W = 254f
        private const val COUPLE_H = 200f
        private const val COUPLE_FIRST = 41f
        private const val COUPLE_PITCH = 44f
        private const val COUPLE_ROW1 = 37.7f
        private const val COUPLE_ROW2 = 88.5f
        private const val COUPLE_SEP = 120f
        private const val COUPLE_ROW3 = 159f
    }
}
