package com.prajwal.skylark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Post

@Composable
fun SavedScreen(posts: List<Post>, onOpen: (Post) -> Unit, onRemove: (Post) -> Unit) = Column(Modifier.fillMaxSize()) {
    var query by rememberSaveable { mutableStateOf("") }
    Text("Saved", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge)
    if (posts.isEmpty()) return@Column Notice("Nothing saved yet", "Tap the bookmark under any post to keep it here.")
    OutlinedTextField(
        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, shape = RoundedCornerShape(12.dp),
        placeholder = { Text("Search saved posts") }, leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear search") } },
    )
    val words = query.trim().split(' ').filter { it.isNotEmpty() }
    val found = posts.filter { p -> words.all { w -> listOf(p.title, p.excerpt, p.sourceName, p.topic.label).any { it.contains(w, ignoreCase = true) } } }
    if (found.isEmpty()) Notice("No matches", "No saved post mentions “${query.trim()}”.")
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
        items(found, key = { it.id }) { p ->
            Row(Modifier.animateItem().fillMaxWidth().clickable { onOpen(p) }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)).background(p.topic.tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                    Text(initials(p.sourceName), style = MaterialTheme.typography.titleMedium, color = p.topic.tint)
                    if (p.image != null) AsyncImage(p.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text("${p.sourceName} · ${p.topic.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ onRemove(p) }) { Icon(painterResource(R.drawable.ic_bookmark_filled), "Remove from saved", tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}
