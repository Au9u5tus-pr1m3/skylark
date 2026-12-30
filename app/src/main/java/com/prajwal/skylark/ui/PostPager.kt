package com.prajwal.skylark.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/** How far a slow drag has to go to count as meant, as part of the screen. Changing topic takes more. */
private const val ENOUGH = .18f
private const val ENOUGH_SIDEWAYS = .4f
private val landing = spring<Float>(dampingRatio = 1f, stiffness = 420f)

/** A short flick is enough, and even the hardest one moves a single post. */
@Composable
private fun oneAtATime(pager: PagerState) = PagerDefaults.flingBehavior(pager, PagerSnapDistance.atMost(1), snapAnimationSpec = landing, snapPositionalThreshold = ENOUGH)

/**
 * Lets a swipe that starts here move the feed as if it had started on the post. The video sits above the feed, not in
 * it, and a pager decides where a drag should land from touches it has seen begin. For any others it trusts only a
 * very fast flick, and otherwise goes back to where it was, so the landing is worked out here by the same rules.
 */
@Composable
fun Modifier.movesFeed(pager: PagerState, way: Orientation = Orientation.Vertical): Modifier {
    val fast = with(LocalDensity.current) { 400.dp.toPx() }
    val enough = if (way == Orientation.Vertical) ENOUGH else ENOUGH_SIDEWAYS
    val land = remember(pager, fast, enough) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                val at = pager.currentPage + pager.currentPageOffsetFraction
                val from = pager.settledPage
                val page = when {
                    initialVelocity > fast -> floor(at) + 1
                    initialVelocity < -fast -> ceil(at) - 1
                    at - from > enough -> floor(at) + 1
                    from - at > enough -> floor(at)
                    else -> round(at)
                }.coerceIn(0f, pager.pageCount - 1f)
                var done = 0f
                AnimationState(0f, initialVelocity).animateTo((page - at) * pager.layoutInfo.pageSize, landing) { scrollBy(value - done); done = value }
                return 0f
            }
        }
    }
    return scrollable(pager, way, reverseDirection = true, flingBehavior = land)
}

/**
 * Posts, one to a screen. While it is the page being looked at, it also runs the video player: a post's video starts
 * when the post comes to rest, and stops the moment the next post is the nearer one.
 */
@Composable
fun PostPager(
    items: List<FeedItem>, pager: PagerState, active: Boolean, reel: Reel, modifier: Modifier = Modifier,
    /** How far the whole feed has been pushed sideways, as when changing topic. */
    sideways: () -> Float = { 0f },
    /** How far it has been pulled down from the top. */
    down: () -> Float = { 0f },
    onSeen: (List<FeedItem>) -> Unit = {}, onNearEnd: () -> Unit = {}, onLook: (List<Post>) -> Unit = {},
    other: @Composable (FeedItem) -> Unit = {},
) {
    val current by rememberUpdatedState(items)
    val now by rememberUpdatedState(reel)
    val stage = reel.stage
    fun postAt(i: Int) = (current.getOrNull(i) as? FeedItem.Entry)?.story?.lead

    if (active) {
        LaunchedEffect(pager, stage) {
            val index by derivedStateOf { current.indexOfFirst { it.key == stage.postId } }
            stage.shift = { Offset(sideways(), (index - pager.currentPage - pager.currentPageOffsetFraction) * pager.layoutInfo.pageSize + down()) }
            snapshotFlow { postAt(pager.settledPage)?.let { p -> Triple(p.id, now.videoIn(p), p.isShort) } }.distinctUntilChanged().collectLatest { here ->
                if (here?.first != stage.postId) stage.stop()
                val video = here?.second ?: return@collectLatest
                delay(280)
                stage.play(here.first, video, again = here.third)
            }
        }
        LaunchedEffect(pager, stage) { snapshotFlow { postAt(pager.currentPage)?.id }.collect { if (it != stage.postId) stage.stop() } }
        // A post counts as seen once it has been on screen for most of a second, so flicking past does not count.
        LaunchedEffect(pager) { snapshotFlow { current.getOrNull(pager.settledPage) }.distinctUntilChanged().collectLatest { delay(700); it?.let { i -> onSeen(listOf(i)) } } }
        LaunchedEffect(pager) {
            snapshotFlow { pager.currentPage to current.size }.distinctUntilChanged().collectLatest { (page, size) ->
                if (size > 1 && page >= size - 6) onNearEnd()
                delay(150)
                onLook((page..page + 2).mapNotNull(::postAt))
            }
        }
    }

    VerticalPager(
        pager, modifier.fillMaxSize().testTag("feed"), beyondViewportPageCount = 1, flingBehavior = oneAtATime(pager),
        key = { current.getOrNull(it)?.key ?: "gone-$it" },
    ) { i ->
        when (val item = items.getOrNull(i)) {
            is FeedItem.Entry -> PostPage(item.story, reel)
            null -> Unit
            else -> other(item)
        }
    }
}
