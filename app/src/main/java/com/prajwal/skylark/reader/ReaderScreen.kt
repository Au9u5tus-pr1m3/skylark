package com.prajwal.skylark.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.prajwal.skylark.R

/** An article on its own site, with ads and trackers from other companies left out. */
@Composable
fun ReaderScreen(url: String, title: String, saved: Boolean, onToggleSaved: () -> Unit, onClose: () -> Unit) = key(url) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val close by rememberUpdatedState(onClose)
    // Switching between light and dark restarts the activity: come back to the page being read.
    var current by rememberSaveable { mutableStateOf(url) }
    val fullScreen = remember { FullScreen(activity) }
    val page = remember {
        ArticlePage(context, current, fullScreen, context.getSharedPreferences("reader", Context.MODE_PRIVATE)) { close() }
    }
    LaunchedEffect(page.url) { current = page.url }
    DisposableEffect(Unit) { onDispose { fullScreen.exit(); page.dispose() } }
    LifecycleStartEffect(page) {
        page.web?.onResume()
        onStopOrDispose { page.web?.onPause() }
    }
    BackHandler { if (fullScreen.active) fullScreen.exit() else page.back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            ReaderBar(page, title, saved, onToggleSaved, onClose)
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            ) {
                page.web?.let { web -> key(web) { AndroidView({ web }, Modifier.fillMaxSize()) } }
                val failure = page.failure
                if (failure != null || !page.shown) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (failure != null) Failure(failure, page::retry) { context.openOutside(Uri.parse(page.url)) }
                }
                if (page.progress < 100 && failure == null) {
                    LinearProgressIndicator({ page.progress / 100f }, Modifier.fillMaxWidth().height(2.dp), gapSize = 0.dp, drawStopIndicator = {})
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderBar(page: ArticlePage, title: String, saved: Boolean, onToggleSaved: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val site = page.host.removePrefix("www.")
    TopAppBar(
        title = { Text(site, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { BarButton(R.drawable.ic_reader_close, "Close", onClose) },
        actions = {
            // YouTube doesn't allow its ads to be blocked, so there is nothing to switch there.
            if (!page.onYouTube) IconButton(page::toggleBlocking) {
                BadgedBox({
                    if (page.blocking && page.blocked > 0) Badge(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) { Text(if (page.blocked > 99) "99+" else "${page.blocked}") }
                }) {
                    Icon(
                        painterResource(if (page.blocking) R.drawable.ic_reader_shield else R.drawable.ic_reader_shield_off),
                        if (page.blocking) "Blocking ads and trackers. Tap to allow them on $site" else "Ads allowed on $site. Tap to block them",
                    )
                }
            }
            BarButton(if (saved) R.drawable.ic_reader_saved else R.drawable.ic_reader_save, if (saved) "Remove from saved" else "Save", onToggleSaved)
            Box {
                var open by remember { mutableStateOf(false) }
                BarButton(R.drawable.ic_reader_more, "More") { open = true }
                DropdownMenu(open, { open = false }) {
                    DropdownMenuItem({ Text("Share") }, {
                        open = false
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, page.url)
                        context.startActivity(Intent.createChooser(send, null))
                    })
                    DropdownMenuItem({ Text("Open in browser") }, { open = false; context.openOutside(Uri.parse(page.url)) })
                }
            }
        },
    )
}

@Composable
private fun BarButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) =
    IconButton(onClick) { Icon(painterResource(icon), label) }

@Composable
private fun Failure(message: String, onRetry: () -> Unit, onBrowser: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Button(onRetry) { Text("Try again") }
        TextButton(onBrowser) { Text("Open in browser") }
    }
}
