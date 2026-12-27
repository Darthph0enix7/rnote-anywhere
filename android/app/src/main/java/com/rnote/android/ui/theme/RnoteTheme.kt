package com.rnote.android.ui.theme

import android.graphics.BlurMaskFilter
import android.os.Build
import android.animation.ValueAnimator
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.motion.RnoteMotionSettings

/** The colours of the current theme, `web/src/app.css`. */
val LocalRnoteColors = staticCompositionLocalOf { RnoteColors.Light }

/** Motion of the current window; with motion off, every change happens at once. */
val LocalRnoteMotion = staticCompositionLocalOf { RnoteMotionSettings() }

/** The colour of icons and text when none is given, like CSS `color: var(--text)`. */
val LocalRnoteContentColor = staticCompositionLocalOf { RnoteColors.Light.text }

/**
 * The theme of the interface: colours, text style and motion of the web app.
 * `darkTheme` follows the system by default; `reducedMotion` is true when the
 * system has animations turned off (`ValueAnimator.areAnimatorsEnabled`).
 */
@Composable
fun RnoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    reducedMotion: Boolean = !ValueAnimator.areAnimatorsEnabled(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) RnoteColors.Dark else RnoteColors.Light
    val motion = remember(reducedMotion) { RnoteMotionSettings(enabled = !reducedMotion) }
    CompositionLocalProvider(
        LocalRnoteColors provides colors,
        LocalRnoteMotion provides motion,
        LocalRnoteContentColor provides colors.text,
        LocalContentColor provides colors.text,
        LocalTextStyle provides RnoteType.body,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = colors.accent,
            backgroundColor = colors.accentSoft,
        ),
        content = content,
    )
}

/** Fonts and sizes of the web app. CSS rem sizes are 16 px; 1 px is 1 sp at the default font scale. */
object RnoteType {
    val body = TextStyle(fontSize = 14.sp, lineHeight = 19.sp)
    val docTitle = TextStyle(fontSize = 15.2.sp, fontWeight = FontWeight.Bold, lineHeight = 17.5.sp)
    val docTitleUnsaved = docTitle.copy(fontStyle = FontStyle.Italic)
    val docSub = TextStyle(fontSize = 11.52.sp, lineHeight = 13.5.sp)
    val tabTitle = TextStyle(fontSize = 13.44.sp, lineHeight = 17.sp)
    val tabTitleActive = tabTitle.copy(fontWeight = FontWeight.SemiBold)
    val button = TextStyle(fontSize = 14.4.sp, fontWeight = FontWeight.SemiBold)
    val textButton = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    val input = TextStyle(fontSize = 14.08.sp)
    val hint = TextStyle(fontSize = 12.48.sp)
    val menuItem = TextStyle(fontSize = 14.88.sp)
    val menuHint = TextStyle(fontSize = 13.92.sp)
    val menuHead = TextStyle(fontSize = 12.8.sp, fontWeight = FontWeight.Bold)
    val toast = TextStyle(fontSize = 14.4.sp)
    val sbTab = TextStyle(fontSize = 11.52.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp)
    val dialogTitle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val dialogAlertText = TextStyle(fontSize = 14.72.sp, lineHeight = 20.sp)
    val dialogSub = TextStyle(fontSize = 13.12.sp)
    val popHead = TextStyle(fontSize = 15.2.sp, fontWeight = FontWeight.Bold)
    val subLabel = TextStyle(fontSize = 11.2.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.45.sp)
    val choiceName = TextStyle(fontSize = 13.76.sp)
    val choiceHint = TextStyle(fontSize = 11.84.sp)
    val chip = TextStyle(fontSize = 12.8.sp, lineHeight = 16.sp)
    val chipActive = chip.copy(fontWeight = FontWeight.SemiBold)
    val rowTitle = TextStyle(fontSize = 15.2.sp)
    val rowSubtitle = TextStyle(fontSize = 12.8.sp)
    val sectionTitle = TextStyle(fontSize = 15.2.sp, fontWeight = FontWeight.Bold)
    val spinner = TextStyle(fontSize = 13.12.sp)
    val sidebarValue = TextStyle(fontSize = 13.12.sp)
}

