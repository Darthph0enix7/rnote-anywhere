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
 * bars, the shade and the toasts float over the page, so they use this.
 *
 * Taking part in the pointer input is enough for that: Compose gives a touch only to the
 * topmost of overlapping siblings. Nothing may be consumed here. A button inside gives up
 * its click when a movement is consumed, and a pen always moves a little during a tap.
 */
internal fun Modifier.keepTouches(): Modifier = this then KeepTouchesElement

/** Same as [keepTouches]; the name says that the element itself still sees the touch first. */
internal fun Modifier.keepTouchesAfterHandlers(): Modifier = this then KeepTouchesElement

private object KeepTouchesElement : ModifierNodeElement<KeepTouchesNode>() {
    override fun create() = KeepTouchesNode()
    override fun update(node: KeepTouchesNode) {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

private class KeepTouchesNode : androidx.compose.ui.Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {}

    override fun onCancelPointerInput() {}
}
