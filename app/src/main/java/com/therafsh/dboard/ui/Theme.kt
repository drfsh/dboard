package com.therafsh.dboard.ui

import android.graphics.Color

/**
 * Colours measured from the iOS Simulator (iPhone 17, iOS 26.5). The real keyboard is a translucent material;
 * these are the values it composites to over white (light) and black (dark) app backgrounds. With Liquid Glass on,
 * [GlassPalette] turns each of them into a translucent layer that composites to the very same colour over those backgrounds.
 */
class Theme(
    val dark: Boolean,
    val background: Int,
    val keyFill: Int,
    /** fill of a held function key (shift, delete, …) */
    val keyFillPressed: Int,
    val keyGlyph: Int,
    val separator: Int,
    val suggestion: Int,
    val suggestionPrimary: Int,
    val suggestionPill: Int,
    /** colours of the first three pixel rows (at 3 px/pt) of the container's lit top edge */
    val edge: IntArray,
    /** opacity of a white glow on the 1st and 2nd pixel (at 3 px/pt) inside the side edges */
    val sideGlow: FloatArray,
    /** grey levels of the key callout, top to bottom (positions: KeyboardView.CALLOUT_GRAD_Y) */
    val calloutLevels: IntArray,
    /** grey levels of the accent panel, top to bottom (positions: KeyboardView.PANEL_GRAD_Y) */
    val panelLevels: IntArray,
    /** the Persian balloon has its own, flatter grey ramp */
    val calloutLevelsFa: IntArray,
    val calloutGlyph: Int,
    /** the highlighted cell of the accent panel (and its glyph colour) */
    val accentCell: Int,
    val accentCellText: Int,
    /** the Persian panel (iOS 26.5 draws it with its own grey ramp and a flat system blue in both themes) */
    val panelLevelsFa: IntArray,
    val accentCellFa: Int,
    val blue: Int,
    val blueGlyph: Int,
    val pressedCandidateText: Int,
    /** the language indicator on the space bar */
    val langLabel: Int,
    // ---- Liquid Glass (see Glass.kt): how much of each layer's own colour there is, the rest shows what is behind it ----
    /** the container's tint over the blurred backdrop */
    val glassContainerAlpha: Float,
    /** … when the device cannot blur behind the keyboard (the content shows through only a little) */
    val glassContainerAlphaFlat: Float,
    /** key caps are a glass layer of their own, sitting on the backdrop rather than on the container */
    val glassKeyAlpha: Float,
    /** … and without blur (the keys then hide the app behind them a little more) */
    val glassKeyAlphaFlat: Float,
    /** how transparent the container / the keys get at most (the Transparency slider at 100) */
    val glassContainerAlphaMin: Float,
    val glassKeyAlphaMin: Float,
) {
    companion object {
        val LIGHT = Theme(
            dark = false,
            background = Color.rgb(226, 228, 232),
            keyFill = Color.WHITE,
            keyFillPressed = Color.rgb(197, 197, 200),
            keyGlyph = Color.BLACK,
            separator = Color.rgb(208, 210, 215),
            suggestion = Color.rgb(54, 56, 60),
            suggestionPrimary = Color.rgb(43, 46, 49),
            suggestionPill = Color.rgb(235, 237, 240),
            edge = intArrayOf(Color.rgb(249, 250, 253), Color.rgb(243, 245, 248), Color.rgb(236, 238, 241)),
            sideGlow = floatArrayOf(0.20f, 0.12f),
            calloutLevels = IntArray(14) { 255 },
            panelLevels = IntArray(10) { 255 },
            calloutLevelsFa = IntArray(14) { 255 },
            calloutGlyph = Color.BLACK,
            accentCell = Color.rgb(0, 136, 255),
            accentCellText = Color.BLACK,
            panelLevelsFa = IntArray(10) { 255 },
            accentCellFa = Color.rgb(0, 122, 255),
            blue = Color.rgb(0, 122, 255),
            blueGlyph = Color.WHITE,
            pressedCandidateText = Color.rgb(43, 46, 49),
            langLabel = Color.rgb(204, 204, 204),
            glassContainerAlpha = 0.725f,
            glassContainerAlphaFlat = 0.96f,
            glassKeyAlpha = 0.917f,
            glassKeyAlphaFlat = 0.96f,
            glassContainerAlphaMin = 0.35f,
            glassKeyAlphaMin = 0.70f,
        )

        val DARK = Theme(
            dark = true,
            background = Color.rgb(23, 23, 23),
            keyFill = Color.rgb(61, 61, 61),
            keyFillPressed = Color.rgb(125, 125, 125),
            keyGlyph = Color.WHITE,
            separator = Color.rgb(50, 50, 52),
            suggestion = Color.rgb(172, 172, 172),
            suggestionPrimary = Color.WHITE,
            suggestionPill = Color.rgb(115, 115, 115),
            edge = intArrayOf(Color.rgb(59, 59, 62), Color.rgb(50, 50, 52), Color.rgb(41, 41, 41)),
            sideGlow = floatArrayOf(0f, 0f),
            calloutLevels = intArrayOf(75, 76, 79, 82, 83, 84, 83, 82, 82, 82, 82, 84, 85, 85),
            panelLevels = intArrayOf(69, 70, 72, 75, 76, 78, 80, 81, 82, 83),
            calloutLevelsFa = intArrayOf(73, 74, 77, 80, 81, 81, 81, 80, 79, 79, 79, 80, 80, 79),
            calloutGlyph = Color.WHITE,
            accentCell = Color.rgb(0, 145, 255),
            accentCellText = Color.WHITE,
            panelLevelsFa = intArrayOf(75, 77, 80, 82, 83, 84, 84, 83, 81, 81),
            accentCellFa = Color.rgb(0, 122, 255),
            blue = Color.rgb(0, 122, 255),
            blueGlyph = Color.WHITE,
            pressedCandidateText = Color.WHITE,
            langLabel = Color.rgb(120, 120, 120),
            glassContainerAlpha = 0.831f,
            glassContainerAlphaFlat = 0.97f,
            glassKeyAlpha = 0.862f,
            glassKeyAlphaFlat = 0.94f,
            glassContainerAlphaMin = 0.45f,
            glassKeyAlphaMin = 0.60f,
        )
    }
}
