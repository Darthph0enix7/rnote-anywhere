package com.rnote.android.ui.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.theme.LocalRnoteContentColor
import java.util.concurrent.ConcurrentHashMap

/** Line weight of the web app's own icons (Icon.svelte). */
internal const val RNOTE_ICON_STROKE = 1.7f

/** Builds the paths of one icon; the generated data calls these. */
internal class RnoteVectorScope(private val builder: ImageVector.Builder) {
    /** A filled path of the solid (desktop) icons. */
    fun fill(d: String, alpha: Float = 1f, evenOdd: Boolean = false) {
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            fill = SolidColor(Color.Black),
            fillAlpha = alpha,
        )
    }

    /** A stroke path, like the web app's icons: no fill, round ends and corners. */
    fun stroke(d: String, width: Float = RNOTE_ICON_STROKE, alpha: Float = 1f) {
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeAlpha = alpha,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    /** A transformed part of a solid icon (SVG transform, split into rotate, scale and translate). */
    fun group(
        rotate: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = 1f,
        translationX: Float = 0f,
        translationY: Float = 0f,
        block: RnoteVectorScope.() -> Unit,
    ) {
        builder.addGroup(
            rotate = rotate,
            scaleX = scaleX,
            scaleY = scaleY,
            translationX = translationX,
            translationY = translationY,
        )
        block()
        builder.clearGroup()
    }
}

internal fun rnoteVector(name: String, width: Float, height: Float, block: RnoteVectorScope.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = width.dp,
        defaultHeight = height.dp,
        viewportWidth = width,
        viewportHeight = height,
    ).apply { RnoteVectorScope(this).block() }.build()

/** Icons the web header writes inline (`Header.svelte`, `Sidebar.svelte`), 16 px grid, filled. */
internal fun buildRnoteUiIcon(name: String): ImageVector? = when (name) {
    "ui-overview" -> rnoteVector("ui-overview", 16f, 16f) {
        fill("M2,1 H6 A1,1 0 0 1 7,2 V6 A1,1 0 0 1 6,7 H2 A1,1 0 0 1 1,6 V2 A1,1 0 0 1 2,1 Z")
        fill("M10,1 H14 A1,1 0 0 1 15,2 V6 A1,1 0 0 1 14,7 H10 A1,1 0 0 1 9,6 V2 A1,1 0 0 1 10,1 Z")
        fill("M2,9 H6 A1,1 0 0 1 7,10 V14 A1,1 0 0 1 6,15 H2 A1,1 0 0 1 1,14 V10 A1,1 0 0 1 2,9 Z")
        fill("M10,9 H14 A1,1 0 0 1 15,10 V14 A1,1 0 0 1 14,15 H10 A1,1 0 0 1 9,14 V10 A1,1 0 0 1 10,9 Z")
    }
    "ui-menu" -> rnoteVector("ui-menu", 16f, 16f) {
        fill("M1,2 H15 V4 H1 Z")
        fill("M1,7 H15 V9 H1 Z")
        fill("M1,12 H15 V14 H1 Z")
    }
    else -> null
}

/** All icons the web app has, found by the same names (`web/src/ui/icons.ts`, `penicons.ts`, `desktopicons.ts`). */
object RnoteIcons {
    private val cache = ConcurrentHashMap<String, ImageVector>()

    /** Every icon name, for tests and tools. */
    val names: Set<String> get() = RNOTE_ICON_NAMES

    fun has(name: String): Boolean = name in RNOTE_ICON_NAMES || buildRnoteUiIcon(name) != null

    /** Like `iconPath` of the web app: an unknown name draws a circle. */
    fun vector(name: String): ImageVector =
        cache.getOrPut(name) {
            buildRnoteIcon(name) ?: buildRnoteUiIcon(name) ?: buildRnoteIcon("circle")!!
        }
}

/** An icon, like `Icon.svelte`: 20 dp by default, the colour of text unless a tint is given. */
@Composable
fun RnoteIcon(
    name: String,
    size: Dp = 20.dp,
    tint: Color = LocalRnoteContentColor.current,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Icon(
        imageVector = RnoteIcons.vector(name),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint,
    )
}
