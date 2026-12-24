package com.therafsh.dboard.ui

import com.therafsh.dboard.PERSIAN_ROWS
import com.therafsh.dboard.Lang

/** Which page of the keyboard is showing. */
enum class Page { ALPHA, NUMBERS, SYMBOLS }

/** Keyboard families (derived from the editor's input type). */
enum class Variant { DEFAULT, EMAIL, URL, TWITTER, WEB_SEARCH, NUMBER_PAD, PHONE_PAD, DECIMAL_PAD }

/** What the return key looks like / does. */
enum class ReturnKind { DEFAULT, GO, SEARCH, SEND, NEXT, DONE, JOIN, ROUTE, CONTINUE, EMERGENCY }

enum class KeyKind {
    CHAR, SHIFT, DELETE, SPACE, RETURN, TO_NUMBERS, TO_ALPHA, TO_SYMBOLS, EMOJI, MIC, PAD, LANG,
}

enum class KeyStyle { PLAIN, BLUE, BARE }

/** A long-press panel: glyphs left to right and the index of the one that is the key's own character. */
class AccentSet(val items: List<String>, val base: Int, val inserts: List<String>? = null)

/** A key. Geometry is in iOS points relative to the keyboard frame's top-left corner. */
class Key(
    val kind: KeyKind,
    val label: String,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val style: KeyStyle = KeyStyle.PLAIN,
    val icon: Icon? = null,
    val sub: String? = null,
    val alts: List<String> = emptyList(),
    /** long-press panel with the glyphs as laid out by iOS (takes precedence over [alts]) */
    val accent: AccentSet? = null,
    /** glyph size relative to the standard letter size */
    val fontScale: Float = 1f,
    /** baseline shift of the glyph in points (positive = down) */
    val dy: Float = 0f,
    /** horizontal shift of the glyph in points (positive = right) */
    val dx: Float = 0f,
    /** drawn instead of [label] (the Persian decimal separator is drawn as a small comma, like iOS does) */
    val glyph: String? = null,
    /** a plain bar drawn instead of text: left edge from the key's centre, width, top and height, all in pt */
    val bar: FloatArray? = null,
    /** small filled polygons drawn instead of text (x,y pairs; x from the key's centre, y from its top, in pt) */
    val polys: List<FloatArray>? = null,
    /** width of a round-joined outline added to [polys] (softens the ends of a stroke-like shape) */
    val polyStroke: Float = 0f,
    /** draw the label as small caps-like function text ("123", "ABC", "#+=") */
    val functionLabel: Boolean = false,
    val repeats: Boolean = false,
    /** text typed by the key when it differs from the label (Persian "(" types ")" so that it reads "(" in RTL text) */
    val insert: String? = null,
    /** no key-preview balloon (symbol-only keys) */
    val noCallout: Boolean = false,
    /** the label is Arabic-script: drawn with the Persian typeface */
    val persian: Boolean = false,
) {
    /** what the key types */
    val text: String get() = insert ?: label
    val hasAccents get() = accent != null || alts.isNotEmpty()
    val cx get() = x + w / 2f
    val cy get() = y + h / 2f
    val right get() = x + w
    val bottom get() = y + h
    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

class KeyLayout(
    val keys: List<Key>,
    /** frame height in pt (the frame starts at the keyboard top, QuickType bar included when [hasBar]) */
    val frameHeight: Float,
    val hasBar: Boolean,
    val showEmoji: Boolean,
    val showMic: Boolean,
    /** more than one language is enabled: the globe sits in the dock and the emoji key joins the bottom row */
    val showGlobe: Boolean = false,
    val lang: Lang = Lang.EN,
) {
    /** number / phone / decimal pads: no QuickType bar, 3 × 4 grid */
    val isPad: Boolean = keys.any { it.kind == KeyKind.PAD }
}

object Layouts {
    const val REF_WIDTH = 402f
    const val KEY_H = 43f
    const val BAR_H = 44f
    val ROW_TOPS = floatArrayOf(52f, 106f, 160f, 214f)
    const val LETTER_FRAME_H = 335f
    const val PAD_FRAME_H = 308f
    const val M = 6.5f
    const val G = 6f
    /** bottom-row key width when the emoji key sits beside "123" (several languages enabled) */
    const val MULTI_KEY_W = 43.33f
    /** glyph scale of the emoji icon inside a key (it is drawn smaller than in the dock) */
    const val EMOJI_KEY_SCALE = 0.735f
    const val FA_KEY_H = 41.33f
    /** width of the "#+=" / "۱۲۳" and delete keys beside the punctuation block (Persian number pages) */
    const val FA_SIDE_W = 44.33f
    /** label of the phone pad's bottom-left key (a press-and-slide menu of the three symbols) */
    const val PAD_SYMBOLS = "+*#"

    private val ROW1 = "qwertyuiop"
    private val ROW2 = "asdfghjkl"
    private val ROW3 = "zxcvbnm"

    private fun acc(base: Int, vararg items: String) = AccentSet(items.toList(), base)

    /** long-press panels as shown by iOS 26.5 (en_US): glyphs left to right, and which of them is the key's own */
    val ACCENTS: Map<String, AccentSet> = mapOf(
        // letters
        "a" to acc(0, "a", "à", "á", "â", "ä", "ǎ", "æ", "ã", "å", "ā", "ă", "ą"),
        "c" to acc(0, "c", "ç", "ć", "č", "ċ"),
        "d" to acc(0, "d", "ď", "ð"),
        "e" to acc(2, "ë", "é", "e", "è", "ê", "ě", "ẽ", "ē", "ė", "ę"),
        "g" to acc(0, "g", "ğ", "ġ"),
        "h" to acc(0, "h", "ħ"),
        "i" to acc(7, "į", "ı", "ī", "ĩ", "ï", "í", "ì", "i", "î", "ǐ"),
        "k" to acc(1, "ķ", "k"),
        "l" to acc(3, "ľ", "ļ", "ł", "l"),
        "n" to acc(4, "ň", "ņ", "ń", "ñ", "n"),
        "o" to acc(9, "ő", "ō", "õ", "ø", "œ", "ǒ", "ö", "ó", "ò", "o", "ô"),
        "r" to acc(0, "r", "ř"),
        "s" to acc(0, "s", "ß", "ş", "ș", "ś", "š"),
        "t" to acc(0, "t", "ț", "ť", "þ"),
        "u" to acc(7, "ų", "ů", "ű", "ũ", "ü", "ú", "ù", "u", "û", "ǔ", "ū"),
        "y" to acc(3, "ÿ", "ŷ", "ý", "y"),
        "z" to acc(0, "z", "ź", "ž", "ż"),
        // numbers and symbols
        "0" to acc(1, "°", "0"),
        "-" to acc(0, "-", "–", "—", "•"),
        "/" to acc(0, "/", "\\"),
        "$" to acc(3, "₽", "¥", "€", "$", "¢", "£", "₩"),
        "&" to acc(0, "&", "§"),
        "\"" to acc(5, "«", "»", "„", "”", "“", "\""),
        "." to acc(0, ".", "…"),
        "?" to acc(0, "?", "¿"),
        "!" to acc(0, "!", "¡"),
        "'" to acc(3, "`", "‘", "’", "'"),
        "%" to acc(0, "%", "‰"),
        "=" to acc(2, "≈", "≠", "="),
    )

    /** Builds the layout for [width] (in points; 402 on the reference device). */
    fun build(
        page: Page, variant: Variant, ret: ReturnKind, width: Float, lang: Lang = Lang.EN, multi: Boolean = false,
        /** the keys under the emoji search: no emoji key, a wide "123" key; the dock keeps the globe */
        search: Boolean = false,
    ): KeyLayout {
        if (variant == Variant.NUMBER_PAD || variant == Variant.PHONE_PAD || variant == Variant.DECIMAL_PAD) {
            return pad(variant, ret, width)
        }
        if (lang == Lang.FA) return buildFa(page, ret, width, multi, search)
        val keys = ArrayList<Key>()
        val keyW = (width - 2 * M - 9 * G) / 10f
        val pitch = keyW + G
        val sw = keyW + 12f // shift / delete / mode key width
        val r1 = ROW_TOPS[0]
        val r2 = ROW_TOPS[1]
        val r3 = ROW_TOPS[2]
        val r4 = ROW_TOPS[3]

        when (page) {
            Page.ALPHA -> {
                ROW1.forEachIndexed { i, ch -> keys += charKey(ch.toString(), M + i * pitch, r1, keyW) }
                ROW2.forEachIndexed { i, ch -> keys += charKey(ch.toString(), M + pitch / 2f + i * pitch, r2, keyW) }
                val blockW = 7 * keyW + 6 * G
                val left = (width - blockW) / 2f
                ROW3.forEachIndexed { i, ch -> keys += charKey(ch.toString(), left + i * pitch, r3, keyW) }
                keys += Key(KeyKind.SHIFT, "", M, r3, sw, KEY_H, icon = Icon.SHIFT)
                keys += Key(KeyKind.DELETE, "", width - M - sw, r3, sw, KEY_H, icon = Icon.DELETE, repeats = true)
            }
            Page.NUMBERS, Page.SYMBOLS -> {
                val (a, b, c) = if (page == Page.NUMBERS) Triple("1234567890", "-/:;()$&@\"", ".,?!'")
                else Triple("[]{}#%^*+=", "_\\|~<>€£¥•", ".,?!'")
                a.forEachIndexed { i, ch -> keys += charKey(ch.toString(), M + i * pitch, r1, keyW) }
                b.forEachIndexed { i, ch -> keys += charKey(ch.toString(), M + i * pitch, r2, keyW, if (ch == '-') -1.6f else 0f) }
                val blockW = 7 * keyW + 6 * G
                val left = (width - blockW) / 2f
                val n = c.length
                val kw = (blockW - (n - 1) * G) / n
                c.forEachIndexed { i, ch ->
                    // the "." and "," sit lower than the other punctuation (measured on iOS 26.5)
                    keys += charKey(ch.toString(), left + i * (kw + G), r3, kw, if (ch == '.' || ch == ',') 3f else 0f)
                }
                if (page == Page.NUMBERS) {
                    keys += Key(KeyKind.TO_SYMBOLS, "#+=", M, r3, sw, KEY_H, functionLabel = true, fontScale = 0.72f)
                } else {
                    keys += Key(KeyKind.TO_NUMBERS, "123", M, r3, sw, KEY_H, functionLabel = true)
                }
                keys += Key(KeyKind.DELETE, "", width - M - sw, r3, sw, KEY_H, icon = Icon.DELETE, repeats = true)
            }
        }

        // bottom row
        val modeLabel = if (page == Page.ALPHA) "123" else "ABC"
        val modeKind = if (page == Page.ALPHA) KeyKind.TO_NUMBERS else KeyKind.TO_ALPHA
        val rowW = width - 2 * M
        val sideW = 0.23844f * rowW // 92.75 on the reference device
        // with several languages the emoji key moves into the row (and the globe into the dock): measured 43.33 pt keys
        val emojiInRow = multi && !search
        val modeW = if (emojiInRow) MULTI_KEY_W else sideW
        val mid0 = M + modeW + G + (if (emojiInRow) MULTI_KEY_W + G else 0f)
        val mid1 = width - M - sideW - G
        val midW = mid1 - mid0
        keys += Key(modeKind, modeLabel, M, r4, modeW, KEY_H, functionLabel = true)
        if (emojiInRow) keys += emojiKey(M + modeW + G, r4, MULTI_KEY_W, KEY_H)
        val retKey = { x: Float, w: Float -> returnKey(ret, x, r4, w) }
        when (variant) {
            Variant.EMAIL -> {
                val small = 43.33f * rowW / 389f
                val spaceW = midW - 2 * G - 2 * small
                keys += spaceKey(mid0, r4, spaceW)
                keys += charKey("@", mid0 + spaceW + G, r4, small)
                keys += charKey(".", mid0 + spaceW + G + small + G, r4, small)
                keys += retKey(width - M - sideW, sideW)
            }
            Variant.URL -> {
                val kw = (midW - 2 * G) / 3f
                keys += charKey(".", mid0, r4, kw)
                keys += charKey("/", mid0 + kw + G, r4, kw)
                keys += Key(KeyKind.CHAR, ".com", mid0 + 2 * (kw + G), r4, kw, KEY_H, alts = listOf(".net", ".org", ".edu", ".us"))
                keys += retKey(width - M - sideW, sideW)
            }
            Variant.TWITTER -> {
                keys += spaceKey(mid0, r4, midW)
                val half = (sideW - G) / 2f
                keys += charKey("@", width - M - sideW, r4, half)
                keys += charKey("#", width - M - half, r4, half)
            }
            Variant.WEB_SEARCH -> {
                val retW = 63.33f * rowW / 389f
                val dotW = keyW
                val spaceW = width - M - retW - G - dotW - G - mid0
                keys += spaceKey(mid0, r4, spaceW)
                keys += charKey(".", mid0 + spaceW + G, r4, dotW)
                keys += retKey(width - M - retW, retW)
            }
            else -> {
                keys += spaceKey(mid0, r4, midW)
                keys += retKey(width - M - sideW, sideW)
            }
        }

        val showEmoji = !multi && !search
        val showMic = variant != Variant.URL
        return KeyLayout(keys, LETTER_FRAME_H, true, showEmoji, showMic, showGlobe = multi, lang = Lang.EN)
    }

    private fun emojiKey(x: Float, y: Float, w: Float, h: Float) =
        Key(KeyKind.EMOJI, "", x, y, w, h, icon = Icon.EMOJI, fontScale = EMOJI_KEY_SCALE)


    // ---- Persian ----------------------------------------------------------------------------------------------------
    const val ZWNJ = "‌"
    private const val FA_M = 7.5f

    /** panels as iOS 26.5 lays them out (fa): base glyph next to the key, the others outward in the plist's order */
    private fun faAcc(left: Boolean, caps: List<String>, base: String, strings: List<String>? = null): AccentSet {
        val order = listOf(base) + caps.filter { it != base }
        val inserts = strings?.let { st -> List(order.size) { i -> st[caps.indexOf(order[i])] } }
        return if (left) AccentSet(order.reversed(), order.size - 1, inserts?.reversed()) else AccentSet(order, 0, inserts)
    }

    val ACCENTS_FA: Map<String, AccentSet> = mapOf(
        "ا" to faAcc(true, listOf("آ", "ا", "ء", "أ", "إ"), "ا"),
        "ی" to faAcc(false, listOf("ئ", "ی", "ي"), "ی"),
        "ه" to faAcc(true, listOf("ۂ", "ه", "ة"), "ه", listOf("هٔ", "ه", "ة")),
        "و" to faAcc(true, listOf("ؤ", "و"), "و"),
        "ت" to faAcc(false, listOf("ة", "ت"), "ت"),
        "ک" to faAcc(false, listOf("ک", "ك"), "ک"),
        "،" to faAcc(false, listOf("٫", "٬", "،"), "،"),
        "؟" to faAcc(true, listOf("؟", "?"), "؟"),
        "(" to faAcc(true, listOf("﴿", "("), "(", listOf("﴿", ")")),
        ")" to faAcc(true, listOf("﴾", ")"), ")", listOf("﴾", "(")),
        "٪" to faAcc(true, listOf("%", "٪"), "٪"),
        "ً" to faAcc(false, listOf("ً", "ٍ", "ٌ", "ْ", "ّ", "َ", "ِ", "ُ", "ـ", "ٰ", "ٓ"), "ً"),
        "۰" to faAcc(true, listOf("0", "۰"), "۰"),
        "۱" to faAcc(false, listOf("1", "۱"), "۱"),
        "۲" to faAcc(false, listOf("2", "۲"), "۲"),
        "۳" to faAcc(false, listOf("3", "۳"), "۳"),
        "۴" to faAcc(false, listOf("4", "۴"), "۴"),
        "۵" to faAcc(false, listOf("5", "۵"), "۵"),
        "۶" to faAcc(true, listOf("6", "۶"), "۶"),
        "۷" to faAcc(true, listOf("7", "۷"), "۷"),
        "۸" to faAcc(true, listOf("8", "۸"), "۸"),
        "۹" to faAcc(true, listOf("9", "۹"), "۹"),
    )

    /**
     * Per-glyph corrections (scale, dx, dy in pt) that put Vazirmatn's and Inter's glyphs where iOS 26.5's Persian pages
     * have theirs. Measured bounding boxes, ours against the simulator's, on the numbers page.
     */
    private val FA_TWEAK: Map<String, FloatArray> = HashMap<String, FloatArray>().also { m ->
        for (d in "۱۲۳۴۵۶۷۸۹") m[d.toString()] = floatArrayOf(1.05f, 0f, 0.85f)
        m["-"] = floatArrayOf(1f, 0f, -1.9f)
        m["/"] = floatArrayOf(0.945f, 0f, -1.9f)
        m[":"] = floatArrayOf(1.16f, 0f, 0.7f)
        m["؛"] = floatArrayOf(1.23f, 0f, 0.6f)
        m["("] = floatArrayOf(1.037f, 0.35f, -1.4f)
        m[")"] = floatArrayOf(1.037f, -0.65f, -1.4f)
        m["$"] = floatArrayOf(0.935f, 0.55f, -1.15f)
        m["@"] = floatArrayOf(0.947f, 0.5f, -2.8f)
        m["«"] = floatArrayOf(0.95f, 0.3f, -0.95f)
        m["»"] = floatArrayOf(0.95f, 0.3f, -0.95f)
        m["."] = floatArrayOf(1.3f, -0.35f, 2.7f)
        m["،"] = floatArrayOf(1.14f, -1.3f, 4.6f)
        m["؟"] = floatArrayOf(1.087f, 0f, 1.6f)
        m["!"] = floatArrayOf(1f, 0f, -0.45f)
        m["٫"] = floatArrayOf(1f, 0.67f, -1.5f)
        // symbols page
        m["["] = floatArrayOf(1.032f, 0.5f, -1.45f)
        m["]"] = floatArrayOf(1.035f, -0.33f, -1.15f)
        m["{"] = floatArrayOf(1.044f, -0.5f, -1.38f)
        m["}"] = floatArrayOf(1.037f, 0.33f, -1.11f)
        m["#"] = floatArrayOf(1.179f, 0.17f, 0.37f)
        m["٪"] = floatArrayOf(1.086f, -0.5f, 0.96f)
        m["^"] = floatArrayOf(0.957f, 0.33f, -1.82f)
        m["*"] = floatArrayOf(1.226f, 0.33f, 4.99f)
        m["+"] = floatArrayOf(1.118f, 0.17f, -1.62f)
        m["="] = floatArrayOf(1.018f, -0.5f, -2.56f)
        m["\\"] = floatArrayOf(0.949f, 0f, -1.85f)
        m["~"] = floatArrayOf(1.061f, 0.17f, -1.79f)
        m["<"] = floatArrayOf(1.075f, 0.67f, -2.38f)
        m[">"] = floatArrayOf(1.075f, -0.33f, -2.38f)
        m["&"] = floatArrayOf(1.008f, 0.67f, -0.44f)
        m["•"] = floatArrayOf(1.519f, 0.33f, 6.68f)
        m["'"] = floatArrayOf(1.029f, -0.17f, -0.47f)
        m["\""] = floatArrayOf(0.995f, -0.5f, -0.89f)
    }

    private fun faKey(ch: String, x: Float, y: Float, w: Float, insert: String? = null): Key {
        val t = FA_TWEAK[ch]
        return Key(
            KeyKind.CHAR, ch, x, y, w, FA_KEY_H, accent = ACCENTS_FA[ch],
            fontScale = t?.get(0) ?: 1f, dx = t?.get(1) ?: 0f, dy = t?.get(2) ?: 0f, insert = insert,
            persian = ch.any { it.code >= 0x0600 } && ch != "٫",
            glyph = if (ch == "٫") "," else null,
            // iOS draws the symbols-page separator as a short tapered slash (2 pt at the top, 1.2 pt at the foot) ...
            polys = when (ch) {
                "٬" -> listOf(floatArrayOf(-0.17f, 24.43f, 1.29f, 24.43f, -0.17f, 29.9f, -0.97f, 29.9f))
                // ... and the percent sign as two small diamonds and a flat-ended slash
                "٪" -> listOf(
                    floatArrayOf(-4.65f, 10.67f, -2.98f, 12.17f, -4.65f, 13.67f, -6.32f, 12.17f),
                    floatArrayOf(4.02f, 23.67f, 5.68f, 25.17f, 4.02f, 26.67f, 2.35f, 25.17f),
                    floatArrayOf(3.35f, 10.67f, 5.35f, 10.67f, -3.98f, 26.67f, -5.98f, 26.67f),
                )
                else -> null
            },
            polyStroke = if (ch == "٬") 0.4f else 0f,
            // the iOS bar and underscore are plain strokes: 1.67 × 17.3 pt and 11.7 × 1.67 pt
            bar = when (ch) {
                "|" -> floatArrayOf(-0.98f, 1.67f, 11.0f, 17.33f)
                "_" -> floatArrayOf(-5.32f, 11.67f, 31.67f, 1.67f)
                else -> null
            },
        )
    }

    /**
     * The Persian keyboard as measured on iOS 26.5 (11 columns of 29.7 pt, 41.33 pt keys, margins 7.5 pt). iOS has no
     * shift key here: the delete key closes the third row. The bottom row carries a zero-width-non-joiner key
     * (diacritics on the numbers pages).
     */
    private fun buildFa(page: Page, ret: ReturnKind, width: Float, multi: Boolean, search: Boolean): KeyLayout {
        val keys = ArrayList<Key>()
        val r1 = ROW_TOPS[0]
        val r2 = ROW_TOPS[1]
        val r3 = ROW_TOPS[2]
        val r4 = ROW_TOPS[3]
        when (page) {
            Page.ALPHA -> {
                val kw = (width - 2 * FA_M - 10 * G) / 11f
                val pitch = kw + G
                for ((ri, row) in PERSIAN_ROWS.withIndex()) {
                    val y = ROW_TOPS[ri]
                    row.forEachIndexed { i, ch -> keys += faKey(ch.toString(), FA_M + i * pitch, y, kw) }
                }
                // the glyph shrinks with the narrow key (15.3 pt wide against 21.3 pt on the wider numbers-page key)
                keys += Key(KeyKind.DELETE, "", FA_M + 10 * pitch, r3, kw, FA_KEY_H, icon = Icon.DELETE, repeats = true, fontScale = 0.75f)
            }
            Page.NUMBERS, Page.SYMBOLS -> {
                val kw = (width - 2 * FA_M - 9 * G) / 10f
                val pitch = kw + G
                val numbers = page == Page.NUMBERS
                val a = if (numbers) "۱۲۳۴۵۶۷۸۹۰" else "[]{}#٪^*+="
                a.forEachIndexed { i, ch -> keys += faKey(ch.toString(), FA_M + i * pitch, r1, kw) }
                if (numbers) {
                    val b = listOf("-", "/", ":", "؛", "(", ")", "$", "@", "«", "»")
                    val ins = mapOf("(" to ")", ")" to "(", "«" to "»", "»" to "«")
                    b.forEachIndexed { i, ch -> keys += faKey(ch, FA_M + i * pitch, r2, kw, ins[ch]) }
                } else {
                    val b = listOf("_", "\\", "|", "~", "<", ">", "&", "•", "'", "\"")
                    b.forEachIndexed { i, ch -> keys += faKey(ch, FA_M + i * pitch, r2, kw) }
                }
                val side = FA_SIDE_W
                val gap = 14.33f
                val block0 = FA_M + side + gap
                val blockW = width - 2 * block0
                val pw = (blockW - 4 * G) / 5f
                listOf(".", "،", "؟", "!", if (numbers) "٫" else "٬").forEachIndexed { i, ch -> keys += faKey(ch, block0 + i * (pw + G), r3, pw) }
                if (numbers) keys += Key(KeyKind.TO_SYMBOLS, "#+=", FA_M, r3, side, FA_KEY_H, functionLabel = true, fontScale = 0.72f)
                else keys += Key(KeyKind.TO_NUMBERS, "۱۲۳", FA_M, r3, side, FA_KEY_H, functionLabel = true, persian = true, fontScale = 0.93f, dx = 0.5f)
                keys += Key(KeyKind.DELETE, "", width - FA_M - side, r3, side, FA_KEY_H, icon = Icon.DELETE, repeats = true, fontScale = 1.05f)
            }
        }
        // bottom row (measured): mode 42.7 | emoji 43.3 | space 143 | ZWNJ / ً 42.7 | return 92
        // under the emoji search the mode key takes the emoji key's room too
        val modeW = if (search) 42.67f + G + MULTI_KEY_W else 42.67f
        val emojiX = FA_M + modeW + G
        val spaceX = if (search) FA_M + modeW + G else emojiX + MULTI_KEY_W + G
        val retW = 92f
        val retX = width - FA_M - retW
        val markW = 42.67f
        val markX = retX - G - markW
        val spaceW = markX - G - spaceX
        if (page == Page.ALPHA) keys += Key(KeyKind.TO_NUMBERS, "۱۲۳", FA_M, r4, modeW, FA_KEY_H, functionLabel = true, persian = true)
        else keys += Key(KeyKind.TO_ALPHA, "ا\u200cب\u200cج", FA_M, r4, modeW, FA_KEY_H, functionLabel = true, persian = true, dy = -1.5f)
        if (!search) keys += emojiKey(emojiX, r4, MULTI_KEY_W, FA_KEY_H)
        keys += Key(KeyKind.SPACE, " ", spaceX, r4, spaceW, FA_KEY_H)
        if (page == Page.ALPHA) {
            keys += Key(KeyKind.CHAR, ZWNJ, markX, r4, markW, FA_KEY_H, icon = Icon.ZWNJ, noCallout = true)
        } else {
            keys += Key(KeyKind.CHAR, "ً", markX, r4, markW, FA_KEY_H, icon = Icon.HARAKAT, accent = ACCENTS_FA["ً"], noCallout = true)
        }
        keys += returnKey(ret, retX, r4, retW).let {
            Key(it.kind, it.label, it.x, it.y, it.w, FA_KEY_H, style = it.style, icon = it.icon,
                fontScale = if (it.icon == Icon.RETURN) 1.06f else 1f)
        }
        return KeyLayout(keys, LETTER_FRAME_H, true, showEmoji = false, showMic = true, showGlobe = multi, lang = Lang.FA)
    }

    private fun charKey(ch: String, x: Float, y: Float, w: Float, dy: Float = 0f) =
        Key(KeyKind.CHAR, ch, x, y, w, KEY_H, accent = ACCENTS[ch], dy = dy)

    private fun spaceKey(x: Float, y: Float, w: Float) = Key(KeyKind.SPACE, " ", x, y, w, KEY_H)

    private fun returnKey(ret: ReturnKind, x: Float, y: Float, w: Float): Key {
        val (icon, style) = when (ret) {
            ReturnKind.DEFAULT -> Icon.RETURN to KeyStyle.PLAIN
            ReturnKind.GO, ReturnKind.JOIN, ReturnKind.ROUTE -> Icon.ARROW_RIGHT to KeyStyle.BLUE
            ReturnKind.SEARCH -> Icon.SEARCH to KeyStyle.BLUE
            ReturnKind.SEND -> Icon.ARROW_UP to KeyStyle.BLUE
            ReturnKind.DONE -> Icon.CHECK to KeyStyle.BLUE
            ReturnKind.NEXT, ReturnKind.CONTINUE -> Icon.CHEVRON to KeyStyle.PLAIN
            ReturnKind.EMERGENCY -> Icon.PHONE to KeyStyle.BLUE
        }
        return Key(KeyKind.RETURN, "\n", x, y, w, KEY_H, style = style, icon = icon)
    }

    private val PAD_SUBS = mapOf(
        "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO", "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    )

    private fun pad(variant: Variant, ret: ReturnKind, width: Float): KeyLayout {
        val keys = ArrayList<Key>()
        // measured: left margin 4.667 pt, right margin 6 pt, 6 pt gaps → keys 126.44 pt wide
        val left = 4.667f
        val right = 6f
        val gap = 6f
        val kw = (width - left - right - 2 * gap) / 3f
        val h = 48f
        val top = 24f
        val pitch = 54f
        fun x(col: Int) = left + col * (kw + gap)
        val fs = 1.01f
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").forEachIndexed { i, d ->
            keys += Key(KeyKind.PAD, d, x(i % 3), top + (i / 3) * pitch, kw, h, sub = PAD_SUBS[d], fontScale = fs)
        }
        val y4 = top + 3 * pitch
        when (variant) {
            Variant.PHONE_PAD -> {
                keys += Key(KeyKind.PAD, PAD_SYMBOLS, x(0), y4, kw, h, style = KeyStyle.BARE, alts = listOf("+", "*", "#"))
                keys += Key(KeyKind.PAD, "0", x(1), y4, kw, h, alts = listOf("+"), fontScale = fs)
            }
            Variant.DECIMAL_PAD -> {
                keys += Key(KeyKind.PAD, ".", x(0), y4, kw, h, style = KeyStyle.BARE, fontScale = fs)
                keys += Key(KeyKind.PAD, "0", x(1), y4, kw, h, fontScale = fs)
            }
            else -> keys += Key(KeyKind.PAD, "0", x(1), y4, kw, h, fontScale = fs)
        }
        keys += Key(KeyKind.DELETE, "", x(2), y4, kw, h, style = KeyStyle.BARE, icon = Icon.DELETE, repeats = true)
        return KeyLayout(keys, PAD_FRAME_H, false, false, false)
    }
}
