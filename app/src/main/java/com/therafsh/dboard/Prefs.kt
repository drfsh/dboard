package com.therafsh.dboard

import android.content.Context
import android.content.SharedPreferences

/** The few user-facing settings, shared by the setup screen and the keyboard service. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** "system" | "light" | "dark" */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    var autocorrect: Boolean
        get() = sp.getBoolean("autocorrect", true)
        set(v) = sp.edit().putBoolean("autocorrect", v).apply()

    /** a touch near the edge of two letter keys types the likelier one, and the keyboard learns how you hit the keys */
    var smartKeys: Boolean
        get() = sp.getBoolean("smart_keys", true)
        set(v) = sp.edit().putBoolean("smart_keys", v).apply()

    /** Persian: "میخواهم", "می خواهم" and "کتاب ها" get their half-space when the word is finished */
    var halfSpace: Boolean
        get() = sp.getBoolean("half_space", true)
        set(v) = sp.edit().putBoolean("half_space", v).apply()

    /** offer the result of a typed sum, and the date for words like "فردا" */
    var answers: Boolean
        get() = sp.getBoolean("answers", true)
        set(v) = sp.edit().putBoolean("answers", v).apply()

    /** offer what a word says in the other language: typed with the wrong layout showing, or Persian in Latin letters */
    var otherLanguage: Boolean
        get() = sp.getBoolean("other_language", true)
        set(v) = sp.edit().putBoolean("other_language", v).apply()

    var predictive: Boolean
        get() = sp.getBoolean("predictive", true)
        set(v) = sp.edit().putBoolean("predictive", v).apply()

    var autoCap: Boolean
        get() = sp.getBoolean("autocap", true)
        set(v) = sp.edit().putBoolean("autocap", v).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space", true)
        set(v) = sp.edit().putBoolean("double_space", v).apply()

    /** curly quotes for ' and " typed on the keys, like iOS "Smart Punctuation" */
    var smartPunctuation: Boolean
        get() = sp.getBoolean("smart_punct", true)
        set(v) = sp.edit().putBoolean("smart_punct", v).apply()

    /** the languages the globe key cycles through (codes, comma separated; at least one) */
    var languages: List<Lang>
        get() {
            val l = (sp.getString("languages", "en,fa") ?: "en,fa").split(',').map { Lang.of(it) }.distinct()
            return l.ifEmpty { listOf(Lang.EN) }
        }
        set(v) = sp.edit().putString("languages", v.ifEmpty { listOf(Lang.EN) }.joinToString(",") { it.code }).apply()

    /** the language the keyboard was last typing in */
    var lang: Lang
        get() = Lang.of(sp.getString("lang", "en"))
        set(v) = sp.edit().putString("lang", v.code).apply()

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit().putBoolean("haptics", v).apply()

    var sounds: Boolean
        get() = sp.getBoolean("sounds", false)
        set(v) = sp.edit().putBoolean("sounds", v).apply()

    /** copied texts are kept in the keyboard's clipboard history */
    var clipboardHistory: Boolean
        get() = sp.getBoolean("clipboard_history", true)
        set(v) = sp.edit().putBoolean("clipboard_history", v).apply()

    /** offer the code, number or link in what was just copied */
    var clipOffers: Boolean
        get() = sp.getBoolean("clip_offers", true)
        set(v) = sp.edit().putBoolean("clip_offers", v).apply()

    /** the language the translator last wrote in */
    var translateTo: Lang
        get() = Lang.of(sp.getString("translate_to", "en"))
        set(v) = sp.edit().putString("translate_to", v.code).apply()

    /** the translucent "Liquid Glass" look (content behind the keyboard shows through, blurred where the device allows) */
    var glass: Boolean
        get() = sp.getBoolean("glass", true)
        set(v) = sp.edit().putBoolean("glass", v).apply()

    /** Liquid Glass sliders, 0…100: how see-through the keyboard is, and how strongly what shows through is blurred. 50 = the iOS look. */
    var glassTransparency: Int
        get() = sp.getInt("glass_transparency", 50)
        set(v) = sp.edit().putInt("glass_transparency", v.coerceIn(0, 100)).apply()

    var glassBlur: Int
        get() = sp.getInt("glass_blur", 50)
        set(v) = sp.edit().putInt("glass_blur", v.coerceIn(0, 100)).apply()

    /** Persian text in the phone's own font (true) or the bundled Vazirmatn (false) */
    var persianSystemFont: Boolean
        get() = sp.getBoolean("fa_system_font", true)
        set(v) = sp.edit().putBoolean("fa_system_font", v).apply()

    fun registerChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun unregisterChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        const val NAME = "dboard_prefs"
    }
}
