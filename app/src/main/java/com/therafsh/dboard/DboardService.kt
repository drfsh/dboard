package com.therafsh.dboard

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import com.therafsh.dboard.emoji.EmojiData
import com.therafsh.dboard.engine.BarContent
import com.therafsh.dboard.engine.Lexicon
import com.therafsh.dboard.engine.Suggestions
import com.therafsh.dboard.stt.Dictation
import com.therafsh.dboard.stt.SpeechModel
import com.therafsh.dboard.ui.KeyboardView
import com.therafsh.dboard.ui.Layouts
import com.therafsh.dboard.ui.Page
import com.therafsh.dboard.ui.ReturnKind
import com.therafsh.dboard.ui.SlotLabel
import com.therafsh.dboard.ui.Theme
import com.therafsh.dboard.ui.Variant
import kotlin.math.abs

/** The input method: turns key events from [KeyboardView] into edits and keeps the QuickType bar up to date. */
class DboardService : InputMethodService(), KeyboardView.Listener {

    private class AutoFix(val original: String, val corrected: String)

    private var kv: KeyboardView? = null
    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())

    /** one lexicon per language, loaded in the background; [lexicon] is the one of the language being typed */
    private val lexicons = arrayOfNulls<Lexicon>(Lang.values().size)
    @Volatile private var lexicon: Lexicon? = null
    /** the language of the keyboard in the current field (English is forced in e-mail / URL / password / number fields) */
    private var lang = Lang.EN
    private var info: EditorInfo? = null
    private var autocorrectOn = true
    private var smartQuotesOn = true
    private var predictOn = true
    /** a password field: nothing is dictated here by the keyboard itself (iOS has no dictation there either) */
    private var secretField = false

    private var content: BarContent = BarContent.EMPTY
    private var suppressed: String? = null
    private var lastFix: AutoFix? = null
    private var lastSpaceAt = 0L
    private var lastOwnEditAt = 0L
    /** when a delete or return key was last sent: the app applies it later, and only then can the bar be right */
    private var keyEditAt = 0L
    private var spaceFromSuggestion = false
    private var delayedBar: Runnable? = null

    /** suggestions are computed off the main thread; [seq] drops results that a newer keystroke has overtaken */
    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler
    private var seq = 0

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        backdrop = GlassBackdrop(this)
        prefs.registerChangeListener(prefListener)
        // battery saver or the vendor can switch blurring behind windows on and off while the keyboard is up
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(android.view.WindowManager::class.java)?.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
        }
        window?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        workerThread = HandlerThread("dboard-suggest").also { it.start() }
        worker = Handler(workerThread.looper)
        lang = currentLanguage()
        // the lexicons are ~1 MB of text each; load them off the main thread, the one in use first
        worker.post {
            for (lg in (listOf(prefs.lang) + prefs.languages + Lang.EN).distinct()) {
                val l = Lexicon.get(applicationContext, lg)
                l.warmUp()
                main.post {
                    lexicons[lg.ordinal] = l
                    if (lg == lang) { lexicon = l; refreshBar(false) }
                }
            }
            EmojiData.get(applicationContext)   // so that the emoji keyboard opens at once
        }
    }

    override fun onDestroy() {
        dictation?.cancel()
        main.removeCallbacks(silenceCheck)
        main.removeCallbacks(trimSpeechModel)
        SpeechModel.trim()
        for (l in lexicons) l?.flushBigrams()
        prefs.unregisterChangeListener(prefListener)
        if (Build.VERSION.SDK_INT >= 31) getSystemService(android.view.WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(blurListener)
        backdrop.dismiss()
        workerThread.quitSafely()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        v.listener = this
        kv = v
        applyTheme()
        // the blur window follows the keyboard's size (rotation, number pad frames, navigation bar changes)
        v.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or2, ob ->
            if (v.glass && (r - l != or2 - ol || b - t != ob - ot)) syncGlass()
        }
        return v
    }

    // ---- Liquid Glass -------------------------------------------------------------------------------------------------
    private lateinit var backdrop: GlassBackdrop
    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "glass" || key == "theme" || key == "glass_transparency" || key == "glass_blur") main.post { applyTheme(); syncGlass() }
        if (key == "fa_system_font") main.post { kv?.setPersianFont(prefs.persianSystemFont) }
    }

    private val blurListener = java.util.function.Consumer<Boolean> { main.post { syncGlass() } }

    /** blur radius for the Blur slider (50 = the measured iOS blur, σ ≈ 8.1 pt): Android's radius is twice the Gaussian σ */
    private fun blurRadiusPx(v: KeyboardView, level: Int) = (2f * BLUR_SIGMA_PT * v.pxPerPt * level / 50f).toInt().coerceIn(1, MAX_BLUR_PX)

    /**
     * (Re)applies Liquid Glass: the translucent colours, the navigation bar behind the keyboard's lower edge and the blur
     * window. Without blur support the container is a flatter tint (the app shows through only a little).
     */
    private fun syncGlass() {
        val v = kv ?: return
        val w = window?.window ?: return
        val on = prefs.glass
        // The blur window is shown only when it can show something (blur above 0, and anything see-through at all); whether the
        // *device* can blur is a separate thing, and it alone picks the flat tints of a device without blur.
        if (on && prefs.glassBlur > 0 && prefs.glassTransparency > 0 && backdrop.supported()) {
            backdrop.show(w.decorView, v.headroomPx, blurRadiusPx(v, prefs.glassBlur), CONTAINER_CORNER_PT * v.pxPerPt)
            // not laid out yet: the layout listener tries again
        } else {
            backdrop.hide()
        }
        v.setGlass(on, backdrop.supported(), prefs.glassTransparency)
        w.navigationBarColor = v.containerColor()
    }

    private var decorWatched: View? = null

    override fun onWindowShown() {
        super.onWindowShown()
        val v = kv ?: return
        v.post { syncGlass() }
        // the window settles a moment after it is shown (first layout, insets, the slide-in): follow it until it has
        v.postDelayed({ syncGlass() }, 350)
        val decor = window?.window?.decorView
        if (decor != null && decorWatched !== decor) {
            decorWatched = decor
            decor.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or2, ob ->
                if (kv?.glass == true && (l != ol || t != ot || r != or2 || b != ob)) syncGlass()
            }
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        backdrop.hide()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false
    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val v = kv ?: return
        if (isFullscreenMode) return
        // The top strip of the window is transparent headroom for the key callouts: apps resize to the keyboard
        // proper, and touches in the strip go to the app underneath.
        val top = v.headroomPx
        outInsets.contentTopInsets += top
        outInsets.visibleTopInsets += top
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, outInsets.contentTopInsets, v.width.coerceAtLeast(1), v.height.coerceAtLeast(1) + outInsets.contentTopInsets)
        // a skin-tone panel may reach into the transparent strip
        v.popoverBounds()?.let { p ->
            val viewTop = outInsets.contentTopInsets - top
            outInsets.touchableRegion.union(Rect(p.left.toInt(), viewTop + p.top.toInt(), p.right.toInt(), viewTop + p.bottom.toInt()))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyTheme()
        kv?.requestLayout()
        kv?.post { syncGlass() }
    }

    // ---- lifecycle --------------------------------------------------------------------------------------------------
    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        main.removeCallbacks(trimSpeechModel)
        // another field, or the app restarted input and dropped the words being heard: stop there
        if (!restarting || draft.isNotEmpty()) cancelDictation()
        this.info = info
        val v = kv ?: return
        if (!restarting) v.showLetters()
        applyTheme()
        v.setPersianFont(prefs.persianSystemFont)
        v.hapticsOn = prefs.haptics
        v.soundOn = prefs.sounds
        if (v.glass != prefs.glass) syncGlass()
        predictOn = prefs.predictive
        val it = info.inputType
        val cls = it and InputType.TYPE_MASK_CLASS
        val vari = it and InputType.TYPE_MASK_VARIATION
        val noSuggest = it and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        val secret = cls == InputType.TYPE_CLASS_TEXT && (
            vari == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                vari == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                vari == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        val addressy = cls == InputType.TYPE_CLASS_TEXT && (
            vari == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                vari == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                vari == InputType.TYPE_TEXT_VARIATION_URI ||
                vari == InputType.TYPE_TEXT_VARIATION_FILTER
            )
        // Persian is not ASCII-capable: iOS shows the English keyboard in e-mail, URL, password and number fields
        val asciiOnly = cls != InputType.TYPE_CLASS_TEXT || secret || addressy
        lang = if (asciiOnly) Lang.EN else currentLanguage()
        lexicon = lexicons[lang.ordinal]
        v.setLanguage(lang, prefs.languages.size > 1)
        announceLanguage(lang)
        autocorrectOn = prefs.autocorrect && cls == InputType.TYPE_CLASS_TEXT && !noSuggest && !secret && !addressy
        smartQuotesOn = prefs.smartPunctuation && cls == InputType.TYPE_CLASS_TEXT && !secret && !addressy
        if (secret || noSuggest && cls != InputType.TYPE_CLASS_TEXT) predictOn = false
        if (secret) predictOn = false
        secretField = secret

        val (variant, startPage) = variantFor(info)
        v.configure(variant, returnKindFor(info))
        v.setPage(startPage)
        v.setShift(KeyboardView.Shift.OFF)
        lastFix = null
        suppressed = null
        spaceFromSuggestion = false
        content = BarContent.EMPTY
        cancelDelayed()
        updateShift()
        refreshBar(false)
        // back from the microphone permission dialog: start the dictation that was asked for
        if (micWanted(info)) {
            micAskedAt = 0
            main.postDelayed({ if (dictation == null && canDictate() && isInputViewShown) startDictation() }, 300)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelDictation()
        // the speech model holds ~300 MB: kept a while for the next field, then freed
        main.postDelayed(trimSpeechModel, MODEL_KEEP_MS)
        cancelDelayed()
        kv?.showLetters()
        kv?.resetTouches()
        for (l in lexicons) l?.flushBigrams()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (dictation != null) {
            // the user moved the cursor while words are underlined, or selected something: stop there. Between phrases a
            // plain cursor move is let through, and the next words go where the cursor now is
            val moved = draft.isNotEmpty() && candidatesStart >= 0 && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)
            // the underline is gone and the words are not before the cursor: the app took them away (a send button), or
            // a tap elsewhere ended the underline (some editors do that); going on would write them a second time
            val lost = draft.isNotEmpty() && candidatesStart < 0 &&
                currentInputConnection?.getTextBeforeCursor(draft.length, 0)?.toString()?.let { it != draft } == true
            val selected = draft.isEmpty() && newSelStart != newSelEnd
            if (moved || lost || selected) cancelDictation()
            return
        }
        if (SystemClock.uptimeMillis() - keyEditAt < KEY_EDIT_MS) {
            // the app has now applied a delete / return key: what was computed when it was sent saw the old text
            updateShift()
            refreshBar(false)
            return
        }
        // our own edits already refreshed the bar; only react to the cursor being moved from outside
        if (SystemClock.uptimeMillis() - lastOwnEditAt < 120) return
        lastFix = null
        updateShift()
        refreshBar(true)
    }

    // ---- languages ------------------------------------------------------------------------------------------------------
    /** the language the user last typed in, if it is still enabled */
    private fun currentLanguage(): Lang {
        val enabled = prefs.languages
        return if (prefs.lang in enabled) prefs.lang else enabled.first()
    }

    override fun onLanguage(longPress: Boolean) {
        if (longPress) {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            return
        }
        val enabled = prefs.languages
        if (enabled.size < 2) return
        switchLanguage(enabled[(enabled.indexOf(lang) + 1).mod(enabled.size)])
    }

    /** the subtype (language) the system last reported; only a *change* afterwards is taken as the user's choice */
    private var systemSubtype: String? = null

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val tag = newSubtype?.let { subtypeTag(it) } ?: return
        val first = systemSubtype == null
        val changed = systemSubtype != tag
        systemSubtype = tag
        if (first || !changed) return
        val target = Lang.values().firstOrNull { tag.startsWith(it.code, ignoreCase = true) } ?: return
        if (target != lang && target in prefs.languages) switchLanguage(target)
    }

    /**
     * The language is chosen inside the keyboard, but the *system* has to know it too: the spell checker follows the current
     * input method subtype. With the English subtype current, every Persian word was checked as English and got a red underline.
     * So whenever the language in use changes, one of our two subtypes (English / Persian) is made the current one.
     */
    private fun announceLanguage(l: Lang) {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            val imi = imm.inputMethodList.firstOrNull { it.packageName == packageName } ?: return
            var target: InputMethodSubtype? = null
            for (i in 0 until imi.subtypeCount) {
                val st = imi.getSubtypeAt(i)
                if (subtypeTag(st).startsWith(l.code, ignoreCase = true)) target = st
            }
            val t = target ?: return
            val cur = imm.currentInputMethodSubtype
            if (cur != null && subtypeTag(cur).startsWith(l.code, ignoreCase = true)) { systemSubtype = subtypeTag(cur); return }
            systemSubtype = subtypeTag(t)   // our own switch: not a choice of the user's
            if (Build.VERSION.SDK_INT >= 28) switchInputMethod(imi.id, t)
            else @Suppress("DEPRECATION") imm.setInputMethodAndSubtype(window?.window?.attributes?.token ?: return, imi.id, t)
        } catch (e: Exception) {
            android.util.Log.w("dboard", "could not announce the language", e)
        }
    }

    private fun subtypeTag(st: InputMethodSubtype) = st.languageTag.takeIf { it.isNotEmpty() } ?: st.locale

    private fun switchLanguage(next: Lang) {
        cancelDictation()
        prefs.lang = next
        lang = next
        announceLanguage(next)
        lexicon = lexicons[next.ordinal]
        lastFix = null
        suppressed = null
        spaceFromSuggestion = false
        content = BarContent.EMPTY
        cancelDelayed()
        kv?.setLanguage(next, true)
        updateShift()
        refreshBar(false)
    }

    // ---- editor → layout ----------------------------------------------------------------------------------------------
    private fun variantFor(info: EditorInfo): Pair<Variant, Page> {
        val it = info.inputType
        val cls = it and InputType.TYPE_MASK_CLASS
        val vari = it and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_NUMBER ->
                (if (it and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0) Variant.DECIMAL_PAD else Variant.NUMBER_PAD) to Page.ALPHA
            InputType.TYPE_CLASS_PHONE -> Variant.PHONE_PAD to Page.ALPHA
            InputType.TYPE_CLASS_DATETIME -> Variant.DEFAULT to Page.NUMBERS
            else -> when (vari) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ->
                    Variant.EMAIL to Page.ALPHA
                InputType.TYPE_TEXT_VARIATION_URI -> Variant.URL to Page.ALPHA
                else -> {
                    if (info.privateImeOptions?.contains("dboard.twitter") == true) Variant.TWITTER to Page.ALPHA
                    else if (info.privateImeOptions?.contains("dboard.websearch") == true) Variant.WEB_SEARCH to Page.ALPHA
                    else Variant.DEFAULT to Page.ALPHA
                }
            }
        }
    }

    private fun returnKindFor(info: EditorInfo): ReturnKind {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return ReturnKind.DEFAULT
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> ReturnKind.GO
            EditorInfo.IME_ACTION_SEARCH -> ReturnKind.SEARCH
            EditorInfo.IME_ACTION_SEND -> ReturnKind.SEND
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS -> ReturnKind.NEXT
            EditorInfo.IME_ACTION_DONE -> ReturnKind.DONE
            else -> ReturnKind.DEFAULT
        }
    }

    // ---- theme --------------------------------------------------------------------------------------------------------
    private fun isDark(): Boolean = when (prefs.theme) {
        "dark" -> true
        "light" -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun applyTheme() {
        val t = if (isDark()) Theme.DARK else Theme.LIGHT
        kv?.theme = t
        val w = window?.window ?: return
        w.navigationBarColor = kv?.containerColor() ?: t.background
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            val flag = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            w.insetsController?.setSystemBarsAppearance(if (t.dark) 0 else flag, flag)
        } else {
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = if (t.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    // ---- KeyboardView.Listener ----------------------------------------------------------------------------------------
    override fun onText(text: String, smart: Boolean) {
        cancelDictation()
        val ic = currentInputConnection ?: return
        val c0 = text.firstOrNull() ?: return
        val text = if (smart) smartQuote(ic, text) else text
        val punct = text.length == 1 && !c0.isLetterOrDigit() && c0 != '\'' && c0 != Suggestions.APOSTROPHE &&
            c0 != Suggestions.ZWNJ && Character.getType(c0) != Character.NON_SPACING_MARK.toInt()
        if (punct && spaceFromSuggestion && c0 in ".,!?;:") dropSuggestionSpace(ic)
        if (punct) applyAutocorrect(ic)
        ic.commitText(text, 1)
        lastFix = null
        spaceFromSuggestion = false
        suppressed = if (suppressed != null && text.firstOrNull()?.isLetter() == true) suppressed else null
        afterEdit()
    }

    /** ' and " become curly quotes depending on what precedes them (iOS "Smart Punctuation"). */
    private fun smartQuote(ic: InputConnection, text: String): String {
        if (!smartQuotesOn || text.length != 1 || (text[0] != '\'' && text[0] != '"')) return text
        val prev = ic.getTextBeforeCursor(1, 0)?.firstOrNull()
        val opening = prev == null || prev.isWhitespace() || prev in "([{<—–-/“‘"
        return if (text[0] == '\'') (if (opening) "‘" else "’") else (if (opening) "“" else "”")
    }

    override fun onSpace() {
        cancelDictation()
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val before = ic.getTextBeforeCursor(3, 0)?.toString() ?: ""
        // measured on iOS 26.5: two quick spaces give ". " in English but stay two spaces in the Persian keyboard
        val canPeriod = prefs.doubleSpacePeriod && lang == Lang.EN && now - lastSpaceAt < DOUBLE_SPACE_MS &&
            before.length >= 2 && before.endsWith(" ") && !before.endsWith("  ") &&
            before[before.length - 2].let { it.isLetterOrDigit() || it in ")]}\"'”’»" }
        if (canPeriod) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastSpaceAt = 0
            lastFix = null
        } else {
            val typed = content.word
            val fix = applyAutocorrect(ic)
            if (fix == null && typed.isNotEmpty()) lexicon?.learn(typed)
            ic.commitText(" ", 1)
            noteWords(ic)
            lastFix = fix
            lastSpaceAt = now
        }
        spaceFromSuggestion = false
        suppressed = null
        afterEdit()
    }

    override fun onDelete(repeat: Boolean, wordWise: Boolean) {
        cancelDictation()
        val ic = currentInputConnection ?: return
        val fix = lastFix
        if (fix != null && !repeat) {
            val b = ic.getTextBeforeCursor(fix.corrected.length + 1, 0)?.toString()
            if (b == fix.corrected + " ") {
                // first delete after an autocorrection puts back what was typed
                ic.deleteSurroundingText(fix.corrected.length + 1, 0)
                ic.commitText(fix.original, 1)
                suppressed = fix.original
                lexicon?.learn(fix.original)
                lastFix = null
                afterEdit()
                return
            }
        }
        lastFix = null
        spaceFromSuggestion = false
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (repeat && wordWise) {
            val b = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
            var n = 0
            while (n < b.length && b[b.length - 1 - n].isWhitespace()) n++
            while (n < b.length && !b[b.length - 1 - n].isWhitespace()) n++
            ic.deleteSurroundingText(maxOf(n, 1), 0)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            keyEditAt = SystemClock.uptimeMillis()
        }
        afterEdit()
    }

    override fun onReturn() {
        cancelDictation()
        val ic = currentInputConnection ?: return
        applyAutocorrect(ic)
        val ei = info
        val action = (ei?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnter = (ei?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (ei != null && !noEnter && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            keyEditAt = SystemClock.uptimeMillis()
        }
        lastFix = null
        spaceFromSuggestion = false
        afterEdit()
    }

    override fun onEmoji() {
        cancelDictation()
        kv?.showEmoji()
    }

    override fun onEmojiPicked(emoji: String) {
        cancelDictation()
        val ic = currentInputConnection ?: return
        ic.commitText(emoji, 1)
        lastFix = null
        spaceFromSuggestion = false
        suppressed = null
        afterEdit()
    }

    /** Voice is typed on the phone itself (stt/Dictation); without a model for the language, by the system's voice input. */
    override fun onMic() {
        if (dictation != null) stopDictation()
        else if (canDictate()) startDictation()
        else switchToVoiceInput()
    }

    private fun canDictate() = !secretField && SpeechModel.isBundled(this, lang)

    private fun switchToVoiceInput() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        for (imi in imm.enabledInputMethodList) {
            for (st in imm.getEnabledInputMethodSubtypeList(imi, true)) {
                if (st.mode.equals("voice", ignoreCase = true)) {
                    if (Build.VERSION.SDK_INT >= 28) {
                        @Suppress("DEPRECATION")
                        switchInputMethod(imi.id, st)
                    }
                    return
                }
            }
        }
    }

    override fun onCursorMove(chars: Int, lines: Int) {
        cancelDictation()
        val ic = currentInputConnection ?: return
        if (chars != 0) {
            val ex = ic.getExtractedText(ExtractedTextRequest(), 0)
            if (ex != null && ex.text != null) {
                val len = ex.text.length
                val cur = (if (chars < 0) ex.selectionStart else ex.selectionEnd) + ex.startOffset
                val to = (cur + chars).coerceIn(ex.startOffset, ex.startOffset + len)
                ic.setSelection(to, to)
            } else {
                repeat(abs(chars)) { sendDownUpKeyEvents(if (chars < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
            }
        }
        if (lines != 0) {
            repeat(abs(lines)) { sendDownUpKeyEvents(if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN) }
        }
        lastOwnEditAt = 0
    }

    /** Persian: remember that the last word was typed after the one before it (see Lexicon.noteBigram). */
    private fun noteWords(ic: InputConnection) {
        if (lang != Lang.FA) return
        val t = ic.getTextBeforeCursor(120, 0) ?: return
        val pair = Suggestions.lastTwoWords(t) ?: return
        val before = if (pair.first == null) Lexicon.START_WORD else pair.first
        lexicon?.noteBigram(before, pair.second)
    }

    override fun onSuggestionTap(slot: Int) {
        cancelDictation()
        val c = content
        val ins = c.inserts.getOrNull(slot) ?: return
        val ic = currentInputConnection ?: return
        if (c.word.isNotEmpty()) {
            ic.deleteSurroundingText(c.word.length, 0)
            if (slot == 0) lexicon?.learnNow(c.word) // the quoted word is "keep it as I typed it"
        } else {
            val b = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (b.isNotEmpty() && !b[0].isWhitespace()) ic.commitText(" ", 1)
        }
        ic.commitText("$ins ", 1)
        noteWords(ic)
        spaceFromSuggestion = true
        lastFix = null
        suppressed = null
        afterEdit()
    }

    override fun onPageChanged(page: Page) {
        if (page == Page.ALPHA) updateShift()
    }

    override fun onShiftChanged(shift: KeyboardView.Shift) {
        kv?.invalidate()
    }

    // ---- voice typing ---------------------------------------------------------------------------------------------------
    private var dictation: Dictation? = null
    /** the language being dictated (a language switch ends the dictation) */
    private var dictationLang = Lang.FA
    /** the capitals the field wants where the phrase began (InputType CAP flags; English only) */
    private var draftCaps = 0
    /** the words of the phrase being spoken as they stand in the field (composing text), and the spaces put around them */
    private var draft = ""
    private var draftLead = ""
    private var draftTrail = ""
    private var heardAt = 0L
    /** the mic was tapped before the permission was there: start when the keyboard returns to that app */
    private var micAskedAt = 0L
    private var micAskedBy: String? = null
    private val trimSpeechModel = Runnable { SpeechModel.trim() }
    private val silenceCheck = object : Runnable {
        override fun run() {
            if (dictation == null) return
            if (SystemClock.uptimeMillis() - heardAt > SILENCE_STOP_MS) stopDictation() else main.postDelayed(this, 1000)
        }
    }

    private val dictationListener = object : Dictation.Listener {
        override fun onReady() { kv?.setVoice(KeyboardView.Voice.LISTENING) }
        override fun onLevel(level: Float) { kv?.setVoiceLevel(level) }
        override fun onPartial(text: String) = dictated(text, false)
        override fun onCommit(text: String) = dictated(text, true)
        override fun onEnd(error: String?) = endDictation(error)
    }

    /** the mic was asked for from this app a moment ago, and the permission has been given */
    private fun micWanted(info: EditorInfo?): Boolean = micAskedAt > 0 && SystemClock.uptimeMillis() - micAskedAt < MIC_ASK_MS &&
        info?.packageName == micAskedBy && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** back from the permission dialog the app does not always bring the keyboard up again: ask for it */
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (Build.VERSION.SDK_INT >= 28 && micWanted(attribute)) main.postDelayed({ requestShowSelf(0) }, 150)
    }

    private fun startDictation() {
        val ic = currentInputConnection ?: return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micAskedAt = SystemClock.uptimeMillis()
            micAskedBy = info?.packageName
            startActivity(
                Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MicPermissionActivity.LANG, lang.code),
            )
            return
        }
        val v = kv ?: return
        v.showLetters()
        ic.finishComposingText()
        cancelDelayed()
        seq++   // a suggestion still being computed must not appear under the voice bar
        draft = ""
        heardAt = SystemClock.uptimeMillis()
        v.setVoice(KeyboardView.Voice.PREPARING)
        dictationLang = lang
        dictation = Dictation(this, lang, dictationListener).also { it.start() }
        main.postDelayed(silenceCheck, 1000)
    }

    /** the mic again (or a long silence): the last words are finished, then it ends */
    private fun stopDictation() {
        main.removeCallbacks(silenceCheck)
        kv?.setVoice(KeyboardView.Voice.FINISHING)
        dictation?.stop()
    }

    /** anything else the user does ends it at once; what is written stays */
    private fun cancelDictation() {
        val d = dictation ?: return
        d.cancel()
        endDictation(null)
    }

    private fun dictated(words: String, final: Boolean) {
        val ic = currentInputConnection ?: return
        // a terminal-like field has no composing text: only finished phrases go there
        if (!final && info?.inputType == InputType.TYPE_NULL) return
        var w = if (dictationLang == Lang.FA) {
            // the model writes the Arabic yeh and kaf; Persian text has its own
            words.replace('\u064A', '\u06CC').replace('\u0649', '\u06CC').replace('\u0643', '\u06A9')
        } else {
            // the model writes in lower case
            val i = words.replace(LONE_I, "I")
            if (smartQuotesOn) i.replace('\'', '\u2019') else i
        }
        if (w.isEmpty() && draft.isEmpty()) return
        ic.beginBatchEdit()
        if (draft.isEmpty()) {
            val prev = ic.getTextBeforeCursor(1, 0)?.lastOrNull()
            draftLead = if (prev == null || prev.isWhitespace() || prev in "([{\u00AB\"'\u200C") "" else " "
            // dictating in front of a word: keep it apart
            draftTrail = if (ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true) " " else ""
            draftCaps = if (dictationLang == Lang.EN && prefs.autoCap) capsAt(ic) else 0
        }
        w = capitalise(w, draftCaps)
        val t = if (w.isEmpty()) "" else draftLead + w + draftTrail
        if (final) ic.commitText(t, 1) else ic.setComposingText(t, 1)
        ic.endBatchEdit()
        draft = if (final) "" else t
        heardAt = SystemClock.uptimeMillis()
        lastOwnEditAt = heardAt
    }

    /** the capitals the field wants for a phrase starting here: all, each word, its first letter (a sentence) or none */
    private fun capsAt(ic: InputConnection): Int {
        val type = info?.inputType ?: 0
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return 0
        if (type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) return InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        if (type and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0) return InputType.TYPE_TEXT_FLAG_CAP_WORDS
        // any mode reported here means "at a start" (the start of the text reports WORDS even in a sentence field)
        val before = (ic.getTextBeforeCursor(64, 0)?.toString() ?: "") + draftLead
        return if (TextUtils.getCapsMode(before, before.length, type) != 0) InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else 0
    }

    private fun capitalise(words: String, caps: Int): String = when (caps) {
        InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS -> words.uppercase()
        InputType.TYPE_TEXT_FLAG_CAP_WORDS -> words.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES -> words.replaceFirstChar(Char::uppercaseChar)
        else -> words
    }

    private fun endDictation(error: String?) {
        if (dictation == null) return
        dictation = null
        main.removeCallbacks(silenceCheck)
        currentInputConnection?.finishComposingText()
        draft = ""
        kv?.setVoice(KeyboardView.Voice.OFF)
        if (error != null) {
            val fa = dictationLang == Lang.FA
            val message = if (error == "mic") (if (fa) R.string.voice_mic_error else R.string.voice_mic_error_en)
            else if (fa) R.string.voice_model_error else R.string.voice_model_error_en
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        // what was dictated is meant: the space bar must not "correct" its last word
        suppressed = Suggestions.wordBefore(currentInputConnection?.getTextBeforeCursor(64, 0) ?: "", lang).ifEmpty { null }
        lastFix = null
        spaceFromSuggestion = false
        content = BarContent.EMPTY
        afterEdit()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) SpeechModel.trim()
    }

    // ---- editing helpers ------------------------------------------------------------------------------------------------
    private fun dropSuggestionSpace(ic: InputConnection) {
        val b = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        if (b == " ") ic.deleteSurroundingText(1, 0)
    }

    /** If the bar currently offers an autocorrection for the word before the cursor, applies it. */
    private fun applyAutocorrect(ic: InputConnection): AutoFix? {
        var c = content
        val actual = Suggestions.wordBefore(ic.getTextBeforeCursor(64, 0) ?: "", lang)
        if (actual != c.word) {
            // typing outran the background computation: work it out right here
            c = Suggestions.compute(lexicon, ic.getTextBeforeCursor(64, 0) ?: "", autocorrectOn, predictOn, suppressed, lang)
            content = c
        }
        val repl = c.autoReplacement ?: return null
        if (!autocorrectOn || c.word.isEmpty()) return null
        val before = ic.getTextBeforeCursor(c.word.length, 0)?.toString()?.replace(Suggestions.APOSTROPHE, '\'') ?: return null
        if (before != c.word) return null
        ic.deleteSurroundingText(c.word.length, 0)
        ic.commitText(repl, 1)
        return AutoFix(c.word, repl)
    }

    private fun afterEdit() {
        lastOwnEditAt = SystemClock.uptimeMillis()
        updateShift()
        refreshBar(false)
    }

    private fun updateShift() {
        val v = kv ?: return
        if (lang != Lang.EN) { v.setShift(KeyboardView.Shift.OFF); return }
        if (v.shift == KeyboardView.Shift.LOCK || v.page != Page.ALPHA) return
        val caps = if (prefs.autoCap) currentInputConnection?.getCursorCapsMode(info?.inputType ?: 0) ?: 0 else 0
        v.setShift(if (caps != 0) KeyboardView.Shift.ON else KeyboardView.Shift.OFF)
    }

    private fun cancelDelayed() {
        delayedBar?.let { main.removeCallbacks(it) }
        delayedBar = null
    }

    private fun refreshBar(fromSelection: Boolean) {
        if (kv == null) return
        val ic = currentInputConnection
        if (fromSelection && delayedBar != null) return
        val hasSelection = ic?.getSelectedText(0)?.isNotEmpty() == true
        val before: CharSequence = if (ic == null || hasSelection) "" else ic.getTextBeforeCursor(64, 0) ?: ""
        val mine = ++seq
        val lex = lexicon
        val ac = autocorrectOn
        val pr = predictOn
        val sup = suppressed
        val lg = lang
        worker.post {
            val c = Suggestions.compute(lex, before, ac, pr, sup, lg)
            main.post { if (mine == seq) show(c) }
        }
    }

    private fun show(c: BarContent) {
        val v = kv ?: return
        val prevWord = content.word
        cancelDelayed()
        content = c
        val firstLetter = prevWord.isEmpty() && c.word.isNotEmpty() && c.texts[1].isNotEmpty()
        if (firstLetter) {
            // measured: the literal shows at once, the completions follow ~215 ms later
            v.setBar(arrayOf(c.texts[0], "", ""), -1, SlotLabel.Mode.SWAP)
            val r = Runnable {
                delayedBar = null
                if (content === c) v.setBar(c.texts, c.pill, SlotLabel.Mode.TYPE)
            }
            delayedBar = r
            main.postDelayed(r, COMPLETION_DELAY_MS)
        } else {
            val mode = if (c.word.isNotEmpty() && prevWord.isNotEmpty()) SlotLabel.Mode.TYPE else SlotLabel.Mode.SWAP
            v.setBar(c.texts, c.pill, mode)
        }
    }

    companion object {
        private const val DOUBLE_SPACE_MS = 800L
        /** the iOS keyboard material blurs with σ ≈ 8.1 pt (measured on edge test backgrounds); Android's kernel comes out ~6% narrower */
        private const val BLUR_SIGMA_PT = 8.6f
        /** circular corner radius closest to the container's smooth top corners (27 pt, smoothing 0.8) */
        private const val CONTAINER_CORNER_PT = 28.1f
        private const val MAX_BLUR_PX = 250
        private const val COMPLETION_DELAY_MS = 215L
        /** dictation stops by itself after this long without a new word */
        private const val SILENCE_STOP_MS = 30_000L
        /** how long the speech model stays loaded after the keyboard goes away */
        private const val MODEL_KEEP_MS = 60_000L
        private const val MIC_ASK_MS = 60_000L
        /** how long after a delete / return key the app's report of it is waited for */
        private const val KEY_EDIT_MS = 500L
        /** a dictated "i" on its own (also in "i'm") is the pronoun */
        private val LONE_I = Regex("\\bi\\b")
    }
}
