package com.rnote.android.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.runtime.Immutable
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Times and curves of the interface, the same as `docs/web-v2/MOTION.md` and
 * `web/src/ui/motion.ts` (which takes them from desktop Rnote).
 */
object RnoteMotion {
    const val SIDEBAR_MS = 300
    const val STACK_MS = 300
    const val TAB_MS = 200
    const val OVERVIEW_MS = 400
    const val TAB_MOVE_MS = 250
    const val FAST_MS = 150
    const val NORMAL_MS = 200
    const val SLOW_MS = 300
    const val TOAST_OUT_MS = 180

    /** `--stack-ease`: cubic-bezier(0.215, 0.61, 0.355, 1) (cubic ease-out). */
    val StackEase = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

    /** `--overview-ease` and `--tab-ease`: cubic-bezier(0.25, 0.1, 0.25, 1). */
    val TabEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

    /** `--ease`: cubic-bezier(0.25, 0.46, 0.45, 0.94). */
    val Ease = CubicBezierEasing(0.25f, 0.46f, 0.45f, 0.94f)

    /** `--ease-spring`: cubic-bezier(0.2, 0.9, 0.3, 1). */
    val EaseSpring = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)

    /**
     * The spring of the sidebar: damping ratio 1, mass 0.5, stiffness 500 (AdwOverlaySplitView).
     * Used as the easing of a 300 ms tween, as in `motion.ts`.
     */
    fun spring(t: Float): Float {
        val x = sqrt(500f / 0.5f) * (SIDEBAR_MS / 1000f) * t
        return if (t >= 1f) 1f else 1f - (1f + x) * exp(-x)
    }

    /** `TabEase` as a function. */
    fun tabEase(t: Float): Float {
        if (t <= 0f || t >= 1f) return t.coerceIn(0f, 1f)
        fun at(a: Float, b: Float, s: Float): Float = 3f * a * s * (1f - s) * (1f - s) + 3f * b * s * s * (1f - s) + s * s * s
        var low = 0f
        var high = 1f
        repeat(20) {
            val mid = (low + high) / 2f
            if (at(0.25f, 0.25f, mid) < t) low = mid else high = mid
        }
        return at(0.1f, 1f, low)
    }

    /** The spring easing of the sidebar. */
    val SidebarEasing = Easing(::spring)
}

/**
 * Motion of the current window. With motion turned off (animations off in the
 * system, or reduced motion) every change happens at once.
 */
@Immutable
data class RnoteMotionSettings(val enabled: Boolean = true) {
    /** 0 when motion is off: content is there from the first frame. */
    fun duration(ms: Int): Int = if (enabled) ms else 0

    fun <T> tween(ms: Int, easing: Easing): TweenSpec<T> = TweenSpec(durationMillis = duration(ms), easing = easing)
}
