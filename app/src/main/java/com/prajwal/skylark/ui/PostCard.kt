package com.prajwal.skylark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.media.NowPlaying
import com.prajwal.skylark.media.YouTubePlayer

/** Everything a post can ask for, so cards need no knowledge of where the answers come from. */
class PostActions(
    val open: (Post) -> Unit,
    val openComments: (Post) -> Unit,
    val save: (Post) -> Unit,
    val share: (Post) -> Unit,
    val hide: (Post) -> Unit,
    val view: (Post) -> Unit,
    val playConcert: (Post) -> Unit,
)

/** The post whose video is playing. There is only ever one, so starting a second stops the first. */
var playingVideo by mutableStateOf<String?>(null)
    private set

fun ago(then: Long, now: Long = System.currentTimeMillis()): String {
    val m = (now - then) / 60_000
    return when {
        m < 1 -> "now"
        m < 60 -> "${m}m"
        m < 48 * 60 -> "${m / 60}h"
        m < 14 * 1440 -> "${m / 1440}d"
        m < 60 * 1440 -> "${m / (7 * 1440)}w"
        m < 730 * 1440 -> "${m / (30 * 1440)} months"
        else -> "${m / (365 * 1440)} years"
    }
}

private val archiveIds = com.prajwal.skylark.data.Catalog.sources.filter { it.kind.isArchive }.map { it.id }.toSet()
private val museumIds = com.prajwal.skylark.data.Catalog.sources.filter { it.kind.isArchive && it.kind != Kind.CONCERTS }.map { it.id }.toSet()
val Post.isArtwork get() = sourceId in museumIds

@Composable
fun PostCard(story: Story, saved: Boolean, now: NowPlaying?, actions: PostActions, modifier: Modifier = Modifier) {
    val post = story.lead
    var imageFailed by remember(post.id) { mutableStateOf(false) }
    val wordsOnly = post.concertId == null && post.videoId == null && (post.image == null || imageFailed)
    val open = { if (post.videoId != null) playingVideo = post.id else if (post.concertId != null) actions.playConcert(post) else actions.open(post) }

    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(bottom = 14.dp)) {
            Header(post, actions)
            when {
                post.videoId != null && playingVideo == post.id -> {
                    YouTubePlayer(post.videoId, Modifier.fillMaxWidth())
                    // Scrolled away: come back to the picture rather than a video that starts by itself.
                    DisposableEffect(Unit) { onDispose { if (playingVideo == post.id) playingVideo = null } }
                }
                post.videoId != null -> Thumbnail(post) { playingVideo = post.id }
                post.concertId != null -> Concert(post, now?.takeIf { it.concertId == post.concertId }) { actions.playConcert(post) }
                wordsOnly -> Words(post) { actions.open(post) }
                else -> Picture(post, { imageFailed = true }) { if (post.isArtwork) actions.view(post) else actions.open(post) }
            }
            ActionRow(post, saved, actions)
            Column(
                Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!wordsOnly && post.concertId == null) Text(post.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                if (post.excerpt.isNotEmpty() && post.concertId == null)
                    Text(post.excerpt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 8, overflow = TextOverflow.Ellipsis)
                if (post.concertId != null)
                    Text("A full live recording, shared by its taper on the Internet Archive.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (story.also.isNotEmpty()) AlsoCovered(story, actions)
        }
    }
}

@Composable
private fun Header(post: Post, actions: PostActions) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(post.topic.tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Text(initials(post.sourceName), style = MaterialTheme.typography.labelMedium, color = post.topic.tint)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(post.sourceName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // A painting picked today is not "2 minutes old", so works from collections show no age.
            Text(post.topic.label + if (post.sourceId in archiveIds) "" else " · ${ago(post.publishedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_more), "More options for this post", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Hide ${post.sourceName}") }, { menu = false; actions.hide(post) })
            }
        }
    }
}

