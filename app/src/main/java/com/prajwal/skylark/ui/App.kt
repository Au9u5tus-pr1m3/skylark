package com.prajwal.skylark.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.media.NowPlaying
import com.prajwal.skylark.reader.ReaderScreen
import kotlinx.coroutines.launch

enum class Place(val label: String, val icon: Int, val iconOn: Int) {
    HOME("Home", R.drawable.ic_home, R.drawable.ic_home_filled),
    SAVED("Saved", R.drawable.ic_bookmark, R.drawable.ic_bookmark_filled),
    SOURCES("Sources", R.drawable.ic_sources, R.drawable.ic_sources),
}

fun share(context: Context, post: Post) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, post.title).putExtra(Intent.EXTRA_TEXT, "${post.title}\n${post.url}")
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
fun App(vm: FeedViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val playing by vm.player.now.collectAsStateWithLifecycle()
    var place by rememberSaveable { mutableStateOf(Place.HOME) }
    var homeTaps by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<Post?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val pages = rememberSaveableStateHolder()

    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onReturn() }
    BackHandler(place != Place.HOME && reading == null) { place = Place.HOME }

    val actions = remember(vm) {
        PostActions(
            open = { vm.reading.value = Reading(it.url, it) },
            openComments = { vm.reading.value = Reading(it.commentsUrl ?: it.url, it) },
            save = vm::toggleSaved,
            share = { share(context, it) },
            hide = { p ->
                vm.hideSource(p.sourceId)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    if (snackbar.showSnackbar("${p.sourceName} hidden", "Undo", duration = androidx.compose.material3.SnackbarDuration.Long) == SnackbarResult.ActionPerformed) vm.unhide(p.sourceId)
                }
            },
            view = { viewing = it },
            playConcert = { p -> if (playing?.concertId == p.concertId && playing?.error == null) vm.player.toggle() else vm.player.play(p.concertId!!, p.title) },
        )
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    AnimatedVisibility(playing != null) { playing?.let { MiniPlayer(it, vm.player::toggle, vm.player::next, vm.player::stop) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                        Place.entries.forEach { p ->
                            NavigationBarItem(
                                p == place, { if (p == Place.HOME && place == p) homeTaps++ else place = p },
                                { Icon(painterResource(if (p == place) p.iconOn else p.icon), null) }, label = { Text(p.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSurface, selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            )
                        }
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                pages.SaveableStateProvider(place) {
                    when (place) {
                        Place.HOME -> FeedScreen(state, savedIds, playing, actions, homeTaps, vm::pullToRefresh, vm::showWaiting, vm::seen, vm::loadMore) { place = Place.SOURCES }
                        Place.SAVED -> SavedScreen(saved, onOpen = { if (it.concertId != null) actions.playConcert(it) else if (it.isArtwork) viewing = it else actions.open(it) }, onRemove = { p ->
                            vm.toggleSaved(p)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                if (snackbar.showSnackbar("Removed from saved", "Undo", duration = androidx.compose.material3.SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.toggleSaved(p)
                            }
                        })
                        Place.SOURCES -> SourcesScreen(sources, vm::setEnabled, vm::remove, vm::find, vm::add)
                    }
                }
            }
        }
        reading?.let { r -> ReaderScreen(r.url, r.post.title, r.post.id in savedIds, { vm.toggleSaved(r.post) }) { vm.reading.value = null } }
        viewing?.let { p -> ArtworkViewer(p, { viewing = null }) { viewing = null; actions.open(p) } }
    }
}

@Composable
fun MiniPlayer(now: NowPlaying, onToggle: () -> Unit, onNext: () -> Unit, onStop: () -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(now.error ?: if (now.loading && now.track.isEmpty()) "Loading…" else now.track, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (now.error == null) {
            IconButton(onToggle) { Icon(painterResource(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play), if (now.playing) "Pause" else "Play") }
            IconButton(onNext, enabled = now.index + 1 < now.count) { Icon(painterResource(R.drawable.ic_next), "Next track") }
        }
        IconButton(onStop) { Icon(painterResource(R.drawable.ic_close), "Stop and close player") }
    }
}

/** A painting on black, to look at properly: pinch or double-tap to zoom. */
@Composable
private fun ArtworkViewer(post: Post, onClose: () -> Unit, onOpenPage: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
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
            IconButton(onClose, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(painterResource(R.drawable.ic_close), "Close", tint = Color.White) }
            if (zoom == 1f) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = .55f)).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
                Text(post.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(post.excerpt.lineSequence().first(), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .8f))
                androidx.compose.material3.TextButton(onOpenPage, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Read more at ${post.sourceName}", color = Color.White) }
            }
        }
    }
}
