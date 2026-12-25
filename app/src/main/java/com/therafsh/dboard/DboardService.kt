package com.therafsh.dboard

import android.Manifest
import android.content.ClipboardManager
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
import com.therafsh.dboard.clipboard.ClipboardStore
import com.therafsh.dboard.clipboard.Find
import com.therafsh.dboard.emoji.EmojiData
import com.therafsh.dboard.engine.Answer
import com.therafsh.dboard.engine.Answers
import com.therafsh.dboard.engine.BarContent
import com.therafsh.dboard.engine.Lexicon
import com.therafsh.dboard.engine.OtherLang
import com.therafsh.dboard.engine.Reading
import com.therafsh.dboard.engine.SmartKeys
import com.therafsh.dboard.engine.Suggestions
import com.therafsh.dboard.engine.Swap
import com.therafsh.dboard.shortcuts.Shortcuts
import com.therafsh.dboard.stt.Dictation
import com.therafsh.dboard.stt.ModelDownload
import com.therafsh.dboard.stt.SpeechModel
import com.therafsh.dboard.translate.Translator
import com.therafsh.dboard.ui.KeyboardView
import com.therafsh.dboard.ui.Layouts
import com.therafsh.dboard.ui.MenuItem
import com.therafsh.dboard.ui.Page
import com.therafsh.dboard.ui.ReturnKind
import com.therafsh.dboard.ui.SlotLabel
import com.therafsh.dboard.ui.Theme
import com.therafsh.dboard.ui.Variant
import kotlin.math.abs

/** The input method: turns key events from [KeyboardView] into edits and keeps the QuickType bar up to date. */
class DboardService : InputMethodService(), KeyboardView.Listener {

    /** [word] is the word that was being typed, [original] what was replaced (more than the word when two were joined), [spacing]: only a half-space was put in */
    private class AutoFix(val original: String, val corrected: String, val word: String, val spacing: Boolean,
        /** the text was put into the other language: the one the keyboard was in */
        val back: Lang? = null,
        /** what was typed after [corrected] */
        val tail: String = " ")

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
    private var halfSpacesOn = false
    private var otherOn = false
    private var shortcutsOn = false
    private var answersOn = false
    /** what of a copied text this field may want, the likeliest first */
    private var offerKinds: List<Find.Kind> = emptyList()
    /** something was typed here: what was copied is not what is wanted */
    private var offersOver = false
    /** the copy whose code or number was taken */
    private var offerTaken = 0L
    /** the words right before the one being typed that look like the other language */
    private var run: List<Reading> = emptyList()
    private var smartQuotesOn = true
    private var predictOn = true
    /** a password field: nothing is dictated here by the keyboard itself (iOS has no dictation there either) */
    private var secretField = false
    /** the app asked that nothing be learned from this field (a private browser tab) */
    private var privateField = false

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

