package com.prajwal.skylark.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.prajwal.skylark.R
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Shorts
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.media.VideoStage
import com.prajwal.skylark.reader.ArticleSheet
import com.prajwal.skylark.reader.openOutside
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

fun share(context: Context, post: Post) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, post.title).putExtra(Intent.EXTRA_TEXT, "${post.title}\n${post.url}")
    context.startActivity(Intent.createChooser(send, null))
}

/** Saved posts opened as full pages, starting from the one that was tapped. */
private class Shelf(posts: List<Post>, at: Int) {
    val items = posts.map { FeedItem.Entry(Story(it)) }
    val pager = PagerState(at) { items.size }
}

private class Message(val text: String, val action: String?, val onAction: () -> Unit)

// What sits over what, from the page upwards.
private const val OUT_OF_SIGHT = -1f
private const val UNDER_BAR = 1f
private const val BAR = 2f
private const val ARTICLE = 3f
private const val OVER_ARTICLE = 4f
private const val MESSAGE = 5f

@Composable
fun App(vm: FeedViewModel) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val concert by vm.player.now.collectAsStateWithLifecycle()

    var place by rememberSaveable { mutableStateOf(Place.HOME) }
    val places = rememberFeedPlaces()
    val topic = feeds[places.topics.currentPage]
    var menu by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var searches by remember { mutableIntStateOf(0) }
    var shelf by remember { mutableStateOf<Shelf?>(null) }
    var viewing by remember { mutableStateOf<Post?>(null) }
    var message by remember { mutableStateOf<Message?>(null) }
    val pages = rememberSaveableStateHolder()
    val stage = remember { VideoStage(context, activity) }
    val sheet = remember { SheetState(scope, open = vm.reading.value != null) { vm.reading.value = null } }
    DisposableEffect(stage) { onDispose { stage.dispose() } }
    LifecycleStartEffect(stage) { stage.onStart(); onStopOrDispose { stage.onStop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onReturn() }
    LaunchedEffect(place, shelf) { if (place != Place.HOME || shelf != null) stage.stop() }

    val actions = remember(vm) {
        PostActions(
            lift = { vm.reading.value = Reading(it.url, it) },
            read = { vm.reading.value = Reading(it.url, it); sheet.open() },
            comments = { vm.reading.value = Reading(it.commentsUrl ?: it.url, it); sheet.open() },
            save = vm::toggleSaved,
            share = { share(context, it) },
            hide = { p -> stage.stop(); vm.hideSource(p.sourceId); message = Message("${p.maker} hidden", "Undo") { vm.unhide(p.sourceId) } },
            view = { viewing = it },
            playConcert = { p -> vm.player.now.value.let { now -> if (now?.concertId == p.concertId && now?.error == null) vm.player.toggle() else vm.player.play(p.concertId!!, p.title) } },
            outside = { context.openOutside(Uri.parse(it)) },
        )
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().let { if (it > 34.dp) it + 6.dp else it.coerceAtLeast(14.dp) }
    val lift by animateDpAsState(if (concert != null) 66.dp else 0.dp, spring(dampingRatio = 1f, stiffness = 400f), label = "player")
    val room = PaddingValues(top = top + 10.dp, bottom = under + BarHeight + 16.dp + lift)
    val reel = Reel(stage, sheet, actions, savedIds, concert, vm.videos, room)
    val icons = remember(sources) { sources.mapNotNull { s -> s.icon?.let { s.id to it } }.toMap() }
    val pane = rememberLayerBackdrop()
    // What there are Shorts about, with the channels added without a subject at the end.
    val subjects = remember(sources) { sources.filter { it.topic == Topic.SHORTS && it.enabled }.map { Shorts.subjectOf(it.id) }.distinct().sortedWith(compareBy({ it == Subject.YOURS }, { it })) }
    val strip = place == Place.HOME && shelf == null && topic == Topic.SHORTS && subjects.size > 1
    val stripScroll = rememberScrollState()
    LaunchedEffect(subjects, state.subject) { if (state.subject != null && subjects.isNotEmpty() && state.subject !in subjects) vm.chooseShorts(null) }

    BackHandler(place != Place.HOME || places.topics.currentPage != 0) { if (place != Place.HOME) place = Place.HOME else scope.launch { places.topics.animateScrollToPage(0) } }
    if (shelf != null) BackHandler { stage.stop(); shelf = null }
    if (menu) BackHandler { menu = false }

    CompositionLocalProvider(
        LocalPane provides pane, LocalIcons provides icons,
        LocalOpenVideo provides { id -> (reading?.post?.takeIf { it.id == id } ?: vm.post(id) ?: saved.find { it.id == id })?.let { p -> reel.videoIn(p)?.let { actions.outside(p.onYouTube(it)) } } },
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).feelsEveryMove()) {
            Box(Modifier.fillMaxSize().layerBackdrop(pane)) {
                // Nothing on the page may look through glass at the page it is part of.
                CompositionLocalProvider(LocalPane provides null) {
                    val open = shelf
                    pages.SaveableStateProvider(if (open != null) "shelf" else place.name) {
                        when {
                            open != null -> PostPager(open.items, open.pager, viewing == null, reel, onLook = vm::look)
                            place == Place.HOME -> FeedScreen(state, places, viewing == null, reel, vm::pullToRefresh, vm::seen, vm::loadMore, vm::look) { place = Place.SOURCES }
                            place == Place.SAVED -> SavedScreen(saved, room, searches, { posts, at -> shelf = Shelf(posts, at) }) { p ->
                                vm.toggleSaved(p)
                                message = Message("Removed from saved", "Undo") { vm.toggleSaved(p) }
                            }
                            else -> SourcesScreen(sources, room, adding, { adding = it }, vm::setEnabled, vm::remove, vm::find, vm::add)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(top + 6.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background.copy(alpha = .6f), Color.Transparent))))
            }

            val tall = LocalWindowInfo.current.containerSize.height.toFloat()
            val dock = with(density) { top.toPx() }
            // The article always belongs to the post on screen, even when another outlet's version of it was picked.
            val withVideo = stage.postId != null && stage.problem == null
            val rest by animateFloatAsState(if (withVideo) dock + stage.slot.height else dock + with(density) { 8.dp.toPx() }, spring(dampingRatio = 1f, stiffness = 300f), label = "rest")
            SideEffect { sheet.travel = tall - rest }
            Player(stage, sheet, dock, shelf?.pager ?: places.here.takeIf { place == Place.HOME }, places.takeIf { shelf == null && place == Place.HOME }, vm::pullToRefresh)

            // ---- what floats
            val away = Modifier.graphicsLayer { alpha = 1f - sheet.progress; translationY = sheet.progress * 170.dp.toPx() }
            Box(Modifier.fillMaxSize().zIndex(BAR)) {
                FloatingBar(
                    place, { p ->
                        menu = false
                        if (p != place || shelf != null) { shelf = null; place = p }
                        else if (p == Place.HOME) scope.launch {
                            // Back to the first post, then to the first feed, then a look for anything new.
                            val here = places.here
                            if (here != null && here.currentPage > 0) { stage.stop(); here.scrollToPage(0) } else if (places.topics.currentPage > 0) places.topics.animateScrollToPage(0) else vm.pullToRefresh()
                        }
                    },
                    Modifier.align(Alignment.BottomCenter).padding(bottom = under).then(away),
                ) {
                    when (place) {
                        Place.HOME -> Box {
                            val tint = topic?.tint ?: MaterialTheme.colorScheme.primary
                            GlassButton(topic.icon, "Topics. Showing ${topic.title}" + if (strip && state.subject != null) ": ${state.subject?.label}" else "", size = BarHeight, tint = tint) { menu = !menu }
                            if (state.pulled) CircularProgressIndicator(Modifier.matchParentSize().padding(2.dp), color = tint, strokeWidth = 2.5.dp, trackColor = Color.Transparent)
                        }
                        Place.SAVED -> if (shelf != null) GlassButton(R.drawable.ic_back, "Back to saved", size = BarHeight) { stage.stop(); shelf = null } else GlassButton(R.drawable.ic_search, "Search saved posts", size = BarHeight) { searches++ }
                        Place.SOURCES -> GlassButton(R.drawable.ic_add, "Add source", size = BarHeight) { adding = true }
                    }
                }
                AnimatedVisibility(
                    strip, Modifier.align(Alignment.BottomCenter).padding(bottom = under + BarHeight + 8.dp + lift).then(away),
                    enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut(),
                ) { SubjectStrip(subjects, state.subject, stripScroll, { if (it != state.subject) stage.stop(); vm.chooseShorts(it) }) }
                AnimatedVisibility(
                    concert != null, Modifier.align(Alignment.BottomCenter).padding(bottom = under + BarHeight + 10.dp).then(away),
                    enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
                ) { concert?.let { MiniPlayer(it, vm.player::toggle, vm.player::next, vm.player::stop) } }
                // Nothing may be drawn over the player, and a Short reaches right up to where these messages go.
                val covered = stage.showing && stage.slot.top < with(density) { (top + 58.dp).toPx() }
                TopPills(state, places, place == Place.HOME && shelf == null && !sheet.up && !stage.showing, covered, Modifier.align(Alignment.TopCenter).padding(top = top + 10.dp), vm::showWaiting)
                if (menu) Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close menu") { menu = false })
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = under + BarHeight + 12.dp).widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.BottomEnd) {
                    TopicMenu(menu, places.topics.currentPage, { i -> menu = false; stage.stop(); scope.launch { places.topics.scrollToPage(i) } })
                }
            }

            // ---- the article
            reading?.let { r ->
                Box(Modifier.fillMaxSize().zIndex(ARTICLE).graphicsLayer { alpha = sheet.progress }.background(Color.Black.copy(alpha = .45f)).pointerInput(Unit) { detectTapGestures { sheet.close() } })
                ArticleSheet(
                    r.url, r.post.title, r.post.id in savedIds, sheet, withVideo, { vm.toggleSaved(r.post) },
                    Modifier.zIndex(ARTICLE).offset { IntOffset(0, lerp(tall, rest, sheet.progress).toInt()) }.fillMaxWidth().height(with(density) { (tall - rest).toDp() }),
                )
            }

            message?.let { m ->
                LaunchedEffect(m) { delay(5_000); if (message === m) message = null }
                Pill(m.text, Modifier.align(Alignment.BottomCenter).padding(bottom = under + BarHeight + 14.dp + lift + if (strip) StripHeight + 8.dp else 0.dp).zIndex(MESSAGE), action = m.action) { m.onAction(); message = null }
            }
        }
        viewing?.let { p -> ArtworkViewer(p, { viewing = null }) { viewing = null; actions.read(p) } }
    }
}

