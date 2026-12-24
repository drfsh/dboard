package com.therafsh.dboard

import android.service.textservice.SpellCheckerService
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import com.therafsh.dboard.engine.Spell

/**
 * dboard's spell checker: the red underlines of the system come from the *selected spell checker*, and the usual one has no
 * Persian dictionary (it marks every Persian word). This one checks with the keyboard's own word lists – Persian and English –
 * and offers its corrections in the underline's menu. It is chosen in the phone's settings (Languages & input → Spell checker),
 * the app's settings page has a shortcut.
 */
class DboardSpellChecker : SpellCheckerService() {
    // Only the single-word callback is implemented: the base class's batch version calls it and tags every answer with the
    // request's cookie and sequence number, without which the framework cannot match the answers to the words.
    override fun createSession(): Session = object : Session() {
        override fun onCreate() {}

        override fun onGetSuggestions(textInfo: TextInfo, suggestionsLimit: Int): SuggestionsInfo = verdict(textInfo.text, suggestionsLimit)
    }

    private fun verdict(text: String?, limit: Int): SuggestionsInfo {
        val v = Spell.check(applicationContext, text ?: "", limit)
        return SuggestionsInfo(v.attrs, v.suggestions.toTypedArray())
    }
}
