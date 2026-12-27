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

    /** An icon button without text has its icon in the middle, with no room kept for text. */
    @Test
    fun iconOnlyButtonIsCentred() {
        rule.setContent { RnoteGallery(false) }
        rule.waitForIdle()
        val image = rule.onNodeWithTag("btn-icon-only").captureToImage().asAndroidBitmap()
        var sum = 0.0
        var count = 0.0
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val ink = 1.0 - (android.graphics.Color.red(image.getPixel(x, y)) + android.graphics.Color.green(image.getPixel(x, y)) + android.graphics.Color.blue(image.getPixel(x, y))) / 765.0
            // only the icon is dark in a light button
            if (ink > 0.5) { sum += x; count += 1.0 }
        }
        val centre = sum / count
        val middle = (image.width - 1) / 2.0
        assertTrue("icon is centred: $centre vs $middle", kotlin.math.abs(centre - middle) < 2.0)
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
