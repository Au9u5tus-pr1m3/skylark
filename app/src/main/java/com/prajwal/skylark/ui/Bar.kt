package com.prajwal.skylark.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.media.NowPlaying

enum class Place(val label: String, val icon: Int, val iconOn: Int) {
    HOME("Home", R.drawable.ic_home, R.drawable.ic_home_filled),
    SAVED("Saved", R.drawable.ic_bookmark, R.drawable.ic_bookmark_filled),
    SOURCES("Sources", R.drawable.ic_sources, R.drawable.ic_sources),
}

val BarHeight = 62.dp

/** The floating bar, with room beside it for the one button that matters most where you are. */
@Composable
fun FloatingBar(place: Place, onPlace: (Place) -> Unit, modifier: Modifier = Modifier, beside: @Composable () -> Unit) =
    Row(modifier.widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 18.dp).height(BarHeight), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().glass()) {
            val each = (maxWidth - 8.dp) / Place.entries.size
            val at by animateDpAsState(4.dp + each * place.ordinal, spring(dampingRatio = .72f, stiffness = 380f), label = "place")
            val dark = LocalDark.current
            Box(Modifier.offset(x = at, y = 4.dp).size(each, BarHeight - 8.dp).clip(CircleShape).background(if (dark) Color.White.copy(alpha = .15f) else Color.Black.copy(alpha = .075f)))
            Row(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
                Place.entries.forEach { p ->
                    val on = p == place
                    val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, tween(200), label = "ink")
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { onPlace(p) },
                        Arrangement.Center, Alignment.CenterHorizontally,
                    ) {
                        Icon(painterResource(if (on) p.iconOn else p.icon), null, Modifier.size(24.dp), tint = ink)
                        Text(p.label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
                    }
                }
            }
        }
        beside()
    }

val StripHeight = 38.dp

/**
 * Which Shorts to show: all of them, or only those about one subject.
 *
 * @param feed what a swipe up or down moves. This is right where a thumb starts one.
 */
@Composable
fun SubjectStrip(subjects: List<Subject>, current: Subject?, scroll: ScrollState, onPick: (Subject?) -> Unit, modifier: Modifier = Modifier, feed: PagerState? = null) = Row(
    modifier.widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 18.dp).height(StripHeight).then(feed?.let { Modifier.movesFeed(it) } ?: Modifier).glass().clip(CircleShape).horizontalScroll(scroll).selectableGroup().padding(horizontal = 3.dp),
) {
    val dark = LocalDark.current
    // What is chosen moves to the middle, where there is more to be seen on both sides of it.
    val middles = remember { HashMap<Subject?, Int>() }
    LaunchedEffect(current) { middles[current]?.let { scroll.animateScrollTo(it - scroll.viewportSize / 2) } }
    (listOf(null) + subjects).forEach { s ->
        val on = s == current
        val fill by animateColorAsState(if (!on) Color.Transparent else if (dark) Color.White.copy(alpha = .17f) else Color.Black.copy(alpha = .085f), tween(180), label = "fill")
        val ink by animateColorAsState(if (on) Topic.SHORTS.tint else MaterialTheme.colorScheme.onSurface, tween(180), label = "ink")
        // The whole height answers to a finger, though only part of it is coloured in.
        Box(Modifier.onPlaced { middles[s] = (it.positionInParent().x + it.size.width / 2).toInt() }.fillMaxHeight().selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { onPick(s) }.padding(vertical = 4.dp).clip(CircleShape).background(fill).padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
            Text(s?.label ?: "All", style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
        }
    }
}

/** Grows out of the button that opens it. */
@Composable
fun TopicMenu(open: Boolean, current: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        open, modifier,
        enter = fadeIn(tween(120)) + scaleIn(spring(dampingRatio = .74f, stiffness = 420f), .35f, TransformOrigin(1f, 1f)),
        exit = fadeOut(tween(140)) + scaleOut(tween(160), .55f, TransformOrigin(1f, 1f)),
    ) {
        Column(Modifier.width(236.dp).glass(RoundedCornerShape(32.dp), thick = true).padding(8.dp).verticalScroll(rememberScrollState())) {
            feeds.forEachIndexed { i, topic ->
                val on = i == current
                Row(
                    Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(24.dp)).background(if (on) MaterialTheme.colorScheme.onSurface.copy(alpha = .10f) else Color.Transparent)
                        .selectable(on, role = Role.Tab) { onPick(i) }.padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(topic.icon), null, Modifier.size(22.dp), tint = topic?.tint ?: MaterialTheme.colorScheme.primary)
                    Text(topic.title, Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    if (on) Icon(painterResource(R.drawable.ic_check), "Showing now", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

/** What's playing, floating above the bar. */
@Composable
fun MiniPlayer(now: NowPlaying, onToggle: () -> Unit, onNext: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 18.dp).height(56.dp).glass(thick = true).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(now.error ?: if (now.track.isEmpty()) "Loading…" else now.track, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (now.error == null) {
        BareButton(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play, if (now.playing) "Pause" else "Play", onClick = onToggle)
        BareButton(R.drawable.ic_next, "Next track", now.index + 1 < now.count, onNext)
    }
    BareButton(R.drawable.ic_close, "Stop and close player", onClick = onStop)
}

@Composable
private fun BareButton(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(Modifier.size(44.dp).press(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
    Icon(painterResource(icon), label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .35f))
}

/** A short message or button in glass. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, icon: Int? = null, action: String? = null, onClick: (() -> Unit)? = null) = Row(
    modifier.height(46.dp).then(if (onClick != null) Modifier.press(onClick = onClick) else Modifier).glass(thick = true).padding(horizontal = 19.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (action != null) Text(action, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/** An on-off switch in the same spirit as the rest: a white slider in a coloured track. */
@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier) {
    val x by animateDpAsState(if (on) 24.dp else 3.dp, spring(dampingRatio = .7f, stiffness = 500f), label = "thumb")
    val track by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .18f), tween(180), label = "track")
    Box(modifier.size(62.dp, 30.dp).clip(CircleShape).background(track), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.offset(x = x).size(35.dp, 24.dp).clip(CircleShape).background(Color.White))
    }
}
