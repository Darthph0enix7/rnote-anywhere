package com.rnote.android.ui.gallery

import android.graphics.Bitmap
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Shows the basic parts in light and dark and saves a screenshot of each. */
@RunWith(AndroidJUnit4::class)
class GalleryTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun shot(dark: Boolean, name: String): Bitmap {
        rule.setContent { RnoteGallery(dark) }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File(context.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return bitmap
    }

    @Test
    fun light() {
        val bitmap = shot(false, "gallery-light")
        assertTrue("gallery has pixels", bitmap.width > 300 && bitmap.height > 300)
    }

    @Test
    fun dark() {
        val bitmap = shot(true, "gallery-dark")
        assertTrue("gallery has pixels", bitmap.width > 300 && bitmap.height > 300)
    }

    /** Reports the sizes of the components, for comparison with the web app. */
    @Test
    fun sizes() {
        rule.setContent { RnoteGallery(false) }
        rule.waitForIdle()
        val tags = listOf(
            "btn-default", "btn-primary", "icon-sidebar", "switch-on", "switch-off",
            "width-value", "width-value-h", "textfield", "menu-item",
        )
        val out = StringBuilder()
        for (t in tags) {
            val b: DpRect = rule.onNodeWithTag(t).getUnclippedBoundsInRoot()
            out.append(t + ": w=" + (b.right - b.left) + " h=" + (b.bottom - b.top) + " x=" + b.left + " y=" + b.top + "\n")
        }
        File(context.getExternalFilesDir(null), "bounds.txt").writeText(out.toString())
    }
}