/**
 * A move of the finger is passed over when nothing it touches sees it anywhere else than before. For whatever moves along
 * with the finger, like a video or an article, that can be every other move, and then it lags behind at half the speed.
 * This goes around all of it and stays put, so that every move counts.
 */
internal fun Modifier.feelsEveryMove() = pointerInput(Unit) {}

/**
 * The players. The one that is on is lined up with the post it belongs to, or parked at the top while that post's article
 * is open. The other waits behind the page.
 *
 * @param places the feeds it is over, if any. Whatever a finger can do to a feed, it can do from here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Player(stage: VideoStage, sheet: SheetState, dock: Float, pager: PagerState?, places: FeedPlaces? = null, onRefresh: () -> Unit = {}) {
    if (stage.fullScreen.active) BackHandler { stage.fullScreen.exit() }
    val docked by remember(sheet) { derivedStateOf { sheet.up } }
    val follow = when {
        docked -> Modifier.draggable(rememberDraggableState { sheet.drag(it) }, Orientation.Vertical, onDragStopped = { sheet.settle(it) })
        pager != null -> (places?.pull?.let { Modifier.pullToRefresh(places.held, it, onRefresh = places.onPulled(onRefresh)) } ?: Modifier).movesFeed(pager)
        else -> Modifier
    }
    // Both answer to a finger in the same way, as a swipe that began on one goes on when the other has taken over.
    val touch = (if (places != null && !docked) Modifier.changesTopic(places.topics) else Modifier).then(follow)
    stage.decks.forEach { deck ->
        val frame = deck.frame ?: return@forEach
        val on = stage.isOn(deck)
        val slot = deck.slot
        key(deck) {
            Box(
                // Until it has something to show it gets ready out of sight, behind the page.
                Modifier.zIndex(if (!on || !stage.showing) OUT_OF_SIGHT else if (docked) OVER_ARTICLE else UNDER_BAR)
                    .offset {
                        when {
                            on -> lerp(slot.topLeft + stage.shift(), Offset(slot.left, dock), sheet.progress).round()
                            deck.postId != null -> slot.topLeft.round()
                            else -> IntOffset(0, -40_000)
                        }
                    }
                    .then(if (slot.isEmpty) Modifier.fillMaxSize() else with(LocalDensity.current) { Modifier.size(slot.width.toDp(), slot.height.toDp()) })
                    .then(touch),
            ) { key(frame) { AndroidView({ frame }, Modifier.fillMaxSize()) } }
        }
    }
}

/** Short messages at the top: which topic this is just after changing it, new stories waiting, and being offline. */
@Composable
private fun BoxScope.TopPills(state: FeedState, places: FeedPlaces, show: Boolean, covered: Boolean, modifier: Modifier, onShowWaiting: () -> Unit) {
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(places) { snapshotFlow { places.topics.settledPage }.drop(1).collectLatest { changed = true; delay(1_300); changed = false } }
    var toldOffline by remember { mutableStateOf(false) }
    LaunchedEffect(state.offline) { if (state.offline) { delay(5_000); toldOffline = true } else toldOffline = false }
    val topic = feeds[places.topics.currentPage]
    val what = when {
        covered || !show && !changed -> 0
        changed -> 1
        topic == null && state.waiting > 0 -> 2
        state.offline && !toldOffline && state.feeds?.get(null).orEmpty().any { it is FeedItem.Entry } -> 3
        else -> 0
    }
    var last by remember { mutableIntStateOf(1) }
    SideEffect { if (what != 0) last = what }
    AnimatedVisibility(what != 0, modifier, enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = .7f, stiffness = 500f), .7f), exit = fadeOut(tween(220)) + scaleOut(tween(220), .85f)) {
        when (if (what != 0) what else last) {
            1 -> Pill(topic.title, icon = topic.icon)
            2 -> Pill(if (state.waiting <= 1) "1 new story" else "${state.waiting} new stories", icon = R.drawable.ic_up, onClick = onShowWaiting)
            else -> Pill("You’re offline. These are from last time.")
        }
    }
}

