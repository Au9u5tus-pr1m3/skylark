package com.prajwal.skylark.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** How far up the article is, from 0 when it is out of sight to 1 when it is open. */
@Stable
class SheetState(private val scope: CoroutineScope, open: Boolean, private val onClosed: () -> Unit) {
    private val height = Animatable(if (open) 1f else 0f)

    /** Which end it was last sent to. */
    private var wasOpen = open
    val progress get() = height.value
    val up by derivedStateOf { height.value > 0f }

    /** The distance between the two, in pixels. */
    var travel = 1f

    fun open() { wasOpen = true; go { height.animateTo(1f, spring(dampingRatio = 1f, stiffness = 260f)) } }

    fun close() { wasOpen = false; go { height.animateTo(0f, spring(dampingRatio = 1f, stiffness = 380f)); onClosed() } }

    fun drag(dy: Float) { go { height.snapTo((height.value - dy / travel).coerceIn(0f, 1f)) } }

    /** Let go: carries on the way it was being thrown. A slow drag needs only a fifth of the way to count as meant. */
    fun settle(speed: Float) { if (speed < -500 || (speed < 500 && progress > (if (wasOpen) .8f else .2f))) open() else close() }

    private fun go(move: suspend () -> Unit) { scope.launch(start = CoroutineStart.UNDISPATCHED) { move() } }
}

/** Lets a finger take hold of the article here, to slide it up or down. */
@Composable
internal fun Modifier.slides(sheet: SheetState): Modifier {
    val finger = remember { Finger() }
    return watches(finger).draggable(rememberDraggableState { sheet.drag(it) }, Orientation.Vertical, onDragStopped = { sheet.settle(finger.speed.y) })
}
