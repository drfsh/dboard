package com.therafsh.dboard

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.therafsh.dboard.shortcuts.Shortcut
import com.therafsh.dboard.shortcuts.Shortcuts

/** The user's ready texts: add one, tap one to change or delete it. */
class ShortcutsActivity : Activity() {
    private lateinit var store: Shortcuts
    private lateinit var list: LinearLayout
    private var dialog: AlertDialog? = null
    private var dp = 1f
    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Shortcuts.get(this)
        dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(28), px(20), px(28))
        }
        root.addView(TextView(this).apply {
            setText(R.string.shortcuts_title)
            textSize = 28f
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(note(R.string.shortcuts_about).apply { setPadding(0, px(8), 0, px(12)) })
        root.addView(Button(this).apply {
            setText(R.string.shortcuts_add)
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(BLUE); cornerRadius = 12f * dp }
            stateListAnimator = null
            setOnClickListener { edit(null) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(50)))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(242, 242, 247))
            fitsSystemWindows = true
            addView(root)
        })
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        show()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun note(text: Int) = TextView(this).apply {
        setText(text)
        textSize = 14f
        setTextColor(GREY)
    }

    private fun show() {
        list.removeAllViews()
        if (store.all.isEmpty()) list.addView(note(R.string.shortcuts_empty).apply { setPadding(0, px(24), 0, 0); gravity = Gravity.CENTER_HORIZONTAL })
        for (s in store.all) list.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 12f * dp }
            setPadding(px(16), px(12), px(16), px(12))
            addView(TextView(context).apply { text = s.trigger; textSize = 17f; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { text = s.text; textSize = 15f; setTextColor(GREY); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            setOnClickListener { edit(s) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
    }

    private fun edit(old: Shortcut?) {
        if (dialog?.isShowing == true) return
        val trigger = EditText(this).apply {
            setHint(R.string.shortcuts_trigger)
            // it is typed exactly as it is meant, and is no word to learn
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(Shortcuts.MAX_TRIGGER))
            setText(old?.trigger)
        }
        val text = EditText(this).apply {
            setHint(R.string.shortcuts_text)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            filters = arrayOf(InputFilter.LengthFilter(Shortcuts.MAX_TEXT))
            maxLines = 6
            setText(old?.text)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(12), px(20), 0)
            addView(trigger)
            addView(text)
        }
        val b = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.shortcuts_add else R.string.shortcuts_edit)
            .setView(box)
            .setPositiveButton(R.string.shortcuts_save, null)
            .setNegativeButton(R.string.shortcuts_cancel, null)
        if (old != null) b.setNeutralButton(R.string.shortcuts_delete, null)
        val d = b.create()
        d.setCanceledOnTouchOutside(false)   // a stray touch must not throw away what was typed
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        dialog = d
        trigger.requestFocus()
        // set here so that a mistake leaves the dialog open
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = trigger.text.toString().trim()
            val full = text.text.toString().trim()
            val same = store.find(t)
            when {
                t.length < 2 -> trigger.error = getString(R.string.shortcuts_short)
                t.any { it.isWhitespace() } -> trigger.error = getString(R.string.shortcuts_one_word)
                same != null && same !== old -> trigger.error = getString(R.string.shortcuts_taken)
                full.isEmpty() -> text.error = getString(R.string.shortcuts_no_text)
                !store.put(old, Shortcut(t, full)) -> text.error = getString(R.string.shortcuts_not_saved)
                else -> { d.dismiss(); show() }
            }
        }
        if (old != null) {
            var asked = false
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { v ->
                if (!asked) {
                    asked = true
                    (v as Button).setText(R.string.shortcuts_delete_confirm)
                } else if (store.delete(old)) { d.dismiss(); show() } else text.error = getString(R.string.shortcuts_not_saved)
            }
        }
    }

    private companion object {
        val BLUE = Color.rgb(0, 122, 255)
        val GREY = Color.rgb(110, 110, 115)
    }
}
