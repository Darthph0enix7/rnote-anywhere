package com.rnote.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The knob of a switch is white all over, on and off, in both sizes, in light and dark. */
@RunWith(AndroidJUnit4::class)
class SwitchKnobTest {
    @get:Rule
    val rule = createComposeRule()

    private fun check(dark: Boolean) {
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Column(Modifier.background(Color(0xFF808080))) {
                    for (compact in listOf(false, true)) for (on in listOf(false, true)) {
                        RnoteSwitch(checked = on, onCheckedChange = {}, compact = compact, testTag = "sw-$compact-$on")
                    }
                }
            }
        }
        rule.waitForIdle()
        for (compact in listOf(false, true)) for (on in listOf(false, true)) {
            val picture = rule.onNodeWithTag("sw-$compact-$on").captureToImage().asAndroidBitmap()
            val d = rule.density.density
            val radius = (if (compact) 9f else 10f) * d
            val center = if (on) picture.width - 3f * d - radius else 3f * d + radius
            for (part in listOf(-0.7f, -0.35f, 0f, 0.35f, 0.7f)) {
                val c = picture.getPixel((center + part * radius).toInt(), picture.height / 2)
                val low = minOf(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
                assertTrue("dark=$dark compact=$compact on=$on at $part: ${Integer.toHexString(c)}", low > 245)
            }
        }
    }

    @Test
    fun knobIsWhiteInLight() = check(dark = false)

    @Test
    fun knobIsWhiteInDark() = check(dark = true)
}
