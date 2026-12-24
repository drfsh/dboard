package com.therafsh.dboard

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

/**
 * The blur behind the keyboard, for the Liquid Glass look.
 *
 * An input method only draws into its own window and cannot read the pixels of the app behind it, so the blur has to come
 * from the compositor (Android 12+, `Window.setBackgroundBlurRadius`). That blurs the whole *window*, but the keyboard window
 * also holds a transparent strip above the keyboard (room for the key balloons), which must stay sharp. So the blur lives in a
 * second, empty window: a sub-window of the keyboard window ("media" type, which stacks *behind* its parent), placed exactly
 * over the keyboard proper. What it blurs is the app (the keyboard's own keys are in front of it and stay crisp).
 *
 * It is never touchable or focusable, so it cannot take input from the keyboard or the app.
 */
class GlassBackdrop(private val ime: InputMethodService) {
    private var dialog: Dialog? = null
    private var token: android.os.IBinder? = null
    private var corner = -1f
    /** set when the window could not be created on this device: the keyboard then falls back to a flat translucent tint */
    var failed = false
        private set

    /** the device allows blurring behind windows (Android 12+, not switched off by battery saver / the vendor) */
    fun supported(): Boolean =
        !failed && Build.VERSION.SDK_INT >= 31 && ime.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true

    /**
     * Shows the blur over [decor]'s window below its top [headroomPx] pixels. Returns false when it cannot (the caller then
     * draws the flat variant).
     */
    fun show(decor: View, headroomPx: Int, radiusPx: Int, cornerPx: Float): Boolean {
        if (Build.VERSION.SDK_INT < 31 || failed) return false
        val tk = decor.windowToken ?: return false
        // not measured yet (the keyboard window starts out as a small strip with the navigation buttons only)
        if (headroomPx <= 0 || decor.width <= 0 || decor.height <= headroomPx + MIN_KEYBOARD_PX) return false
        try {
            if (dialog != null && token !== tk) dismiss()   // the keyboard window was recreated
            val d = dialog ?: create(tk).also { dialog = it; token = tk; corner = -1f }
            val w = d.window ?: return false
            val loc = IntArray(2)
            decor.getLocationOnScreen(loc)
            val a = w.attributes
            a.x = loc[0]
            a.y = loc[1] + headroomPx
            a.width = decor.width
            a.height = decor.height - headroomPx
            // The system rounds a blur region with ONE radius for all four corners (a per-corner list is ignored), and the keyboard
            // is square at the bottom: the window runs two radii past the bottom of the screen, so its lower corners are out of sight.
            a.height = decor.height - headroomPx + (cornerPx * 2f).toInt()
            w.attributes = a
            if (cornerPx != corner) {
                corner = cornerPx
                w.setBackgroundDrawable(GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadius = cornerPx
                })
            }
            w.setBackgroundBlurRadius(radiusPx.coerceAtLeast(1))
            d.show()   // also brings a dialog back that hide() made invisible (isShowing stays true then)
            return true
        } catch (e: Throwable) {
            Log.w(TAG, "blur window unavailable", e)
            failed = true
            dismiss()
            return false
        }
    }

    private fun create(tk: android.os.IBinder): Dialog {
        val d = Dialog(ime as Context, android.R.style.Theme_Translucent_NoTitleBar)
        d.setContentView(View(ime).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        val w = d.window!!
        w.decorView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS   // nothing for a screen reader to announce
        w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA)   // a sub-window that is stacked behind its parent
        val a = w.attributes
        a.token = tk
        a.setTitle("dboard glass")
        w.attributes = a
        w.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        )
        w.navigationBarColor = Color.TRANSPARENT
        w.statusBarColor = Color.TRANSPARENT
        w.isNavigationBarContrastEnforced = false
        w.clearFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        w.setGravity(Gravity.TOP or Gravity.START)
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return d
    }

    fun hide() {
        try { dialog?.hide() } catch (_: Throwable) { }
    }

    fun dismiss() {
        try { dialog?.dismiss() } catch (_: Throwable) { }
        dialog = null
        token = null
    }

    private companion object {
        const val TAG = "dboard-glass"
        const val MIN_KEYBOARD_PX = 150
    }
}
