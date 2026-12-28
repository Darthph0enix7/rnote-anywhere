package com.rnote.android.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.rnote.android.canvas.PenLog

/**
 * The double tap on the touch surface of a Huawei M-Pencil. HarmonyOS documents a broadcast for it, which
 * an app receives while its window has the focus. Newer pens were seen to send a key instead.
 */
class PenDoubleTap(private val activity: Activity, private val onDoubleTap: () -> Unit) {
    private var listening = false
    private var last = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tapped("broadcast")
    }

    fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        // The system sends it, so it comes from outside of the app
        if (on) ContextCompat.registerReceiver(activity, receiver, IntentFilter(BROADCAST), ContextCompat.RECEIVER_EXPORTED)
        else activity.unregisterReceiver(receiver)
    }

    /** Returns whether the key was the pen. */
    fun key(event: KeyEvent): Boolean {
        if (event.keyCode != KEY) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) tapped("key")
        return true
    }

    private fun tapped(way: String) {
        val now = SystemClock.uptimeMillis()
        // Some pens report every double tap twice
        val again = now - last < REPEAT_MS
        PenLog.add("$now double tap by $way${if (again) ", ignored" else ""}")
        if (again) return
        last = now
        onDoubleTap()
    }

    companion object {
        const val BROADCAST = "com.huawei.stylus.action.BUTTON_DOUBLE_PRESSED"
        /** Not a key of Android. */
        const val KEY = 718
        private const val REPEAT_MS = 400

        /** What the system settings of a Huawei tablet say about the double tap, for the pen report. */
        fun systemSetting(context: Context): String = runCatching {
            when (val mode = Settings.Global.getInt(context.contentResolver, "double_click_switch_mode", -1)) {
                -1 -> "not found"
                0 -> "switch to the eraser"
                1 -> "switch to the last tool"
                2 -> "show the colors"
                3 -> "off"
                else -> "mode $mode"
            }
        }.getOrElse { "not readable" }
    }
}
