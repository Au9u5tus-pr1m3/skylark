package com.prajwal.skylark.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.prajwal.skylark.R
import com.prajwal.skylark.reader.BlockRules.Companion.hostOf
import com.prajwal.skylark.ui.FrostButton
import com.prajwal.skylark.ui.SheetState
import kotlinx.coroutines.flow.first

/**
 * An article on its own site, with ads and trackers from other companies left out, on a sheet that slides up over the
 * post. Dragging its top edge down, or going back, puts it away.
 */
@Composable
fun ArticleSheet(
    url: String, title: String, saved: Boolean, sheet: SheetState,
    /** The post's own video is playing above, so a video in the page should not start by itself. */
    withVideo: Boolean,
    onToggleSaved: () -> Unit, modifier: Modifier = Modifier,
) = key(url) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Switching between light and dark restarts the activity: come back to the page being read.
    var current by rememberSaveable { mutableStateOf(url) }
    val fullScreen = remember { FullScreen(activity) }
    var page by remember { mutableStateOf<ArticlePage?>(null) }
    val alone by rememberUpdatedState(!withVideo)
    // Making a web view holds everything up for a moment, so let the sheet finish rising first.
    LaunchedEffect(Unit) {
        snapshotFlow { sheet.progress }.first { it > .97f }
        page = ArticlePage(context, current, fullScreen, context.getSharedPreferences("reader", Context.MODE_PRIVATE), { alone }) { sheet.close() }
    }
    page?.let { p -> LaunchedEffect(p.url) { current = p.url } }
    DisposableEffect(Unit) { onDispose { fullScreen.exit(); page?.dispose() } }
    LifecycleStartEffect(page) {
        page?.web?.onResume()
        onStopOrDispose { page?.web?.onPause() }
    }
    BackHandler { page?.back() ?: sheet.close() }
    if (fullScreen.active) BackHandler { fullScreen.exit() }

    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    Column(modifier.shadow(24.dp, shape).clip(shape).background(MaterialTheme.colorScheme.background).testTag("article")) {
        Column(Modifier.draggable(rememberDraggableState { sheet.drag(it) }, Orientation.Vertical, onDragStopped = { sheet.settle(it) })) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(38.dp, 5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .28f)))
            ReaderBar(page, hostOf(current).removePrefix("www."), title, saved, onToggleSaved) { sheet.close() }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding()) {
            val p = page
            p?.web?.let { web -> key(web) { AndroidView({ web }, Modifier.fillMaxSize()) } }
            val failure = p?.failure
            if (failure != null || p?.shown != true) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (failure != null) Failure(failure, p::retry) { context.openOutside(Uri.parse(p.url)) }
            }
            if (failure == null && (p?.progress ?: 0) < 100)
                LinearProgressIndicator({ (p?.progress ?: 0).coerceAtLeast(6) / 100f }, Modifier.fillMaxWidth().height(2.dp), trackColor = androidx.compose.ui.graphics.Color.Transparent, gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

@Composable
private fun ReaderBar(page: ArticlePage?, site: String, title: String, saved: Boolean, onToggleSaved: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FrostButton(R.drawable.ic_reader_close, "Close article", size = 44.dp, onClick = onClose)
        Text(site, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // YouTube doesn't allow its ads to be blocked, so there is nothing to switch there.
        if (page != null && !page.onYouTube) BadgedBox({
            if (page.blocking && page.blocked > 0) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text(if (page.blocked > 99) "99+" else "${page.blocked}") }
        }) {
            FrostButton(
                if (page.blocking) R.drawable.ic_reader_shield else R.drawable.ic_reader_shield_off,
                if (page.blocking) "Blocking ads and trackers. Tap to allow them on $site" else "Ads allowed on $site. Tap to block them", size = 44.dp,
            ) { page.toggleBlocking() }
        }
        FrostButton(if (saved) R.drawable.ic_reader_saved else R.drawable.ic_reader_save, if (saved) "Remove from saved" else "Save", size = 44.dp, tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, onClick = onToggleSaved)
        Box {
            var open by remember { mutableStateOf(false) }
            FrostButton(R.drawable.ic_reader_more, "More", size = 44.dp) { open = true }
            DropdownMenu(open, { open = false }, shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                DropdownMenuItem({ Text("Share") }, {
                    open = false
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, page?.url)
                    context.startActivity(Intent.createChooser(send, null))
                }, leadingIcon = { Icon(painterResource(R.drawable.ic_share), null) })
                DropdownMenuItem({ Text("Open in browser") }, { open = false; page?.let { context.openOutside(Uri.parse(it.url)) } }, leadingIcon = { Icon(painterResource(R.drawable.ic_outside), null) })
            }
        }
    }
}

@Composable
private fun Failure(message: String, onRetry: () -> Unit, onBrowser: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
    Button(onRetry) { Text("Try again") }
    TextButton(onBrowser) { Text("Open in browser") }
}