    private lateinit var smartKeys: SmartKeys

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        backdrop = GlassBackdrop(this)
        clipboard = ClipboardStore(this)
        clipboard.onChange = { kv?.clipboardChanged() }
        getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
        prefs.registerChangeListener(prefListener)
        ModelDownload.listeners.add(downloads)
        // battery saver or the vendor can switch blurring behind windows on and off while the keyboard is up
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(android.view.WindowManager::class.java)?.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
        }
        window?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val touches = getSharedPreferences(TOUCHES, MODE_PRIVATE)
        smartKeys = SmartKeys({ touches.getString(it, null) }) { m -> touches.edit().apply { for ((k, t) in m) putString(k, t) }.apply() }
        current = this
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
                    if (lg == lang) { lexicon = l; smartKeys.lexicon = l; refreshBar(false) }
                }
            }
            EmojiData.get(applicationContext)   // so that the emoji keyboard opens at once
        }
    }

    override fun onDestroy() {
        dictation?.cancel()
        ModelDownload.listeners.remove(downloads)
        getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        clipboard.close()
        main.removeCallbacks(silenceCheck)
        main.removeCallbacks(trimSpeechModel)
        SpeechModel.trim()
        saveLearned()
        if (current === this) current = null
        prefs.unregisterChangeListener(prefListener)
        if (Build.VERSION.SDK_INT >= 31) getSystemService(android.view.WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(blurListener)
        backdrop.dismiss()
        workerThread.quitSafely()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        v.listener = this
        v.smartKeys = smartKeys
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
        if (!restarting) endTranslation(false)
        this.info = info
        val v = kv ?: return
        if (!restarting) v.showLetters()
        applyTheme()
        v.setPersianFont(prefs.persianSystemFont)
        v.hapticsOn = prefs.haptics
        v.soundOn = prefs.sounds
        if (v.glass != prefs.glass) syncGlass()
        clipboard.sync(prefs.clipboardHistory)   // what was copied while the service was not running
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
        // a search looks for what was typed, and not every one of them knows that a half-space makes no difference
        halfSpacesOn = prefs.halfSpace && cls == InputType.TYPE_CLASS_TEXT && !noSuggest && !secret && !addressy &&
            info.imeOptions and EditorInfo.IME_MASK_ACTION != EditorInfo.IME_ACTION_SEARCH
        offerKinds = if (!prefs.clipOffers || !prefs.clipboardHistory) emptyList() else when (cls) {
            // banks ask for one-time passwords in numeric password fields
            InputType.TYPE_CLASS_NUMBER ->
                if (vari == InputType.TYPE_NUMBER_VARIATION_PASSWORD) listOf(Find.Kind.CODE) else listOf(Find.Kind.CODE, Find.Kind.CARD, Find.Kind.PHONE)
            InputType.TYPE_CLASS_PHONE -> listOf(Find.Kind.PHONE, Find.Kind.CODE, Find.Kind.CARD)
            InputType.TYPE_CLASS_TEXT -> when {
                secret -> emptyList()
                vari == InputType.TYPE_TEXT_VARIATION_URI -> listOf(Find.Kind.LINK)
                addressy && vari != InputType.TYPE_TEXT_VARIATION_FILTER -> listOf(Find.Kind.EMAIL)
                else -> Find.Kind.values().toList()
            }
            else -> emptyList()
        }
        if (!restarting) offersOver = false
        answersOn = prefs.answers && predictOn && cls == InputType.TYPE_CLASS_TEXT && !secret && !addressy
        // an e-mail address is one of the texts people keep, so those fields have them too; the lock screen shows nobody's
        shortcutsOn = cls == InputType.TYPE_CLASS_TEXT && !secret &&
            getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != true
        otherOn = prefs.otherLanguage && predictOn && cls == InputType.TYPE_CLASS_TEXT && !noSuggest && !secret && !addressy
        run = emptyList()
        smartQuotesOn = prefs.smartPunctuation && cls == InputType.TYPE_CLASS_TEXT && !secret && !addressy
        smartKeys.on = prefs.smartKeys && cls == InputType.TYPE_CLASS_TEXT && !noSuggest && !secret && !addressy
        privateField = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        smartKeys.learning = smartKeys.on && !privateField
        smartKeys.lang = lang
        smartKeys.lexicon = lexicon
        if (!restarting) smartKeys.reset()
        if (secret || noSuggest && cls != InputType.TYPE_CLASS_TEXT) predictOn = false
        if (secret) predictOn = false
        secretField = secret
        v.canTranslate = !secret && cls != InputType.TYPE_NULL

        val (variant, startPage) = variantFor(info)
        if (!restarting) v.closePadStrip()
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
        endTranslation(false)
        // the speech model holds ~300 MB: kept a while for the next field, then freed
        main.postDelayed(trimSpeechModel, MODEL_KEEP_MS)
        cancelDelayed()
        kv?.showLetters()
        kv?.resetTouches()
        smartKeys.reset()
        saveLearned()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        translator?.let {   // the field shows the translation; what is typed is in the keyboard's own text
            it.onAppSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            return
        }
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
        smartKeys.reset()
        // a slow app reports our own edit late: while the corrected word still stands before the cursor it can be taken back
        lastFix = lastFix?.takeIf { f -> currentInputConnection?.getTextBeforeCursor(f.corrected.length + f.tail.length, 0)?.toString() == f.corrected + f.tail }
        updateShift()
        refreshBar(true)
    }

    // ---- languages ------------------------------------------------------------------------------------------------------
    /** the language the user last typed in, if it is still enabled */
    private fun currentLanguage(): Lang {
        val enabled = prefs.languages
        return if (prefs.lang in enabled) prefs.lang else enabled.first()
    }

    override fun onLanguage() {
        val enabled = prefs.languages
        if (enabled.size < 2) return
        switchLanguage(enabled[(enabled.indexOf(lang) + 1).mod(enabled.size)])
    }

    // ---- the globe's menu and the clipboard history ------------------------------------------------------------------------
    private lateinit var clipboard: ClipboardStore
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val last = clipboard.latest
        clipboard.sync(prefs.clipboardHistory)
        if (clipboard.latest !== last && isInputViewShown && dictation == null) { offersOver = false; refreshBar(false) }
    }

    /** the codes and numbers in the text copied last, while it is fresh */
    private fun offers(): List<Find> {
        if (offerKinds.isEmpty() || offersOver || translator != null) return emptyList()
        val clip = clipboard.latest ?: return emptyList()
        if (clip.time == offerTaken || System.currentTimeMillis() - clip.time !in 0..OFFER_MS) return emptyList()
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) return emptyList()
        return clip.finds.filter { it.kind in offerKinds }.sortedBy { offerKinds.indexOf(it.kind) }.take(2)
    }

    override fun onMenuItem(item: MenuItem) {
        when (item) {
            MenuItem.CLIPBOARD -> {
                cancelDictation()
                kv?.clipboardOn = prefs.clipboardHistory
                kv?.showClipboard(clipboard)
            }
            MenuItem.TRANSLATE -> if (translator == null) startTranslation() else endTranslation(true)
            MenuItem.SHORTCUTS -> startActivity(Intent(this, ShortcutsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            MenuItem.SETTINGS -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            MenuItem.CHANGE_KEYBOARD -> (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    // ---- live translation -------------------------------------------------------------------------------------------------
    private var translator: Translator? = null

    /** while translating, everything the keyboard types and reads is the translator's own text rather than the app's field */
    override fun getCurrentInputConnection(): InputConnection? = translator?.source ?: super.getCurrentInputConnection()

    private fun appConnection(): InputConnection? = super.getCurrentInputConnection()

    private val translatorListener = object : Translator.Listener {
        override fun onTranslatorChanged() { kv?.invalidate() }
        override fun onTranslatorCleared() { textReplaced() }
    }

    private fun startTranslation() {
        val v = kv ?: return
        cancelDictation()
        v.showLetters()
        currentInputConnection?.finishComposingText()
        val t = Translator(v, prefs.translateTo, ::appConnection, translatorListener)
        translator = t
        v.setTranslator(t)
        typeIn(t.from)
        textReplaced()
    }

    /** [keepText]: see [Translator.close] */
    private fun endTranslation(keepText: Boolean) {
        val t = translator ?: return
        cancelDictation()
        t.close(keepText)
        translator = null
        kv?.setTranslator(null)
        textReplaced()
    }

    override fun onTranslateSwap() {
        val t = translator ?: return
        cancelDictation()
        t.swap()
        prefs.translateTo = t.target
        typeIn(t.from)
    }

    override fun onTranslateClose() = endTranslation(true)

    private fun typeIn(l: Lang) { if (l != lang && l in prefs.languages) switchLanguage(l) }

    /** the keyboard now edits another text: nothing remembered about the last word applies */
    private fun textReplaced() {
        smartKeys.reset()
        lastFix = null
        suppressed = null
        spaceFromSuggestion = false
        content = BarContent.EMPTY
        afterEdit()
    }

    override fun onClipPicked(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        smartKeys.reset()
        // what was pasted is meant: the space bar must not "correct" its last word
        suppressed = Suggestions.wordBefore(ic.getTextBeforeCursor(64, 0) ?: "", lang).ifEmpty { null }
        lastFix = null
        spaceFromSuggestion = false
        kv?.showLetters()
        afterEdit()
    }

    /** the subtype (language) the system last reported; only a *change* afterwards is taken as the user's choice */
    private var systemSubtype: String? = null
    /** when the keyboard itself last told the system its language: the reports that follow may still be of older switches */
    private var announcedAt = 0L

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val tag = newSubtype?.let { subtypeTag(it) } ?: return
        val first = systemSubtype == null
        val changed = systemSubtype != tag
        systemSubtype = tag
        if (first || !changed) return
        // answering a late report with a switch of our own would bring the next late report, and the two would never settle
        if (SystemClock.uptimeMillis() - announcedAt < ANNOUNCE_MS) return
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
            announcedAt = SystemClock.uptimeMillis()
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
        smartKeys.lang = next
        smartKeys.lexicon = lexicon
        smartKeys.reset()
        run = emptyList()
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
    override fun onText(text: String, smart: Boolean, tap: SmartKeys.Tap?) {
        cancelDictation()
        val ic = currentInputConnection ?: return
        val c0 = text.firstOrNull() ?: return
        val text = if (smart) smartQuote(ic, text) else text
        offersOver = true
        val punct = text.length == 1 && !c0.isLetterOrDigit() && c0 != '\'' && c0 != Suggestions.APOSTROPHE &&
            c0 != Suggestions.ZWNJ && Character.getType(c0) != Character.NON_SPACING_MARK.toInt()
        if (punct && spaceFromSuggestion && c0 in ".,!?;:") dropSuggestionSpace(ic)
        if (punct) finishWord(ic) else smartKeys.typed(text, tap)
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
            val fix = finishWord(ic)
            val typed = content.word
            val reading = content.reading
            // what looks like the other language is no new word of this one
            val foreign = reading?.sure == true
            if ((fix == null || fix.spacing) && typed.isNotEmpty() && !foreign && !privateField) lexicon?.learn(typed)
            val text = ic.getTextBeforeCursor(RUN_CHARS, 0) ?: ""
            run = if (reading == null || fix != null || !text.endsWith(reading.typed)) emptyList()
                else (OtherLang.standing(run, text, reading.typed) + reading).takeLast(RUN_WORDS)
            ic.commitText(" ", 1)
            if (!foreign) noteWords(ic)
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
            val b = ic.getTextBeforeCursor(fix.corrected.length + fix.tail.length, 0)?.toString()
            if (b == fix.corrected + fix.tail) {
                // first delete after an autocorrection puts back what was typed
                ic.deleteSurroundingText(b.length, 0)
                ic.commitText(fix.original, 1)
                if (fix.back != null && fix.back != lang) switchLanguage(fix.back)
                run = emptyList()
                suppressed = if (fix.back == null) fix.original else fix.word
                if (fix.back != null) {
                    // nothing to learn: the text was only read another way
                } else if (fix.spacing) {
                    if (!privateField) lexicon?.keepPlain(fix.original, false)
                } else {
                    if (!privateField) lexicon?.learn(fix.original)
                    smartKeys.undone(fix.corrected)
                }
                smartKeys.reset()
                lastFix = null
                afterEdit()
                return
            }
        }
        lastFix = null
        spaceFromSuggestion = false
        val sel = ic.getSelectedText(0)
        if (sel.isNullOrEmpty()) smartKeys.deletedOne(repeat) else smartKeys.reset()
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
        finishWord(ic)
        // the first return ends the text being translated, the next one is the app's
        if (translator?.finish() == true) return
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
        smartKeys.reset()
        lastFix = null
        spaceFromSuggestion = false
        suppressed = null
        afterEdit()
    }

    /**
     * Voice is typed on the phone itself (stt/Dictation). The language's model is downloaded first: the bar offers it with
     * its size, and a tap on the bar or the microphone again starts it.
     */
    override fun onMic() {
        val v = kv ?: return
        if (dictation != null) stopDictation()
        else if (secretField) switchToVoiceInput()
        else if (canDictate()) startDictation()
        else when (v.voice) {
            KeyboardView.Voice.OFFER -> { ModelDownload.start(this, lang); showDownload(v) }
            KeyboardView.Voice.DOWNLOADING -> v.setVoice(KeyboardView.Voice.OFF)   // it goes on out of sight
            else -> showDownload(v)
        }
    }

    private fun canDictate() = !secretField && SpeechModel.isReady(this, lang)

    /** the offer, or how far the download is */
    private fun showDownload(v: KeyboardView) {
        v.showLetters()
        v.voicePercent = ModelDownload.percent(lang) ?: 0
        v.setVoice(if (ModelDownload.percent(lang) == null) KeyboardView.Voice.OFFER else KeyboardView.Voice.DOWNLOADING)
        if (!v.hasBar) Toast.makeText(this, v.voiceLabel(), Toast.LENGTH_SHORT).show()
    }

    private val downloads = object : ModelDownload.Listener {
        override fun onDownloadProgress(lang: Lang) {
            val v = kv ?: return
            if (lang != this@DboardService.lang || v.voice != KeyboardView.Voice.DOWNLOADING) return
            val percent = ModelDownload.percent(lang)
            if (percent == null) v.setVoice(KeyboardView.Voice.OFF) else v.voicePercent = percent
        }

        override fun onDownloadEnd(lang: Lang, failure: ModelDownload.Failure?) {
            val v = kv ?: return
            if (lang == this@DboardService.lang && (v.voice == KeyboardView.Voice.DOWNLOADING || v.voice == KeyboardView.Voice.OFFER)) {
                v.setVoice(KeyboardView.Voice.OFF)
            }
            if (!isInputViewShown) return
            val fa = lang == Lang.FA
            val message = when (failure) {
                null -> if (fa) R.string.voice_downloaded else R.string.voice_downloaded_en
                ModelDownload.Failure.SPACE -> if (fa) R.string.voice_no_space else R.string.voice_no_space_en
                ModelDownload.Failure.CONNECTION -> if (fa) R.string.voice_download_error else R.string.voice_download_error_en
            }
            Toast.makeText(this@DboardService, message, Toast.LENGTH_LONG).show()
        }
    }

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
        smartKeys.reset()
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
        if (lang != Lang.FA || privateField) return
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
        c.answers.firstOrNull { it.slot == slot }?.let { return takeAnswer(ic, it.typed, it.full) }
        c.swaps.firstOrNull { it.slot == slot }?.let { return takeSwap(ic, c, it) }
        val pill = slot == c.pill
        if (c.word.isNotEmpty()) {
            ic.deleteSurroundingText(if (pill) c.span.length else c.word.length, 0)
            if (slot == 0 && !privateField) { // the quoted word is "keep it as I typed it"
                if (c.spacing) lexicon?.keepPlain(c.span, true) else lexicon?.learnNow(c.word)
                if (c.reading?.sure == true) lexicon?.keepPlain(c.word.lowercase(), true)
            }
        } else {
            val b = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (b.isNotEmpty() && !b[0].isWhitespace()) ic.commitText(" ", 1)
        }
        // a chosen ending belongs to the word before it as much as a typed one
        val lex = lexicon
        val join = if (halfSpacesOn && lex != null && !pill && (slot > 0 || c.word.isEmpty()))
            Suggestions.joinBefore(lex, ic.getTextBeforeCursor(64, 0) ?: "", ins)?.takeUnless { lex.keptPlain(it.first) } else null
        if (join != null) ic.deleteSurroundingText(join.first.length - ins.length, 0)
        ic.commitText((join?.second ?: ins) + " ", 1)
        if (smartKeys.learning) lexicon?.noteWord(ins)
        smartKeys.reset()
        noteWords(ic)
        spaceFromSuggestion = true
        lastFix = null
        suppressed = null
        afterEdit()
    }

    /** Puts one of the user's own texts, a result or a date in the place of what was typed for it. No space after it: it may be all the field wants. */
    private fun takeAnswer(ic: InputConnection, typed: String, full: String) {
        if (typed.isEmpty()) {
            offerTaken = clipboard.latest?.time ?: 0L
        } else {
            if (ic.getTextBeforeCursor(typed.length, 0)?.toString() != typed) return refreshBar(false)
            ic.deleteSurroundingText(typed.length, 0)
        }
        ic.commitText(full, 1)
        smartKeys.reset()
        run = emptyList()
        spaceFromSuggestion = false
        lastFix = AutoFix(typed, full, Suggestions.wordBefore(typed, lang), false, lang, "")
        // it is meant as it is: the space bar must not "correct" its last word
        suppressed = Suggestions.wordBefore(ic.getTextBeforeCursor(64, 0) ?: "", lang).ifEmpty { null }
        afterEdit()
    }

    /** Puts text that was typed in the wrong language right; the keyboard follows, except after Persian in Latin letters: more of it may come. */
    private fun takeSwap(ic: InputConnection, c: BarContent, s: Swap) {
        if (ic.getTextBeforeCursor(s.from.length, 0)?.toString() != s.from) return refreshBar(false)
        val was = lang
        ic.deleteSurroundingText(s.from.length, 0)
        ic.commitText(s.to + " ", 1)
        if (!s.latin) switchLanguage(s.lang)
        if (smartKeys.learning) for (w in s.to.split(' ')) lexicons[s.lang.ordinal]?.noteWord(w)
        smartKeys.reset()
        run = emptyList()
        noteWords(ic)
        spaceFromSuggestion = true
        lastFix = AutoFix(s.from, s.to, c.word, false, was)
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
        smartKeys.reset()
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
        val d = dictation
        if (d == null) {
            // the offer or the progress of a download is in the way of the suggestions
            kv?.setVoice(KeyboardView.Voice.OFF)
            return
        }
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
        val text = ic.getTextBeforeCursor(if (run.isEmpty()) 64 else RUN_CHARS, 0) ?: ""
        if (Suggestions.wordBefore(text, lang) != c.word || c.span != c.word && !text.endsWith(c.span)) {
            // typing outran the background computation: work it out right here
            c = suggester()(text)
            content = c
        }
        val repl = c.autoReplacement ?: return null
        if (!(autocorrectOn || c.spacing) || c.word.isEmpty()) return null
        val before = ic.getTextBeforeCursor(c.span.length, 0)?.toString()?.replace(Suggestions.APOSTROPHE, '\'') ?: return null
        if (before != c.span) return null
        ic.deleteSurroundingText(c.span.length, 0)
        ic.commitText(repl, 1)
        return AutoFix(c.span, repl, c.word, c.spacing)
    }

    /** The word before the cursor is complete: corrects it if that is due, and learns from the touches that typed it. */
    private fun finishWord(ic: InputConnection): AutoFix? {
        val fix = applyAutocorrect(ic)
        // the touches are matched letter by letter: a half-space that was put in is not one of them
        val fixed = if (fix == null) null else if (fix.spacing) fix.word
            else if (Suggestions.ZWNJ in fix.word) fix.corrected else fix.corrected.replace(Suggestions.ZWNJ.toString(), "")
        val kept = fixed ?: if (smartKeys.learning) Suggestions.wordBefore(ic.getTextBeforeCursor(64, 0) ?: "", lang) else ""
        smartKeys.wordDone(fix?.word ?: kept, kept)
        return fix
    }

    private fun saveLearned() {
        for (l in lexicons) l?.flushBigrams()
        smartKeys.save()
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
        val hasSelection = ic?.getSelectedText(0)?.isNotEmpty() == true
        val before: CharSequence = if (ic == null || hasSelection) "" else ic.getTextBeforeCursor(if (run.isEmpty()) 64 else RUN_CHARS, 0) ?: ""
        smartKeys.text = if (ic == null || hasSelection) null else before
        if (fromSelection && delayedBar != null) return
        val mine = ++seq
        val suggest = suggester()
        worker.post {
            val c = suggest(before)
            main.post { if (mine == seq) show(c) }
        }
    }

    /** the way from a text to its suggestions, with everything it needs as it is now: it may run on the worker */
    private fun suggester(): (CharSequence) -> BarContent {
        val words = wordSuggester()
        // what is typed for the translator goes to its server: the user's address and card number do not
        val own = if (shortcutsOn && translator == null) Shortcuts.get(this).all else emptyList()
        val answers = answersOn
        val copied = offers()
        if (own.isEmpty() && !answers && copied.isEmpty()) return words
        val most = if (run.isEmpty()) 64 else RUN_CHARS
        return suggest@{ t ->
            val c = words(t)
            if (copied.isNotEmpty() && (t.isEmpty() || t.last().isWhitespace())) {
                return@suggest copied.foldIndexed(c) { i, all, f -> all.withAnswer(Answer(i + 1, "", f.value, f.label)) }
            }
            Shortcuts.match(own, t)?.let { (typed, s) -> c.withShortcut(typed, s.text) }
                ?: (if (answers) Answers.find(t, t.length < most, java.time.LocalDate.now()) else null)?.let(c::withAnswer) ?: c
        }
    }

    private fun wordSuggester(): (CharSequence) -> BarContent {
        val lex = lexicon
        val ac = autocorrectOn
        val pr = predictOn
        val sup = suppressed
        val lg = lang
        val hs = halfSpacesOn
        val v = kv
        val otherLang = if (otherOn) prefs.languages.firstOrNull { it != lg } else null
        val other = otherLang?.let { lexicons[it.ordinal] }
        if (lex == null || other == null || v == null) return { t -> Suggestions.compute(lex, t, ac, pr, sup, lg, hs) }
        val touches = smartKeys.lastTouches()
        val here = v.lettersOf(lg)
        val there = v.lettersOf(otherLang)
        val wrong = run
        return { t ->
            val c = Suggestions.compute(lex, t, ac, pr, sup, lg, hs)
            val before = OtherLang.standing(wrong, t, c.word)
            val now = if (c.word.isEmpty() || c.word == sup || !t.endsWith(c.word)) null
                else OtherLang.read(lex, other, t, c.word, touches?.takeIf { l -> l.count { it.letter } == c.word.length }, here, there, before.lastOrNull())
            if (now == null && before.isEmpty()) c else OtherLang.offer(c, now, before, other, hs)
        }
    }

    private fun show(c: BarContent) {
        val v = kv ?: return
        val prevWord = content.word
        v.setPadOffer(c.answers.firstOrNull { it.typed.isEmpty() }?.label)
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
        private const val TOUCHES = "dboard_touches"
        /** the running keyboard: what it has learned is in its memory too and has to be forgotten there as well */
        private var current: DboardService? = null

        /** Forgets what was learned from typing: your words and pairs of words, and how you hit the keys. Main thread. */
        fun forgetLearned(context: android.content.Context) {
            for (l in Lang.values()) Lexicon.peek(l)?.forgetAll()
            Lexicon.clearStored(context)
            current?.smartKeys?.forget()
            context.getSharedPreferences(TOUCHES, MODE_PRIVATE).edit().clear().apply()
        }

        /** how long the system may take to report a language the keyboard has chosen */
        private const val ANNOUNCE_MS = 1500L
        /** how long after a copy the codes and numbers in it are offered */
        private const val OFFER_MS = 180_000L
        /** how many words of the wrong language are put right at once, and the text that may take */
        private const val RUN_WORDS = 10
        private const val RUN_CHARS = 240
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
