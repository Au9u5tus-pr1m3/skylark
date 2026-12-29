package com.prajwal.skylark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.media.NowPlaying
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val tabs: List<Topic?> = listOf(null) + Topic.entries

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: FeedState, savedIds: Set<String>, playing: NowPlaying?, actions: PostActions, homeTaps: Int,
    onRefresh: () -> Unit, onShowWaiting: () -> Unit, onSeen: (List<FeedItem>) -> Unit, onNearEnd: (Topic?) -> Unit, onSources: () -> Unit,
) {
    val pager = rememberPagerState { tabs.size }
    val lists = remember { mutableStateMapOf<Int, LazyListState>() }
    val scope = rememberCoroutineScope()

    // Tapping Home while on Home goes back to the top, then to the first tab.
    LaunchedEffect(homeTaps) {
        if (homeTaps == 0) return@LaunchedEffect
        val list = lists[pager.currentPage]
        if (list != null && list.canScrollBackward) list.scrollToItem(0) else pager.animateScrollToPage(0)
    }
    LaunchedEffect(state.edition) { lists.values.forEach { it.scrollToItem(0) } }

    Column(Modifier.fillMaxSize()) {
        TopicTabs(pager.currentPage) { i ->
            scope.launch { if (i == pager.currentPage) lists[i]?.scrollToItem(0) else pager.animateScrollToPage(i) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        HorizontalPager(pager, Modifier.weight(1f), key = { it }) { page ->
            val tab = tabs[page]
            val list = rememberLazyListState()
            LaunchedEffect(list) { lists[page] = list }
            val feed = state.feeds?.get(tab)
            Box(Modifier.fillMaxSize()) {
                PullToRefreshBox(state.refreshing, onRefresh, Modifier.fillMaxSize()) {
                    if (feed != null) Feed(tab, feed, list, state, savedIds, playing, actions, onSeen, onNearEnd, onSources)
                }
                // YouTube does not allow anything to be drawn over its player, so the pill waits for the video to finish with.
                if (tab == null && state.waiting > 0 && playingVideo == null) Surface(
                    onClick = onShowWaiting, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                    shape = CircleShape, color = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary, shadowElevation = 6.dp,
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_up), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.waiting == 1) "1 new story" else "${state.waiting} new stories", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicTabs(current: Int, onPick: (Int) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(current) { scroll.animateScrollTo(scroll.maxValue * current / (tabs.size - 1)) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp)) {
        tabs.forEachIndexed { i, topic ->
            val on = i == current
            Column(
                Modifier.clickable(role = Role.Tab) { onPick(i) }.semantics { selected = on }.padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    topic?.label ?: "For you", Modifier.padding(top = 14.dp, bottom = 11.dp), style = MaterialTheme.typography.titleSmall,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(Modifier.size(width = 26.dp, height = 3.dp).clip(CircleShape).background(if (on) topic?.tint ?: MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent))
            }
        }
    }
}

@Composable
private fun Feed(
    tab: Topic?, feed: List<FeedItem>, list: LazyListState, state: FeedState, savedIds: Set<String>, playing: NowPlaying?, actions: PostActions,
    onSeen: (List<FeedItem>) -> Unit, onNearEnd: (Topic?) -> Unit, onSources: () -> Unit,
) {
    val items by rememberUpdatedState(feed)
    // A post counts as seen once its middle has been on screen for most of a second, so flicking past does not count.
    LaunchedEffect(list) {
        snapshotFlow {
            val view = list.layoutInfo
            view.visibleItemsInfo.filter { (it.offset + it.size / 2) in view.viewportStartOffset..view.viewportEndOffset }.map { it.key }
        }.collectLatest { keys ->
            delay(700)
            onSeen(items.filter { it.key in keys })
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to list.layoutInfo.totalItemsCount }
            .collectLatest { (last, total) -> if (total > 1 && last >= total - 6) onNearEnd(tab) }
    }

    val empty = feed.none { it is FeedItem.Entry }
    LazyColumn(Modifier.fillMaxSize().testTag("feed"), list, horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.offline) item("offline") { Notice("You’re offline", if (empty) "Skylark needs a connection to collect its first posts. Pull down to try again." else "Showing what was collected last time. Pull down to try again.") }
        if (empty && !state.offline) item("empty") {
            if (state.refreshing) Column(Modifier.fillMaxWidth().padding(top = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(20.dp))
                Text("Collecting posts from your sources…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Notice("Nothing here right now", "Pull down to check again, or turn on more sources.", "Open Sources", onSources)
        }
        if (!empty) items(feed, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is FeedItem.Entry -> PostCard(item.story, item.story.lead.id in savedIds, playing, actions, Modifier.widthIn(max = 640.dp))
                FeedItem.CaughtUp -> CaughtUp(tab)
            }
        }
    }
}

@Composable
private fun CaughtUp(tab: Topic?) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(painterResource(R.drawable.ic_lark), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(14.dp))
    Text(if (tab == null) "All caught up on news" else "That’s everything from the last two days", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    if (tab == null) {
        Spacer(Modifier.height(8.dp))
        Text("From here down it’s only art, music, adventure and photography.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun Notice(title: String, text: String, action: String? = null, onAction: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    if (action != null) { Spacer(Modifier.height(4.dp)); Button(onAction) { Text(action) } }
}
