package com.therafsh.dboard.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the bar offers for the text [typed] before the cursor: a tap on [slot] puts [full] in its place. */
class Answer(val slot: Int, val typed: String, val full: String, val label: String)

/** Small things worked out from what was just typed: a sum, and the date a word like "فردا" stands for. */
object Answers {
    fun find(before: CharSequence, whole: Boolean, today: LocalDate): Answer? = sum(before, whole) ?: date(before, today)

    // ---- sums ---------------------------------------------------------------------------------------------------------------
    private const val MAX_SUM = 60
    private const val SIGNS = "+-*/×÷−"

    private fun digit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in '۰'..'۹' -> c - '۰'
        in '٠'..'٩' -> c - '٠'
        else -> -1
    }

    private fun inSum(c: Char) = digit(c) >= 0 || c in SIGNS || c in "()%٪.٫,٬ ="

    /** "25000*3" → its result in its place; "25000*3=" → the result after it. [whole]: [before] goes back to the start of the text. */
    fun sum(before: CharSequence, whole: Boolean = true): Answer? {
        val end = before.length
        if (end == 0 || before[end - 1].let { digit(it) < 0 && it !in "()%٪=" }) return null
        var from = end
        while (from > 0 && end - from < MAX_SUM && inSum(before[from - 1])) from--
        // the beginning of it may be out of sight
        if (from == 0 && !whole || from > 0 && inSum(before[from - 1])) return null
        if (from > 0 && before[from - 1].let { it.isLetterOrDigit() || it in "@#_:$" }) {   // "x2*3"
            while (from < end && before[from] != ' ') from++
        }
        // the longest part that makes sense: "کد 5 25000*3" ends with one
        while (from < end) {
            while (from < end && digit(before[from]) < 0 && before[from] !in "()") from++
            if (from >= end) return null
            val typed = before.subSequence(from, end).toString()
            // "-5+3", "+98912-345": the sign before it is part of the number
            if (from == 0 || before[from - 1] !in SIGNS) result(typed)?.let { r ->
                return Answer(1, typed, if (typed.endsWith("=")) typed + r else r, "= $r")
            }
            while (from < end && before[from] != ' ') from++
        }
        return null
    }

    private fun result(typed: String): String? {
        val asked = typed.endsWith("=")
        var s = typed.removeSuffix("=").trimEnd()
        // the Persian bracket keys type what looks right from right to left, which may be the other one
        if (s.firstOrNull { it in "()" } == ')') s = s.map { if (it == '(') ')' else if (it == ')') '(' else it }.joinToString("")
        if ('=' in s) return null
        val signs = s.filter { it in SIGNS }
        if (signs.isEmpty()) return null
        // 2026-12-25, 1405/10/04 and 0912-345-6789 are no sums
        if (!asked && signs.length > 1 && ' ' !in s && s.none { it in "()%٪" } && signs.toSet().size == 1 && signs[0] in "-/") return null
        val p = Parser(s)
        val v = p.run() ?: return null
        if (!asked && p.zeroLed) return null
        var r = v.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        if (r.signum() == 0) { if (v.signum() != 0) return null; r = BigDecimal.ZERO }
        val plain = r.toPlainString()
        if (plain.length > 24) return null
        val fa = s.any { it in '۰'..'۹' || it in '٠'..'٩' }
        val minus = plain.startsWith("-")
        val whole = plain.removePrefix("-").substringBefore('.')
        val rest = plain.substringAfter('.', "")
        // grouped only if the numbers were
        val group = s.firstOrNull { it == ',' || it == '٬' }
        val sb = StringBuilder(if (minus) "-" else "")
        for ((i, c) in whole.withIndex()) {
            if (group != null && i > 0 && (whole.length - i) % 3 == 0) sb.append(group)
            sb.append(c)
        }
        if (rest.isNotEmpty()) sb.append(if (fa && '.' !in s) '٫' else '.').append(rest)
        return if (fa) sb.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("") else sb.toString()
    }

    /** + − × ÷ with brackets and per cent; "200-10%" takes ten per cent of the 200 */
    private class Parser(private val s: String) {
        var zeroLed = false
        private var i = 0
        private var percent = false

        private class Wrong : Exception()

        fun run(): BigDecimal? = try {
            val v = terms(0)
            if (i < s.length) null else v
        } catch (_: Wrong) { null } catch (_: ArithmeticException) { null }

        private fun peek(): Char {
            while (i < s.length && s[i] == ' ') i++
            return if (i < s.length) s[i] else '\u0000'
        }

        private fun terms(depth: Int): BigDecimal {
            var v = factors(depth)
            while (true) {
                val c = peek()
                if (c != '+' && c != '-' && c != '−') return v
                i++
                val t = factors(depth)
                val x = if (percent) v.multiply(t, MathContext.DECIMAL128) else t
                v = if (c == '+') v.add(x, MathContext.DECIMAL128) else v.subtract(x, MathContext.DECIMAL128)
            }
        }

        /** [percent] afterwards: it was one number with a per cent sign */
        private fun factors(depth: Int): BigDecimal {
            var v = value(depth)
            var one = percent
            while (true) {
                val c = peek()
                if (c != '*' && c != '×' && c != '/' && c != '÷') { percent = one; return v }
                i++
                val x = value(depth)
                one = false
                if (c == '*' || c == '×') v = v.multiply(x, MathContext.DECIMAL128)
                else { if (x.signum() == 0) throw Wrong(); v = v.divide(x, MathContext.DECIMAL128) }
            }
        }

        private fun value(depth: Int): BigDecimal {
            percent = false
            val c = peek()
            val v = when {
                c == '(' -> {
                    if (depth > 8) throw Wrong()
                    i++
                    // a sign only means a negative number right after a bracket
                    val minus = peek() == '-' || peek() == '−'
                    if (minus) i++
                    val inner = if (minus) { val f = value(depth + 1).negate(); rest(f, depth + 1) } else terms(depth + 1)
                    if (peek() != ')') throw Wrong()
                    i++
                    percent = false
                    inner
                }
                digit(c) >= 0 -> number()
                else -> throw Wrong()
            }
            if (peek() == '%' || s.getOrNull(i) == '٪') {
                i++
                percent = true
                return v.movePointLeft(2)
            }
            return v
        }

        /** goes on after a number that was read already: "(-5+3)" */
        private fun rest(first: BigDecimal, depth: Int): BigDecimal {
            var v = first
            while (true) {
                val c = peek()
                if (c == ')') return v
                i++
                v = when (c) {
                    '*', '×' -> v.multiply(value(depth), MathContext.DECIMAL128)
                    '/', '÷' -> { val x = value(depth); if (x.signum() == 0) throw Wrong(); v.divide(x, MathContext.DECIMAL128) }
                    '+' -> v.add(factors(depth), MathContext.DECIMAL128)
                    '-', '−' -> v.subtract(factors(depth), MathContext.DECIMAL128)
                    else -> throw Wrong()
                }
            }
        }

        private fun number(): BigDecimal {
            val sb = StringBuilder()
            val start = i
            var group = 0          // digits since the last separator; the first group may be short
            var grouped = false
            var point = false
            while (i < s.length) {
                val c = s[i]
                val d = digit(c)
                if (d >= 0) { sb.append(d); if (!point) group++ }
                else if (c == ',' || c == '٬') {
                    if (point || group == 0 || group > 3 || grouped && group != 3) throw Wrong()
                    grouped = true; group = 0
                } else if (c == '.' || c == '٫') {
                    if (point) throw Wrong()
                    point = true; sb.append('.')
                } else break
                i++
            }
            if (grouped && group != 3 || sb.endsWith(".") || sb.length > 20) throw Wrong()
            if (sb.length > 1 && sb[0] == '0' && sb[1] != '.' && i > start) zeroLed = true
            return BigDecimal(sb.toString())
        }
    }

    // ---- dates --------------------------------------------------------------------------------------------------------------
    private val DAYS_FA = mapOf("پریروز" to -2L, "دیروز" to -1L, "امروز" to 0L, "فردا" to 1L, "پسفردا" to 2L, "پس فردا" to 2L)
    private val DAYS_EN = mapOf("yesterday" to -1L, "today" to 0L, "tomorrow" to 1L)
    private val WEEK_FA = arrayOf("دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه", "یکشنبه")
    private val WEEK_EN = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MONTHS_FA = arrayOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    private val MONTHS_EN = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    private fun fa(n: Int, width: Int = 1) = n.toString().padStart(width, '0').map { '۰' + (it - '0') }.joinToString("")

    /** "فردا" → "شنبه ۵ دی", "تاریخ" → "۱۴۰۵/۱۰/۰۴", "today" → "Fri, Dec 25" */
    fun date(before: CharSequence, today: LocalDate): Answer? {
        var i = before.length
        while (i > 0 && (before[i - 1].isLetter() || before[i - 1] == Suggestions.ZWNJ)) i--
        if (i == before.length || i > 0 && before[i - 1].let { it.isDigit() || it in "@/_#'’" }) return null
        // "پس فردا" is one
        if (before.subSequence(i, before.length).toString() == "فردا" && i >= 3 && before.subSequence(i - 3, i).toString() == "پس " &&
            (i == 3 || !before[i - 4].isLetter() && before[i - 4] != Suggestions.ZWNJ)) i -= 3
        val typed = before.subSequence(i, before.length).toString()
        val w = typed.replace(Suggestions.ZWNJ.toString(), "")
        if (w == "تاریخ") {
            val (y, m, d) = jalali(today)
            return Answer(2, typed, "${fa(y)}/${fa(m, 2)}/${fa(d, 2)}", "${fa(y)}/${fa(m, 2)}/${fa(d, 2)}")
        }
        DAYS_FA[w]?.let { n ->
            val day = today.plusDays(n)
            val (_, m, d) = jalali(day)
            val short = "${fa(d)} ${MONTHS_FA[m - 1]}"
            val full = "${WEEK_FA[day.dayOfWeek.value - 1]} $short"
            return Answer(2, typed, full, if (full.length > 17) "… $short" else full)
        }
        DAYS_EN[w.lowercase(java.util.Locale.ROOT)]?.let { n ->
            val day = today.plusDays(n)
            val full = "${WEEK_EN[day.dayOfWeek.value - 1]}, ${MONTHS_EN[day.monthValue - 1]} ${day.dayOfMonth}"
            return Answer(2, typed, full, full)
        }
        return null
    }

    /** year, month and day in the Iranian calendar; the leap years follow the 33-year cycle, which is right from 1300 to 1500 at least */
    fun jalali(g: LocalDate): Triple<Int, Int, Int> {
        var y = 1403
        var start = LocalDate.of(2024, 3, 20)
        while (g < start) { y--; start = start.minusDays(if (leap(y)) 366 else 365) }
        while (true) {
            val next = start.plusDays(if (leap(y)) 366 else 365)
            if (g < next) break
            start = next; y++
        }
        val n = ChronoUnit.DAYS.between(start, g).toInt()
        return if (n < 186) Triple(y, n / 31 + 1, n % 31 + 1) else Triple(y, (n - 186) / 30 + 7, (n - 186) % 30 + 1)
    }

    private fun leap(y: Int) = y % 33 in LEAPS
    private val LEAPS = setOf(1, 5, 9, 13, 17, 22, 26, 30)
}
