package com.therafsh.dboard.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.TextPaint
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import com.therafsh.dboard.Lang
import com.therafsh.dboard.stt.SpeechModel
import com.therafsh.dboard.R
import com.therafsh.dboard.engine.KeyTarget
import com.therafsh.dboard.engine.SmartKeys
import com.therafsh.dboard.clipboard.ClipboardStore
import com.therafsh.dboard.translate.Translator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The whole keyboard — QuickType bar, keys, callouts, accent panel — drawn on one canvas.
 * Geometry is expressed in iOS points (iPhone 17: 402 pt wide) and scaled by [s] pixels per point.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        /** [smart]: the text comes from a plain key tap (smart punctuation may curl it); false for long-press picks */
        /** [tap]: the touch of a letter key that typed it, null when it came some other way (a long-press panel, a slide) */
        fun onText(text: String, smart: Boolean = true, tap: SmartKeys.Tap? = null)
        fun onSpace()
        fun onDelete(repeat: Boolean, wordWise: Boolean)
        fun onReturn()
        fun onEmoji()
        /** an emoji chosen in the emoji keyboard (typed as it is: no autocorrection) */
        fun onEmojiPicked(emoji: String)
        fun onMic()
        fun onCursorMove(chars: Int, lines: Int)
        fun onSuggestionTap(slot: Int)
        fun onPageChanged(page: Page)
        fun onShiftChanged(shift: Shift)
        /** the globe key: switch to the next language */
        fun onLanguage()
        /** chosen in the menu of the held globe key */
        fun onMenuItem(item: MenuItem)
        /** a text chosen in the clipboard history (typed as it is) */
        fun onClipPicked(text: String)
        /** the translation's direction was tapped */
        fun onTranslateSwap()
        fun onTranslateClose()
    }

    enum class Shift { OFF, ON, LOCK }

    /** what the keyboard shows: the keys, the emoji keyboard, the emoji search (field and results above the keys), or the clipboard history */
    enum class Mode { LETTERS, EMOJI, SEARCH, CLIPBOARD }

    var listener: Listener? = null
    var theme: Theme = Theme.LIGHT
        set(v) { field = v; palette = null; invalidate() }

    /** Liquid Glass: translucent container and keys; [glassBlurred]: the compositor blurs what is behind the container */
    var glass = false
        private set
    var glassBlurred = false
        private set
    private var palette: GlassPalette? = null

    /** the Transparency slider of the settings (0…100, 50 = the iOS look) */
    var glassLevel = 50
        private set

    fun setGlass(on: Boolean, blurred: Boolean, level: Int = glassLevel) {
        if (on == glass && blurred == glassBlurred && level == glassLevel) return
        glass = on
        glassBlurred = blurred
        glassLevel = level
        palette = null
        invalidate()
    }

    /** the glass colours of the current theme (null with Liquid Glass off) */
    private fun glassOf(t: Theme): GlassPalette? {
        if (!glass) return null
        return palette ?: GlassPalette(t, glassBlurred, glassLevel).also { palette = it }
    }

    /** the container colour with its translucency, for the system navigation bar behind the keyboard's lower edge */
    fun containerColor(): Int = glassOf(theme)?.container ?: theme.background

    /** device pixels per design point (the blur radius is derived from it) */
    val pxPerPt: Float get() = s
    var hapticsOn = true
    var soundOn = false

    var page: Page = Page.ALPHA
        private set
    var variant: Variant = Variant.DEFAULT
        private set
    var returnKind: ReturnKind = ReturnKind.DEFAULT
        private set
    var shift: Shift = Shift.OFF
        private set

    /** px per point and the design width in points */
    private var s = 1f
    private var designW = 402f
    var lang: Lang = Lang.EN
        private set
    var multiLang = false
        private set
    private var layout: KeyLayout = Layouts.build(Page.ALPHA, Variant.DEFAULT, ReturnKind.DEFAULT, 402f)
    private var keyPaths: Array<Path> = emptyArray()
    private var navInsetPx = 0f
    private var bottomRadiusPx = 0f
    var headroomPx = 0
        private set
    /** the top of the key rows' coordinate system: the keyboard top, 53 pt further down while the emoji search is open */
    private var originPx = 0f
    private var shiftPt = 0f

    var mode = Mode.LETTERS
        private set

    /** voice typing: the bar shows its state and the dock microphone turns into the stop button */
    /** OFFER and DOWNLOADING: the language's model is not on the phone yet */
    enum class Voice { OFF, OFFER, DOWNLOADING, PREPARING, LISTENING, FINISHING }
    var voice = Voice.OFF
        private set
    var voicePercent = 0
        set(v) { if (field != v) { field = v; if (voice == Voice.DOWNLOADING) invalidate() } }
    val hasBar: Boolean get() = layout.hasBar
    private var voiceTarget = 0f
    private var voiceLevel = 0f
    private var voiceFrameAt = 0L
    private val panel = EmojiPanel(this)
    /** the emoji keyboard or its search is showing */
    private val emojiMode get() = mode == Mode.EMOJI || mode == Mode.SEARCH
    private val clips = ClipboardPanel(this)
    private val menu = GlobeMenu(this)
    private val translateBar = TranslateBar(this)
    /** the menu offers the translator (not in password fields) */
    var canTranslate = true
    /** the translator's strip is above the suggestions */
    private val stripOn get() = mode == Mode.LETTERS && !layout.isPad && translateBar.translator != null
    /** a copied number offered above a number pad, which has no suggestions; the strip stays until the field is left */
    private var padOffer: String? = null
    private var padStrip = false
    private var padPressed = false

    fun setPadOffer(label: String?) {
        if (label == padOffer) return
        padOffer = label
        if (label != null && !padStrip) { padStrip = true; if (layout.isPad) { rebuild(); requestLayout() } }
        invalidate()
    }

    fun closePadStrip() {
        padOffer = null
        if (padStrip) { padStrip = false; rebuild(); requestLayout() }
    }

    private fun onPadOffer(y: Float) = padStrip && layout.isPad && padOffer != null && y in headroomPx.toFloat()..originPx + 12f * s

    private fun drawPadOffer(c: Canvas, t: Theme) {
        val text = padOffer ?: return
        val p = uiPaint(text, 18f, t.keyGlyph)
        p.textAlign = Paint.Align.CENTER
        val cy = headroomPx + (PAD_STRIP / 2f + 6f) * s
        val half = p.measureText(text) / 2f + 20f * s
        path.reset()
        Smooth.addRect(path, width / 2f - half, cy - 17f * s, width / 2f + half, cy + 17f * s, 17f * s, 0f)
        fill.shader = null
        // like the key caps: with glass it replaces the container's tint
        val g = glassOf(t)
        fill.color = if (padPressed) g?.keyPressed ?: t.keyFillPressed else g?.key ?: t.keyFill
        if (g != null) fill.xfermode = SRC_MODE
        c.drawPath(path, fill)
        fill.xfermode = null
        val m = p.fontMetrics
        c.drawText(text, width / 2f, cy - (m.ascent + m.descent) / 2f, p)
    }

    /** new copies are being recorded (only what an empty history says depends on it) */
    var clipboardOn = true
    private var tracker: VelocityTracker? = null

    private val inter = resources.getFont(R.font.inter)
    private val vazir = resources.getFont(R.font.vazirmatn)
    private fun textPaint(sizePt: Float, opsz: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = inter
        fontVariationSettings = "'wght' 400, 'opsz' $opsz"
        textAlign = Paint.Align.CENTER
        textSize = sizePt
    }
    private val keyText = textPaint(21.08f, 21f)
    private val fnText = textPaint(17.4f, 18f)
    private val bigText = textPaint(32f, 32f)
    private val subText = textPaint(8.9f, 14f).apply { letterSpacing = 0.29f; fontVariationSettings = "'wght' 600, 'opsz' 14" }
    private val padSymStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val barText = textPaint(16.5f, 16.5f)
    private fun faPaint(sizePt: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = vazir; textAlign = Paint.Align.CENTER; textSize = sizePt
    }
    private val faKeyText = faPaint(FA_GLYPH)
    private val faFnText = faPaint(FA_FN_GLYPH)
    private val faBigText = faPaint(FA_CALLOUT_GLYPH)
    private val faBarText = faPaint(FA_BAR_GLYPH)
    private val faLabel = faPaint(FA_LABEL_GLYPH)

    /**
     * true: Persian text in the phone's own font; false: the bundled Vazirmatn. Every Persian size and baseline below was
     * calibrated with Vazirmatn against the iOS glyph boxes, so the phone's font is brought to the same average ink height
     * ([faK]) and the same average vertical centre ([faShift], in em of the nominal size) – whatever font that is on this phone.
     */
    var faSystemFont = true
        private set
    private var faK = 1f
    private var faShift = 0f
    private fun faSz(nominal: Float) = nominal * faK
    private fun faLift(nominal: Float) = nominal * faShift

    fun setPersianFont(system: Boolean) {
        if (system == faSystemFont) return
        faSystemFont = system
        applyFaFont()
        if (width > 0) rebuild()
        invalidate()
    }

    private fun applyFaFont() {
        val face = if (faSystemFont) Typeface.DEFAULT else vazir
        val loc = if (faSystemFont) Locale.forLanguageTag("fa") else Locale.getDefault()
        for (p in arrayOf(faKeyText, faFnText, faBigText, faBarText, faLabel)) { p.typeface = face; p.textLocale = loc }
        if (!faSystemFont) { faK = 1f; faShift = 0f; return }
        val ref = "ضصثقفغعهخحجچشسیبلاتنمکگظطژزرذدپو"
        // mean ink width, height and vertical centre (relative to the baseline) of the 33 letters at a reference size
        fun stats(tf: Typeface, l: Locale): FloatArray {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 100f; textLocale = l }
            val r = Rect()
            var w = 0f
            var h = 0f
            var c = 0f
            for (ch in ref) {
                p.getTextBounds(ch.toString(), 0, 1, r)
                w += r.width(); h += r.height(); c += (r.top + r.bottom) / 2f
            }
            return floatArrayOf(w / ref.length, h / ref.length, c / ref.length)
        }
        val v = stats(vazir, Locale.getDefault())
        val f = stats(face, loc)
        // one size factor for both directions (the geometric mean of the width and the height ratio), so neither the letters'
        // width nor their height is off by much; then the vertical centres are lined up
        faK = Math.sqrt(((v[0] / f[0]) * (v[1] / f[1])).toDouble()).toFloat().coerceIn(0.5f, 2f)
        faShift = (v[2] - faK * f[2]) / 100f
    }
    init { applyFaFont() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val SRC_MODE = PorterDuffXfermode(PorterDuff.Mode.SRC)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val path = Path()

    // ---- suggestion bar -------------------------------------------------------------------------------------------
    private val slots = arrayOf(SlotLabel(), SlotLabel(), SlotLabel())
    private var pillSlot = -1
    private var pillAlpha = 0f
    private var pillAnim: ValueAnimator? = null
    private var barPressed = -1
    private val barHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // ---- interaction ----------------------------------------------------------------------------------------------
    private class Ptr(val id: Int) {
        /** pressed on the voice bar */
        var voiceBar = false
        var key: Key? = null
        var barSlot = -1
        var padOffer = false
        var down = 0L
        var downX = 0f
        var downY = 0f
        /** the key under the finger, which [key] is not when a likelier neighbour was chosen; and the choice, for learning */
        var hit: Key? = null
        var tap: SmartKeys.Tap? = null
        var accent = false
        var accentMoved = false
        var trackpad = false
        var lastX = 0f
        var lastY = 0f
        var repeats = 0
        var lp: Runnable? = null
        var rep: Runnable? = null
    }

    private val ptrs = SparseArray<Ptr>()
    private var pressedKeys = HashSet<Key>()
    private var calloutKey: Key? = null
    private var calloutPtr: Ptr? = null
    private var accentKey: Key? = null
    private var accentItems: List<String> = emptyList()
    private var accentSel = 0
    private var accentRect = RectF()
    private var accentFirstCenter = 0f
    private var accentPitch = 37.33f
    private var accentInserts: List<String>? = null
    private var accentPadLeft = ACC_PAD_X
    private var accentCellW = 0f
    private var accentFa = false
    private var accentKeyH = 41.33f
    private var accentStemL = 0f
    private var accentStemR = 0f
    private var trackpadOn = false
    private var trackAlpha = 1f
    private var trackAnim: ValueAnimator? = null
    private var lastShiftTap = 0L

    // ---- public API ------------------------------------------------------------------------------------------------
    fun configure(variant: Variant, ret: ReturnKind) {
        if (variant == this.variant && ret == returnKind) return
        this.variant = variant
        this.returnKind = ret
        if (variant == Variant.NUMBER_PAD || variant == Variant.PHONE_PAD || variant == Variant.DECIMAL_PAD) {
            page = Page.ALPHA
            panel.reset(); clips.reset(); menu.close()
            mode = Mode.LETTERS
        }
        rebuild(); requestLayout(); invalidate()
    }

    // ---- emoji keyboard ---------------------------------------------------------------------------------------------
    /** Shows the emoji keyboard in place of the letters. */
    fun showEmoji() {
        if (layout.isPad) return
        resetTouches()
        panel.open()
        mode = Mode.EMOJI
        rebuild(); requestLayout(); invalidate()
    }

    /** Shows the clipboard history in place of the letters. */
    fun showClipboard(store: ClipboardStore) {
        if (layout.isPad) return
        resetTouches()
        clips.store = store
        clips.open()
        mode = Mode.CLIPBOARD
        rebuild(); requestLayout(); invalidate()
    }

    /** Shows the strip of [t] above the letters (null: takes it away). */
    fun setTranslator(t: Translator?) {
        resetTouches()
        translateBar.translator = t
        rebuild(); requestLayout(); invalidate()
    }

    /** the clipboard history has changed */
    fun clipboardChanged() { if (mode == Mode.CLIPBOARD) clips.changed() }

    /** a paint for the texts of the menu and the clipboard, in the typeface that suits [text] */
    internal fun uiPaint(text: String, sizePt: Float, color: Int): TextPaint {
        val fa = SlotLabel.isArabic(text)
        return TextPaint(if (fa) faBarText else barText).apply {
            textAlign = Paint.Align.LEFT
            textSize = if (fa) faSz(sizePt * s) else sizePt * s
            this.color = color
        }
    }

    /** Back to the letter keys (does nothing if they are showing). */
    fun showLetters() {
        if (mode == Mode.LETTERS) return
        resetTouches()
        mode = Mode.LETTERS
        page = Page.ALPHA
        rebuild(); requestLayout(); invalidate()
        listener?.onPageChanged(Page.ALPHA)
    }

    internal fun openEmojiSearch() {
        resetTouches()
        panel.startSearch()
        mode = Mode.SEARCH
        page = Page.ALPHA
        shift = Shift.OFF
        rebuild(); requestLayout(); invalidate()
    }

    /** the open skin-tone panel in view pixels, or null: it has to stay touchable where it reaches above the keyboard */
    fun popoverBounds(): RectF? = if (emojiMode) panel.popoverBounds() else null

    internal fun popoverChanged() { requestLayout(); invalidate() }

    /** a Persian key label centred on ([cx], [cy]) pixels, in the current Persian typeface */
    internal fun drawPersianLabel(c: Canvas, text: String, cx: Float, cy: Float, sizePt: Float, color: Int) {
        faFnText.color = color
        faFnText.textSize = faSz(sizePt * s)
        val r = Rect()
        faFnText.getTextBounds(text, 0, text.length, r)
        c.drawText(text, cx, cy - (r.top + r.bottom) / 2f, faFnText)
        faFnText.textSize = faSz(FA_FN_GLYPH * s)
    }

    /** Switches the typing language; [multi] = more than one language is enabled (globe key + emoji key in the row). */
    fun setLanguage(l: Lang, multi: Boolean) {
        if (l == lang && multi == multiLang) return
        lang = l
        multiLang = multi
        page = Page.ALPHA
        // the globe of the emoji keyboard leads to the next language's letters; a search carries on in the new language
        if (mode == Mode.EMOJI || mode == Mode.CLIPBOARD) { panel.reset(); clips.reset(); mode = Mode.LETTERS }
        menu.close()
        pressedKeys.clear(); calloutKey = null; accentKey = null
        val now = SystemClock.uptimeMillis()
        for (sl in slots) sl.setText("", now, SlotLabel.Mode.TYPE, barText)
        pillSlot = -1; pillAlpha = 0f; pillAnim?.cancel()
        rebuild(); requestLayout(); invalidate()
    }

    fun setPage(p: Page) {
        if (p == page) return
        page = p
        rebuild(); invalidate()
    }

    fun setVoice(v: Voice) {
        if (v == voice) return
        if (voice == Voice.OFF) voiceFrameAt = SystemClock.uptimeMillis()
        voice = v
        if (v == Voice.OFF) { voiceTarget = 0f; voiceLevel = 0f }
        barPressed = -1
        invalidate()
    }

    /** the microphone's loudness, 0..1 */
    fun setVoiceLevel(level: Float) {
        voiceTarget = level
        // while the model loads the processor is its own; and a meter that does not move is not redrawn
        if (voice == Voice.LISTENING && abs(level - voiceLevel) > VOICE_STILL) invalidate()
    }

    fun setShift(v: Shift) {
        // the search field is not the app's text: no auto-capitalisation from there
        if (v == shift || mode == Mode.SEARCH) return
        shift = v
        invalidate()
    }

    /** Candidate texts for the three slots ("" = empty); [pill] marks the autocorrect candidate (-1 for none). */
    fun setBar(texts: Array<String>, pillLogical: Int, mode: SlotLabel.Mode) {
        refreshAnimationScale()
        val now = SystemClock.uptimeMillis()
        val pill = if (pillLogical >= 0) vis(pillLogical) else -1
        for (i in 0 until 3) slots[vis(i)].setText(texts.getOrElse(i) { "" }, now, mode, barPaintScaled(texts.getOrElse(i) { "" }))
        if (pill != pillSlot) {
            val from = pillAlpha
            val oldSlot = pillSlot
            pillAnim?.cancel()
            if (pill < 0) {
                pillAnim = ValueAnimator.ofFloat(from, 0f).apply {
                    duration = 120
                    addUpdateListener { pillAlpha = it.animatedValue as Float; invalidate() }
                    start()
                }
                // keep the slot index until the fade finishes
                postDelayed({ if (pillAlpha <= 0.01f && pillSlot == oldSlot) pillSlot = -1 }, 140)
            } else {
                pillSlot = pill
                pillAnim = ValueAnimator.ofFloat(if (oldSlot == pill) from else 0f, 1f).apply {
                    duration = 140
                    addUpdateListener { pillAlpha = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
        }
        invalidate()
    }

    /** logical suggestion slot (0 = the typed word) ↔ visual position; right-to-left languages mirror the bar */
    private fun vis(i: Int) = if (lang.rtl) 2 - i else i

    fun clearBar() {
        val now = SystemClock.uptimeMillis()
        for (sl in slots) sl.setText("", now, SlotLabel.Mode.TYPE, barPaintScaled(""))
        invalidate()
    }

    // ---- geometry -------------------------------------------------------------------------------------------------
    /** the keyboard is clearly wider than the screen's short side */
    private fun isLandscape(wPx: Int): Boolean {
        val dm = resources.displayMetrics
        return wPx > min(dm.widthPixels, dm.heightPixels) * 1.15f
    }

    private fun computeScale(wPx: Int): Float {
        val dm = resources.displayMetrics
        val widthDp = wPx / dm.density
        val heightDp = max(dm.widthPixels, dm.heightPixels) / dm.density
        val shortDp = min(dm.widthPixels, dm.heightPixels) / dm.density
        var sdp = widthDp / Layouts.REF_WIDTH
        sdp = min(sdp, 1.12f)
        if (isLandscape(wPx)) sdp = min(sdp, 0.5f * shortDp / 352f)
        if (widthDp > 600f) sdp = min(sdp, 1.12f)
        sdp = max(sdp, 0.7f)
        @Suppress("UNUSED_VARIABLE") val unused = heightDp
        return sdp * dm.density
    }

    private fun rebuild() {
        if (width == 0 && measuredWidth == 0) return
        val w = if (width > 0) width else measuredWidth
        s = computeScale(w)
        designW = w / s
        layout = if (mode == Mode.SEARCH) {
            Layouts.build(page, Variant.DEFAULT, ReturnKind.DONE, designW, lang, multiLang, search = true)
        } else {
            Layouts.build(page, variant, returnKind, designW, lang, multiLang)
        }
        findLetterKeys()
        smartKeys?.landscape = isLandscape(w)
        // in landscape the emoji keyboard is no taller than the letters
        val compact = isLandscape(w)
        shiftPt = when {
            mode == Mode.SEARCH || mode == Mode.EMOJI && !compact -> EmojiPanel.EXTRA_TOP
            stripOn -> TranslateBar.HEIGHT
            padStrip && layout.isPad -> PAD_STRIP
            else -> 0f
        }
        // the emoji keyboard's skin-tone panels can reach far above it, as far as the screen allows
        var head = HEADROOM_PT * s
        if (emojiMode) {
            val room = resources.displayMetrics.heightPixels * 0.9f - frameHeightPx()
            head = max(head, min(HEADROOM_EMOJI_PT * s, room))
        }
        headroomPx = head.toInt()
        originPx = headroomPx + shiftPt * s
        panel.setGeometry(s, headroomPx.toFloat(), designW, compact)
        translateBar.setGeometry(s, headroomPx.toFloat(), designW)
        clips.setGeometry(s, headroomPx.toFloat(), designW, rowsEndPt() + 2f)
        menu.setGeometry(s, originPx, rowsEndPt() + 2f)   // it ends where the dock's touch zones begin
        keyPaths = Array(layout.keys.size) { i ->
            val k = layout.keys[i]
            val p = Path()
            val r = if (layout.hasBar) 7.83f else 8.5f
            Smooth.addRect(p, k.x * s, originPx + k.y * s, k.right * s, originPx + k.bottom * s, r * s, 0.6f)
            p
        }
        keyText.textSize = 21.08f * s
        fnText.textSize = 17.4f * s
        bigText.textSize = 32f * s
        subText.textSize = 8.9f * s
        barText.textSize = 16.5f * s
        faKeyText.textSize = faSz(FA_GLYPH * s)
        faFnText.textSize = faSz(FA_FN_GLYPH * s)
        faBigText.textSize = faSz(FA_CALLOUT_GLYPH * s)
        faBarText.textSize = faSz(FA_BAR_GLYPH * s)
        faLabel.textSize = faSz(FA_LABEL_GLYPH * s)
        val now = SystemClock.uptimeMillis()
        for (sl in slots) sl.relayout(now, if (SlotLabel.isArabic(sl.text)) faBarText else barText)
    }

    private fun rowsEndPt() = if (layout.hasBar) 257f else 234.667f
    private fun bottomZonePt() = layout.frameHeight - rowsEndPt()

    private fun frameHeightPx(): Float {
        val zone = max(bottomZonePt() * s, navInsetPx + 40f * s)
        return (rowsEndPt() + shiftPt) * s + zone
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        s = computeScale(w)
        designW = w / s
        // rebuild requires width; set measuredWidth first
        setMeasuredDimension(w, 0)
        rebuild()
        val h = headroomPx + frameHeightPx().toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val nav: Int
        if (Build.VERSION.SDK_INT >= 30) {
            nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            nav = insets.systemWindowInsetBottom
        }
        var radius = 0f
        if (Build.VERSION.SDK_INT >= 31) {
            val bl = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)
            val br = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)
            radius = max(bl?.radius ?: 0, br?.radius ?: 0).toFloat()
        }
        if (nav.toFloat() != navInsetPx || radius != bottomRadiusPx) {
            navInsetPx = nav.toFloat()
            bottomRadiusPx = radius
            requestLayout()
            invalidate()
        }
        return insets
    }

    private fun fx(x: Float) = x * s
    private fun fy(y: Float) = originPx + y * s

    /** the paint a bar slot is drawn (and measured) with: Arabic-script text gets the Persian typeface */
    private fun barPaintScaled(text: String = ""): Paint {
        if (SlotLabel.isArabic(text)) { faBarText.textSize = faSz(FA_BAR_GLYPH * s); return faBarText }
        barText.textSize = 16.5f * s
        return barText
    }

    // ---- drawing ---------------------------------------------------------------------------------------------------
    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val t = theme
        drawContainer(c, t)
        var animating = false
        when (mode) {
            Mode.LETTERS -> {
                if (voice == Voice.LISTENING) stepVoiceLevel(now)
                if (stripOn) translateBar.draw(c, t)
                if (padStrip && layout.isPad) drawPadOffer(c, t)
                if (layout.hasBar) if (voice != Voice.OFF) drawVoiceBar(c, t, now) else drawBar(c, t, now)
                drawKeys(c, t)
                drawBottomIcons(c, t)
                drawOverlays(c, t)
                for (sl in slots) if (sl.isAnimating(now)) animating = true
                // the meter moves while the voice does, at 30 frames a second: every frame also re-blurs the glass
                if (voice == Voice.LISTENING && abs(voiceTarget - voiceLevel) > VOICE_STILL) postInvalidateDelayed(VOICE_FRAME_MS)
            }
            Mode.EMOJI -> {
                animating = panel.draw(c, t, now)
                drawBottomIcons(c, t)
                panel.drawPopover(c, t)
            }
            Mode.SEARCH -> {
                drawKeys(c, t)
                drawBottomIcons(c, t)
                animating = panel.drawSearch(c, t, now)
                drawOverlays(c, t)
                panel.drawPopover(c, t)
            }
            Mode.CLIPBOARD -> {
                animating = clips.draw(c, t, glassOf(t))
                drawBottomIcons(c, t)
            }
        }
        if (menu.open) { containerPath(); menu.draw(c, t, path) }
        if (animating) postInvalidateOnAnimation()
    }

    /** puts the keyboard's outline into [path] */
    private fun containerPath() {
        path.reset()
        val rb = if (bottomRadiusPx > 0f) bottomRadiusPx else 0f
        Smooth.addRect(path, 0f, headroomPx.toFloat(), width.toFloat(), height.toFloat(), 27f * s, 27f * s, rb, rb, 0.8f)
    }

    private fun drawContainer(c: Canvas, t: Theme) {
        val top = headroomPx.toFloat()
        val bottom = height.toFloat()
        val u = s / 3f   // one pixel of the 3 px/pt reference rendering
        containerPath()
        val g = glassOf(t)
        fill.shader = null
        fill.color = g?.container ?: t.background
        c.drawPath(path, fill)
        c.save()
        c.clipPath(path)
        // the lit top edge: three measured pixel rows, then the body colour (with glass: translucent rows that fade out)
        val span = 3f * u
        val last = if (g != null) g.edge[2] and 0x00FFFFFF else t.background
        fill.color = Color.BLACK   // a shader's colours are scaled by the paint's alpha: it must be opaque here
        fill.shader = LinearGradient(
            0f, top, 0f, top + span,
            if (g != null) intArrayOf(g.edge[0], g.edge[0], g.edge[1], g.edge[2], last)
            else intArrayOf(t.edge[0], t.edge[0], t.edge[1], t.edge[2], t.background),
            floatArrayOf(0f, 0.5f / 3f, 1.5f / 3f, 2.5f / 3f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, top, width.toFloat(), top + span, fill)
        fill.shader = null
        // faint inner glow along the sides (light theme only)
        if (t.sideGlow[0] > 0f) {
            c.clipRect(0f, top + span, width.toFloat(), bottom - span)
            val a1 = t.sideGlow[1]
            val a0 = 1f - (1f - t.sideGlow[0]) / (1f - a1)
            line.shader = null
            line.color = Color.WHITE
            line.strokeWidth = 4f * u
            line.alpha = (a1 * 255).toInt()
            c.drawPath(path, line)
            line.strokeWidth = 2f * u
            line.alpha = (a0 * 255).toInt()
            c.drawPath(path, line)
            line.alpha = 255
        }
        c.restore()
    }

    private fun drawBar(c: Canvas, t: Theme, now: Long) {
        val top = originPx
        val w = width.toFloat()
        // pill (autocorrect candidate) and pressed highlight
        val g = glassOf(t)
        val pillColor = g?.pill ?: t.suggestionPill
        if (pillSlot >= 0 && pillAlpha > 0.003f) drawPill(c, pillSlot, pillColor, pillAlpha)
        if (barPressed >= 0) drawPill(c, barPressed, pillColor, 1f)
        // separators
        fill.color = g?.separator ?: t.separator
        val sepW = max(1f, s)
        for (k in 1..2) {
            val x = w * k / 3f - 0.5f * s
            c.drawRect(x - sepW / 2f, top + SEP_TOP * s, x + sepW / 2f, top + (SEP_TOP + SEP_H) * s, fill)
        }
        val base = top + BAR_BASE * s
        barText.textSize = 16.5f * s
        faBarText.textSize = faSz(FA_BAR_GLYPH * s)
        for (i in 0 until 3) {
            val primary = (i == pillSlot)
            val col = when {
                barPressed == i -> t.pressedCandidateText
                primary -> t.suggestionPrimary
                else -> t.suggestion
            }
            barText.color = col
            faBarText.color = col
            slots[i].draw(c, w * (2 * i + 1) / 6f, base, barText, base + FA_BAR_DY * s + faLift(FA_BAR_GLYPH * s), faBarText, now, Color255)
        }
    }

    /** the loudness follows fast and falls slowly, as in Rasa's level meter */
    private fun stepVoiceLevel(now: Long) {
        val dt = (now - voiceFrameAt).coerceIn(0L, 100L).toFloat()
        voiceFrameAt = now
        val tau = if (voiceTarget > voiceLevel) 40f else 180f
        voiceLevel += (voiceTarget - voiceLevel) * (1f - exp(-dt / tau))
    }

    /** what the voice bar says, in the language of the keys */
    fun voiceLabel(): String {
        val fa = layout.lang == Lang.FA
        // the digits of the keyboard's language, whatever the phone's is
        val locale = if (fa) FA_LOCALE else java.util.Locale.US
        return when (voice) {
            Voice.OFFER -> resources.getString(if (fa) R.string.voice_offer else R.string.voice_offer_en)
                .format(locale, SpeechModel.source(layout.lang).megabytes)
            Voice.DOWNLOADING -> resources.getString(if (fa) R.string.voice_downloading else R.string.voice_downloading_en)
                .format(locale, voicePercent)
            Voice.PREPARING -> resources.getString(if (fa) R.string.voice_preparing else R.string.voice_preparing_en)
            Voice.FINISHING -> resources.getString(if (fa) R.string.voice_finishing else R.string.voice_finishing_en)
            else -> resources.getString(if (fa) R.string.voice_listening else R.string.voice_listening_en)
        }
    }

    /** in place of the suggestions while dictating: what is going on, and little bars that move with the voice */
    private fun drawVoiceBar(c: Canvas, t: Theme, now: Long) {
        val w = width.toFloat()
        val fa = layout.lang == Lang.FA
        val label = voiceLabel()
        val paint = barPaintScaled(label)
        if (voice == Voice.OFFER || voice == Voice.DOWNLOADING) {
            paint.color = if (voice == Voice.OFFER) t.blue else t.suggestion
            c.drawText(label, w / 2f, originPx + BAR_BASE * s + (if (fa) faLift(FA_BAR_GLYPH * s) else 0f), paint)
            return
        }
        paint.color = t.suggestion
        val textW = paint.measureText(label)
        val barsW = (VOICE_BARS.size * 3f + (VOICE_BARS.size - 1) * 3f) * s
        val gap = 10f * s
        val left = (w - textW - gap - barsW) / 2f
        val cy = originPx + (BAR_BASE - 5.5f) * s
        c.drawText(label, left + textW / 2f, originPx + BAR_BASE * s + (if (fa) faLift(FA_BAR_GLYPH * s) else 0f), paint)
        fill.shader = null
        fill.color = withAlpha(t.blue, if (voice == Voice.LISTENING) 255 else 120)
        var x = left + textW + gap
        for (i in VOICE_BARS.indices) {
            val wave = 0.75f + 0.25f * sin(now / 110f + i * 1.7f)
            val h = (4f + 15f * voiceLevel * VOICE_BARS[i] * wave) * s
            c.drawRoundRect(x, cy - h / 2f, x + 3f * s, cy + h / 2f, 1.5f * s, 1.5f * s, fill)
            x += 6f * s
        }
    }

    /** the dock microphone while dictating: white on a blue disc (tap to finish), with a ring that follows the voice */
    private fun drawVoiceMic(c: Canvas, t: Theme) {
        val cx = fx(designW - 42.7f)
        val cy = fy(294.0f)
        fill.shader = null
        if (voice == Voice.LISTENING) {
            fill.color = withAlpha(t.blue, 56)
            c.drawCircle(cx, cy, (23f + 13f * voiceLevel) * s, fill)
        }
        fill.color = withAlpha(t.blue, if (voice == Voice.LISTENING) 255 else 140)
        c.drawCircle(cx, cy, 23f * s, fill)
        Icons.draw(c, Icon.MIC, cx, cy, s * 0.8f, Color.WHITE, t.blue, true)
    }

    private fun drawPill(c: Canvas, slot: Int, color: Int, alpha: Float) {
        val w = width.toFloat()
        val l = w * slot / 3f
        val r = w * (slot + 1) / 3f
        val top = fy(PILL_TOP)
        val bottom = fy(PILL_TOP + PILL_H)
        fill.color = withAlpha(color, (Color.alpha(color) * alpha).toInt())
        path.reset()
        Smooth.addRect(path, l, top, r, bottom, PILL_H / 2f * s, 0f)
        c.drawPath(path, fill)
    }

    private fun drawKeys(c: Canvas, t: Theme) {
        val keys = layout.keys
        val glyphAlpha = (255 * trackAlpha).toInt()
        val g = glassOf(t)
        for (i in keys.indices) {
            val k = keys[i]
            val pressed = pressedKeys.contains(k) &&
                k.kind != KeyKind.TO_NUMBERS && k.kind != KeyKind.TO_SYMBOLS && k.kind != KeyKind.TO_ALPHA
            when (k.style) {
                KeyStyle.PLAIN -> {
                    if (g != null) { fill.color = if (pressed) g.keyPressed else g.key; fill.xfermode = SRC_MODE }
                    else fill.color = if (pressed) t.keyFillPressed else t.keyFill
                    c.drawPath(keyPaths[i], fill)
                    fill.xfermode = null
                }
                KeyStyle.BLUE -> {
                    fill.color = if (pressed) darker(t.blue) else t.blue
                    c.drawPath(keyPaths[i], fill)
                }
                KeyStyle.BARE -> if (pressed) {
                    if (g != null) { fill.color = g.keyPressed; fill.xfermode = SRC_MODE } else fill.color = t.keyFillPressed
                    c.drawPath(keyPaths[i], fill)
                    fill.xfermode = null
                }
            }
            if (glyphAlpha <= 0) continue
            val glyph = when (k.style) { KeyStyle.BLUE -> t.blueGlyph; else -> t.keyGlyph }
            drawKeyGlyph(c, k, glyph, glyphAlpha, t)
            if (k.kind == KeyKind.SPACE && layout.lang == Lang.FA && multiLang) drawLangLabel(c, k, t, glyphAlpha)
        }
    }

    private fun drawKeyGlyph(c: Canvas, k: Key, color: Int, alpha: Int, t: Theme) {
        val cx = fx(k.cx)
        when {
            k.icon != null || k.kind == KeyKind.SHIFT -> {
                val icon = if (k.kind == KeyKind.SHIFT) when (shift) {
                    Shift.OFF -> Icon.SHIFT
                    Shift.ON -> Icon.SHIFT_FILLED
                    Shift.LOCK -> Icon.CAPSLOCK
                } else k.icon!!
                val dy = when (icon) {
                    Icon.RETURN -> -0.35f
                    Icon.DELETE -> if (layout.lang == Lang.FA) 0.05f else 0.8f
                    Icon.PHONE -> 5.5f
                    Icon.ZWNJ -> 0.5f
                    Icon.EMOJI -> -0.65f
                    Icon.HARAKAT -> -3.2f
                    else -> 0f
                }
                val col = withAlpha(color, alpha)
                val padDelete = layout.isPad && icon == Icon.DELETE
                val scale = (if (padDelete) 1.2f else 1f) * k.fontScale
                val cut = if (k.style == KeyStyle.BLUE) t.blue else t.keyFill
                val mirror = layout.lang.rtl && (icon == Icon.DELETE || icon == Icon.RETURN)
                Icons.draw(c, icon, cx, fy(k.cy + if (padDelete) 0f else dy), s * scale, col, cut, t.dark && icon == Icon.EMOJI, mirror)
            }
            k.functionLabel && k.persian -> {
                faFnText.color = withAlpha(color, alpha)
                val nominal = FA_FN_GLYPH * k.fontScale * s
                faFnText.textSize = faSz(nominal)
                c.drawText(k.label, cx + k.dx * s, fy(k.y + FA_FN_BASE + k.dy) + faLift(nominal), faFnText)
                faFnText.textSize = faSz(FA_FN_GLYPH * s)
            }
            k.functionLabel -> {
                fnText.color = withAlpha(color, alpha)
                val base = fnText.textSize
                fnText.textSize = base * k.fontScale
                c.drawText(k.label, cx, fy(k.y + (if (k.h < 42f) 25.6f else 27.33f) + (if (k.fontScale < 1f) -1.9f else 0f)), fnText)
                fnText.textSize = base
            }
            k.polys != null && !faSystemFont -> {
                fill.color = withAlpha(color, alpha)
                if (k.polyStroke > 0f) {
                    line.color = fill.color
                    line.strokeWidth = k.polyStroke * s
                    line.strokeJoin = Paint.Join.ROUND
                }
                for (q in k.polys) {
                    path.reset()
                    path.moveTo(fx(k.cx + q[0]), fy(k.y + q[1]))
                    var i = 2
                    while (i < q.size) { path.lineTo(fx(k.cx + q[i]), fy(k.y + q[i + 1])); i += 2 }
                    path.close()
                    c.drawPath(path, fill)
                    if (k.polyStroke > 0f) c.drawPath(path, line)
                }
                line.strokeJoin = Paint.Join.MITER
            }
            k.bar != null -> {
                fill.color = withAlpha(color, alpha)
                val b = k.bar
                val l = fx(k.cx + b[0])
                rect.set(l, fy(k.y + b[2]), l + b[1] * s, fy(k.y + b[2] + b[3]))
                c.drawRoundRect(rect, 0.5f * s, 0.5f * s, fill)
            }
            k.kind == KeyKind.CHAR && k.label == "۰" && !faSystemFont -> {
                // iOS draws the Persian zero as a small diamond (4 pt across)
                fill.color = withAlpha(color, alpha)
                val dcx = cx + k.dx * s
                val dcy = fy(k.y + FA_ZERO_CY)
                val r = FA_ZERO_R * s
                path.reset()
                path.moveTo(dcx, dcy - r); path.lineTo(dcx + r, dcy); path.lineTo(dcx, dcy + r); path.lineTo(dcx - r, dcy)
                path.close()
                c.drawPath(path, fill)
            }
            k.kind == KeyKind.CHAR && (k.persian || (faSystemFont && k.label == "٫")) -> {
                faKeyText.color = withAlpha(color, alpha)
                // the per-glyph corrections were measured for Vazirmatn: the phone's font is drawn as it comes
                val own = faSystemFont
                val nominal = FA_GLYPH * (if (own) 1f else k.fontScale) * s
                faKeyText.textSize = faSz(nominal)
                c.drawText(
                    k.label.let { if (k.label == "ً") "◌ً" else it }, cx + (if (own) 0f else k.dx) * s,
                    fy(k.y + FA_BASE + (if (own) 0f else k.dy)) + faLift(nominal), faKeyText,
                )
                faKeyText.textSize = faSz(FA_GLYPH * s)
            }
            k.kind == KeyKind.CHAR -> {
                keyText.color = withAlpha(color, alpha)
                val label = displayLabel(k)
                val sz = 21.08f * k.fontScale * s
                keyText.textSize = sz
                // SF draws the straight quotes as slanted, tapered strokes
                val quote = k.label == "\"" || k.label == "'"
                if (quote) { keyText.textSkewX = -0.2f; keyText.textScaleX = 1.12f }
                c.drawText(k.glyph ?: label, (if (quote) cx - 2.67f * s else cx) + k.dx * s, fy(k.y + 28f + k.dy), keyText)
                if (quote) { keyText.textSkewX = 0f; keyText.textScaleX = 1f }
                keyText.textSize = 21.08f * s
            }
            k.kind == KeyKind.PAD -> {
                val col = withAlpha(color, alpha)
                if (k.label == Layouts.PAD_SYMBOLS) {
                    drawPadSymbols(c, k, col)
                } else {
                    keyText.color = col
                    keyText.textSize = 21.08f * k.fontScale * s
                    c.drawText(k.label, cx, fy(k.y + if (k.label == ".") 29.33f else 26.67f), keyText)
                    keyText.textSize = 21.08f * s
                    if (k.sub != null) {
                        subText.color = col
                        c.drawText(k.sub, cx, fy(k.y + 42f), subText)
                    }
                }
            }
        }
    }

    /** The phone pad's "+ * #" key: three plain stroked glyphs (measured shapes: 1.77 pt strokes, flat ends). */
    /** the phone pad's "+ * #" key: glyph shapes measured on iOS 26.5 (the "#" is slanted, the "*" small and raised) */
    private fun drawPadSymbols(c: Canvas, k: Key, color: Int) {
        val st = padSymStroke
        st.color = color
        val kx = k.cx
        val ky = k.cy
        fun seg(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, st)
        // "+"
        var cx = fx(kx - 14.4f)
        var cy = fy(ky - 0.6f)
        var r = 5.75f * s
        st.strokeWidth = 1.97f * s
        seg(cx - r, cy, cx + r, cy); seg(cx, cy - r, cx, cy + r)
        // "*" — six arms: vertical and ±30° from horizontal
        cx = fx(kx + 0.3f)
        cy = fy(ky - 6.4f)
        r = 3.65f * s
        st.strokeWidth = 1.5f * s
        seg(cx, cy - r, cx, cy + r)
        val dx = r * 0.8660254f
        val dy = r * 0.5f
        seg(cx - dx, cy - dy, cx + dx, cy + dy); seg(cx - dx, cy + dy, cx + dx, cy - dy)
        // "#" — vertical bars slanted by 10.5°, horizontal bars level
        val hx = kx + 14.67f
        val hy = ky - 2.23f
        val slope = 0.1856f
        fun xAt(base: Float, y: Float) = base - slope * (y - hy)
        fill.shader = null
        fill.color = color
        val top = hy - 8.08f
        val bot = hy + 8.08f
        val bw = 1.67f / 2f
        for (side in intArrayOf(-1, 1)) {
            val base = hx + side * 2.67f
            path.reset()
            path.moveTo(fx(xAt(base, top) - bw), fy(top)); path.lineTo(fx(xAt(base, top) + bw), fy(top))
            path.lineTo(fx(xAt(base, bot) + bw), fy(bot)); path.lineTo(fx(xAt(base, bot) - bw), fy(bot))
            path.close()
            c.drawPath(path, fill)
        }
        val th = 1.63f / 2f
        for (dyBar in floatArrayOf(-2.93f, 3.07f)) {
            val y = hy + dyBar
            val mid = xAt(hx, y)
            c.drawRect(fx(mid - 6.4f), fy(y - th), fx(mid + 6.4f), fy(y + th), fill)
        }
    }

    /** the small grey language indicator in the lower trailing corner of the space bar (Persian) */
    private fun drawLangLabel(c: Canvas, k: Key, t: Theme, alpha: Int) {
        faLabel.color = withAlpha(t.langLabel, alpha)
        c.drawText("ف", fx(k.right - FA_LABEL_INSET), fy(k.y + FA_LABEL_BASE) + faLift(FA_LABEL_GLYPH * s), faLabel)
    }

    private fun displayLabel(k: Key): String =
        if (shift != Shift.OFF && page == Page.ALPHA && k.label.length == 1 && k.label[0].isLetter()) k.label.uppercase() else k.label

    private fun drawBottomIcons(c: Canvas, t: Theme) {
        if (!layout.hasBar) return
        val a = (255 * trackAlpha).toInt()
        val col = withAlpha(t.keyGlyph, a)
        if (layout.showEmoji && mode == Mode.LETTERS) Icons.draw(c, Icon.EMOJI, fx(42.5f), fy(294.8f), s, col, t.background, t.dark)
        if (layout.showGlobe) Icons.draw(c, Icon.GLOBE, fx(42.5f), fy(295.0f), s, col, t.background, t.dark)
        // iOS 26.5 fills the dark-theme microphone only beside the single-language emoji button, not beside the globe
        if (layout.showMic) {
            if (voice >= Voice.PREPARING && mode == Mode.LETTERS) drawVoiceMic(c, t)
            else Icons.draw(c, Icon.MIC, fx(designW - 42.7f), fy(294.0f), s, col, t.background, t.dark && !multiLang)
        }
    }

    private fun drawOverlays(c: Canvas, t: Theme) {
        val ck = calloutKey
        if (ck != null && accentKey == null) drawCallout(c, t, ck)
        if (accentKey != null) drawAccent(c, t)
    }

    // ---- key callout (balloon merging into the pressed key) ---------------------------------------------------------
    /** half-width of the head at the given depth below its top edge (squircle-like corners), pt */
    private fun headCorner(d: Float, fa: Boolean): Float = if (fa) interp(FA_TOP_D, FA_TOP_HW, d) else interp(TOP_D, TOP_HW, d)

    /** 1 above the neck, 0 in the shaft, pt coordinates relative to the key top */
    private fun neck(y: Float, fa: Boolean): Float = if (fa) interp(FA_NECK_Y, FA_NECK_F, y) else interp(NECK_Y, NECK_F, y)

    private fun buildCallout(k: Key): RectF {
        val kl = k.x
        val kr = k.right
        val fa = layout.lang == Lang.FA
        val headW = if (fa) k.w + CALLOUT_HEAD_EXTRA else CALLOUT_HEAD_W
        val headWc = headW - (CALLOUT_HEAD_W - CALLOUT_HEAD_W_CLAMPED)
        var hl = k.cx - headW / 2f
        var hr = k.cx + headW / 2f
        val minL = 6.667f
        val maxR = designW - 6.333f
        if (hl < minL) { hl = minL; hr = hl + headWc }
        if (hr > maxR) { hr = maxR; hl = hr - headWc }
        val hcx = (hl + hr) / 2f
        val half = (hr - hl) / 2f
        val h = k.h
        val kRad = 7.83f
        val step = 0.5f
        val n = ((h - CALLOUT_TOP) / step).toInt()
        val ys = FloatArray(n + 1) { if (it == n) h else CALLOUT_TOP + it * step }
        val lx = FloatArray(ys.size)
        val rx = FloatArray(ys.size)
        for (i in ys.indices) {
            val y = ys[i]
            val d = y - CALLOUT_TOP
            var l: Float
            var r: Float
            if (d < (if (fa) FA_TOP_D else TOP_D).last()) {
                val hw = headCorner(d, fa) * half / (if (fa) FA_TOP_HW.last() else 29f)
                l = hcx - hw; r = hcx + hw
            } else if (y < (if (fa) FA_NECK_Y else NECK_Y)[0]) {
                l = hl; r = hr
            } else {
                val f = neck(y, fa)
                l = kl + (hl - kl) * f
                r = kr + (hr - kr) * f
            }
            if (y > h - kRad) {   // rounded bottom corners of the key-shaped shaft
                val dy = y - (h - kRad)
                val inset = kRad - kotlin.math.sqrt(max(0f, kRad * kRad - dy * dy))
                l += inset; r -= inset
            }
            lx[i] = l; rx[i] = r
        }
        val ky = fy(k.y)
        path.reset()
        path.moveTo(fx(lx[0]), ky + ys[0] * s)
        for (i in 1 until ys.size) path.lineTo(fx(lx[i]), ky + ys[i] * s)
        for (i in ys.size - 1 downTo 0) path.lineTo(fx(rx[i]), ky + ys[i] * s)
        path.close()
        return RectF(fx(hl), ky + CALLOUT_TOP * s, fx(hr), ky + (CALLOUT_TOP + CALLOUT_HEAD_H) * s)
    }

    private fun drawCallout(c: Canvas, t: Theme, k: Key) {
        val head = buildCallout(k)
        val ky = fy(k.y)
        fillPopup(
            c, if (layout.lang == Lang.FA) t.calloutLevelsFa else t.calloutLevels,
            ky + CALLOUT_GRAD_Y[0] * s, ky + CALLOUT_GRAD_Y.last() * s, gradStops(CALLOUT_GRAD_Y),
        )
        if (k.persian) {
            faBigText.color = t.calloutGlyph
            faBigText.textSize = faSz(FA_CALLOUT_GLYPH * s)
            c.drawText(k.label, head.centerX(), ky + (CALLOUT_BASE + FA_CALLOUT_DY) * s + faLift(FA_CALLOUT_GLYPH * s), faBigText)
            return
        }
        bigText.color = t.calloutGlyph
        bigText.textSize = CALLOUT_GLYPH * s
        c.drawText(displayLabel(k), head.centerX(), ky + CALLOUT_BASE * s, bigText)
    }

    private fun drawAccent(c: Canvas, t: Theme) {
        val items = accentItems
        val rr = accentRect
        val fa = accentFa
        path.reset()
        if (fa) buildFaShape(path, rr) else Smooth.addRect(path, rr.left, rr.top, rr.right, rr.bottom, ACC_R * s, 0f)
        // the gradient spans the panel's own height (the Persian panel is shorter)
        val gradH = (rr.bottom - rr.top) / s
        val gscale = gradH / PANEL_GRAD_Y.last()
        fillPopup(
            c, if (fa) t.panelLevelsFa else t.panelLevels,
            rr.top, rr.top + PANEL_GRAD_Y.last() * gscale * s, gradStops(PANEL_GRAD_Y),
        )
        val n = items.size
        val padY = if (fa) FA_ACC_PAD_Y else ACC_PAD_Y
        val cellH = if (fa) FA_ACC_CELL_H else ACC_CELL_H
        val cellR = if (fa) FA_ACC_CELL_R else ACC_CELL_R
        for (i in 0 until n) {
            val cellL = rr.left + (accentPadLeft + i * accentPitch) * s
            val cellW = (if (accentCellW > 0f) accentCellW else accentPitch) * s
            val cxx = cellL + cellW / 2f
            val cellT = rr.top + padY * s
            val selected = i == accentSel
            if (selected) {
                fill.color = if (fa) t.accentCellFa else t.accentCell
                path.reset()
                Smooth.addRect(path, cellL, cellT, cellL + cellW, cellT + cellH * s, cellR * s, if (fa) 0.6f else 0f)
                c.drawPath(path, fill)
            }
            val txt = if (shift != Shift.OFF && items[i].length == 1) items[i].uppercase() else items[i]
            val col = if (selected) Color.WHITE else t.accentCellText
            if (fa && txt.any { it.code >= 0x0600 }) {
                faBigText.color = col
                faBigText.textSize = faSz(FA_ACC_GLYPH * s)
                c.drawText(if (txt.length == 1 && txt[0].code in 0x064B..0x065F || txt == "ٰ" || txt == "ٓ") "◌$txt" else txt, cxx, rr.top + FA_ACC_BASE * s + faLift(FA_ACC_GLYPH * s), faBigText)
            } else {
                bigText.color = col
                bigText.textSize = (if (fa) FA_ACC_LATIN_GLYPH else ACC_GLYPH) * s
                c.drawText(txt, cxx, rr.top + (if (fa) FA_ACC_BASE else ACC_BASE) * s, bigText)
            }
        }
    }

    /**
     * Persian panels (iOS 26.5) keep the pressed key and join it to the panel with a stem: the key takes the panel's
     * colour, its far side flares into the panel's lower edge with a concave fillet, and its near side (the panel ends
     * 13 pt past the key) flows from the panel's rounded corner into the key in one S-shaped curve. All of it is one
     * outline, built here in a frame where the near side is on the right and mirrored when it is on the left.
     */
    private fun buildFaShape(into: Path, rr: RectF) {
        val l = rr.left
        val r = rr.right
        val t = rr.top
        val b = rr.bottom
        val sl = accentStemL
        val sr = accentStemR
        val nearRight = (r - sr) <= (sl - l)
        fun X(x: Float) = if (nearRight) x else l + r - x
        val s1 = if (nearRight) sl else l + r - sr      // stem edge on the far side (left in the working frame)
        val s2 = if (nearRight) sr else l + r - sl      // stem edge on the near side (right in the working frame)
        val rp = FA_ACC_R * s
        val kr = 7.83f * s
        val rf = FA_ACC_FILLET_FAR * s
        val keyBottom = b + (FA_ACC_GAP + accentKeyH) * s
        var started = false
        fun pt(x: Float, y: Float) {
            if (!started) { into.moveTo(X(x), y); started = true } else into.lineTo(X(x), y)
        }
        fun arc(cx: Float, cy: Float, rad: Float, a0: Float, a1: Float) {
            val n = max(3, (abs(a1 - a0) / 6f).toInt())
            for (k in 0..n) {
                val a = Math.toRadians((a0 + (a1 - a0) * k / n).toDouble())
                pt(cx + rad * kotlin.math.cos(a).toFloat(), cy + rad * kotlin.math.sin(a).toFloat())
            }
        }
        // top edge and corners
        arc(l + rp, t + rp, rp, 180f, 270f)
        arc(r - rp, t + rp, rp, 270f, 360f)
        // right edge, then the near-side profile down to the stem
        val d = (r - s2) / s
        val kk = d / FA_PROFILE_PAD
        pt(r, b + FA_PROFILE_DY[0] * s)
        var dy = FA_PROFILE_DY[0]
        while (dy < FA_PROFILE_DY.last()) {
            pt(s2 + interp(FA_PROFILE_DY, FA_PROFILE_U, dy) * kk * s, b + dy * s)
            dy += 0.5f
        }
        pt(s2, b + FA_PROFILE_DY.last() * s)
        // the key: down the stem, round the bottom corners, up the far side
        pt(s2, keyBottom - kr)
        arc(s2 - kr, keyBottom - kr, kr, 0f, 90f)
        arc(s1 + kr, keyBottom - kr, kr, 90f, 180f)
        pt(s1, b + rf)
        // concave fillet into the panel's lower edge, then the lower-left corner
        arc(s1 - rf, b + rf, rf, 0f, -90f)
        arc(l + rp, b - rp, rp, 90f, 180f)
        into.close()
    }

    private fun greys(levels: IntArray) = IntArray(levels.size) { Color.rgb(levels[it], levels[it], levels[it]) }

    /** Fills [path] with the balloon / panel grey ramp – solid with Liquid Glass too: a held key's bubble must not show through. */
    private fun fillPopup(c: Canvas, levels: IntArray, y0: Float, y1: Float, stops: FloatArray) {
        fill.color = Color.BLACK   // a shader's colours are scaled by the paint's alpha: it must be opaque here
        fill.shader = LinearGradient(0f, y0, 0f, y1, greys(levels), stops, Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
    }

    private fun gradStops(ys: FloatArray): FloatArray {
        val span = ys.last() - ys[0]
        return FloatArray(ys.size) { (ys[it] - ys[0]) / span }
    }

    /** monotone cubic interpolation through (xs, ys) — flat outside the table */
    private fun interp(xs: FloatArray, ys: FloatArray, x: Float): Float {
        val n = xs.size
        if (x <= xs[0]) return ys[0]
        if (x >= xs[n - 1]) return ys[n - 1]
        var i = 0
        while (x > xs[i + 1]) i++
        val h = xs[i + 1] - xs[i]
        fun slope(k: Int) = (ys[k + 1] - ys[k]) / (xs[k + 1] - xs[k])
        fun tangent(k: Int): Float {
            if (k == 0) return slope(0)
            if (k == n - 1) return slope(n - 2)
            val a = slope(k - 1); val b = slope(k)
            return if (a * b <= 0f) 0f else 2f * a * b / (a + b)
        }
        val t = (x - xs[i]) / h
        val t2 = t * t; val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * ys[i] + (t3 - 2 * t2 + t) * h * tangent(i) +
            (-2 * t3 + 3 * t2) * ys[i + 1] + (t3 - t2) * h * tangent(i + 1)
    }

    private fun accentMoved(): Boolean = accentMovedFlag

    private var accentMovedFlag = false

    // ---- touch ------------------------------------------------------------------------------------------------------
    private fun hitKey(xPx: Float, yPx: Float): Key? {
        val xp = xPx / s
        val yp = (yPx - originPx) / s
        var best: Key? = null
        var bestD = Float.MAX_VALUE
        for (k in layout.keys) {
            val dx = max(0f, max(k.x - xp, xp - k.right))
            val dy = max(0f, max(k.y - yp, yp - k.bottom))
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = k }
        }
        val tol = 9f
        return if (bestD <= tol * tol) best else null
    }

    private fun barSlotAt(xPx: Float, yPx: Float): Int {
        if (!layout.hasBar) return -1
        val yp = (yPx - originPx) / s
        if (yp < 0f || yp >= Layouts.BAR_H + 4f) return -1
        return (xPx / width * 3f).toInt().coerceIn(0, 2)
    }

    private fun bottomIconAt(xPx: Float, yPx: Float): KeyKind? {
        if (!layout.hasBar) return null
        val yp = (yPx - originPx) / s
        if (yp < rowsEndPt() + 2f) return null
        val xp = xPx / s
        if (layout.showGlobe && xp < 100f) return KeyKind.LANG
        if (layout.showEmoji && mode == Mode.LETTERS && xp < 100f) return KeyKind.EMOJI
        if (layout.showMic && xp > designW - 100f) return KeyKind.MIC
        return null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // flicks of the emoji grid and the clipboard list need the finger's speed
        if (e.actionMasked == MotionEvent.ACTION_DOWN && mode != Mode.LETTERS) {
            tracker?.recycle()
            tracker = VelocityTracker.obtain()
        }
        tracker?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                up(e.getPointerId(i), e.getX(i), e.getY(i), false)
            }
            MotionEvent.ACTION_CANCEL -> {
                val ids = IntArray(ptrs.size()) { ptrs.keyAt(it) }
                for (id in ids) up(id, 0f, 0f, true)
                panel.cancelAll()
                clips.reset()
                translateBar.reset()
                menu.close()
                invalidate()
            }
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            tracker?.recycle()
            tracker = null
        }
        return true
    }

    internal fun feedback(long: Boolean = false) {
        if (hapticsOn) performHapticFeedback(if (long) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
        if (soundOn) playSoundEffect(android.view.SoundEffectConstants.CLICK)
    }

    private fun down(id: Int, x: Float, y: Float) {
        if (menu.open) { menu.down(id, x, y); return }
        if (emojiMode && panel.claims(x, y)) { panel.down(id, x, y); return }
        if (mode == Mode.CLIPBOARD && clips.claims(y)) { clips.down(id, x, y); return }
        if (stripOn && translateBar.claims(y)) { translateBar.down(id, x); return }
        val p = Ptr(id)
        p.down = SystemClock.uptimeMillis(); p.downX = x; p.downY = y; p.lastX = x; p.lastY = y
        ptrs.put(id, p)
        if (mode == Mode.LETTERS && onPadOffer(y)) {
            p.padOffer = true; padPressed = true
            feedback(); invalidate()
            return
        }
        val slot = if (mode == Mode.LETTERS) barSlotAt(x, y) else -1
        if (slot >= 0 && voice != Voice.OFF) {   // the voice bar: a tap on it finishes, like the microphone
            p.voiceBar = true
            return
        }
        if (slot >= 0) {
            if (slots[slot].text.isNotEmpty()) { p.barSlot = slot; barPressed = slot; invalidate() }
            return
        }
        val icon = bottomIconAt(x, y)
        if (icon != null) {
            p.key = Key(icon, "", 0f, 0f, 0f, 0f)
            feedback()
            if (icon == KeyKind.LANG) {
                val r = Runnable { p.lp = null; ptrs.remove(id); feedback(true); menu.show(id, x, y) }
                p.lp = r; postDelayed(r, LONG_PRESS_MS)
            }
            return
        }
        val k0 = (if (mode == Mode.EMOJI || mode == Mode.CLIPBOARD) null else hitKey(x, y)) ?: return
        val k = likelierKey(p, k0, x, y)
        p.hit = k0
        p.key = k
        pressedKeys.add(k)
        feedback()
        when (k.kind) {
            KeyKind.CHAR -> {
                if (layout.hasBar) { calloutKey = k; calloutPtr = p }
                if (k.hasAccents) {
                    val r = Runnable { startAccent(p, k) }
                    p.lp = r; postDelayed(r, LONG_PRESS_MS)
                }
            }
            KeyKind.DELETE -> {
                deleteKey(false, false)
                scheduleRepeat(p)
            }
            KeyKind.PAD -> if (k.hasAccents) {
                if (k.label == Layouts.PAD_SYMBOLS) startAccent(p, k)
                else { val r = Runnable { startAccent(p, k) }; p.lp = r; postDelayed(r, LONG_PRESS_MS) }
            }
            KeyKind.SPACE -> if (mode == Mode.LETTERS) {
                val r = Runnable { startTrackpad(p) }
                p.lp = r; postDelayed(r, TRACKPAD_MS)
            }
            else -> {}
        }
        invalidate()
    }

    /** picks the letter that was meant when the finger is near the edge of two letter keys; see [SmartKeys] */
    var smartKeys: SmartKeys? = null
    private var letterKeys: List<Pair<KeyTarget, Key>> = emptyList()
    private var letterTargets: List<KeyTarget> = emptyList()

    private fun findLetterKeys() {
        val rowStep = Layouts.ROW_TOPS[1] - Layouts.ROW_TOPS[0]
        letterKeys = if (page != Page.ALPHA || layout.isPad) emptyList() else layout.keys.filter {
            it.kind == KeyKind.CHAR && it.label.length == 1 && it.label[0].isLetter()
        }.map { KeyTarget(it.label[0], it.cx, it.cy, it.w + Layouts.G, rowStep) to it }
        letterTargets = letterKeys.map { it.first }
    }

    private val letterMaps = HashMap<String, List<KeyTarget>>()

    /** where the letters of [l]'s layout are on a keyboard as wide as this one, showing or not */
    fun lettersOf(l: Lang): List<KeyTarget> = letterMaps.getOrPut(l.code + designW) {
        val rowStep = Layouts.ROW_TOPS[1] - Layouts.ROW_TOPS[0]
        Layouts.build(Page.ALPHA, Variant.DEFAULT, ReturnKind.DEFAULT, designW, l, true).keys
            .filter { it.kind == KeyKind.CHAR && it.label.length == 1 && it.label[0].isLetter() }
            .map { KeyTarget(it.label[0], it.cx, it.cy, it.w + Layouts.G, rowStep) }
    }

    private fun likelierKey(p: Ptr, hit: Key, x: Float, y: Float): Key {
        val smart = smartKeys ?: return hit
        if (mode != Mode.LETTERS) return hit
        val t = letterKeys.firstOrNull { it.second === hit }?.first ?: return hit
        // two thumbs: the letter before this one is still held down and not in the text yet
        val pending = (0 until ptrs.size()).map { ptrs.valueAt(it) }.filter { it !== p && it.key?.kind == KeyKind.CHAR && !it.accent }
            .sortedBy { it.down }.joinToString("") { it.key!!.text }
        val xp = x / s
        val yp = (y - originPx) / s
        val chosen = smart.pick(t, letterTargets, xp, yp, pending)
        p.tap = SmartKeys.Tap(chosen, xp, yp, letterTargets)
        return if (chosen === t) hit else letterKeys.first { it.first === chosen }.second
    }

    /** the delete key edits the search field while the emoji search is open */
    private fun deleteKey(repeat: Boolean, wordWise: Boolean) {
        if (mode == Mode.SEARCH) panel.backspace() else listener?.onDelete(repeat, wordWise)
    }

    private fun scheduleRepeat(p: Ptr) {
        val r = object : Runnable {
            override fun run() {
                p.repeats++
                deleteKey(true, p.repeats > 14)
                feedbackSoft()
                val next = if (p.repeats > 14) 130L else 75L
                postDelayed(this, next)
            }
        }
        p.rep = r
        postDelayed(r, 420)
    }

    internal fun feedbackSoft() {
        if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** the light click of moving from one choice to the next */
    internal fun tick() {
        if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun move(id: Int, x: Float, y: Float) {
        if (menu.owns(id)) { menu.move(x, y); return }
        if (panel.owns(id)) { panel.move(id, x, y); return }
        if (clips.owns(id)) { clips.move(y); return }
        val p = ptrs.get(id) ?: return
        if (p.accent) {
            updateAccent(p, x)
            return
        }
        if (p.trackpad) {
            val stepX = 11f * resources.displayMetrics.density
            val stepY = 22f * resources.displayMetrics.density
            val dx = ((x - p.lastX) / stepX).toInt()
            val dy = ((y - p.lastY) / stepY).toInt()
            if (dx != 0 || dy != 0) {
                listener?.onCursorMove(dx, dy)
                p.lastX += dx * stepX
                p.lastY += dy * stepY
                if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            return
        }
        if (p.barSlot >= 0) {
            val still = barSlotAt(x, y) == p.barSlot
            val nb = if (still) p.barSlot else -1
            if (nb != barPressed) { barPressed = nb; invalidate() }
            return
        }
        val k = p.key ?: return
        if (k.kind == KeyKind.EMOJI || k.kind == KeyKind.MIC || k.kind == KeyKind.LANG) return
        val nk = hitKey(x, y)
        if (p.tap != null) {
            // the choice between two keys stands while the finger only trembles; a slide goes to the key it leads to
            val slop = SLIDE_PT * s
            if (abs(x - p.downX) < slop && abs(y - p.downY) < slop || nk === k && k === p.hit) return
            p.tap = null
        }
        if (nk !== k) {
            // slide to a neighbouring character key: the callout follows the finger
            pressedKeys.remove(k)
            p.lp?.let { removeCallbacks(it) }; p.lp = null
            if (k.kind == KeyKind.DELETE) { p.rep?.let { removeCallbacks(it) }; p.rep = null }
            if (nk != null && k.kind == KeyKind.CHAR && nk.kind == KeyKind.CHAR) {
                p.key = nk
                pressedKeys.add(nk)
                calloutKey = nk
                feedback()
                if (nk.hasAccents) {
                    val r = Runnable { startAccent(p, nk) }
                    p.lp = r; postDelayed(r, LONG_PRESS_MS)
                }
            } else {
                p.key = null
                if (calloutPtr === p) calloutKey = null
            }
            invalidate()
        }
    }

    private fun up(id: Int, x: Float, y: Float, cancel: Boolean) {
        if (menu.owns(id)) { menu.up(x, y, cancel); return }
        if (panel.owns(id)) { panel.up(id, x, y, cancel, tracker); return }
        if (translateBar.owns(id)) { translateBar.up(x, y, cancel); return }
        if (clips.owns(id)) { clips.up(x, y, cancel, tracker); return }
        val p = ptrs.get(id) ?: return
        ptrs.remove(id)
        p.lp?.let { removeCallbacks(it) }
        p.rep?.let { removeCallbacks(it) }
        if (p.padOffer) {
            padPressed = false
            if (!cancel && onPadOffer(y)) listener?.onSuggestionTap(1)
            invalidate()
            return
        }
        if (p.voiceBar) {
            if (!cancel && voice != Voice.OFF && barSlotAt(x, y) >= 0) listener?.onMic()
            invalidate()
            return
        }
        if (p.barSlot >= 0) {
            val hit = !cancel && barSlotAt(x, y) == p.barSlot
            barPressed = -1
            if (hit) listener?.onSuggestionTap(vis(p.barSlot))
            invalidate()
            return
        }
        val k = p.key
        if (k != null) pressedKeys.remove(k)
        if (calloutPtr === p) { calloutKey = null; calloutPtr = null }
        if (p.accent) {
            val items = accentItems
            val sel = accentSel
            accentKey = null
            accentItems = emptyList()
            val ins = accentInserts
            accentInserts = null
            if (!cancel && sel in items.indices) {
                val item = ins?.getOrNull(sel) ?: items[sel]
                commitChar(if (shift != Shift.OFF && item.length == 1) item.uppercase() else item, k, smart = false)
            }
            invalidate()
            return
        }
        if (p.trackpad) {
            endTrackpad()
            invalidate()
            return
        }
        if (cancel || k == null) { invalidate(); return }
        when (k.kind) {
            KeyKind.CHAR -> commitChar(k.insert ?: displayLabel(k), k, tap = p.tap)
            KeyKind.SPACE -> {
                if (mode == Mode.SEARCH) panel.type(" ") else listener?.onSpace()
                if (page == Page.NUMBERS && layout.hasBar) { setPage(Page.ALPHA); listener?.onPageChanged(Page.ALPHA) }
            }
            KeyKind.RETURN -> if (mode == Mode.SEARCH) showLetters() else listener?.onReturn()
            KeyKind.SHIFT -> {
                if (mode == Mode.LETTERS) smartKeys?.shifted(p.downX / s, (p.downY - originPx) / s)
                val now = SystemClock.uptimeMillis()
                val next = when (shift) {
                    Shift.OFF -> if (now - lastShiftTap < DOUBLE_TAP_MS) Shift.LOCK else Shift.ON
                    Shift.ON -> if (now - lastShiftTap < DOUBLE_TAP_MS) Shift.LOCK else Shift.OFF
                    Shift.LOCK -> Shift.OFF
                }
                lastShiftTap = now
                shift = next
                listener?.onShiftChanged(next)
            }
            KeyKind.TO_NUMBERS -> { setPage(Page.NUMBERS); listener?.onPageChanged(Page.NUMBERS) }
            KeyKind.TO_SYMBOLS -> { setPage(Page.SYMBOLS); listener?.onPageChanged(Page.SYMBOLS) }
            KeyKind.TO_ALPHA -> { setPage(Page.ALPHA); listener?.onPageChanged(Page.ALPHA) }
            KeyKind.EMOJI -> listener?.onEmoji()
            KeyKind.MIC -> listener?.onMic()
            KeyKind.LANG -> listener?.onLanguage()
            KeyKind.PAD -> if (k.label != Layouts.PAD_SYMBOLS) listener?.onText(k.label)
            KeyKind.DELETE -> {}
        }
        invalidate()
    }

    private fun commitChar(text: String, key: Key?, smart: Boolean = true, tap: SmartKeys.Tap? = null) {
        if (mode == Mode.SEARCH) panel.type(text) else listener?.onText(text, smart, tap)
        if (shift == Shift.ON && text.isNotEmpty() && text[0].isLetter()) {
            shift = Shift.OFF
            listener?.onShiftChanged(Shift.OFF)
        }
        // an apostrophe typed on the numbers / symbols page takes you back to the letters (so "don't" can be finished);
        // in Persian so do the two separators (٫ on the numbers page, ٬ on the symbols page) and the diacritics key
        if (key != null && key.kind == KeyKind.CHAR && layout.hasBar && (page == Page.NUMBERS || page == Page.SYMBOLS) &&
            (key.label == "'" || (layout.lang == Lang.FA && (key.label == "٫" || key.label == "٬" || key.icon == Icon.HARAKAT)))
        ) {
            setPage(Page.ALPHA)
            listener?.onPageChanged(Page.ALPHA)
        }
    }

    // ---- accent panel ------------------------------------------------------------------------------------------------
    private fun startAccent(p: Ptr, k: Key) {
        if (ptrs.get(p.id) !== p || p.key !== k) return
        p.lp = null
        val set = k.accent ?: AccentSet(if (k.label == Layouts.PAD_SYMBOLS) k.alts else listOf(k.label) + k.alts, 0)
        val items = set.items
        accentKey = k
        accentItems = items
        accentInserts = set.inserts
        accentSel = set.base
        accentMovedFlag = false
        p.accent = true
        val n = items.size
        val fa = layout.lang == Lang.FA
        accentFa = fa
        if (fa) {
            // Persian: a cell per key position (key width, key pitch), the panel sitting 6 pt above the key; the base
            // cell is exactly above the key and the panel is padded a little more on the side the list runs towards
            val pitch = k.w + FA_ACC_EXTRA
            accentPitch = pitch
            accentCellW = k.w
            val baseLeft = set.base <= (n - 1) / 2
            val padLeft = if (baseLeft) FA_ACC_PAD_BASE else FA_ACC_PAD_FAR
            val padRight = if (baseLeft) FA_ACC_PAD_FAR else FA_ACC_PAD_BASE
            val wpt = padLeft + padRight + (n - 1) * pitch + k.w
            var left = k.x - set.base * pitch - padLeft
            left = left.coerceIn(ACC_MIN_LEFT, max(ACC_MIN_LEFT, ACC_MAX_RIGHT - wpt))
            accentPadLeft = padLeft
            val bottom = fy(k.y - FA_ACC_GAP)
            accentRect.set(fx(left), bottom - FA_ACC_H * s, fx(left + wpt), bottom)
            accentStemL = fx(k.x)
            accentStemR = fx(k.right)
            accentKeyH = k.h
        } else {
            accentCellW = 0f
            accentPadLeft = ACC_PAD_X
            // cells are as wide as the key plus 4 pt; a long list shrinks them to fit the screen
            var pitch = k.w + ACC_CELL_EXTRA
            if (2 * ACC_PAD_X + n * pitch > ACC_MAX_RIGHT - ACC_MIN_LEFT) pitch = (ACC_MAX_RIGHT - ACC_MIN_LEFT - 2 * ACC_PAD_X) / n
            accentPitch = pitch
            val wpt = 2 * ACC_PAD_X + n * pitch
            // the key's own glyph sits right above the key; the panel is kept inside the screen margins
            var left = k.cx - (ACC_PAD_X + (set.base + 0.5f) * pitch)
            left = left.coerceIn(ACC_MIN_LEFT, max(ACC_MIN_LEFT, ACC_MAX_RIGHT - wpt))
            val bottom = fy(k.y - CALLOUT_GAP)
            accentRect.set(fx(left), bottom - ACC_H * s, fx(left + wpt), bottom)
        }
        calloutKey = null
        feedback(true)
        invalidate()
    }

    private fun updateAccent(p: Ptr, x: Float) {
        val items = accentItems
        if (items.isEmpty()) return
        val rr = accentRect
        val rel = (x - rr.left) / s - accentPadLeft + (if (accentCellW > 0f) (accentPitch - accentCellW) / 2f else 0f)
        val idx = kotlin.math.floor(rel / accentPitch).toInt().coerceIn(0, items.size - 1)
        if (idx != accentSel) {
            accentSel = idx
            accentMovedFlag = true
            if (hapticsOn) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
        }
    }

    // ---- space-bar trackpad -------------------------------------------------------------------------------------------
    private fun startTrackpad(p: Ptr) {
        if (ptrs.get(p.id) !== p) return
        p.lp = null
        p.trackpad = true
        trackpadOn = true
        feedback(true)
        trackAnim?.cancel()
        trackAnim = ValueAnimator.ofFloat(trackAlpha, 0f).apply {
            duration = 160
            addUpdateListener { trackAlpha = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun endTrackpad() {
        trackpadOn = false
        trackAnim?.cancel()
        trackAnim = ValueAnimator.ofFloat(trackAlpha, 1f).apply {
            duration = 160
            addUpdateListener { trackAlpha = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or ((((color ushr 24) * a) / 255) shl 24)

    private fun darker(color: Int): Int {
        val r = ((color shr 16) and 0xFF) * 0.84f
        val g = ((color shr 8) and 0xFF) * 0.84f
        val b = (color and 0xFF) * 0.84f
        return 0xFF000000.toInt() or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }

    /** honour the system's animation scale (Developer options / "Remove animations") */
    private fun refreshAnimationScale() {
        SlotLabel.timeScale = try {
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        } catch (_: Exception) { 1f }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pillAnim?.cancel(); trackAnim?.cancel()
        barHandler.removeCallbacksAndMessages(null)
    }

    /** Releases any pressed state (e.g. when the keyboard is hidden mid-touch). */
    fun resetTouches() {
        for (i in 0 until ptrs.size()) {
            val p = ptrs.valueAt(i)
            p.lp?.let { removeCallbacks(it) }
            p.rep?.let { removeCallbacks(it) }
        }
        ptrs.clear(); pressedKeys.clear(); calloutKey = null; calloutPtr = null; accentKey = null
        barPressed = -1; trackAlpha = 1f
        panel.reset(); clips.reset(); translateBar.reset(); menu.close()
        invalidate()
    }

    companion object {
        /** height of the strip above a number pad, points */
        private const val PAD_STRIP = 34f
        const val HEADROOM_PT = 32f
        /** how far a finger may move on a letter key before it counts as sliding to another */
        private const val SLIDE_PT = 7f
        /** room above the emoji keyboard for the tallest skin-tone panel (a couple in the search results) */
        const val HEADROOM_EMOJI_PT = 178f
        private const val Color255 = 255
        private const val BAR_BASE = 31f
        /** relative heights of the voice bar's level meter */
        private val VOICE_BARS = floatArrayOf(0.6f, 1f, 0.8f, 0.5f)
        private const val VOICE_STILL = 0.05f
        private val FA_LOCALE = java.util.Locale.forLanguageTag("fa-IR-u-nu-arabext")
        private const val VOICE_FRAME_MS = 33L
        private const val SEP_TOP = 13.3f
        private const val SEP_H = 23.4f
        private const val PILL_TOP = 6f
        private const val PILL_H = 38f
        private const val CALLOUT_HEAD_W = 58f
        private const val CALLOUT_HEAD_W_CLAMPED = 55.6f
        /** the balloon head is the key's width plus this (measured: 29.7 pt key → 53.5 pt head) */
        private const val CALLOUT_HEAD_EXTRA = 25.8f

        // Persian typography (Vazirmatn), in points, measured against the iOS 26.5 keyboard
        private const val FA_GLYPH = 22.5f
        private const val FA_BASE = 25.7f
        private const val FA_ZERO_CY = 19.33f
        private const val FA_ZERO_R = 2.0f
        private const val FA_FN_GLYPH = 19f
        private const val FA_FN_BASE = 25.4f
        private const val FA_CALLOUT_GLYPH = 39.6f
        private const val FA_CALLOUT_DY = -5.95f
        private const val FA_BAR_GLYPH = 17.5f
        private const val FA_BAR_DY = 0f
        private const val FA_LABEL_GLYPH = 13.5f
        private const val FA_LABEL_INSET = 11.5f
        private const val FA_LABEL_BASE = 35f

        // Persian accent panel
        private const val FA_ACC_EXTRA = 6f
        private const val FA_ACC_PAD_BASE = 13.33f
        private const val FA_ACC_PAD_FAR = 14.5f
        private const val FA_ACC_PAD_Y = 7.33f
        private const val FA_ACC_CELL_H = 38.67f
        private const val FA_ACC_H = 59.33f
        private const val FA_ACC_GAP = 6f
        private const val FA_ACC_R = 10f
        private const val FA_ACC_CELL_R = 7.83f
        private const val FA_ACC_GLYPH = 22.4f
        private const val FA_ACC_LATIN_GLYPH = 19.9f
        private const val FA_ACC_BASE = 32.6f
        private const val FA_ACC_FILLET_FAR = 10f
        /** pad between the key and the panel's end that the near-side profile below was measured with */
        private const val FA_PROFILE_PAD = 13.33f
        /** the near side of a Persian panel: distance past the key's edge (pt) at depths below the panel's lower edge */
        private val FA_PROFILE_DY = floatArrayOf(-12.67f, -10.67f, -8.67f, -6.67f, -4.67f, -2.67f, -0.67f, 1.34f, 3.34f, 5.34f, 7.34f, 9.34f, 11.34f)
        private val FA_PROFILE_U = floatArrayOf(13.33f, 13.33f, 13.0f, 12.67f, 12.33f, 11.0f, 9.33f, 7.0f, 4.67f, 2.67f, 1.33f, 0.33f, 0f)
        /** Persian balloon (iOS 26.5): tighter top corners, and a neck that closes in about 18 pt above the key */
        private val FA_TOP_D = floatArrayOf(0f, 0.33f, 1.03f, 1.63f, 2.33f, 3.33f, 4.33f, 5.33f, 6.33f, 7.33f, 8.33f, 9.33f, 11.67f)
        private val FA_TOP_HW = floatArrayOf(18.0f, 21.0f, 22.0f, 23.33f, 24.33f, 25.33f, 26.0f, 26.67f, 27.0f, 27.33f, 27.5f, 27.67f, 27.67f)
        private val FA_NECK_Y = floatArrayOf(-18f, -16f, -14f, -12f, -10f, -8f, -6f, -4f, -2f, 0.5f)
        private val FA_NECK_F = floatArrayOf(1f, 0.949f, 0.872f, 0.744f, 0.564f, 0.385f, 0.205f, 0.103f, 0.026f, 0f)
        private const val CALLOUT_TOP = -65.5f
        private const val CALLOUT_HEAD_H = 51f
        private const val CALLOUT_BASE = 46.15f - 65.5f + 0f   // glyph baseline relative to the key top (pt)
        private const val CALLOUT_GLYPH = 34.2f
        private const val CALLOUT_GAP = 5.0f
        private val TOP_D = floatArrayOf(0f, 0.67f, 1.67f, 2.67f, 3.67f, 4.67f, 5.67f, 6.67f, 7.67f, 9.67f, 10.67f, 11.67f)
        private val TOP_HW = floatArrayOf(12f, 21.5f, 23.3f, 24.7f, 25.7f, 26.3f, 27.0f, 27.7f, 28.0f, 28.3f, 28.7f, 29.0f)
        private val NECK_Y = floatArrayOf(-14.5f, -12.8f, -10.8f, -8.3f, -5.7f, -3.0f, -0.3f, 2.3f, 5.0f)
        private val NECK_F = floatArrayOf(1f, 0.946f, 0.864f, 0.70f, 0.51f, 0.30f, 0.165f, 0.05f, 0f)
        private val CALLOUT_GRAD_Y = floatArrayOf(-65.5f, -60f, -52f, -44f, -36f, -30f, -24f, -16f, -8f, 0f, 8f, 20f, 32f, 43f)
        private val PANEL_GRAD_Y = floatArrayOf(0f, 6f, 10f, 14f, 18f, 22f, 26f, 30f, 34f, 67.67f)
        private const val ACC_H = 67.67f
        private const val ACC_CELL_EXTRA = 4f
        private const val ACC_MIN_LEFT = 4.67f
        private const val ACC_MAX_RIGHT = 399.67f
        private const val ACC_CELL_H = 47.33f
        private const val ACC_PAD_X = 10.67f
        private const val ACC_PAD_Y = 10.33f
        private const val ACC_R = 19.5f
        private const val ACC_CELL_R = 12f
        private const val ACC_GLYPH = 19.9f
        private const val ACC_BASE = 41.05f
        private const val LONG_PRESS_MS = 530L
        private const val TRACKPAD_MS = 450L
        private const val DOUBLE_TAP_MS = 320L
    }
}
