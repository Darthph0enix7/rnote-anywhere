package com.rnote.android

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.app.AppHolder
import java.io.File
import kotlinx.coroutines.runBlocking

/** Starts the app as after its installation, but with these [settings]. */
fun startApp(settings: String = """{"focus_mode":true,"sidebar":false}"""): ActivityScenario<MainActivity> {
    val files = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
    runBlocking { AppHolder.closing?.join() }
    File(files, "recovery").deleteRecursively()
    File(files, "settings").apply {
        deleteRecursively()
        mkdirs()
        resolve("settings.json").writeText(settings)
    }
    val scenario = ActivityScenario.launch(MainActivity::class.java)
    val end = SystemClock.uptimeMillis() + 15_000
    var shown = false
    var state = ""
    while (!shown) {
        check(SystemClock.uptimeMillis() < end) { "The app did not start: $state" }
        SystemClock.sleep(30)
        scenario.onActivity {
            state = "ready ${it.model.ready}, editor ${it.canvas.editor != null}, width ${it.canvas.width}, focus ${it.hasWindowFocus()}"
            shown = it.canvas.editor != null && it.canvas.width > 0 && it.hasWindowFocus()
        }
    }
    return scenario
}
