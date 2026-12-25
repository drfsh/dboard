package com.therafsh.dboard.clipboard

import java.math.BigInteger

/** Something useful inside a copied text: [value] is what is typed, [label] what is shown for it. */
class Find(val kind: Kind, val value: String, val label: String) {
    enum class Kind { CODE, CARD, SHEBA, PHONE, LINK, EMAIL }
}

/** Picks one-time codes, card and account numbers, phone numbers, links and addresses out of a text. */
object Finds {
    private const val MAX_TEXT = 4000
    private const val MOST = 8

    // every repeated group has a limit: without one a long text overflows the matcher's stack
    private val EMAIL = Regex("(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]{1,64}@(?:[A-Za-z0-9-]{1,63}\\.){1,6}[A-Za-z]{2,24}(?![A-Za-z0-9])")
    private val LINK = Regex(
        "(?:https?://|www\\.)[^\\s<>«»\"]+|(?<![A-Za-z0-9@._-])(?:[A-Za-z0-9-]{1,63}\\.){1,6}(?:ir|com|org|net|io|me|app|dev|co|info)(?![A-Za-z0-9@-]|\\.[A-Za-z0-9])(?:/[^\\s<>«»\"]*)?",
        RegexOption.IGNORE_CASE,
    )
    private val SHEBA = Regex("(?<![A-Za-z0-9])IR[ -]?\\d{2}(?:[ -]?\\d){22}(?!\\d)", RegexOption.IGNORE_CASE)
    private val CARD = Regex("(?<![\\d+])\\d{4}([ \\-_.]?)\\d{4}\\1\\d{4}\\1\\d{4}(?!\\d)")
    private val MOBILE = Regex("(?<![\\d+])(?:\\+98|0098|98|0)[ -]?(9\\d{2}[ -]?\\d{3}[ -]?\\d{2}[ -]?\\d{2})(?!\\d)")
    private val LANDLINE = Regex("(?<![\\d+])0[1-8]\\d[ -]?\\d{4}[ -]?\\d{4}(?!\\d)")
    private val ABROAD = Regex("(?<![\\d+])\\+[1-9]\\d{0,2}(?:[ -]?\\d){7,12}(?!\\d)")
    private val CODE = Regex("(?<![\\d*#])(?<!\\d[.,/:٬٫-])\\d{4,8}(?![\\d*#]|[.,/:٬٫-]\\d)")
    /** a number of money or a date after it is no code */
    private val MONEY = Regex("^\\s*(?:ریال|تومان|تومن|IRR|USD|\\$)", RegexOption.IGNORE_CASE)
    private val CODE_WORD = Regex(
        "(?<!\\p{L})(?:کد|رمز|گذرواژه|پویا|code|otp|pin|passcode|password)(?!\\p{L})", RegexOption.IGNORE_CASE,
    )
    /** "کد پستی" and the like stand before other numbers */
    private val OTHER_CODE = Regex("^\\s*(?:پستی|ملی|رهگیری|پیگیری|سفارش|تخفیف|مرسوله|postal|zip)", RegexOption.IGNORE_CASE)

    fun of(whole: String): List<Find> {
        // digits of one kind, each in its place
        val t = whole.take(MAX_TEXT).map {
            when (it) { in '۰'..'۹' -> '0' + (it - '۰'); in '٠'..'٩' -> '0' + (it - '٠'); '\u00A0' -> ' '; else -> it }
        }.joinToString("")
        val out = ArrayList<Find>()
        val taken = BooleanArray(t.length)
        fun free(r: IntRange) = r.none { taken[it] }
        fun take(r: IntRange) { for (i in r) taken[i] = true }
        fun add(k: Find.Kind, v: String, label: String = short(v)) { if (out.none { it.value == v }) out += Find(k, v, label) }

        for (m in EMAIL.findAll(t)) { take(m.range); add(Find.Kind.EMAIL, m.value) }
        for (m in LINK.findAll(t)) {
            if (!free(m.range)) continue
            take(m.range)
            // the original text: a link may have Persian digits in it
            var v = whole.substring(m.range.first, m.range.last + 1).trimEnd('.', ',', '،', '؛', ';', ':', '!', '?', '؟', '\'', '”', '’')
            if (v.endsWith(")") && '(' !in v) v = v.dropLast(1)
            val shown = v.replace(Regex("^(?:https?://)?(?:www\\.)?", RegexOption.IGNORE_CASE), "").trimEnd('/')
            add(Find.Kind.LINK, v, if (shown.length > 13) shown.take(12) + "…" else shown)
        }
        for (m in SHEBA.findAll(t)) {
            val v = m.value.filter { it.isLetterOrDigit() }.uppercase()
            if (!free(m.range) || !isSheba(v)) continue
            take(m.range); add(Find.Kind.SHEBA, v)
        }
        for (m in CARD.findAll(t)) {
            val v = m.value.filter(Char::isDigit)
            if (!free(m.range) || !isCard(v)) continue
            take(m.range); add(Find.Kind.CARD, v, "${v.take(4)}…${v.takeLast(4)}")
        }
        for (m in MOBILE.findAll(t)) if (free(m.range)) { take(m.range); add(Find.Kind.PHONE, "0" + m.groupValues[1].filter(Char::isDigit)) }
        for (p in listOf(LANDLINE, ABROAD)) for (m in p.findAll(t)) if (free(m.range)) {
            take(m.range); add(Find.Kind.PHONE, m.value.filter { it.isDigit() || it == '+' })
        }
        code(t, taken)?.let { add(Find.Kind.CODE, it) }
        return out.sortedBy { it.kind }.take(MOST)
    }

    /** the number that a word like "کد" or "code" speaks of: the first one after it, or one just before it */
    private fun code(t: String, taken: BooleanArray): String? {
        val numbers = CODE.findAll(t).filter { m -> m.range.none { taken[it] } && !MONEY.containsMatchIn(t.substring(m.range.last + 1)) }.toList()
        if (numbers.isEmpty()) return null
        val words = CODE_WORD.findAll(t).filter { !OTHER_CODE.containsMatchIn(t.substring(it.range.last + 1)) }.map { it.range }.toList()
        for (w in words) numbers.firstOrNull { it.range.first > w.last && it.range.first - w.last <= 45 }?.let { return it.value }
        for (w in words) numbers.lastOrNull { it.range.last < w.first && w.first - it.range.last <= 30 }?.let { return it.value }
        return null
    }

    private fun short(v: String) = if (v.length > 13) v.take(7) + "…" + v.takeLast(4) else v

    /** the check digit of a bank card */
    private fun isCard(v: String): Boolean {
        if (v.length != 16 || v[0] == '0' || v.toSet().size < 3) return false
        var sum = 0
        for ((i, c) in v.withIndex()) { val d = (c - '0') * (if (i % 2 == 0) 2 else 1); sum += if (d > 9) d - 9 else d }
        return sum % 10 == 0
    }

    /** the check digits of an Iranian account number (IBAN) */
    private fun isSheba(v: String) = v.length == 26 && BigInteger(v.substring(4) + "1827" + v.substring(2, 4)).mod(BigInteger.valueOf(97)) == BigInteger.ONE
}