/** Sizes, radii and break points of the web app. 1 CSS px is 1 dp. */
object RnoteDimens {
    /** Touch targets are at least 48 dp, even when the visible part is smaller. */
    val tap = 48.dp
    /** Header of the web app is 47 px; one taller so a 48 dp target fits. */
    val headerHeight = 48.dp
    /** Tab bar of the web app is 40 px; one row tall enough for 48 dp targets. */
    val tabBarHeight = 48.dp
    /** `--row-height` and `--control-height` with a touch pointer (controls.css). */
    val rowHeight = 56.dp
    val controlHeight = 40.dp
    val radiusControl = 9.dp
    val radiusCard = 12.dp
    val radiusPopover = 15.dp
    val radiusBar = 12.dp
    val radiusColorBar = 14.dp
    val radiusDialog = 14.dp
    val radiusButton = 10.dp
    val radiusSheet = 22.dp
    val radiusToast = 24.dp
    val hairline = 1.dp
    val sidebarMin = 320.dp
    val sidebarMax = 550.dp
    val sidebarFraction = 0.30f
    /** `ui.narrow`: the sidebar lies over the page (web: innerWidth <= 1250). */
    val narrowMaxWidth = 1250.dp
    /** Phones: the settings bar folds into a row (web: max-width 560) and dialogs become sheets (620). */
    val compactMaxWidth = 560.dp
    val sheetMaxWidth = 620.dp
    /** Small phones hide the overview toggle (web: max-width 420). */
    val tinyMaxWidth = 420.dp
    val toolbarSpace = 76.dp
    val toolBarBottom = 9.dp
    val toolBarBottomTouch = 10.dp
    val colorBarTop = 8.dp
    val settingsBarTop = 72.dp
    val settingsBarBottom = 72.dp
    val settingsBarMargin = 9.dp
    /** Anchor of the left settings bar; the bar of the web app is 56 px wide. */
    val settingsBarWidth = 62.dp
    val toastBottomGap = 12.dp
    val toastMaxWidth = 560.dp
}

/**
 * One layer of a CSS `box-shadow`: `dx dy blur color`.
 * The blur radius of CSS is twice the standard deviation; [rnoteShadow] draws
 * the layers with a blur mask.
 */
@Immutable
data class RnoteShadowLayer(val dx: Dp, val dy: Dp, val blur: Dp, val color: Color)

/** The shadows of `web/src/app.css`: `--shadow-1` to `--shadow-3`, and the one of the bars. */
object RnoteShadows {
    private val black = Color.Black
    val Shadow1 = listOf(
        RnoteShadowLayer(0.dp, 1.dp, 2.dp, black.copy(alpha = 0.09f)),
        RnoteShadowLayer(0.dp, 6.dp, 18.dp, black.copy(alpha = 0.12f)),
    )
    val Shadow2 = listOf(
        RnoteShadowLayer(0.dp, 2.dp, 4.dp, black.copy(alpha = 0.10f)),
        RnoteShadowLayer(0.dp, 16.dp, 40.dp, black.copy(alpha = 0.20f)),
    )
    val Shadow3 = listOf(
        RnoteShadowLayer(0.dp, 4.dp, 8.dp, black.copy(alpha = 0.12f)),
        RnoteShadowLayer(0.dp, 28.dp, 70.dp, black.copy(alpha = 0.28f)),
    )

    /** The bar shadow of the bottom tool bar and the settings bar: `0 3px 6px rgb(0 0 6 / 25%)`. */
    val Bar = listOf(
        RnoteShadowLayer(0.dp, 3.dp, 6.dp, rgba(0, 0, 6, 0.25f)),
    )
}

/**
 * Draws the shadow layers of `RnoteShadowLayer` behind the background of the
 * element: rounded rectangle with [radius], blurred as CSS does. [ring] draws
 * the `0 0 0 1px` outline some popovers have.
 */
fun Modifier.rnoteShadow(
    radius: Dp,
    layers: List<RnoteShadowLayer>,
    ring: Color = Color.Transparent,
    spread: Dp = 0.dp,
): Modifier = this.then(
    drawWithContent {
        val r = radius.toPx()
        val grow = spread.toPx()
        drawIntoCanvas { canvas ->
            for (layer in layers) {
                val paint = Paint()
                paint.asFrameworkPaint().apply {
                    isAntiAlias = true
                    color = layer.color.toArgb()
                    if (layer.blur > 0.dp) {
                        // CSS blur radius = 2 sigma; Skia mask radius from sigma
                        val sigma = layer.blur.toPx() / 2f
                        val maskRadius = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
                        maskFilter = BlurMaskFilter(maskRadius, BlurMaskFilter.Blur.NORMAL)
                    }
                }
                canvas.drawRoundRect(
                    left = layer.dx.toPx() - grow,
                    top = layer.dy.toPx() - grow,
                    right = size.width + layer.dx.toPx() + grow,
                    bottom = size.height + layer.dy.toPx() + grow,
                    radiusX = r + grow,
                    radiusY = r + grow,
                    paint = paint,
                )
            }
        }
        if (ring.alpha > 0f) {
            drawRoundRect(
                color = ring,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        drawContent()
    },
)

/** Whether the system has animations turned off; the interface then changes at once. */
fun systemReducedMotion(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) !ValueAnimator.areAnimatorsEnabled() else false

/** Kept for the scaling of the sidebar: `clamp(320px, 30vw, 550px)`. */
fun sidebarWidth(windowWidth: Dp): Dp =
    (windowWidth * RnoteDimens.sidebarFraction).coerceIn(RnoteDimens.sidebarMin, RnoteDimens.sidebarMax)
