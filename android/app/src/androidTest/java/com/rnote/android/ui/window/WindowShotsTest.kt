package com.rnote.android.ui.window

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Screenshots of the window in the states the web app has, for a visual review. */
@RunWith(AndroidJUnit4::class)
class WindowShotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val calls = WindowCalls()
    private var dark by mutableStateOf(false)
    private var boxWidth by mutableStateOf<Int?>(null)
    private var boxHeight by mutableStateOf<Int?>(null)

    @Composable
    private fun Host() {
        RnoteTheme(darkTheme = dark, reducedMotion = true) {
            val w = boxWidth
            val h = boxHeight
            Box(
                modifier = when {
                    w != null -> Modifier.width(w.dp).height((h ?: 800).dp)
                    h != null -> Modifier.fillMaxWidth().height(h.dp)
                    else -> Modifier.fillMaxSize()
                }.background(Color(0xFFE0E0E3)),
            ) {
                val s = calls.state ?: return@RnoteTheme
                RnoteWindow(
                    state = s,
                    callbacks = calls.callbacks(),
                    canvas = { m -> Box(m.background(Color(0xFFE0E0E3))) },
                    workspace = { Text("Workspace page") },
                    settings = { Text("Settings page") },
                )
            }
        }
    }

    private fun start(initial: RnoteWindowState) {
        calls.state = initial
        rule.setContent { Host() }
        rule.waitForIdle()
    }

    private fun show(state: RnoteWindowState, darkTheme: Boolean = false, widthDp: Int? = null, heightDp: Int? = null) {
        dark = darkTheme
        boxWidth = widthDp
        boxHeight = heightDp
        calls.state = state
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        // The screen shows the last frame a moment later
        Thread.sleep(250)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "shots-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tabs(n: Int) = (1..n).map { WindowTab(it.toLong(), "Note $it") }

    @Test
    fun tabCountsLightAndDark() {
        start(windowState(tabs = tabs(3)))
        for (darkTheme in listOf(false, true)) {
            for (n in listOf(1, 3, 12)) {
                show(windowState(tabs = tabs(n)), darkTheme = darkTheme)
                shot("tabs${n}-${if (darkTheme) "dark" else "light"}")
            }
        }
    }

    @Test
    fun tools() {
        start(windowState())
        for (tool in WindowTools) {
            show(windowState(tool = tool))
            shot("tool-$tool")
        }
    }

    @Test
    fun popovers() {
        start(windowState())
        for (darkTheme in listOf(false, true)) {
            val suffix = if (darkTheme) "-dark" else ""
            show(windowState(tool = "brush"), darkTheme = darkTheme)
            rule.onNodeWithTag("settings-tool").performClick(); shot("pop-brush-style$suffix")
            rule.onNodeWithTag("settings-options").performClick(); shot("pop-brush-config$suffix")
            show(windowState(tool = "shaper"), darkTheme = darkTheme)
            rule.onNodeWithTag("settings-shape").performClick(); shot("pop-shapes$suffix")
            rule.onNodeWithTag("settings-options").performClick(); shot("pop-shaper-config$suffix")
            show(windowState(tool = "typewriter"), darkTheme = darkTheme)
            rule.onNodeWithTag("settings-typewriter").performClick(); shot("pop-font$suffix")
            rule.onNodeWithTag("emoji-button").performClick(); shot("pop-emoji$suffix")
            show(windowState(tool = "tools"), darkTheme = darkTheme)
            rule.onNodeWithTag("settings-options").performClick(); shot("pop-tools-config$suffix")
        }
        // The textured brush and the rough shaper show their own style sections
        val textured = EngineConfig.default().withPens { p -> p.withBrush { b -> b.withStyle("textured") } }
        show(windowState(tool = "brush").copy(config = textured))
        rule.onNodeWithTag("settings-options").performClick(); shot("pop-brush-config-textured")
        val rough = EngineConfig.default().withPens { p -> p.withShaper { s -> s.withStyle("rough") } }
        show(windowState(tool = "shaper").copy(config = rough))
        rule.onNodeWithTag("settings-options").performClick(); shot("pop-shaper-config-rough")
    }

    @Test
    fun layouts() {
        start(windowState())
        show(windowState(leftHanded = true))
        shot("left-handed")
        show(windowState(focusMode = true))
        shot("focus")
        show(windowState(tabs = tabs(3)), heightDp = 500)
        shot("low-500")
        show(windowState(tabs = tabs(3)), widthDp = 360)
        shot("360")
        show(windowState(tabs = tabs(3), sidebar = true), widthDp = 360)
        shot("360-sidebar")
    }
}