fun initials(name: String): String {
    val words = name.removePrefix("The ").split(' ').filter { it.firstOrNull()?.isLetterOrDigit() == true }
    return if (words.size >= 2) "${words[0][0]}${words[1][0]}".uppercase() else name.removePrefix("The ").take(2)
}

/** Shapes learned as pictures load, so a card keeps its height when it scrolls back into view. */
private val ratios = mutableStateMapOf<String, Float>()

@Composable
private fun Picture(post: Post, onFail: () -> Unit, onClick: () -> Unit) {
    val image = post.image!!
    AsyncImage(
        image, if (post.isArtwork) "Open ${post.title} full screen" else null,
        Modifier.fillMaxWidth().aspectRatio(ratios[image] ?: if (post.isArtwork) 1f else 1.6f)
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentScale = ContentScale.Crop,
        onSuccess = { s ->
            val (w, h) = s.result.image.let { it.width to it.height }
            if (w < 100 || h < 60) onFail() else ratios[image] = (w.toFloat() / h).coerceIn(if (post.isArtwork) .7f else .8f, 1.91f)
        },
        onError = { onFail() },
    )
}

@Composable
private fun Thumbnail(post: Post, onPlay: () -> Unit) {
    // The sharp thumbnail exists for most videos; the small one exists for all of them.
    var sharp by remember(post.id) { mutableStateOf(true) }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = "Play video", role = Role.Button, onClick = onPlay),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(if (sharp) post.image?.replace("hqdefault", "maxresdefault") else post.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { sharp = false })
        PlayBadge(false)
    }
}

@Composable
private fun PlayBadge(playing: Boolean, modifier: Modifier = Modifier) =
    Box(modifier.size(60.dp).clip(CircleShape).background(Color.Black.copy(alpha = .62f)), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), if (playing) "Pause" else "Play", Modifier.size(28.dp), tint = Color.White)
    }

@Composable
private fun panel(topic: Topic): Color = topic.tint.copy(alpha = .13f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)

@Composable
private fun Words(post: Post, onClick: () -> Unit) =
    Box(Modifier.fillMaxWidth().heightIn(min = 170.dp).background(panel(post.topic)).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 28.dp), contentAlignment = Alignment.CenterStart) {
        Text(post.title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
    }

@Composable
private fun Concert(post: Post, now: NowPlaying?, onClick: () -> Unit) {
    val tint = post.topic.tint
    Column(
        Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(panel(post.topic), tint.copy(alpha = .34f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow))))
            .clickable(onClickLabel = if (now?.playing == true) "Pause" else "Play concert", role = Role.Button, onClick = onClick).padding(20.dp),
    ) {
        Text(post.title, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(post.excerpt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayBadge(now?.playing == true)
            Spacer(Modifier.width(14.dp))
            Text(
                when {
                    now == null -> "Play concert"
                    now.error != null -> now.error
                    now.loading -> "Loading…"
                    else -> "${now.index + 1} of ${now.count}: ${now.track}"
                },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActionRow(post: Post, saved: Boolean, actions: PostActions) = Row(Modifier.padding(start = 6.dp, top = 2.dp, bottom = 2.dp)) {
    val ink = MaterialTheme.colorScheme.onSurface
    IconButton({ actions.save(post) }) {
        Icon(painterResource(if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark), if (saved) "Remove from saved" else "Save", tint = if (saved) MaterialTheme.colorScheme.primary else ink)
    }
    IconButton({ actions.share(post) }) { Icon(painterResource(R.drawable.ic_share), "Share", tint = ink) }
    if (post.commentsUrl != null) IconButton({ actions.openComments(post) }) { Icon(painterResource(R.drawable.ic_comment), "Read the Hacker News discussion", tint = ink) }
}

@Composable
private fun AlsoCovered(story: Story, actions: PostActions) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text("Also covered by", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        story.also.forEach { p ->
            Surface(
                onClick = { if (p.sourceId == "hn") actions.openComments(p) else actions.open(p) },
                shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) { Text(p.sourceName, Modifier.padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}
