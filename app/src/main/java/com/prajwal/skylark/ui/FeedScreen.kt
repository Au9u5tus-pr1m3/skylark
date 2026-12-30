package com.prajwal.skylark.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Topic
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home comes first, then each topic. */
val feeds: List<Topic?> = listOf(null) + Topic.entries

val Topic?.title get() = this?.label ?: "For you"

val Topic?.icon get() = when (this) {
    null -> R.drawable.ic_topic_you
    Topic.SHORTS -> R.drawable.ic_topic_shorts
    Topic.TECH -> R.drawable.ic_topic_tech
    Topic.MARKETS -> R.drawable.ic_topic_markets
    Topic.LEARN -> R.drawable.ic_topic_learn
    Topic.ART -> R.drawable.ic_topic_art
    Topic.MUSIC -> R.drawable.ic_topic_music
    Topic.ADVENTURE -> R.drawable.ic_topic_adventure
    Topic.FILM -> R.drawable.ic_topic_film
}

/** Where each feed has got to, so that the bar can send one back to its start and the player can move with it. */
@OptIn(ExperimentalMaterial3Api::class)
class FeedPlaces(val topics: PagerState) {
    /** One feed. Its place in it is kept for as long as the edition lasts, wherever else in the app its reader goes meanwhile. */
    internal class Feed(val edition: Any) {
        var count by mutableIntStateOf(1)
        val pager = PagerState { count }
        val pull = PullToRefreshState()
    }

    private val known = HashMap<Int, Feed>()
    internal val shown = mutableStateMapOf<Int, Feed>()

    internal fun feed(number: Int, edition: Any) = known[number]?.takeIf { it.edition == edition } ?: Feed(edition).also { known[number] = it }

    /** The feed on screen just now, and how far it has been pulled down. */
    val here get() = shown[topics.currentPage]?.pager
    val pull get() = shown[topics.currentPage]?.pull

    /** A pulled feed stays down for a moment, to show that it was understood. */
    var held by mutableStateOf(false); private set

    suspend fun hold() { held = true; delay(650); held = false }
}

/** What letting go of a feed that was pulled down far enough does. */
@Composable
fun FeedPlaces.onPulled(refresh: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(refresh)
    return remember(this) { { scope.launch { hold() }; now() } }
}

/** How far down a pulled page goes, which leaves room above it for the sign that it was understood. */
private val PULL = 84.dp

@Composable
fun rememberFeedPlaces(): FeedPlaces {
    val topics = rememberPagerState { feeds.size }
    return remember { FeedPlaces(topics) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: FeedState, places: FeedPlaces, active: Boolean, reel: Reel,
    onRefresh: () -> Unit, onSeen: (Topic?, List<FeedItem>) -> Unit, onNearEnd: (Topic?) -> Unit, onLook: (List<Post>) -> Unit, onSources: () -> Unit,
) {
    val topics = places.topics
    val normal = LocalViewConfiguration.current
    val firm = remember(normal) { object : ViewConfiguration by normal { override val touchSlop get() = normal.touchSlop * SIDEWAYS_SLOP } }

    CompositionLocalProvider(LocalViewConfiguration provides firm) {
        HorizontalPager(topics, Modifier.fillMaxSize(), key = { it }) { number ->
            CompositionLocalProvider(LocalViewConfiguration provides normal) {
                val topic = feeds[number]
                val items = state.feeds?.get(topic)
                val empty = items.orEmpty().none { it is FeedItem.Entry }
                val shown = if (empty) emptyList() else items.orEmpty()
                // A new edition starts every topic from the top, including ones not on screen just now. So does another choice of Shorts.
                val edition: Any = if (topic == Topic.SHORTS) state.edition to state.subject else state.edition
                val feed = remember(places, edition) { places.feed(number, edition) }
                val here = if (topic == Topic.SHORTS) remember(reel) { reel.raised(StripHeight + 8.dp) } else reel
                feed.count = shown.size.coerceAtLeast(1)
                SideEffect { places.shown[number] = feed }
                val pull = feed.pull
                val density = LocalDensity.current
                val down = remember(pull, density) { { with(density) { pull.distanceFraction * PULL.toPx() } } }
                PullToRefreshBox(
                    places.held, places.onPulled(onRefresh), Modifier.fillMaxSize(), pull,
                    indicator = {
                        PullToRefreshDefaults.Indicator(pull, places.held, Modifier.align(Alignment.TopCenter).padding(top = reel.room.calculateTopPadding() - 10.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, color = MaterialTheme.colorScheme.primary)
                    },
                ) {
                    if (empty) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Box(Modifier.fillScreen()) { Waiting(state, reel.room, onSources) } }
                    else PostPager(
                        shown, feed.pager, active && topics.settledPage == number && !topics.isScrollInProgress || active && topics.currentPage == number && reel.stage.postId != null, here,
                        sideways = { (number - topics.currentPage - topics.currentPageOffsetFraction) * topics.layoutInfo.pageSize },
                        down = down, onSeen = { onSeen(topic, it) }, onNearEnd = { onNearEnd(topic) }, onLook = onLook,
                    ) { CaughtUp(topic, reel.room) }
                }
            }
        }
    }
}

/** As tall as the screen, inside something that scrolls, so that it can be pulled down. */
@Composable
private fun Modifier.fillScreen(): Modifier {
    val height = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() }
    return this.then(Modifier.height(height))
}

@Composable
private fun Waiting(state: FeedState, room: PaddingValues, onSources: () -> Unit) {
    Dawn()
    when {
        state.offline -> Notice("You’re offline", "Skylark needs a connection to collect its first posts. Pull down to try again.", Modifier.fillMaxSize().padding(room))
        state.refreshing || state.feeds == null -> Column(Modifier.fillMaxSize().padding(room), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_lark), null, Modifier.size(84.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(26.dp))
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.height(18.dp))
            Text("Collecting posts from your sources…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .75f))
        }
        else -> Notice("Nothing here right now", "Pull down to check again, or turn on more sources.", Modifier.fillMaxSize().padding(room), "Open Sources", onSources)
    }
}

@Composable
private fun CaughtUp(topic: Topic?, room: PaddingValues) = Box(Modifier.fillMaxSize()) {
    Dawn()
    Column(Modifier.fillMaxSize().padding(room).padding(horizontal = 34.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_lark), null, Modifier.size(92.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(22.dp))
        Text(
            if (topic == null) "You’re all caught up" else "That’s everything from the last two days",
            style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
        )
        if (topic == null) {
            Spacer(Modifier.height(12.dp))
            Text("No more news for now. Keep swiping for Shorts, things to learn, art, music, adventure and film.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .75f), textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun Notice(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) =
    Column(modifier.padding(horizontal = 34.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .75f), textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(22.dp)); Pill(action, onClick = onAction) }
    }
