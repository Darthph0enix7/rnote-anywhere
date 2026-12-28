package com.rnote.android

import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rnote.android.app.AppHolder
import com.rnote.android.app.AppRoot
import com.rnote.android.app.AppSettings
import com.rnote.android.app.PenDoubleTap
import com.rnote.android.app.ScreenOrientation
import com.rnote.android.app.VolumeKeyAction
import com.rnote.android.app.print
import com.rnote.android.canvas.CanvasView
import com.rnote.android.canvas.PenLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    lateinit var canvas: CanvasView
        private set
    private val holder: AppHolder by viewModels()
    internal val model get() = holder.model
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        holder.answered(it.data?.data.takeIf { _ -> it.resultCode == RESULT_OK })
    }

    private val doubleTap = PenDoubleTap(this) { model.penDoubleTap() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        canvas = CanvasView(this)
        holder.launch = { picker.launch(it) }
        model.printer = { print(this, it) }
        model.canvas = canvas
        // An activity that is made anew still has the file it was started with
        holder.start(if (savedInstanceState == null) fileOf(intent) else null)
        lifecycleScope.launch { model.settings.state.collect(::applyWindow) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    if (model.ready) model.visible()
                    delay(CHECK_FILES_MS)
                }
            }
        }
        setContent { AppRoot(model, canvas, ::styleBars) }
    }

    private fun styleBars(dark: Boolean) {
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(style, style)
    }

    private fun applyWindow(settings: AppSettings) {
        val orientation = when (settings.orientation) {
            ScreenOrientation.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        if (requestedOrientation != orientation) requestedOrientation = orientation
        if (settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (settings.fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun fileOf(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
        Intent.ACTION_SEND ->
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fileOf(intent)?.let(holder::use)
    }

    /** The start and end of every contact as the system sends it, before anything here handles it. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE) {
            val density = resources.displayMetrics.density
            val tools = (0 until event.pointerCount).joinToString { i ->
                "${event.getPointerId(i)}:${event.getToolType(i)}:${(event.getTouchMajor(i) / density).toInt()}dp"
            }
            PenLog.add(
                "${event.eventTime} system ${MotionEvent.actionToString(event.action)} device ${event.deviceId} tools $tools " +
                    "buttons ${event.buttonState} flags ${event.flags}",
            )
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        doubleTap.listen(hasFocus)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        // Never what is typed, only keys that Android does not know
        if (down && event.keyCode > KeyEvent.getMaxKeyCode()) PenLog.add("${event.eventTime} key ${event.keyCode}")
        if (doubleTap.key(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (model.settings.state.value.volumeKeys == VolumeKeyAction.NONE) return super.dispatchKeyEvent(event)
            if (down) model.volumeKey(up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            return true
        }
        // A text field of the interface needs the keys itself
        val focus = currentFocus
        val inField = focus != null && focus !== canvas && focus.onCheckIsTextEditor()
        if (down && !inField && model.shortcut(event)) return true
        if (super.dispatchKeyEvent(event)) return true
        // Text and keys for the page also work after a button was used
        if (inField || focus === canvas || model.dialog != null || model.overview) return false
        val editor = canvas.editor ?: return false
        if (down) return editor.keyDown(event)
        editor.keyUp(event)
        return false
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && ::canvas.isInitialized) canvas.editor?.trimMemory()
    }

    override fun onStop() {
        doubleTap.listen(false)
        holder.hidden()
        super.onStop()
    }

    override fun onDestroy() {
        canvas.editor = null
        if (model.canvas === canvas) {
            model.canvas = null
            model.printer = null
            holder.launch = null
        }
        super.onDestroy()
    }

    private companion object {
        const val CHECK_FILES_MS = 30_000L
    }
}