/** A painting on black, to look at properly: pinch or double-tap to zoom. */
@Composable
private fun ArtworkViewer(post: Post, onClose: () -> Unit, onRead: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val gestures = rememberTransformableState { z, pan, _ ->
        zoom = (zoom * z).coerceIn(1f, 6f)
        shift = if (zoom == 1f) Offset.Zero else shift + pan * zoom
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            post.image, post.title,
            Modifier.fillMaxSize().transformable(gestures)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; shift = Offset.Zero } else zoom = 2.5f }) }
                .graphicsLayer {
                    // Keep at least part of the picture under the finger, however far it is dragged.
                    val limit = Offset(size.width, size.height) * ((zoom - 1) / 2)
                    shift = Offset(shift.x.coerceIn(-limit.x, limit.x), shift.y.coerceIn(-limit.y, limit.y))
                    scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y
                },
            contentScale = ContentScale.Fit,
        )
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            CompositionLocalProvider(LocalDark provides true) {
                FrostButton(R.drawable.ic_close, "Close", Modifier.align(Alignment.TopEnd).padding(12.dp), tint = Color.White, onClick = onClose)
                if (zoom == 1f) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f)))).padding(start = 22.dp, end = 22.dp, top = 40.dp, bottom = 14.dp), Arrangement.spacedBy(4.dp)) {
                    Text(post.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(post.excerpt.lineSequence().first(), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .8f))
                    Text("About this painting", Modifier.padding(top = 6.dp).height(44.dp).press(onClick = onRead).frost().padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }
        }
    }
}
