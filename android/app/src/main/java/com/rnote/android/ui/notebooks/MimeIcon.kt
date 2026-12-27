package com.rnote.android.ui.notebooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteContentColor

/**
 * The icons of the file list, after `MimeIcon.svelte`: the desktop's filled folder for folders,
 * a filled page for notes, PDFs and text, and the coloured picture for images. The page is
 * drawn at 16 dp, the same shape as the web app.
 */
@Composable
fun MimeIcon(
    kind: MimeKind,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    val tint = LocalRnoteContentColor.current
    when (kind) {
        MimeKind.Folder -> RnoteIcon(name = "workspacelistentryicon-folder", size = size, tint = tint, modifier = modifier)
        MimeKind.Image -> ImageMimeIcon(size = size, modifier = modifier)
        else -> Canvas(modifier = modifier.size(size)) { drawPage(tint) }
    }
}

/** The solid page: a sheet with a folded corner (the PAGE path of MimeIcon.svelte), at 16 x 16. */
private fun DrawScope.drawPage(color: Color) {
    val w = size.width
    val h = size.height
    // M4 1h5v3.5A1.5 1.5 0 0 0 10.5 6H14v7a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V3a2 2 0 0 1 2-2z
    val body = Path().apply {
        moveTo(4f, 1f)
        lineTo(9f, 1f)
        lineTo(9f, 4.5f)
        arcTo(androidx.compose.ui.geometry.Rect(9f, 4.5f, 10.5f, 6f), 0f, 90f, false)
        lineTo(14f, 6f)
        lineTo(14f, 13f)
        arcTo(androidx.compose.ui.geometry.Rect(12f, 13f, 14f, 15f), 0f, 90f, false)
        lineTo(4f, 15f)
        arcTo(androidx.compose.ui.geometry.Rect(2f, 13f, 4f, 15f), 0f, 90f, false)
        lineTo(2f, 3f)
        arcTo(androidx.compose.ui.geometry.Rect(2f, 1f, 4f, 3f), 0f, 90f, false)
        close()
    }
    // The coordinates are in the 16 px view box; scale them to the drawn size.
    scale(w / 15.5f, h / 15.5f) {
        drawPath(body, color)
        val fold = Path().apply {
            moveTo(10f, 1f)
            lineTo(14f, 5f)
            lineTo(10.5f, 5f)
            lineTo(10f, 4.5f)
            close()
        }
        drawPath(fold, Color.Black.copy(alpha = 0.25f))
    }
}

/** The coloured picture of images (the IMAGE path of MimeIcon.svelte). */
@Composable
private fun ImageMimeIcon(size: Dp, modifier: Modifier) {
    Canvas(modifier = modifier.size(size)) {
        scale(size.toPx() / 16f, size.toPx() / 16f) {
            // The frame: rect 1 2.5 14x11 rx 1.5, fill #f6f5f4
            drawRoundRect(Color(0xFFF6F5F4), Offset(1f, 2.5f), Size(14f, 11f), CornerRadius(1.5f))
            // The picture inside: #62a0ea sky, a round sun, a green ridge
            val inner = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(2f, 3.5f, 14f, 12.5f))
            }
            drawPath(inner, Color(0xFF62A0EA))
            drawCircle(Color(0xFFF8E45C), 1.3f, Offset(11f, 6f))
            val hill = Path().apply {
                moveTo(2f, 12.5f)
                lineTo(2f, 10f)
                lineTo(5.5f, 6.5f)
                lineTo(9f, 10f)
                lineTo(10.5f, 8.5f)
                lineTo(14f, 12f)
                lineTo(14f, 12.5f)
                close()
            }
            drawPath(hill, Color(0xFF26A269))
            // The thin outline of the frame
            drawRoundRect(
                Color.Black.copy(alpha = 0.12f),
                Offset(1f, 2.5f),
                Size(14f, 11f),
                CornerRadius(1.5f),
                style = Stroke(width = 0.5f),
            )
        }
    }
}
