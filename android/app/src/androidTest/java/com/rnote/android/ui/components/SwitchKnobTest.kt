package com.rnote.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A switch that is on shows its white knob, in light and dark. */
@RunWith(AndroidJUnit4::class)
class SwitchKnobTest {
    @get:Rule
    val rule = createComposeRule()

    private fun check(dark: Boolean, checked: Boolean) {
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(Modifier.size(80.dp).background(Color(0xFF808080)), contentAlignment = Alignment.Center) {
                    RnoteSwitch(checked = checked, onCheckedChange = {}, testTag = "sw")
                }
            }
        }
        rule.waitForIdle()
        val bmp = rule.onNodeWithTag("sw").captureToImage().asAndroidBitmap()
        // The knob is white; look at its end of the track when on.
        val y = bmp.height / 2
        val x = if (checked) bmp.width - 14 else 14
        val c = bmp.getPixel(x, y)
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        assertTrue("knob pixel on dark=$dark checked=$checked is rgb($r,$g,$b)", r > 230 && g > 230 && b > 230)
    }

    @Test
    fun knobShownLight() = check(dark = false, checked = true)

    @Test
    fun knobShownDark() = check(dark = true, checked = true)
}
