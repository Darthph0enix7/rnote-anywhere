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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteContentColor

/**
 * The icons of the file list, after `MimeIcon.svelte`: the desktop's filled folder for folders,
 * a filled page for notes, PDFs and text, and the coloured picture for images. The shapes are
 * the path data of the web app in a 16 x 16 view box, scaled from the origin ([DrawScope.scale]
 * with a zero pivot), so they sit exactly where the web app draws them.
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

// The path data of MimeIcon.svelte (a 16 x 16 view box).
private val PAGE_BODY: Path by lazy {
    PathParser().parsePathString("M4 1h5v3.5A1.5 1.5 0 0 0 10.5 6H14v7a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V3a2 2 0 0 1 2-2z").toPath()
}
private val PAGE_FOLD: Path by lazy {
    PathParser().parsePathString("M10 1l4 4h-3.5a.5.5 0 0 1-.5-.5z").toPath()
}
private val IMAGE_FIELD: Path by lazy {
    PathParser().parsePathString("M2 3.5h12v9H2z").toPath()
}
private val IMAGE_HILL: Path by lazy {
    PathParser().parsePathString("M2 12.5V10l3.5-3.5L9 10l1.5-1.5L14 12v.5z").toPath()
}

/** The solid page: a sheet with a folded corner, the PAGE paths of MimeIcon.svelte at 16 x 16. */
private fun DrawScope.drawPage(color: Color) {
    val s = size.width / 16f
    scale(s, s, pivot = Offset.Zero) {
        drawPath(PAGE_BODY, color)
        drawPath(PAGE_FOLD, color)
    }
}

/** The coloured picture of images: the IMAGE shapes of MimeIcon.svelte at 16 x 16. */
@Composable
private fun ImageMimeIcon(size: Dp, modifier: Modifier) {
    Canvas(modifier = modifier.size(size)) {
        // The coordinates are in the 16 px view box: scale them from the origin, not about the centre.
        scale(this.size.width / 16f, this.size.height / 16f, pivot = Offset.Zero) {
            // The frame: rect 1 2.5 14x11 rx 1.5, fill #f6f5f4
            drawRoundRect(Color(0xFFF6F5F4), Offset(1f, 2.5f), Size(14f, 11f), CornerRadius(1.5f))
            // #62a0ea sky, the sun, the green ridge
            drawPath(IMAGE_FIELD, Color(0xFF62A0EA))
            drawCircle(Color(0xFFF8E45C), 1.3f, Offset(11f, 6f))
            drawPath(IMAGE_HILL, Color(0xFF26A269))
        }
    }
}
