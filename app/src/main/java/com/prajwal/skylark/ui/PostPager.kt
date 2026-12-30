package com.prajwal.skylark.ui

import android.content.Context
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.media.TIMELINE_DP
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/** What there is to play on a post, and whether the post has come to rest. */
private data class Playable(val postId: String?, val video: String?, val again: Boolean, val atRest: Boolean = false)

/** How many posts ahead pictures are fetched. The next one doesn't need it, as it is drawn already. */
private val AHEAD = 2..5

/** Only as far as the phone's storage. They are not needed in memory yet. */
@OptIn(ExperimentalCoilApi::class)
private fun Context.fetchPicture(url: String) {
    SingletonImageLoader.get(this).enqueue(ImageRequest.Builder(this).data(url).memoryCachePolicy(CachePolicy.DISABLED).decoderFactory(BlackholeDecoder.Factory()).build())
}

/** How far a slow drag has to go to count as meant, as part of the screen. Changing topic takes more. */
private const val ENOUGH = .18f
private const val ENOUGH_SIDEWAYS = .4f
private val landing = spring<Float>(dampingRatio = 1f, stiffness = 420f)

/** From this speed on, a drag is a flick. */
private val FAST = 400.dp

/** Thumbs travel in arcs. Changing topic takes a longer start than moving up or down, so that a flick up never does it by accident. */
const val SIDEWAYS_SLOP = 2.6f

/** A short flick is enough, and even the hardest one moves a single post. */
@Composable
private fun oneAtATime(pager: PagerState) = PagerDefaults.flingBehavior(pager, PagerSnapDistance.atMost(1), snapAnimationSpec = landing, snapPositionalThreshold = ENOUGH)

/** Brings a drag that has been let go to rest: a flick is enough, or else having gone [enough] of the way. */
private suspend fun ScrollScope.land(pager: PagerState, speed: Float, fast: Float, enough: Float) {
    val at = pager.currentPage + pager.currentPageOffsetFraction
    val from = pager.settledPage
    val page = when {
        speed > fast -> floor(at) + 1
        speed < -fast -> ceil(at) - 1
        at - from > enough -> floor(at) + 1
        from - at > enough -> floor(at)
        else -> round(at)
    }.coerceIn(0f, pager.pageCount - 1f)
    var done = 0f
    AnimationState(0f, speed).animateTo((page - at) * pager.layoutInfo.pageSize, landing) { scrollBy(value - done); done = value }
}

/**
 * Lets a swipe that starts here move the feed as if it had started on the post. The video sits above the feed, not in
 * it, and a pager decides where a drag should land from touches it has seen begin. For any others it trusts only a
 * very fast flick, and otherwise goes back to where it was, so the landing is worked out here by the same rules.
 */
@Composable
fun Modifier.movesFeed(pager: PagerState): Modifier {
    val fast = with(LocalDensity.current) { FAST.toPx() }
    val fling = remember(pager, fast) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float { land(pager, initialVelocity, fast, ENOUGH); return 0f }
        }
    }
    return scrollable(pager, Orientation.Vertical, reverseDirection = true, flingBehavior = fling)
}

/**
 * Lets a sideways swipe that starts here change topic. When a phone is busy, a whole swipe can arrive as one long step,
 * and then whichever direction is asked first would have it. So this looks at each step before the feed does, and takes
 * a swipe only when it is clearly sideways. The player's timeline, along the bottom, is left to the player.
 */
@Composable
fun Modifier.changesTopic(topics: PagerState): Modifier {
    val scope = rememberCoroutineScope()
    return pointerInput(topics) {
        awaitEachGesture {
            val finger = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (finger.position.y > size.height - TIMELINE_DP.dp.toPx()) return@awaitEachGesture
            val steps = Channel<Float>(Channel.UNLIMITED)
            val speed = VelocityTracker()
            var way = Offset.Zero
            var mine = false
            try {
                while (true) {
                    val now = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == finger.id } ?: break
                    now.historical.forEach { speed.addPosition(it.uptimeMillis, way + it.position - now.previousPosition) }
                    val step = now.positionChangeIgnoreConsumed()
                    way += step
                    speed.addPosition(now.uptimeMillis, way)
                    if (mine) steps.trySend(step.x)
                    else if (abs(way.x) > viewConfiguration.touchSlop * SIDEWAYS_SLOP && abs(way.x) > abs(way.y) * 1.5f) {
                        mine = true
                        steps.trySend(way.x)
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            topics.scroll(MutatePriority.UserInput) {
                                for (x in steps) scrollBy(-x)
                                land(topics, -speed.calculateVelocity().x, FAST.toPx(), ENOUGH_SIDEWAYS)
                            }
                        }
                    }
                    if (mine) now.consume()
                    if (now.changedToUpIgnoreConsumed()) break
                    // By the last look at a step, the feed may have taken it to be on its way up or down.
                    if (!mine && awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == finger.id && it.isConsumed }) break
                }
            } finally { steps.close() }
        }
    }
}

/**
 * Posts, one to a screen. While it is the page being looked at, it also runs the video players: a post's video starts
 * and the last one stops the moment the post is the nearer one, and the next video gets ready meanwhile.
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
    val context = LocalContext.current
    val asked = remember(pager) { HashSet<String>() }
    fun postAt(i: Int) = (current.getOrNull(i) as? FeedItem.Entry)?.story?.lead
    fun playableAt(i: Int) = postAt(i).let { p -> Playable(p?.id, p?.let(now::videoIn), p?.isShort == true) }

    if (active) {
        LaunchedEffect(pager, stage) {
            val index by derivedStateOf { current.indexOfFirst { it.key == stage.postId } }
            stage.shift = { Offset(sideways(), (index - pager.currentPage - pager.currentPageOffsetFraction) * pager.layoutInfo.pageSize + down()) }
            // A video that is ready starts as soon as its post is the nearer one, so that it is under way by the time the post
            // comes to rest. Any other waits for that rest, or flicking past a dozen posts would load a dozen videos.
            snapshotFlow { playableAt(pager.currentPage).copy(atRest = pager.settledPage == pager.currentPage) }.distinctUntilChanged().collectLatest { (post, video, again, atRest) ->
                if (post != stage.postId) stage.stop()
                if (post == null || video == null) return@collectLatest
                if (!stage.has(post)) { if (atRest) delay(120) else return@collectLatest }
                stage.play(post, video, again)
            }
        }
        // While one plays, or while there is none to play, the next one coming up gets ready.
        LaunchedEffect(pager, stage) {
            snapshotFlow {
                val at = pager.settledPage
                if (stage.postId != null && !stage.showing && stage.problem == null) null
                else (at + 1..at + 2).map(::playableAt).firstOrNull { it.video != null }
            }.distinctUntilChanged().collectLatest { next ->
                if (next == null) return@collectLatest
                delay(350)
                // The first time, this takes long enough to be felt in the middle of a swipe.
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                stage.prepare(next.postId!!, next.video!!, next.again)
            }
        }
        // However quick the swipes, there is a picture to land on.
        LaunchedEffect(pager) {
            snapshotFlow { AHEAD.mapNotNull { postAt(pager.currentPage + it) } }.distinctUntilChanged().collect { posts -> posts.flatMap(now::picturesOf).filter(asked::add).forEach(context::fetchPicture) }
        }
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
            is FeedItem.Entry -> PostPage(item.story, reel, down)
            null -> Unit
            else -> other(item)
        }
    }
}
