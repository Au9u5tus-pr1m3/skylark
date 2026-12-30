package com.prajwal.skylark.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Catalog
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.feed.FeedParser
import com.prajwal.skylark.media.NowPlaying
import com.prajwal.skylark.media.Problem
import com.prajwal.skylark.media.VideoStage
import kotlinx.coroutines.delay

/** Everything a post can ask for, so pages need no knowledge of where the answers come from. */
class PostActions(
    /** Has the article ready under the finger, before it is opened or let go. */
    val lift: (Post) -> Unit,
    val read: (Post) -> Unit,
    val comments: (Post) -> Unit,
    val save: (Post) -> Unit,
    val share: (Post) -> Unit,
    val hide: (Post) -> Unit,
    val view: (Post) -> Unit,
    val playConcert: (Post) -> Unit,
    val outside: (String) -> Unit,
)

/** What every post draws on, gathered once. */
@Stable
class Reel(
    val stage: VideoStage, val sheet: SheetState, val actions: PostActions,
    val saved: Set<String>, val concert: NowPlaying?,
    /** Videos found inside articles, by post. */
    val videos: Map<String, String>,
    /** Room kept clear for the status bar and the floating bar. */
    val room: PaddingValues,
) {
    fun videoIn(post: Post) = post.videoId ?: videos[post.id]

    /** What a post needs to be more than a blank page. */
    fun picturesOf(post: Post) = listOfNotNull(videoIn(post)?.let { stills(post, it).first() }, post.image).distinct()

    /** The same, with more room kept clear at the bottom. */
    fun raised(by: Dp) = Reel(stage, sheet, actions, saved, concert, videos, PaddingValues(top = room.calculateTopPadding(), bottom = room.calculateBottomPadding() + by))
}

/** Each source's own icon, by source. */
val LocalIcons = staticCompositionLocalOf<Map<String, String>> { emptyMap() }

val Post.isArtwork get() = sourceId in Catalog.collections

/** Where a post's video can be seen on YouTube itself. */
fun Post.onYouTube(video: String) = if (isShort) url else "https://www.youtube.com/watch?v=$video"

/** Hiding a channel's Shorts leaves its longer videos alone, and the other way round, so say which is meant. */
val Post.maker get() = if (isShort) "$sourceName’s Shorts" else sourceName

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

/** When it's from, or for things with no date worth giving, why it's here. */
private fun Post.whenLine(): String? = when {
    isArtwork || concertId != null -> null
    sourceId.endsWith("-trending") -> "trending"
    else -> ago(publishedAt)
}

fun initials(name: String): String {
    val words = name.removePrefix("The ").split(' ').filter { it.firstOrNull()?.isLetterOrDigit() == true }
    return if (words.size >= 2) "${words[0][0]}${words[1][0]}".uppercase() else name.removePrefix("The ").take(2)
}

private enum class Look { VIDEO, CONCERT, PICTURE, WORDS }

/**
 * One post, filling the screen.
 *
 * @param down how far it has been pulled down. What is on the page goes along with the finger; the colours behind it stay.
 */
@Composable
fun PostPage(story: Story, reel: Reel, down: () -> Float = { 0f }) =
    if (story.lead.isShort && story.lead.videoId != null) Upright(story.lead, story.lead.videoId, reel, down) else Usual(story, reel, down)

/**
 * A Short: the video as tall as it can be, then where it's from, what it's called, and as much of its description as
 * fits. The words always get the same room, so the video is the same size from one Short to the next.
 */
