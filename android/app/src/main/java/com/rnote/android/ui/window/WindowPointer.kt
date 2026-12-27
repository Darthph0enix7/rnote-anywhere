package com.rnote.android.ui.window

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize

/**
 * Keeps the touches that land on an element away from what lies below it (the
 * page). A Compose element without pointer input lets touches through; the
 * bars float over the page, so they use this.
 *
 * The touch is consumed in the Initial pass: the pointer input of the page
 * (a sibling below in the window) only sees the event after that pass, and
 * the buttons inside the bar still get it in the Main pass and react to a
 * consumed change like to a tap. An element that must still see a touch
 * itself (the shade, the toasts) consumes it in the Final pass, after its own
 * handlers ran.
 */
internal fun Modifier.keepTouches(): Modifier = this then KeepTouchesElement(early = true)

/** Like [keepTouches], but the element itself still sees the touch (the shade). */
internal fun Modifier.keepTouchesAfterHandlers(): Modifier = this then KeepTouchesElement(early = false)

private data class KeepTouchesElement(val early: Boolean) : ModifierNodeElement<KeepTouchesNode>() {
    override fun create() = KeepTouchesNode(early)
    override fun update(node: KeepTouchesNode) {
        node.early = early
    }
}

private class KeepTouchesNode(early: Boolean) : androidx.compose.ui.Modifier.Node(), PointerInputModifierNode {
    var early: Boolean = early

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val blocking = if (early) PointerEventPass.Initial else PointerEventPass.Final
        if (pass == blocking) pointerEvent.changes.forEach { it.consume() }
    }

    override fun onCancelPointerInput() {}
}
