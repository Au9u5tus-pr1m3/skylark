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
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.feed.FeedBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
    /** The only Shorts wanted just now, or null for all of them. */
    val subject: Subject? = null,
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

    /** How far down each feed its reader has been. */
    private val reached = HashMap<Topic?, Int>()

    /** Everything seen since the app was opened. New feeds take a moment to make, and more can be seen in that time. */
    private val seenHere = HashSet<String>()

    /** How far down they were when a refresh was last asked for. */
    private var askedAt: Map<Topic?, Int> = emptyMap()

    /** The feeds as they were before the last source was hidden, for changing one's mind. */
    private var beforeHiding: Map<Topic?, List<FeedItem>>? = null

    /** What the feeds were last made from. */
    private var latest: Snapshot? = null
    private var choosing: Job? = null
    private var lastRefresh = 0L
    private var loadingMore = false

    /** Videos found inside articles, by post. */
    val videos = mutableStateMapOf<String, String>()
    private val looked = HashSet<String>()

    init {
        viewModelScope.launch {
            repo.seed()
            show(snapshot())
            repo.tidy()
            refresh(byHand = false)
        }
    }

    fun onReturn() {
        if (lastRefresh != 0L && System.currentTimeMillis() - lastRefresh > STALE) viewModelScope.launch { refresh(byHand = false) }
    }

    fun pullToRefresh() {
        askedAt = reached.toMap()
        viewModelScope.launch { refresh(byHand = true) }
    }

    fun showWaiting() { viewModelScope.launch { show(snapshot()) } }

    private suspend fun snapshot() = repo.snapshot().also { latest = it }

    /** Shows the Shorts about one subject, or all of them, from the first one not seen yet. */
    fun chooseShorts(subject: Subject?) {
        choosing?.cancel()
        val snap = latest ?: return
        if (_state.value.subject == subject) return
        choosing = viewModelScope.launch {
            val made = build(Snapshot(snap.posts, snap.sources, snap.seen + seenHere), listOf(Topic.SHORTS), subject)
            reached.remove(Topic.SHORTS)
            beforeHiding = null
            _state.update { it.copy(feeds = it.feeds.orEmpty() + made, subject = subject) }
        }
    }

    private suspend fun refresh(byHand: Boolean) {
        if (byHand) _state.update { it.copy(pulled = true) }
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        val result = repo.refresh(byHand)
        lastRefresh = System.currentTimeMillis()
        val snap = snapshot()
        // Someone who has swiped on in the meantime is not sent back to the top.
        val asked = _state.value.pulled && reached.all { (feed, i) -> i <= (askedAt[feed] ?: 0) }
        _state.update { it.copy(refreshing = false, pulled = false, offline = result.tried > 0 && result.failed == result.tried) }
        val current = _state.value.feeds?.get(null).orEmpty()
        if (asked || current.none { it.isNews }) return show(snap)
        val known = current.filterIsInstance<FeedItem.Entry>().flatMap { e -> e.story.all.map { it.id } }.toSet()
        val subject = _state.value.subject
        val made = build(snap)
        val fresh = made.getValue(null).count { it.isNews && (it as FeedItem.Entry).story.all.none { p -> p.id in known } }
        // New stories wait until they are asked for, so Home is mixed again from the ones it had. Nothing else has to wait.
        val home = build(Snapshot(snap.posts.filter { !it.topic.isNews || it.id in known }, snap.sources, snap.seen), listOf(null))
        carryOn(made + home, subject)
        _state.update { it.copy(waiting = fresh) }
    }

    private suspend fun show(snap: Snapshot) {
        val subject = _state.value.subject
        val feeds = build(snap)
        reached.clear()
        beforeHiding = null
        _state.update { it.copy(feeds = feeds.forSubject(subject, it), waiting = 0, edition = it.edition + 1) }
    }

    private suspend fun build(snap: Snapshot, which: List<Topic?> = listOf(null) + Topic.entries, subject: Subject? = _state.value.subject): Map<Topic?, List<FeedItem>> = withContext(Dispatchers.Default) {
        val now = System.currentTimeMillis()
        which.associateWith { t ->
            if (t == null) FeedBuilder.home(snap.posts, snap.sources, snap.seen, now, seed)
            else FeedBuilder.topic(t, snap.posts, snap.sources, snap.seen, now, seed, subject)
        }
    }

    /** Feeds take a moment to make. If another subject was chosen meanwhile, the Shorts among them are no longer the ones wanted. */
    private fun Map<Topic?, List<FeedItem>>.forSubject(madeFor: Subject?, now: FeedState) = if (now.subject == madeFor) this else this + (Topic.SHORTS to now.feeds?.get(Topic.SHORTS).orEmpty())

    /** Puts newly made feeds in behind what has been shown of the present ones. News in a topic goes strictly by time, so there it goes where it belongs. */
    private fun carryOn(made: Map<Topic?, List<FeedItem>>, madeFor: Subject?) {
        beforeHiding = null
        _state.update { s ->
            s.copy(feeds = made.forSubject(madeFor, s).mapValues { (t, new) ->
                if (t?.isNews == true) return@mapValues new
                val feed = FeedBuilder.carryOn(s.feeds?.get(t).orEmpty(), shown(t), new)
                if (t == null || t == Topic.SHORTS) FeedBuilder.without(feed, been(t), seenHere) else feed
            })
        }
    }

    /** How many of a feed's posts its reader has already come past. */
    private fun been(feed: Topic?) = reached[feed]?.let { it + 1 } ?: 0

    /** How many of a feed's posts are not to be moved: those up to the furthest one looked at, the one on screen, which may not count as seen yet, and the next, which is already drawn. */
    private fun shown(feed: Topic?) = reached[feed]?.let { it + 3 } ?: 2

    /** Called near the end of a feed. Only the open collections have more to give. */
    fun loadMore(tab: Topic?) {
        if (loadingMore || tab != null && tab != Topic.ART && tab != Topic.MUSIC) return
        loadingMore = true
        viewModelScope.launch {
            try {
                if (!repo.moreInspiration()) return@launch
                val snap = snapshot()
                _state.update { s ->
                    val shown = s.feeds?.get(tab) ?: return@update s
                    s.copy(feeds = s.feeds + (tab to FeedBuilder.extend(shown, tab, snap.posts, snap.seen, seed)))
                }
            } finally { loadingMore = false }
        }
    }

    /** Checks posts that are about to come up for a video in their article. */
    fun look(posts: List<Post>) = posts.filter { it.videoId == null && !it.looked && looked.add(it.id) }
        .forEach { p -> viewModelScope.launch { repo.videoIn(p)?.let { videos[p.id] = it } } }

    fun post(id: String): Post? = _state.value.feeds?.values?.firstNotNullOfOrNull { f -> f.firstNotNullOfOrNull { (it as? FeedItem.Entry)?.story?.all?.find { p -> p.id == id } } }

    /** @param feed where it was seen. */
    fun seen(feed: Topic?, items: List<FeedItem>) {
        val ids = items.filterIsInstance<FeedItem.Entry>().flatMap { e -> e.story.all.map { it.id } }.toSet()
        val last = items.lastOrNull()?.let { _state.value.feeds?.get(feed)?.indexOfFirst { p -> p.key == it.key } } ?: -1
        reached[feed] = maxOf(reached[feed] ?: 0, last)
        if (ids.isEmpty()) return
        seenHere += ids
        // What was seen in a topic doesn't come round again in Home, nor a Short from Home among the Shorts.
        val other = if (feed == null) Topic.SHORTS else null
        _state.update { s ->
            val there = s.feeds?.get(other) ?: return@update s
            val left = FeedBuilder.without(there, been(other), ids)
            if (left.size == there.size) s else s.copy(feeds = s.feeds + (other to left))
        }
        viewModelScope.launch { repo.markSeen(ids) }
    }

    fun toggleSaved(post: Post) { viewModelScope.launch { repo.setSaved(post, post.id !in savedIds.value) } }

    /** Takes a source out of the feeds on screen without disturbing anything else in them. */
    fun hideSource(id: String) {
        beforeHiding = _state.value.feeds
        latest = latest?.let { s -> Snapshot(s.posts.filter { it.sourceId != id }, s.sources, s.seen) }
        _state.update { s -> s.copy(feeds = s.feeds?.mapValues { (_, f) -> f.filterNot { it is FeedItem.Entry && it.story.lead.sourceId == id } }) }
        viewModelScope.launch { repo.setEnabled(listOf(id), false) }
    }

    fun unhide(id: String) {
        viewModelScope.launch {
            repo.setEnabled(listOf(id), true)
            beforeHiding?.let { was -> _state.update { it.copy(feeds = was) }; snapshot() } ?: reshuffle()
            beforeHiding = null
        }
    }

    fun setEnabled(sources: List<Source>, on: Boolean) {
        viewModelScope.launch {
            repo.setEnabled(sources.map { it.id }, on)
            if (on) sources.map { async { repo.fetch(it) } }.awaitAll()
            reshuffle()
        }
    }

    fun remove(source: Source) { viewModelScope.launch { repo.removeSource(source); reshuffle() } }

    suspend fun find(link: String) = withContext(Dispatchers.IO) { skylark.addSource.find(link) }

    fun add(source: Source) { viewModelScope.launch { repo.addSource(source); reshuffle() } }

    /** After sources have changed. */
    private suspend fun reshuffle() {
        val snap = snapshot()
        val on = snap.sources.filter { it.enabled }.map { it.id }.toSet()
        _state.update { s -> s.copy(feeds = s.feeds?.mapValues { (_, f) -> f.filter { it !is FeedItem.Entry || it.story.lead.sourceId in on } }) }
        val subject = _state.value.subject
        carryOn(build(snap), subject)
    }

    private companion object { const val STALE = 20 * 60_000L }
}

val FeedItem.isNews get() = this is FeedItem.Entry && story.lead.topic.isNews