@Composable
private fun Upright(post: Post, video: String, reel: Reel, down: () -> Float) {
    var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(Modifier.fillMaxSize()) {
        Haze(post.image, post.topic)
        Column(Modifier.fillMaxSize().graphicsLayer { translationY = down() }.onPlaced { page = it }.padding(top = reel.room.calculateTopPadding() - 8.dp, bottom = reel.room.calculateBottomPadding() - 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { VideoSlot(post, video, reel.stage) { page } }
            Row(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 9.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
            ) {
                Origin(post, Modifier.weight(1f))
                Buttons(post, true, reel, 42.dp)
            }
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp).height(with(LocalDensity.current) { 24.sp.toDp() * 2 + 19.sp.toDp() + 3.dp })) {
                Text(
                    post.title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 20.sp, lineHeight = 24.sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (post.excerpt.isNotEmpty()) Text(
                    post.excerpt, Modifier.weight(1f, fill = false).padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Usual(story: Story, reel: Reel, down: () -> Float) {
    val post = story.lead
    val video = reel.videoIn(post)
    var pictureFailed by remember(post.id) { mutableStateOf(false) }
    val picture = post.image?.takeUnless { pictureFailed }
    val look = when {
        video != null -> Look.VIDEO
        post.concertId != null -> Look.CONCERT
        picture != null -> Look.PICTURE
        else -> Look.WORDS
    }
    var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val tall = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

    Box(Modifier.fillMaxSize()) {
        Haze(picture ?: video?.let(FeedParser::thumbnail), post.topic)
        Column(Modifier.fillMaxSize().graphicsLayer { translationY = down() }.onPlaced { page = it }.padding(reel.room), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (look) {
                    Look.VIDEO -> VideoSlot(post, video!!, reel.stage) { page }
                    Look.CONCERT -> Concert(post, reel.concert?.takeIf { it.concertId == post.concertId }) { reel.actions.playConcert(post) }
                    Look.PICTURE -> Picture(post, picture!!, { pictureFailed = true }) { if (post.isArtwork) reel.actions.view(post) else reel.actions.read(post) }
                    Look.WORDS -> Words(post) { reel.actions.read(post) }
                }
            }
            Row(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(max = tall * .58f).padding(start = 20.dp, end = 14.dp, top = 14.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Origin(post)
                    if (look == Look.PICTURE || look == Look.VIDEO) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            post.title, Modifier.opens(post, reel), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 5, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val summary = if (look == Look.CONCERT) "A full live recording, shared by its taper on the Internet Archive." else post.excerpt
                    if (summary.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        // Gives way first when large text or a small screen leaves too little room.
                        Text(
                            summary, Modifier.weight(1f, fill = false).opens(post, reel), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f), maxLines = 9, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (story.outlets.size > 1) AlsoIn(story, reel.actions)
                    if (post.hasArticle) ReadHandle(post, reel)
                }
                Column(verticalArrangement = Arrangement.spacedBy(11.dp), horizontalAlignment = Alignment.CenterHorizontally) { Buttons(post, video != null, reel) }
            }
        }
    }
}

/** Tapping the words opens the article, where there is one. */
@Composable
private fun Modifier.opens(post: Post, reel: Reel): Modifier =
    if (!post.hasArticle) this else clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Read article") { reel.actions.read(post) }

/** Where it's from. */
@Composable
private fun Origin(post: Post, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    SourceIcon(post.sourceId, post.sourceName, post.topic, 38.dp)
    Column(Modifier.padding(start = 11.dp)) {
        Text(post.sourceName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(post.about, post.whenLine()).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .66f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SourceIcon(sourceId: String, name: String, topic: Topic, size: Dp, modifier: Modifier = Modifier) {
    val icon = LocalIcons.current[sourceId]
    var loaded by remember(icon) { mutableStateOf(false) }
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * .27f)).background(if (loaded) Color.White else topic.tint.copy(alpha = .26f).compositeOver(MaterialTheme.colorScheme.surface)),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) Text(initials(name), style = MaterialTheme.typography.labelLarge.copy(fontSize = (size.value * .36f).sp), color = topic.tint)
        if (icon != null) AsyncImage(icon, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { loaded = true })
    }
}

@Composable
private fun Picture(post: Post, image: String, onFail: () -> Unit, onClick: () -> Unit) = AsyncImage(
    image, if (post.isArtwork) "Look closer at ${post.title}" else null,
    Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (post.isArtwork) "Look closer" else "Read article", onClick = onClick),
    // Shown whole: a painting or a chart with its sides cut off is no use, and the page behind takes its colours anyway.
    contentScale = ContentScale.Fit,
    onSuccess = { s -> if (s.result.image.width < 100 || s.result.image.height < 60) onFail() },
    onError = { onFail() },
)

/** With no picture, the headline is the picture. */
@Composable
private fun Words(post: Post, onClick: () -> Unit) {
    val size = when (post.title.length) { in 0..44 -> 44; in 45..90 -> 36; in 91..140 -> 30; else -> 26 }
    Text(
        post.title, Modifier.fillMaxWidth().widthIn(max = 680.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Read article", onClick = onClick).padding(horizontal = 22.dp),
        style = MaterialTheme.typography.displaySmall.copy(fontSize = size.sp, lineHeight = (size * 1.14f).sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 9, overflow = TextOverflow.Ellipsis,
    )
}

/** Full width at 16:9, but never under 200dp tall, which is the least YouTube allows. */
private fun Modifier.videoShape() = layout { child, limits ->
    val w = limits.maxWidth
    val h = maxOf(w * 9 / 16, 200.dp.roundToPx()).coerceAtMost(limits.maxHeight)
    val placed = child.measure(Constraints.fixed(w, h))
    layout(w, h) { placed.place(0, 0) }
}

/** Upright, as large as fits. Where that leaves only slivers at the sides, it goes all the way across. */
private fun Modifier.uprightShape() = layout { child, limits ->
    val fit = (limits.maxHeight * 9 / 16).coerceAtLeast(200.dp.roundToPx()).coerceAtMost(limits.maxWidth)
    val w = if (fit > limits.maxWidth * .965f) limits.maxWidth else fit
    val h = minOf(limits.maxHeight, w * 16 / 9)
    val placed = child.measure(Constraints.fixed(w, h))
    layout(w, h) { placed.place(0, 0) }
}

/** What a video looks like before it plays. The first choice exists for most videos, the second for all of them. */
private fun stills(post: Post, video: String) = "https://i.ytimg.com/vi/$video".let { at ->
    if (post.isShort) listOf(FeedParser.uprightThumbnail(video), "$at/hq720.jpg") else listOf("$at/maxresdefault.jpg", FeedParser.thumbnail(video))
}

/** Holds the video's place on the post. The player itself sits above the feed and lines itself up with this. */
@Composable
private fun BoxScope.VideoSlot(post: Post, video: String, stage: VideoStage, page: () -> LayoutCoordinates?) {
    val mine = stage.postId == post.id
    var place by remember { mutableStateOf(Rect.Zero) }
    val held = stage.has(post.id)
    LaunchedEffect(held, place) { if (held) stage.settle(post.id, place) }
    // Most start so soon that a sign of loading would only be a flicker.
    var slow by remember(video) { mutableStateOf(false) }
    LaunchedEffect(mine) { slow = false; if (mine) { delay(700); slow = true } }
    var best by remember(video) { mutableStateOf(true) }
    Box(
        (if (post.isShort) Modifier.uprightShape() else Modifier.videoShape()).onGloballyPositioned { me -> page()?.takeIf { it.isAttached }?.let { place = it.localBoundingBoxOf(me, clipBounds = false) } }
            .clickable(remember { MutableInteractionSource() }, null, enabled = !mine, onClickLabel = "Play video", role = Role.Button) { stage.play(post.id, video, post.isShort) },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(stills(post, video)[if (best) 0 else 1], null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { best = false })
        val problem = stage.problem.takeIf { mine }
        when {
            problem != null -> Trouble(problem, stage) { stage.retry() }
            mine -> AnimatedVisibility(slow && !stage.showing, enter = fadeIn(), exit = fadeOut()) { CircularProgressIndicator(Modifier.size(38.dp), color = Color.White, strokeWidth = 3.dp) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Trouble(problem: Problem, stage: VideoStage, onRetry: () -> Unit) {
    val open = LocalOpenVideo.current
    Column(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .74f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(problem.text, style = MaterialTheme.typography.titleSmall, color = Color.White, textAlign = TextAlign.Center)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LightPill("Open in YouTube") { stage.postId?.let(open) }
            if (problem != Problem.GONE) LightPill("Try again", onRetry)
        }
    }
}

/** Opens a post's video in the YouTube app. */
val LocalOpenVideo = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
private fun LightPill(text: String, onClick: () -> Unit) = Box(
    Modifier.height(44.dp).press(onClick = onClick).clip(CircleShape).background(Color.White.copy(alpha = .2f)).padding(horizontal = 18.dp), contentAlignment = Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White) }

@Composable
fun PlayBadge(playing: Boolean, modifier: Modifier = Modifier, size: Dp = 68.dp) =
    Box(modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = .45f)).frost(), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), if (playing) "Pause" else "Play", Modifier.size(size * .44f), tint = Color.White)
    }

@Composable
private fun Concert(post: Post, now: NowPlaying?, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().widthIn(max = 680.dp).padding(horizontal = 22.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (now?.playing == true) "Pause" else "Play concert", role = Role.Button, onClick = onClick),
) {
    Text(post.title, style = MaterialTheme.typography.displaySmall.copy(fontSize = 46.sp, lineHeight = 50.sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(10.dp))
    Text(post.excerpt, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .8f))
    Spacer(Modifier.height(34.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlayBadge(now?.playing == true, size = 72.dp)
        Text(
            when {
                now == null -> "Play concert"
                now.error != null -> now.error
                now.loading -> "Loading…"
                else -> "${now.index + 1} of ${now.count}: ${now.track}"
            },
            Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ColumnScope.AlsoIn(story: Story, actions: PostActions) = Row(
    Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text("Also in", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .66f))
    story.outlets.drop(1).forEach { p ->
        Row(
            Modifier.height(40.dp).press("Read it there") { if (p.sourceId == "hn") actions.comments(p) else actions.read(p) }.frost().padding(start = 7.dp, end = 13.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceIcon(p.sourceId, p.sourceName, p.topic, 24.dp)
            Text(p.sourceName, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Tap it, or slide it up: the article follows the finger. */
@Composable
private fun ReadHandle(post: Post, reel: Reel) {
    val now by rememberUpdatedState(post)
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().height(50.dp)
            .pointerInput(reel.sheet) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var start = 0f
                    // Only a slide upwards is for the article. Downwards still goes back a post.
                    val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, over -> if (over < 0) { change.consume(); start = over } } ?: return@awaitEachGesture
                    reel.actions.lift(now)
                    val finger = Finger()
                    reel.sheet.drag(start)
                    verticalDrag(drag.id) { finger.moved(it); reel.sheet.drag(it.positionChange().y); it.consume() }
                    // Holding still before letting go is not a throw.
                    currentEvent.changes.find { it.id == drag.id }?.let(finger::moved)
                    reel.sheet.settle(finger.speed.y)
                }
            }
            .press("Read article") { reel.actions.read(now) }.frost(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(R.drawable.ic_chevron_up), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(
            when { post.isArtwork -> "About this painting"; post.host == "github.com" -> "Open on GitHub"; post.sourceId == "hf-trending" -> "Open on Hugging Face"; else -> "Read article" },
            Modifier.padding(start = 8.dp, end = 6.dp), style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private val commentCount = Regex("""and ([\d,]+) comments? on Hacker News""")

/** What can be done with a post, to be set out in a column or a row. */
@Composable
private fun Buttons(post: Post, hasVideo: Boolean, reel: Reel, size: Dp = 48.dp) {
    val actions = reel.actions
    val playing = reel.stage.postId == post.id
    // There before the video starts too, as nothing should move when it does.
    if (hasVideo && !(playing && reel.stage.problem != null))
        FrostButton(if (reel.stage.muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on, if (reel.stage.muted) "Turn sound on" else "Turn sound off", size = size) { reel.stage.toggleSound() }
    val saved = post.id in reel.saved
    FrostButton(if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark, if (saved) "Remove from saved" else "Save", size = size, tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) { actions.save(post) }
    FrostButton(R.drawable.ic_share, "Share", size = size) { actions.share(post) }
    if (post.commentsUrl != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FrostButton(R.drawable.ic_comment, "Read the Hacker News discussion") { actions.comments(post) }
        commentCount.find(post.excerpt)?.let { Text(it.groupValues[1], Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .8f)) }
    }
    Box {
        var open by remember { mutableStateOf(false) }
        FrostButton(R.drawable.ic_more, "More options for this post", size = size) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            val ink = MaterialTheme.colorScheme.onSurface
            if (hasVideo) DropdownMenuItem({ Text("Open in YouTube") }, { open = false; actions.outside(post.onYouTube(reel.videoIn(post)!!)) }, leadingIcon = { Icon(painterResource(R.drawable.ic_outside), null, tint = ink) })
            else DropdownMenuItem({ Text("Open in browser") }, { open = false; actions.outside(post.url) }, leadingIcon = { Icon(painterResource(R.drawable.ic_outside), null, tint = ink) })
            DropdownMenuItem({ Text("Hide ${post.maker}") }, { open = false; actions.hide(post) }, leadingIcon = { Icon(painterResource(R.drawable.ic_hide), null, tint = ink) })
        }
    }
}
