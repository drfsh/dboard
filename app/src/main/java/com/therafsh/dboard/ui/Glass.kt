package com.therafsh.dboard.ui

import android.graphics.Color

/**
 * The "Liquid Glass" look. The solid colours of [Theme] are what the iOS 26.5 keyboard composites to over a white (light)
 * or black (dark) app background; the real thing is translucent, so over anything else it looks different. Here every solid
 * colour becomes a translucent layer (colour + alpha) that gives back *exactly* the solid colour over that reference
 * background, and shows the content behind the keyboard through it everywhere else.
 *
 * Measured on the simulator (flat backgrounds from black to white, light and dark, see SPEC-26.5.md):
 *  * the container is a blur (σ ≈ 8.1 pt) of what is behind it plus a tint – out = (1 - α)·blurred + α·tint,
 *    α = 0.725 (light) / 0.831 (dark);
 *  * every key cap (letter and function keys alike) is a glass layer of its own on the same backdrop, not on the container:
 *    α = 0.917 / 0.862;
 *  * the hairlines (suggestion separators, the lit top edge) are constant lighten / darken steps.
 *
 * The key balloon and the accent panel stay solid (on iOS they are glass too, but a held key's bubble reads better opaque).
 *
 * Not reproduced: the saturation boost of the backdrop (×1.8) and the edge refraction – both need the pixels behind the
 * window, which Android only offers to the compositor.
 */
/** [blurred]: the device can blur what is behind the keyboard (otherwise the tints are the flatter ones of a device without blur) */
class GlassPalette(private val t: Theme, val blurred: Boolean, val transparency: Int) {
    /** the app background the solid colours were measured over */
    private val ref = if (t.dark) 0 else 255

    /**
     * The Transparency slider (0…100, 50 = the iOS look): 0 is fully opaque (the solid colours), 50 the measured alpha, 100 the
     * most see-through the theme allows.
     */
    private fun scaled(base: Float, min: Float): Float {
        val v = transparency.coerceIn(0, 100)
        return if (v <= 50) 1f - (1f - base) * (v / 50f) else base - (base - min) * ((v - 50) / 50f)
    }

    /** tint over the (blurred) backdrop */
    val container: Int = overlay(
        t.background, ref,
        if (blurred) scaled(t.glassContainerAlpha, t.glassContainerAlphaMin) else scaled(t.glassContainerAlphaFlat, maxOf(t.glassContainerAlphaMin, 0.6f)),
    )

    /** key caps: drawn with PorterDuff.SRC, i.e. they replace the container tint and sit on the backdrop directly */
    private val keyAlpha = scaled(if (blurred) t.glassKeyAlpha else t.glassKeyAlphaFlat, t.glassKeyAlphaMin)
    val key: Int = overlay(t.keyFill, ref, keyAlpha)
    val keyPressed: Int = overlay(t.keyFillPressed, ref, keyAlpha)

    /** hairlines and highlights over the container */
    val separator: Int = overlayOver(t.separator, t.background)
    val pill: Int = overlayOver(t.suggestionPill, t.background)
    /** the three measured rows of the lit top edge */
    val edge: IntArray = IntArray(3) { overlayOver(t.edge[it], t.background) }

    companion object {
        /** the layer colour that, at [alpha], gives [target] over a backdrop of grey level [under] (channels clamped) */
        fun overlay(target: Int, under: Int, alpha: Float): Int {
            val a8 = (alpha * 255f + 0.5f).toInt().coerceIn(1, 255)
            val a = a8 / 255f   // the alpha that is really stored: compute the colour for it, so the sum comes out right
            fun k(e: Int) = Math.round((e - (1f - a) * under) / a).coerceIn(0, 255)
            return Color.argb(a8, k(Color.red(target)), k(Color.green(target)), k(Color.blue(target)))
        }

        /** the least opaque layer that gives [target] over the colour [under]: white to lighten, black to darken */
        fun overlayOver(target: Int, under: Int): Int {
            var a = 0.02f
            for (ch in 0..2) {
                val e = channel(target, ch)
                val u = channel(under, ch)
                val room = if (e >= u) 255 - u else u
                if (room > 0) a = maxOf(a, kotlin.math.abs(e - u).toFloat() / room)
            }
            val a8 = (a * 255f + 0.5f).toInt().coerceIn(1, 255)
            val aq = a8 / 255f
            fun k(ch: Int): Int {
                val e = channel(target, ch)
                val u = channel(under, ch)
                return Math.round((e - (1f - aq) * u) / aq).coerceIn(0, 255)
            }
            return Color.argb(a8, k(0), k(1), k(2))
        }

        private fun channel(c: Int, i: Int) = when (i) { 0 -> Color.red(c); 1 -> Color.green(c); else -> Color.blue(c) }
    }
}
