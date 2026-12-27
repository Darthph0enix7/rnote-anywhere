package com.rnote.android.ui.notebooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.RnoteType

/**
 * The face of a notebook book, after desktop Rnote's `.workspacerow` (`crates/rnote-ui/data/ui/style.css`):
 * a gradient from a lighter top to the plain colour, a darker spine at the left, a light
 * bottom edge with a dark line under it, and the letters in the colour that reads on it.
 * [opacity] is 0.75 in the strip and 1 when selected, as on the web.
 */
@Composable
fun NotebookBookFace(
    color: String,
    letters: String,
    modifier: Modifier = Modifier,
    width: Dp = 36.dp,
    height: Dp = 46.dp,
    iconSize: Dp = 16.dp,
    letterSize: Float = 11f,
    icon: String? = null,
    lock: Boolean = false,
    opacity: Float = 0.75f,
) {
    val c = BookColors(color)
    val fg = if (bookUsesDarkText(color)) Color(0xFF241F31) else Color.White
    val shape = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
    Box(modifier = modifier.size(width, height)) {
        Box(
            modifier = Modifier
                .size(width, height)
                .clip(shape)
                .background(Color.White.copy(alpha = 0f)),
        ) {
            // The book face: gradient, spine and bottom edge, all inside the rounded right corners.
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = 3.dp.toPx()
                // The face is square at the left (the spine) and rounded at the right.
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width - r, 0f)
                    arcTo(androidx.compose.ui.geometry.Rect(size.width - 2 * r, 0f, size.width, 2 * r), 270f, 90f, false)
                    lineTo(size.width, size.height - r)
                    arcTo(androidx.compose.ui.geometry.Rect(size.width - 2 * r, size.height - 2 * r, size.width, size.height), 0f, 90f, false)
                    lineTo(0f, size.height)
                    close()
                }
                clipPath(path) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to c.base.toColor(),
                            0.45f to c.low.toColor(),
                            1f to c.base.toColor(),
                            startY = 0f,
                            endY = size.height * 1.15f,
                        ),
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to c.top.toColor(),
                            0.5f to c.mid.toColor(),
                            0.75f to c.low.toColor().copy(alpha = 0.6f),
                            1f to c.base.toColor().copy(alpha = 0f),
                            startY = 0f,
                            endY = size.height,
                        ),
                    )
                    // The lighter top edge of the desktop's face.
                    drawRect(color = Color.White.copy(alpha = 0.20f), size = Size(size.width, 0.5.dp.toPx()))
                    // The darker spine at the left, 3 px, and its 1 px line.
                    drawRect(color = c.spine.toColor(), size = Size(3.dp.toPx(), size.height))
                    drawRect(color = c.spine.toColor(), size = Size(1.dp.toPx(), size.height))
                    // The light bottom edge and the colour line, and the dark line under it.
                    val h = size.height
                    drawRect(color = Color(0xFFF0F3F8), topLeft = Offset(0f, h - 2.dp.toPx()), size = Size(size.width, 2.dp.toPx()))
                    drawRect(color = c.base.toColor(), topLeft = Offset(0f, h - 1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
                    drawRect(color = Color.Black.copy(alpha = 0.20f), topLeft = Offset(0f, h - 3.dp.toPx()), size = Size(size.width, 3.dp.toPx()))
                }
            }
            Column(
                modifier = Modifier.matchParentSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                if (icon != null) {
                    RnoteIcon(name = icon, size = iconSize, tint = fg.copy(alpha = opacity))
                }
                Text(
                    text = letters,
                    color = fg.copy(alpha = opacity),
                    style = TextStyle(fontSize = letterSize.sp, lineHeight = (letterSize * 1.1f).sp),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
            if (lock) {
                RnoteIcon(
                    name = "lock",
                    size = 11.dp,
                    tint = fg.copy(alpha = opacity),
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }
    }
}

private fun FloatArray.toColor(): Color =
    Color(red = this[0].coerceIn(0f, 1f), green = this[1].coerceIn(0f, 1f), blue = this[2].coerceIn(0f, 1f))

/** The larger preview of the workspace dialog: 72 x 92 with a 32 dp icon and 22 px letters (style.css .preview). */
@Composable
fun NotebookBookPreview(
    color: String,
    letters: String,
    icon: String,
    modifier: Modifier = Modifier,
) {
    NotebookBookFace(
        color = color,
        letters = letters,
        modifier = modifier,
        width = 72.dp,
        height = 92.dp,
        iconSize = 32.dp,
        letterSize = 22f,
        icon = icon,
        opacity = 0.75f,
    )
}
