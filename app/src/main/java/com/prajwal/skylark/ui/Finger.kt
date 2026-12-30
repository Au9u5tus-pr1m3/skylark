package com.prajwal.skylark.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker

/**
 * How far and how fast a finger moves over the screen. Compose takes a finger's speed from its place on whatever it is
 * dragging. When that runs along with the finger, the speed comes out twice what it is, and on a phone that has fallen
 * behind it can even come out backwards. So this adds up the finger's steps instead.
 */
internal class Finger {
    private val tracker = VelocityTracker()
    private var way = Offset.Zero

    val speed get() = tracker.calculateVelocity()

    fun forget() { tracker.resetTracking(); way = Offset.Zero }

    /** Returns how far it has come. */
    fun moved(now: PointerInputChange): Offset {
        now.historical.forEach { tracker.addPosition(it.uptimeMillis, way + it.position - now.previousPosition) }
        way += now.positionChangeIgnoreConsumed()
        tracker.addPosition(now.uptimeMillis, way)
        return way
    }
}

/** Keeps an eye on each finger that comes down here, and leaves what it does to others. */
internal fun Modifier.watches(finger: Finger) = pointerInput(finger) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        finger.forget()
        finger.moved(down)
        do {
            val now = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            // A touch that has been called off ends like this, and was not a throw.
            if (now.changedToUpIgnoreConsumed() && now.isConsumed) finger.forget() else finger.moved(now)
        } while (now.pressed)
    }
}
