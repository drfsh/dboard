package com.therafsh.dboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.therafsh.dboard.engine.Lexicon
import com.therafsh.dboard.engine.Suggestions
import com.therafsh.dboard.stt.ModelDownload
import com.therafsh.dboard.stt.SpeechModel

/** Setup screen: switch the keyboard on, pick it, try it, and a few preferences. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private var dp = 1f
    private lateinit var spellState: TextView
    private lateinit var voiceState: TextView
    private lateinit var voiceAllow: TextView

    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        dp = resources.displayMetrics.density
        // the test hooks of the debug build: another app must not be able to start them
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && intent.hasExtra("selftest")) runSelfTest()
        if (debuggable && intent.hasExtra("spelltest")) runSpellTest(intent.getStringExtra("spelltest") ?: "fa")
        if (debuggable && intent.hasExtra("bench")) runBench()
        if (debuggable) intent.getStringExtra("autocorrect")?.let { prefs.autocorrect = it == "1" }
        intent.getStringExtra("glass")?.let { prefs.glass = it == "1" }
        intent.getStringExtra("fafont")?.let { prefs.persianSystemFont = it == "1" }
        intent.getStringExtra("lang")?.let { prefs.lang = Lang.of(it) }
        intent.getStringExtra("transparency")?.toIntOrNull()?.let { prefs.glassTransparency = it }
        intent.getStringExtra("blur")?.toIntOrNull()?.let { prefs.glassBlur = it }
        intent.getStringExtra("pattern")?.let { status = TextView(this); setupPatternPage(it); return }

        val bg = Color.rgb(242, 242, 247)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(px(20), px(28), px(20), px(28))
        }

        root.addView(TextView(this).apply {
            text = "dboard"
            textSize = 34f
            setTextColor(Color.BLACK)
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "A keyboard drawn to the measurements of the iOS one."
            textSize = 15f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(0, px(4), 0, px(18))
        })

        status = TextView(this).apply { textSize = 15f; setTextColor(Color.rgb(60, 60, 67)); setPadding(0, 0, 0, px(10)) }
        root.addView(status)

        root.addView(button("1  Turn the keyboard on") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(button("2  Switch to dboard") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })

        root.addView(section("Try it"))
        val field = EditText(this).apply {
            hint = "Type here"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP
            background = card()
            setPadding(px(14), px(12), px(14), px(12))
            tag = "scratch"
            applyKind(this, intent.getStringExtra("kind"))
        }
        root.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(section("Appearance"))
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; background = card() }
        val modes = listOf("system" to "Automatic", "light" to "Light", "dark" to "Dark")
        for ((key, label) in modes) {
            group.addView(RadioButton(this).apply {
                text = label
                id = View.generateViewId()
                tag = key
                isChecked = prefs.theme == key
                setPadding(px(8), px(10), px(14), px(10))
            })
        }
        group.setOnCheckedChangeListener { g, id -> prefs.theme = g.findViewById<View>(id).tag as String }
        root.addView(group)

        // Liquid Glass: the translucent keyboard, with a few bubbles right behind it to see it work
        val glassBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        glassBox.addView(toggle("Liquid Glass", prefs.glass) { prefs.glass = it })
        glassBox.addView(TextView(this).apply {
            text = "A translucent keyboard, like the one on iOS: the app behind it shows through, blurred. " +
                "The blur needs Android 12 or newer; without it the keyboard is a flat tint."
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(14))
        })
        // how see-through and how blurred – 50 is the iOS look, both apply to the open keyboard at once
        val blurOk = Build.VERSION.SDK_INT >= 31 && getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        val sliders = ArrayList<SeekBar>()
        val transparency = slider("Transparency", prefs.glassTransparency) { prefs.glassTransparency = it }
        val blur = slider("Blur", prefs.glassBlur, blurOk) { prefs.glassBlur = it }
        sliders += transparency.second; sliders += blur.second
        glassBox.addView(transparency.first)
        glassBox.addView(blur.first)
        glassBox.addView(TextView(this).apply {
            text = (if (blurOk) "" else "This device does not blur behind the keyboard (needs Android 12 with window blur on), so only the transparency applies.\n") +
                "50% is the iOS look. Reset puts both back."
            textSize = 12f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), px(2), px(16), px(2))
        })
        glassBox.addView(TextView(this).apply {
            text = "Reset"
            textSize = 15f
            setTextColor(Color.rgb(0, 122, 255))
            setPadding(px(16), px(8), px(16), px(14))
            setOnClickListener {
                prefs.glassTransparency = 50; prefs.glassBlur = 50
                transparency.second.progress = 50; blur.second.progress = 50
            }
        })
        fun sliderState(on: Boolean) {
            for (sb in sliders) { sb.isEnabled = on && (sb !== blur.second || blurOk); (sb.parent as View).alpha = if (sb.isEnabled) 1f else 0.4f }
        }
        sliderState(prefs.glass)
        (glassBox.getChildAt(0) as Switch).setOnCheckedChangeListener { _, c -> prefs.glass = c; sliderState(c) }
        root.addView(glassBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12) })
        root.addView(bubbles())

        root.addView(section("Languages"))
        val langBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        for (l in Lang.values()) {
            lateinit var sw: Switch
            sw = toggle(l.label, l in prefs.languages) { on ->
                val cur = prefs.languages.toMutableList()
                if (on) { if (l !in cur) cur += l } else if (cur.size > 1) cur -= l else sw.isChecked = true   // keep one on
                prefs.languages = Lang.values().filter { it in cur }
                if (prefs.lang !in prefs.languages) prefs.lang = prefs.languages.first()
            }
            langBox.addView(sw)
        }
        langBox.addView(toggle("Persian in the phone's own font", prefs.persianSystemFont) { prefs.persianSystemFont = it })
        root.addView(langBox)

        // The red underlines in other apps come from the phone's spell checker, not from the keyboard. Many of them know no Persian
        // and mark every Persian word; dboard has a spell checker of its own that knows the keyboard's word lists.
        root.addView(section("Spelling"))
        val spellBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        spellState = TextView(this).apply { textSize = 14f; setTextColor(Color.rgb(60, 60, 67)); setPadding(px(16), px(14), px(16), px(4)) }
        spellBox.addView(spellState)
        spellBox.addView(TextView(this).apply {
            text = "Choose the spell checker"
            textSize = 15f
            setTextColor(Color.rgb(0, 122, 255))
            setPadding(px(16), px(8), px(16), px(14))
            setOnClickListener { openSpellCheckerSettings() }
        })
        root.addView(spellBox)

        root.addView(section("Voice typing"))
        val voiceBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        voiceState = TextView(this).apply { textSize = 14f; setTextColor(Color.rgb(60, 60, 67)); setPadding(px(16), px(14), px(16), px(14)) }
        voiceBox.addView(voiceState)
        for (lang in listOf(Lang.FA, Lang.EN)) voiceBox.addView(modelRow(lang))
        voiceAllow = TextView(this).apply {
            text = "Allow the microphone"
            textSize = 15f
            setTextColor(Color.rgb(0, 122, 255))
            setPadding(px(16), 0, px(16), px(14))
            setOnClickListener { startActivity(Intent(this@MainActivity, MicPermissionActivity::class.java)) }
        }
        voiceBox.addView(voiceAllow)
        root.addView(voiceBox)

        root.addView(section("Clipboard"))
        val clipBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        clipBox.addView(toggle("Clipboard history", prefs.clipboardHistory) { prefs.clipboardHistory = it })
        clipBox.addView(TextView(this).apply {
            text = "Hold the globe key and choose Clipboard to see, pin or delete what you copied. It stays on this phone; " +
                "texts marked as secret, such as those of password managers, are not kept."
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(14))
        })
        clipBox.addView(toggle("Offer copied codes and numbers", prefs.clipOffers) { prefs.clipOffers = it })
        clipBox.addView(TextView(this).apply {
            text = "For three minutes after you copy a text, the bar offers the one-time code, bank card, account or phone number, link or " +
                "e-mail address in it; number fields show it above the keys. It is found on this phone and needs the clipboard history."
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(14))
        })
        root.addView(clipBox)

        root.addView(section(getString(R.string.shortcuts_title)))
        root.addView(button("Edit text shortcuts") { startActivity(Intent(this, ShortcutsActivity::class.java)) })

        root.addView(section("Translator"))
        root.addView(TextView(this).apply {
            text = "Hold the globe key and choose Translate: what you type above the keys appears in the app in the other language " +
                "(Persian or English). That text is sent over the internet to MyMemory (mymemory.translated.net), a free service with a " +
                "daily limit; do not translate passwords or other secrets. Nothing else you type is sent."
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            background = card()
            setPadding(px(16), px(14), px(16), px(14))
        })

        root.addView(section("Typing"))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card() }
        box.addView(toggle("Auto-correction", prefs.autocorrect) { prefs.autocorrect = it })
        box.addView(toggle("Automatic half-space (Persian)", prefs.halfSpace) { prefs.halfSpace = it })
        box.addView(TextView(this).apply {
            text = "Puts in the missing half-space when you finish a word:\n" +
                "\u2066«میخواهم», «می خواهم» \u2192 «می\u200cخواهم»\u2069\n\u2066«کتاب ها» \u2192 «کتاب\u200cها»\u2069\n" +
                "Press delete right after it to get back what you typed; do that twice for a word and it is left alone. " +
                "Search fields are never changed."
            textDirection = android.view.View.TEXT_DIRECTION_LTR
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(8))
        })
        box.addView(toggle("Language detection", prefs.otherLanguage) { prefs.otherLanguage = it })
        box.addView(TextView(this).apply {
            text = "Forgot to switch the language, or wrote Persian in Latin letters? The bar offers what you meant; tap it to replace the text:\n" +
                "\u2066sghl \u2192 سلام\u2069\n\u2066اثممخ \u2192 hello\u2069\n\u2066salam khobi \u2192 سلام خوبی\u2069\n" +
                "Nothing is changed unless you tap it, and delete right after it brings your text back. Tap the quoted word to keep a word as it is."
            textDirection = android.view.View.TEXT_DIRECTION_LTR
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(8))
        })
        box.addView(toggle("Sums and dates", prefs.answers) { prefs.answers = it })
        box.addView(TextView(this).apply {
            text = "The bar offers the result of a sum, and the date for a word:\n" +
                "\u206625000*3 \u2192 75000\u2069\n\u206625000*3= \u2192 25000*3=75000\u2069\n\u2066200000-15% \u2192 170000\u2069\n" +
                "\u2066فردا \u2192 شنبه ۵ دی\u2069\n\u2066تاریخ \u2192 ۱۴۰۵/۱۰/۰۴\u2069\n" +
                "Nothing is changed unless you tap it, and delete right after it brings your text back."
            textDirection = android.view.View.TEXT_DIRECTION_LTR
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(8))
        })
        box.addView(toggle("Smart keys", prefs.smartKeys) { prefs.smartKeys = it })
        box.addView(TextView(this).apply {
            text = "When your finger lands near the edge of two letters, the likelier one is typed. The keyboard learns from your own words " +
                "and from how you hit the keys. What it learns stays on this phone; password fields and incognito pages teach it nothing. " +
                "Delete a letter and the next touch types exactly the key you hit."
            textSize = 13f
            setTextColor(Color.rgb(110, 110, 115))
            setPadding(px(16), 0, px(16), px(8))
        })
        box.addView(TextView(this).apply {
            text = "Forget what was learned"
            textSize = 15f
            setTextColor(Color.rgb(0, 122, 255))
            setPadding(px(16), px(8), px(16), px(14))
            setOnClickListener {
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Forget what was learned?")
                    .setMessage("Your own words, the words you use together and how you hit the keys are erased, in every language. This cannot be undone.")
                    .setPositiveButton("Forget") { _, _ -> DboardService.forgetLearned(applicationContext) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        })
        box.addView(toggle("Predictive text", prefs.predictive) { prefs.predictive = it })
        box.addView(toggle("Auto-capitalisation", prefs.autoCap) { prefs.autoCap = it })
        box.addView(toggle("“.” shortcut (double-tap space)", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        box.addView(toggle("Smart punctuation (curly quotes)", prefs.smartPunctuation) { prefs.smartPunctuation = it })
        box.addView(toggle("Haptic feedback", prefs.haptics) { prefs.haptics = it })
        box.addView(toggle("Key click sound", prefs.sounds) { prefs.sounds = it })
        root.addView(box)

        val scroll = ScrollView(this).apply { setBackgroundColor(bg); addView(root); isFillViewport = true }
        setContentView(scroll)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 30) {
            // The page runs edge to edge and is not pushed up by the keyboard: it slides under the keyboard (translucent with
            // Liquid Glass) and the padding at its end keeps the last cards reachable above it.
            window.setDecorFitsSystemWindows(false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            )
            scroll.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                root.setPadding(px(20), bars.top + px(28), px(20), maxOf(bars.bottom, ime.bottom) + px(28))
                insets
            }
        }
    }

    /** a labelled 0…100 slider; the pair is (the row, the bar) */
    private fun slider(label: String, value: Int, enabled: Boolean = true, onChange: (Int) -> Unit): Pair<View, SeekBar> {
        val blue = Color.rgb(0, 122, 255)
        val shown = TextView(this).apply { textSize = 15f; setTextColor(Color.rgb(60, 60, 67)) }
        fun text(v: Int) = "$v%" + if (v == 50) "  (iOS)" else ""
        val name = TextView(this).apply { text = label; textSize = 15f; setTextColor(Color.BLACK) }
        val bar = SeekBar(this).apply {
            max = 100
            progress = value
            isEnabled = enabled
            progressTintList = android.content.res.ColorStateList.valueOf(blue)
            thumbTintList = android.content.res.ColorStateList.valueOf(blue)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    shown.text = text(p)
                    if (fromUser) onChange(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        shown.text = text(value)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(shown)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(0))
            addView(head)
            addView(bar)
        }
        return row to bar
    }

    /** a short chat in the iOS colours – something to look at through the glass */
    private fun bubbles(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(14), 0, 0) }
        fun bubble(text: String, fill: Int, ink: Int, end: Boolean) = TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(ink)
            setPadding(px(14), px(8), px(14), px(9))
            background = GradientDrawable().apply { setColor(fill); cornerRadius = 18f * dp }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = if (end) Gravity.END else Gravity.START
                topMargin = px(6)
                if (end) marginStart = px(60) else marginEnd = px(60)
            }
        }
        val blue = Color.rgb(0, 122, 255)
        val grey = Color.rgb(229, 229, 234)
        col.addView(bubble("Is the keyboard glassy yet?", grey, Color.BLACK, false))
        col.addView(bubble("Open it and scroll this page up – it slides underneath", blue, Color.WHITE, true))
        col.addView(bubble("Whoa, I can see the colours through it", Color.rgb(52, 199, 89), Color.WHITE, false))
        col.addView(bubble("That is the blur doing its job", blue, Color.WHITE, true))
        col.addView(bubble("Turn it off above if you like the solid look better", Color.rgb(255, 149, 0), Color.WHITE, false))
        return col
    }

    /** the calibration page is driven by intent extras; a new intent builds the page again */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("glass")?.let { prefs.glass = it == "1" }
        val kind = intent.getStringExtra("pattern")
        if (kind != null) setupPatternPage(kind) else recreate()
    }

    // ---- the speech models ----------------------------------------------------------------------------------------------
    private val modelStates = HashMap<Lang, Pair<TextView, TextView>>()
    private val downloads = object : ModelDownload.Listener {
        override fun onDownloadProgress(lang: Lang) = showModel(lang, null)
        override fun onDownloadEnd(lang: Lang, failure: ModelDownload.Failure?) = showModel(lang, failure)
    }

    private fun modelRow(lang: Lang): View {
        val state = TextView(this).apply { textSize = 15f; setTextColor(Color.BLACK) }
        val action = TextView(this).apply { textSize = 15f; setTextColor(Color.rgb(0, 122, 255)); setPadding(px(16), px(10), px(16), px(10)) }
        action.setOnClickListener {
            when {
                ModelDownload.percent(lang) != null -> ModelDownload.cancel(lang)
                SpeechModel.isReady(this, lang) -> SpeechModel.delete(this, lang)
                else -> ModelDownload.start(this, lang)
            }
            showModel(lang, null)
        }
        modelStates[lang] = state to action
        showModel(lang, null)
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), 0, 0, px(4))
            addView(state, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(action)
        }
    }

    private fun showModel(lang: Lang, failure: ModelDownload.Failure?) {
        val (state, action) = modelStates[lang] ?: return
        val name = if (lang == Lang.FA) "Persian" else "English"
        val percent = ModelDownload.percent(lang)
        val ready = SpeechModel.isReady(this, lang)
        state.text = name + when {
            percent != null -> " – downloading, $percent%"
            ready -> " – ready"
            failure == ModelDownload.Failure.SPACE -> " – not enough free space"
            failure != null -> " – the download failed"
            else -> " (${SpeechModel.source(lang).megabytes} MB)"
        }
        action.text = if (percent != null) "Cancel" else if (ready) "Delete" else "Download"
    }

    override fun onPause() {
        super.onPause()
        ModelDownload.listeners.remove(downloads)
    }

    override fun onResume() {
        super.onResume()
        ModelDownload.listeners.add(downloads)
        for (lang in modelStates.keys) showModel(lang, null)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val selected = current.startsWith("$packageName/")
        status.text = when {
            !enabled -> "The keyboard is not turned on yet."
            !selected -> "Turned on. Switch to it to start typing."
            else -> "dboard is your current keyboard."
        }
        if (::voiceState.isInitialized) {
            val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            voiceState.text = "Tap the microphone on the keyboard and speak, in Persian or English. The words are recognised " +
                "on this phone (Vosk) and the audio never leaves it. There is no automatic punctuation. Each language is downloaded once from Vosk's site." +
                if (mic) "" else "\n\nThe microphone is not allowed yet."
            voiceAllow.visibility = if (mic) View.GONE else View.VISIBLE
        }
        if (::spellState.isInitialized) {
            val checker = try { Settings.Secure.getString(contentResolver, "selected_spell_checker").orEmpty() } catch (e: Exception) { "" }
            spellState.text = if (checker.startsWith("$packageName/")) {
                "dboard's spell checker is on. Persian and English words are checked with the keyboard's own word lists, " +
                    "and only clear slips of common words get a red underline."
            } else {
                "The red underlines in other apps come from the phone's spell checker, and it may not know Persian – then every " +
                    "Persian word looks wrong. Choose “dboard spell checker” in the list that opens (Languages & input → Spell checker)."
            }
        }
    }

    /** the system's "Spell checker" screen; there is no public action for it, so try the screen itself and fall back to the input settings */
    private fun openSpellCheckerSettings() {
        val tries = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity"),
            Intent("android.settings.SPELL_CHECKER_SETTINGS"),
            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
        )
        for (i in tries) {
            try { startActivity(i); return } catch (e: Exception) { /* next one */ }
        }
    }

    private fun card(): GradientDrawable = GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = 12f * dp
    }

    private fun section(t: String) = TextView(this).apply {
        text = t.uppercase()
        textSize = 13f
        setTextColor(Color.rgb(110, 110, 115))
        setPadding(px(6), px(22), 0, px(8))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply { setColor(Color.rgb(0, 122, 255)); cornerRadius = 12f * dp }
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(50)).apply { topMargin = px(8) }
    }

    private fun toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 16f
        textDirection = View.TEXT_DIRECTION_LTR   // a Persian label still lines up on the left like the others
        isChecked = value
        setPadding(px(16), px(12), px(16), px(12))
        setOnCheckedChangeListener { _, c -> onChange(c) }
    }

    /** `--es kind email|url|websearch|number|decimal|phone|twitter|go|search|send|next|done` makes the scratch field ask for that keyboard. */
    private fun applyKind(f: EditText, kind: String?) {
        if (kind == null) return
        val text = InputType.TYPE_CLASS_TEXT
        var type = text
        var ime = android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED
        var single = true
        when (kind) {
            "email" -> type = text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            "url" -> { type = text or InputType.TYPE_TEXT_VARIATION_URI; ime = android.view.inputmethod.EditorInfo.IME_ACTION_GO }
            "websearch" -> { f.privateImeOptions = "dboard.websearch"; ime = android.view.inputmethod.EditorInfo.IME_ACTION_GO }
            "number" -> type = InputType.TYPE_CLASS_NUMBER
            "pin" -> type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            "decimal" -> type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            "phone" -> type = InputType.TYPE_CLASS_PHONE
            "datetime" -> type = InputType.TYPE_CLASS_DATETIME
            "twitter" -> f.privateImeOptions = "dboard.twitter"
            "go" -> ime = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            "search" -> ime = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            "send" -> ime = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            "next" -> ime = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
            "done" -> ime = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            "password" -> type = text or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else -> single = false
        }
        if (single) { f.setSingleLine(true); f.minLines = 1 }
        f.inputType = type
        f.imeOptions = ime
    }

    /**
     * Calibration page (`--es pattern flat:RRGGBB | stripes | edge`): the pattern fills the whole window, also behind the keyboard,
     * so the translucent keyboard can be measured against the same backgrounds as the iOS one (tools/ios-reference/KBRef).
     */
    private fun setupPatternPage(kind: String) {
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val frame = android.widget.FrameLayout(this)
        frame.addView(PatternView(this, kind), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val field = EditText(this).apply {
            tag = "scratch"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.GRAY)
            applyKind(this, intent.getStringExtra("kind"))
        }
        frame.addView(field, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(60)).apply { topMargin = px(80) })
        setContentView(frame)
        field.requestFocus()
        field.postDelayed({ (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0) }, 1600)
    }

    private class PatternView(context: Context, private val kind: String) : View(context) {
        private val paint = android.graphics.Paint()
        override fun onDraw(c: android.graphics.Canvas) {
            val d = resources.displayMetrics.density
            val w = width.toFloat(); val h = height.toFloat()
            when {
                kind.startsWith("flat:") -> c.drawColor(Color.parseColor("#" + kind.substring(5)))
                kind == "stripes" -> {
                    val colors = intArrayOf(Color.RED, Color.BLUE, Color.YELLOW, Color.BLACK, Color.WHITE, Color.GREEN)
                    var x = 0f; var i = 0
                    while (x < w) { paint.color = colors[i % colors.size]; c.drawRect(x, 0f, x + 14 * d, h, paint); x += 14 * d; i++ }
                }
                kind == "edge" -> {
                    c.drawColor(Color.WHITE)
                    paint.color = Color.BLACK
                    c.drawRect(0f, 0f, w / 2, h, paint)
                    var x = w / 2 + 20 * d
                    for (lw in floatArrayOf(1f, 2f, 4f, 8f, 16f)) { c.drawRect(x, 0f, x + lw * d, h, paint); x += (lw + 24) * d }
                }
                else -> c.drawColor(Color.WHITE)
            }
        }
    }

    /**
     * `--es bench fa|en`: reads the cases in Android/data/<package>/files/bench_cases.tsv (id, kind, the text before the cursor,
     * expected word) and writes what the bar shows for each to bench_out.tsv (id, kind, the three slots, the autocorrection);
     * tools/lexicon/bench scores the file. Logcat tag `dboard-bench`.
     */
    private fun runBench() {
        val lang = Lang.of(intent.getStringExtra("bench") ?: "fa")
        intent.getStringExtra("tune")?.let { com.therafsh.dboard.engine.Tune.parse(it) }
        Thread {
            try {
                val dir = getExternalFilesDir(null) ?: return@Thread
                val lex = Lexicon.get(applicationContext, lang)
                val cases = java.io.File(dir, "bench_cases.tsv").readLines()
                val t0 = System.nanoTime()
                val spent = HashMap<String, Long>()
                java.io.File(dir, "bench_out.tsv").bufferedWriter().use { w ->
                    for (line in cases) {
                        val p = line.split('\t')
                        if (p.size < 3) continue
                        val t1 = System.nanoTime()
                        val b = Suggestions.compute(lex, p[2], true, true, null, lang)
                        val k = p[1].substringBefore('-')
                        spent[k] = (spent[k] ?: 0L) + (System.nanoTime() - t1)
                        w.write(p[0] + "\t" + p[1] + "\t" + b.texts.joinToString("\t") + "\t" + (b.autoReplacement ?: "") + "\n")
                    }
                }
                Log.i("dboard-bench", "per kind (ms): " + spent.entries.joinToString { "${it.key}=${it.value / 1_000_000}" })
                Log.i("dboard-bench", "done: ${cases.size} cases, ${(System.nanoTime() - t0) / 1_000_000} ms")
            } catch (e: Exception) {
                Log.e("dboard-bench", "failed", e)
            }
        }.start()
    }

    /** `--es spelltest fa|en_US` asks the system spell checker about a few words and prints what it answers (logcat tag `dboard-spell`). */
    private fun runSpellTest(tag: String) {
        val tsm = getSystemService(android.view.textservice.TextServicesManager::class.java)
        val words = if (tag.startsWith("fa")) listOf("سلام", "خوبی", "چطوری", "کتاب", "می‌خوام", "خسته", "ممنون", "گزارش", "سلامم", "کتابها", "کتاب‌هایمان", "خسته‌ام", "خیلیی", "کتابب", "سلاام", "چطروی", "نمیدنم", "گزارشش", "برنامهنویس", "شیراز", "علیرضا", "کامپوتر", "اطلاعت", "مرسیی", "http", "۱۲۳", "xyzzy")
        else listOf("hello", "world", "keyboard", "teh", "xyzzy")
        val listener = object : android.view.textservice.SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out android.view.textservice.SuggestionsInfo>?) {}
            override fun onGetSentenceSuggestions(results: Array<out android.view.textservice.SentenceSuggestionsInfo>?) {
                results?.forEachIndexed { i, r ->
                    val si = r?.takeIf { it.suggestionsCount >= 0 }?.getSuggestionsInfoAt(0) ?: return@forEachIndexed
                    Log.i("dboard-spell", "%-10s attrs=%d (1=in dictionary, 2=looks like a typo) suggestions=%s".format(words.getOrNull(i) ?: "?", si.suggestionsAttributes, (0 until si.suggestionsCount).map { si.getSuggestionAt(it) }))
                }
            }
        }
        val session = tsm.newSpellCheckerSession(null, java.util.Locale.forLanguageTag(tag.replace('_', '-')), listener, false)
        Log.i("dboard-spell", "locale=$tag session=${session != null} checker=${if (android.os.Build.VERSION.SDK_INT >= 31) tsm.currentSpellCheckerInfo?.id else "?"}")
        session?.getSentenceSuggestions(Array(words.size) { android.view.textservice.TextInfo(words[it]) }, 3)
    }

    /** `adb shell am start -n com.therafsh.dboard/.MainActivity --es selftest 1` prints suggestion results to logcat. */
    private fun runSelfTest() {
        Thread {
            val lex = Lexicon.get(applicationContext)
            val cases = listOf(
                "", "Hello ", "The ", "Th", "wo", "Hello wo", "teh", "recieve", "wrld", "helo", "dont", "im", "i", "tha",
                "the", "hello", "Hello", "THE", "xqzv", "adn", "becuase", "definately", "thx", "lol", "I'm", "alot",
                "Thanks for the ", "see you ", "How are yo", "I went to the stor", "good mornig", "teh ", "Hi. ",
            )
            val lexFa = Lexicon.get(applicationContext, Lang.FA)
            val casesFa = listOf(
                "", "سلام ", "من ", "سل", "خو", "چطو", "ممنو", "ممنون ", "خیلی ", "میخام", "می‌خوا", "می‌خواهم ", "نمیدو",
                "این ", "که ", "امروز ", "ببخشید", "حالت ", "حالت چ", "ضضضض", "اقا", "فردا ", "دوستت ", "مرسی ", "ok",
                "می‌", "می‌خو", "می‌خواهم", "نمی‌دون", "کتاب‌ها", "می‌خواهم من ",
            )
            for (c in casesFa) {
                val t0 = System.nanoTime()
                val r = Suggestions.compute(lexFa, c, true, true, null, Lang.FA)
                val ms = (System.nanoTime() - t0) / 1e6
                Log.i("dboard-test", "FA %-18s -> %s | %s | %s  pill=%d auto=%s  (%.1f ms)".format(
                    "\"$c\"", r.texts[0], r.texts[1], r.texts[2], r.pill, r.autoReplacement, ms))
            }
            // a word typed with half-spaces is remembered without them; its suggestions must show them once, never twice
            val made = "قهوه‌جوشک"
            lexFa.learn(made); lexFa.learn(made)
            for (c in listOf("قهوه‌جو", "قهوه‌جوشک", "قهوه‌جوشک ", "قهوهجو", "می‌خواهم", "می‌خواه")) {
                val r = Suggestions.compute(lexFa, c, true, true, null, Lang.FA)
                val zw = r.texts.joinToString("|") { t -> t.count { it == '\u200c' }.toString() }
                Log.i("dboard-test", "FA-user %-14s -> %s | %s | %s  pill=%d  zwnj per slot=%s  known=%b".format(
                    "\"$c\"", r.texts[0], r.texts[1], r.texts[2], r.pill, zw, lexFa.isWord(c.trim())))
            }
            lexFa.forget(made)
            for (c in cases) {
                val t0 = System.nanoTime()
                val r = Suggestions.compute(lex, c, true, true, null)
                val ms = (System.nanoTime() - t0) / 1e6
                Log.i("dboard-test", "%-22s -> %s | %s | %s  pill=%d auto=%s  (%.1f ms)".format(
                    "\"$c\"", r.texts[0], r.texts[1], r.texts[2], r.pill, r.autoReplacement, ms))
            }
        }.start()
    }
}
