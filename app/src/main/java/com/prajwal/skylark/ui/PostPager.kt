package com.prajwal.skylark.ui

import androidx.compose.animation.core.spring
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
import androidx.compose.ui.platform.testTag
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** A short flick is enough, and even the hardest one moves a single post. */
@Composable
fun oneAtATime(pager: PagerState) = PagerDefaults.flingBehavior(
    pager, PagerSnapDistance.atMost(1), snapAnimationSpec = spring(dampingRatio = 1f, stiffness = 420f), snapPositionalThreshold = .18f,
)

/**
 * Posts, one to a screen. While it is the page being looked at, it also runs the video player: a post's video starts
 * when the post comes to rest, and stops the moment the next post is the nearer one.
 */
@Composable
fun PostPager(
    items: List<FeedItem>, pager: PagerState, active: Boolean, reel: Reel, modifier: Modifier = Modifier,
    /** How far the whole feed has been pushed sideways, as when changing topic. */
    sideways: () -> Float = { 0f },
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
            stage.shift = { Offset(sideways(), (index - pager.currentPage - pager.currentPageOffsetFraction) * pager.layoutInfo.pageSize) }
            snapshotFlow { postAt(pager.settledPage)?.let { p -> p.id to now.videoIn(p) } }.distinctUntilChanged().collectLatest { here ->
                if (here?.first != stage.postId) stage.stop()
                val video = here?.second ?: return@collectLatest
                delay(280)
                stage.play(here.first, video)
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
