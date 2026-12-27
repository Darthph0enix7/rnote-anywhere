package com.rnote.android.ui.gallery

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.icons.RnoteIcons
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Draws every icon on one sheet, like the web sheet, to compare the two. */
@RunWith(AndroidJUnit4::class)
class IconSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sheet() {
        val names = RnoteIcons.names.sorted()
        rule.setContent {
            Sheet(names)
        }
        rule.waitForIdle()
        val bitmap = rule.onNodeWithTag("icon-sheet").captureToImage().asAndroidBitmap()
        val file = File(context.getExternalFilesDir(null), "icons-android.png")
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        File(context.getExternalFilesDir(null), "icon-names.txt").writeText(names.joinToString("\n"))
        assertTrue("sheet has pixels", bitmap.width >= 1400 && bitmap.height >= 1400)
    }
}

@Composable
private fun Sheet(names: List<String>) {
    val cols = 16
    val cell = 45.dp
    val icon = 36.dp
    Box(
        modifier = Modifier
            .size(cell * cols.toFloat(), cell * ((names.size + cols - 1) / cols).toFloat())
            .background(Color.White)
            .testTag("icon-sheet"),
    ) {
        for (index in names.indices) {
            val x = cell * (index % cols).toFloat()
            val y = cell * (index / cols).toFloat()
            Box(modifier = Modifier.size(cell).offset(x = x, y = y), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = RnoteIcons.vector(names[index]),
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(icon),
                )
            }
        }
    }
}
