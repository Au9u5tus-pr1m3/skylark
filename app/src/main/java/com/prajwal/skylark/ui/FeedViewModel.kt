package com.prajwal.skylark.ui

import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prajwal.skylark.SkylarkApp
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Snapshot
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.feed.FeedBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

data class FeedState(
    /** Null until the saved posts have been read. The null key is Home. */
    val feeds: Map<Topic?, List<FeedItem>>? = null,
    val refreshing: Boolean = false,
    /** Someone asked for this refresh and is waiting to see it. */
    val pulled: Boolean = false,
    /** Stories that arrived while an older feed was on screen. They wait for a tap rather than moving the page. */
    val waiting: Int = 0,
    val offline: Boolean = false,
    /** Goes up when a new feed is put in place, so the list can return to the top. */
    val edition: Int = 0,
)

class Reading(val url: String, val post: Post)

class FeedViewModel(app: Application) : AndroidViewModel(app) {
    private val skylark = app as SkylarkApp
    private val repo = skylark.repository
    private val seed = Random.nextInt()

    private val _state = MutableStateFlow(FeedState())
    val state = _state.asStateFlow()
    val reading = MutableStateFlow<Reading?>(null)
    val sources = repo.sources.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val saved = repo.saved.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val savedIds = repo.saved.map { ps -> ps.map { it.id }.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val player = skylark.concertPlayer

    /** What had been seen when this feed was put together. Posts read since then stay put until the next one. */
    private var seenBefore: Set<String> = emptySet()
    private var lastRefresh = 0L
    private var loadingMore = false

    /** Videos found inside articles, by post. */
    val videos = mutableStateMapOf<String, String>()
    private val looked = HashSet<String>()

    init {
        viewModelScope.launch {
            repo.seed()
            show(repo.snapshot())
            refresh(byHand = false)
        }
    }

    fun onReturn() {
        if (lastRefresh != 0L && System.currentTimeMillis() - lastRefresh > STALE) viewModelScope.launch { refresh(byHand = false) }
    }

    fun pullToRefresh() { viewModelScope.launch { refresh(byHand = true) } }

    fun showWaiting() { viewModelScope.launch { show(repo.snapshot()) } }

    private suspend fun refresh(byHand: Boolean) {
        if (byHand) _state.update { it.copy(pulled = true) }
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        val result = repo.refresh(byHand)
        lastRefresh = System.currentTimeMillis()
        val snap = repo.snapshot()
        val asked = _state.value.pulled
        _state.update { it.copy(refreshing = false, pulled = false, offline = result.tried > 0 && result.failed == result.tried) }
        val current = _state.value.feeds?.get(null).orEmpty()
        if (asked || current.none { it.isNews }) return show(snap)
        val known = current.filterIsInstance<FeedItem.Entry>().flatMap { e -> e.story.all.map { it.id } }.toSet()
        val fresh = withContext(Dispatchers.Default) { FeedBuilder.home(snap.posts, snap.sources, snap.seen, lastRefresh, seed) }
            .count { it.isNews && (it as FeedItem.Entry).story.all.none { p -> p.id in known } }
        // Home's news stays as it is until asked, but nothing else should wait: a first refresh cut short
        // would otherwise leave topic tabs empty.
        val feeds = build(snap) + (null to FeedBuilder.extend(current, null, snap.posts, snap.seen, seed))
        _state.update { it.copy(feeds = feeds, waiting = fresh) }
    }

    private suspend fun show(snap: Snapshot) {
        seenBefore = snap.seen
        val feeds = build(snap)
        _state.update { it.copy(feeds = feeds, waiting = 0, edition = it.edition + 1) }
    }

    private suspend fun build(snap: Snapshot): Map<Topic?, List<FeedItem>> = withContext(Dispatchers.Default) {
        val now = System.currentTimeMillis()
        buildMap {
            put(null, FeedBuilder.home(snap.posts, snap.sources, seenBefore, now, seed))
            Topic.entries.forEach { put(it, FeedBuilder.topic(it, snap.posts, snap.sources, now)) }
        }
    }

    /** Called near the end of a feed. Only the open collections have more to give. */
    fun loadMore(tab: Topic?) {
        if (loadingMore || tab?.isNews == true || tab == Topic.ADVENTURE || tab == Topic.FILM || tab == Topic.LEARN) return
        loadingMore = true
        viewModelScope.launch {
            try {
                if (!repo.moreInspiration()) return@launch
                val snap = repo.snapshot()
                _state.update { s ->
                    val shown = s.feeds?.get(tab) ?: return@update s
                    s.copy(feeds = s.feeds + (tab to FeedBuilder.extend(shown, tab, snap.posts, seenBefore, seed)))
                }
            } finally { loadingMore = false }
        }
    }

    /** Checks posts that are about to come up for a video in their article. */
    fun look(posts: List<Post>) = posts.filter { it.videoId == null && !it.looked && looked.add(it.id) }
        .forEach { p -> viewModelScope.launch { repo.videoIn(p)?.let { videos[p.id] = it } } }

    fun post(id: String): Post? = _state.value.feeds?.values?.firstNotNullOfOrNull { f -> f.firstNotNullOfOrNull { (it as? FeedItem.Entry)?.story?.all?.find { p -> p.id == id } } }

    fun seen(items: List<FeedItem>) {
        val ids = items.filterIsInstance<FeedItem.Entry>().flatMap { e -> e.story.all.map { it.id } }
        if (ids.isNotEmpty()) viewModelScope.launch { repo.markSeen(ids) }
    }

    fun toggleSaved(post: Post) { viewModelScope.launch { repo.setSaved(post, post.id !in savedIds.value) } }

    /** Takes a source out of the feeds on screen without disturbing anything else in them. */
    fun hideSource(id: String) {
        _state.update { s -> s.copy(feeds = s.feeds?.mapValues { (_, f) -> f.filterNot { it is FeedItem.Entry && it.story.lead.sourceId == id } }) }
        viewModelScope.launch { repo.setEnabled(id, false) }
    }

    fun setEnabled(source: Source, on: Boolean) {
        viewModelScope.launch {
            repo.setEnabled(source.id, on)
            if (on) repo.fetch(source)
            reshuffle()
        }
    }

    fun unhide(id: String) { viewModelScope.launch { repo.setEnabled(id, true); reshuffle() } }

    fun remove(source: Source) { viewModelScope.launch { repo.removeSource(source); reshuffle() } }

    suspend fun find(link: String) = withContext(Dispatchers.IO) { skylark.addSource.find(link) }

    fun add(source: Source) { viewModelScope.launch { repo.addSource(source); reshuffle() } }

    private suspend fun reshuffle() {
        val feeds = build(repo.snapshot())
        _state.update { it.copy(feeds = feeds) }
    }

    private companion object { const val STALE = 20 * 60_000L }
}

val FeedItem.isNews get() = this is FeedItem.Entry && story.lead.topic.isNews
