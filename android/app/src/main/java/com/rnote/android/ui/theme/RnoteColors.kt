package com.rnote.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** A colour of the web app: `rgb(r g b / a%)` of `web/src/app.css`. */
internal fun rgba(r: Int, g: Int, b: Int, alpha: Float): Color =
    Color(red = r / 255f, green = g / 255f, blue = b / 255f, alpha = alpha)

/** `#rrggbb` of `web/src/app.css`. */
internal fun hex(value: Long): Color = Color(0xFF000000L or value)

/**
 * The colour tokens of `web/src/app.css`, light and dark.
 * Names follow the CSS custom properties: `--app-bg` is [appBg], `--text-dim` is [textDim].
 */
@Immutable
data class RnoteColors(
    val appBg: Color,
    /** Around the page, like desktop. */
    val desk: Color,
    val headerBg: Color,
    val barBg: Color,
    val surface: Color,
    val surface2: Color,
    val hover: Color,
    val pressed: Color,
    val text: Color,
    val textDim: Color,
    val border: Color,
    val borderSoft: Color,
    val accent: Color,
    val accentStrong: Color,
    val accentSoft: Color,
    val accentLine: Color,
    val danger: Color,
    val dangerSoft: Color,
    val switchBg: Color,
    val scrim: Color,
    val toastBg: Color,
    val toastText: Color,
    val toastErrorBg: Color,
    val swatchBorder: Color,
    val swatchInner: Color,
    val viewBg: Color,
    val sidebarBg: Color,
    val popoverBg: Color,
    val cardBg: Color,
    val cardLine: Color,
    val selected: Color,
    val buttonBg: Color,
    val buttonHover: Color,
    /** White text on the accent colour, as on the primary buttons. */
    val onAccent: Color = Color.White,
) {
    companion object {
        val Light = RnoteColors(
            appBg = hex(0xFAFAFB),
            desk = hex(0xE0E0E3),
            headerBg = hex(0xFFFFFF),
            barBg = hex(0xFAFAFB),
            surface = hex(0xFFFFFF),
            surface2 = hex(0xFAFAFB),
            hover = rgba(0, 0, 6, 0.07f),
            pressed = rgba(0, 0, 6, 0.16f),
            text = rgba(0, 0, 6, 0.80f),
            textDim = rgba(0, 0, 6, 0.55f),
            border = rgba(0, 0, 6, 0.15f),
            borderSoft = rgba(0, 0, 6, 0.10f),
            accent = hex(0x3584E4),
            accentStrong = hex(0x0461BE),
            accentSoft = rgba(53, 132, 228, 0.15f),
            accentLine = rgba(53, 132, 228, 0.50f),
            danger = hex(0xA41D2D),
            dangerSoft = rgba(164, 29, 45, 0.10f),
            switchBg = rgba(0, 0, 6, 0.15f),
            scrim = rgba(0, 0, 0, 0.34f),
            toastBg = hex(0x2B2F36),
            toastText = hex(0xFFFFFF),
            toastErrorBg = hex(0x7C1B2A),
            swatchBorder = rgba(20, 22, 26, 0.22f),
            swatchInner = rgba(255, 255, 255, 0.45f),
            viewBg = hex(0xFFFFFF),
            sidebarBg = hex(0xEBEBED),
            popoverBg = hex(0xFFFFFF),
            cardBg = hex(0xFFFFFF),
            cardLine = rgba(0, 0, 6, 0.07f),
            selected = rgba(0, 0, 6, 0.10f),
            buttonBg = rgba(0, 0, 6, 0.10f),
            buttonHover = rgba(0, 0, 6, 0.15f),
        )

        val Dark = RnoteColors(
            appBg = hex(0x222226),
            desk = hex(0x333338),
            headerBg = hex(0x2E2E32),
            barBg = hex(0x222226),
            surface = hex(0x36363A),
            surface2 = hex(0x222226),
            hover = rgba(255, 255, 255, 0.07f),
            pressed = rgba(255, 255, 255, 0.16f),
            text = hex(0xFFFFFF),
            textDim = rgba(255, 255, 255, 0.55f),
            border = rgba(255, 255, 255, 0.15f),
            borderSoft = rgba(255, 255, 255, 0.10f),
            accent = hex(0x3584E4),
            accentStrong = hex(0x81D0FF),
            accentSoft = rgba(53, 132, 228, 0.25f),
            accentLine = rgba(53, 132, 228, 0.60f),
            danger = hex(0xFF8B96),
            // Not overridden in the dark set of app.css, so the light value stays
            dangerSoft = rgba(164, 29, 45, 0.10f),
            switchBg = rgba(255, 255, 255, 0.20f),
            scrim = rgba(0, 0, 0, 0.50f),
            toastBg = hex(0xE7E8EA),
            toastText = hex(0x16171A),
            toastErrorBg = hex(0xB3283C),
            swatchBorder = rgba(255, 255, 255, 0.28f),
            swatchInner = rgba(255, 255, 255, 0.30f),
            viewBg = hex(0x1D1D20),
            sidebarBg = hex(0x2E2E32),
            popoverBg = hex(0x36363A),
            cardBg = rgba(255, 255, 255, 0.08f),
            cardLine = rgba(0, 0, 6, 0.36f),
            selected = rgba(255, 255, 255, 0.10f),
            buttonBg = rgba(255, 255, 255, 0.10f),
            buttonHover = rgba(255, 255, 255, 0.15f),
        )
    }
}
