package com.therafsh.dboard

/** The typing languages dboard can switch between (each has its own layout, lexicon and suggestion bar direction). */
enum class Lang(val code: String, val rtl: Boolean, val label: String) {
    EN("en", false, "English"),
    FA("fa", true, "فارسی");

    companion object {
        fun of(code: String?): Lang = values().firstOrNull { it.code == code } ?: EN
    }
}

/**
 * The Persian letter rows, left to right as drawn (11 / 11 / 10 keys; the delete key closes the third row). The keyboard and the
 * correction engine's neighbour table both read it. Gboard's arrangement: ث sits between ص and ق in the first row and چ closes the
 * third row (iOS has چ at the end of the first row and ث at the end of the third).
 */
val PERSIAN_ROWS = arrayOf("ضصثقفغعهخحج", "شسیبلاتنمکگ", "ظطژزرذدپوچ")
