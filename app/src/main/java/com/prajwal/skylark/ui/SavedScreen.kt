package com.prajwal.skylark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Post

/** The colour of a card on a plain page. */
@Composable
fun card(): Color = if (LocalDark.current) Color.White.copy(alpha = .075f) else Color.White.copy(alpha = .78f)

@Composable
fun BigTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface)

/** @param searches goes up each time the search button is tapped. */
@Composable
fun SavedScreen(posts: List<Post>, room: PaddingValues, searches: Int, onOpen: (List<Post>, Int) -> Unit, onRemove: (Post) -> Unit) = Box(Modifier.fillMaxSize()) {
    Dawn()
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val field = remember { FocusRequester() }
    LaunchedEffect(searches) { if (searches > 0 && posts.isNotEmpty()) { list.animateScrollToItem(0); runCatching { field.requestFocus() } } }
    val words = query.trim().split(' ').filter { it.isNotEmpty() }
    val found = posts.filter { p -> words.all { w -> listOf(p.title, p.excerpt, p.sourceName, p.topic.label, p.about).any { it.contains(w, ignoreCase = true) } } }
    LazyColumn(
        Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = room.calculateTopPadding() + 14.dp, bottom = room.calculateBottomPadding() + 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item("title") { BigTitle("Saved", Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 4.dp, bottom = 4.dp)) }
        if (posts.isEmpty()) item("none") { Notice("Nothing saved yet", "Tap the bookmark on any post to keep it here.", Modifier.padding(top = 160.dp)) }
        else item("search") { SearchField(query, { query = it }, field) }
        if (posts.isNotEmpty() && found.isEmpty()) item("no match") { Notice("No matches", "No saved post mentions “${query.trim()}”.", Modifier.padding(top = 90.dp)) }
        items(found, key = { it.id }) { p ->
            Row(
                Modifier.animateItem().widthIn(max = 680.dp).fillMaxWidth().press("Open") { onOpen(found, found.indexOf(p)) }.clip(RoundedCornerShape(24.dp)).background(card()).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(p.topic.tint.copy(alpha = .22f)), contentAlignment = Alignment.Center) {
                    SourceIcon(p.sourceId, p.sourceName, p.topic, 40.dp)
                    if (p.image != null) AsyncImage(p.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (p.videoId != null || p.concertId != null) PlayBadge(false, size = 32.dp)
                }
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text("${p.sourceName} · ${p.about}", Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(46.dp).press { onRemove(p) }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_bookmark_filled), "Remove from saved", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, focus: FocusRequester) = Row(
    Modifier.widthIn(max = 680.dp).fillMaxWidth().height(48.dp).clip(CircleShape).background(card()).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
    Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
        if (query.isEmpty()) Text("Search saved posts", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
        BasicTextField(
            query, onQuery, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search saved posts" }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
    }
    if (query.isNotEmpty()) Box(Modifier.size(44.dp).press { onQuery("") }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_close), "Clear search", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface) }
}
