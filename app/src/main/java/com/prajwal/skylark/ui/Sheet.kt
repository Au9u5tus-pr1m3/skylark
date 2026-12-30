package com.prajwal.skylark.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** How far up the article is, from 0 when it is out of sight to 1 when it is open. */
@Stable
class SheetState(private val scope: CoroutineScope, open: Boolean, private val onClosed: () -> Unit) {
    private val height = Animatable(if (open) 1f else 0f)
    val progress get() = height.value
    val up by derivedStateOf { height.value > 0f }

    /** The distance between the two, in pixels. */
    var travel = 1f

    fun open() { go { height.animateTo(1f, spring(dampingRatio = 1f, stiffness = 260f)) } }

    fun close() { go { height.animateTo(0f, spring(dampingRatio = 1f, stiffness = 380f)); onClosed() } }

    fun drag(dy: Float) { go { height.snapTo((height.value - dy / travel).coerceIn(0f, 1f)) } }

    /** Let go: carries on the way it was being thrown, or to whichever end makes sense for a slow drag. */
    fun settle(speed: Float) { if (speed < -500 || (speed < 500 && progress > (if (height.targetValue >= 1f) .7f else .22f))) open() else close() }

    private fun go(move: suspend () -> Unit) { scope.launch(start = CoroutineStart.UNDISPATCHED) { move() } }
}
