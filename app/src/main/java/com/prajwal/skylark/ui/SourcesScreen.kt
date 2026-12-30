package com.prajwal.skylark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.net.Candidate
import kotlinx.coroutines.launch
import java.net.UnknownHostException

/** @param adding whether the add-a-source sheet is up. */
@Composable
fun SourcesScreen(
    sources: List<Source>, room: PaddingValues, adding: Boolean, onAdding: (Boolean) -> Unit,
    onToggle: (Source, Boolean) -> Unit, onRemove: (Source) -> Unit, onFind: suspend (String) -> Candidate, onAdd: (Source) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    Dawn()
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = room.calculateTopPadding() + 14.dp, bottom = room.calculateBottomPadding() + 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item("title") {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 4.dp)) {
                BigTitle("Sources")
                Text("${sources.count { it.enabled }} of ${sources.size} on. Tap + to add a YouTube channel or website.", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
            }
        }
        Topic.entries.forEach { topic ->
            val mine = sources.filter { it.topic == topic }
            if (mine.isEmpty()) return@forEach
            item(topic) {
                Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 6.dp, top = 28.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(topic.icon), null, Modifier.size(20.dp), tint = topic.tint)
                    Text(topic.label, Modifier.padding(start = 9.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            itemsIndexed(mine, key = { _, s -> s.id }) { i, s ->
                val top = if (i == 0) 24.dp else 0.dp
                val bottom = if (i == mine.lastIndex) 24.dp else 0.dp
                Column(Modifier.widthIn(max = 680.dp).clip(RoundedCornerShape(top, top, bottom, bottom)).background(card())) {
                    SourceRow(s, onToggle, onRemove)
                    if (i != mine.lastIndex) HorizontalDivider(Modifier.padding(start = 62.dp), .7.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
                }
            }
        }
    }
    if (adding) AddSheet(sources.map { it.id }.toSet(), onFind, onAdd) { onAdding(false) }
}

@Composable
private fun SourceRow(s: Source, onToggle: (Source, Boolean) -> Unit, onRemove: (Source) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(s.enabled, role = Role.Switch) { onToggle(s, it) }.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    SourceIcon(s.id, s.name, s.topic, 36.dp)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(s.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        val problem = s.lastError?.takeIf { s.enabled }
        val line = problem?.let { "Last update failed: $it" } ?: s.note ?: when { s.official -> "Official"; s.kind == Kind.YOUTUBE -> "YouTube"; else -> null }
        if (line != null) Text(line, style = MaterialTheme.typography.bodySmall, color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = .62f))
    }
    if (!s.builtIn) Box(Modifier.padding(end = 6.dp).size(44.dp).press { onRemove(s) }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_delete), "Delete ${s.name}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f)) }
    Toggle(s.enabled)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddSheet(have: Set<String>, onFind: suspend (String) -> Candidate, onAdd: (Source) -> Unit, onClose: () -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Candidate?>(null) }
    var topic by rememberSaveable { mutableStateOf(Topic.LEARN) }
    val scope = rememberCoroutineScope()
    fun find() {
        if (busy || link.isBlank()) return
        busy = true; error = null; found = null
        scope.launch {
            runCatching { onFind(link) }.onSuccess { found = it }.onFailure {
                error = if (it is UnknownHostException) "Couldn’t reach that site. Check the link and your connection." else it.message
            }
            busy = false
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Add source", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                link, { link = it; found = null; error = null }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                label = { Text("Channel name or link") }, isError = error != null,
                supportingText = { Text(error ?: "A YouTube channel’s name, or a link to a channel, website or feed") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
            )
            val c = found
            if (c == null) Button({ find() }, Modifier.fillMaxWidth(), enabled = !busy && link.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Find")
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalIcons provides mapOf(c.source.id to c.source.icon.orEmpty())) { SourceIcon(c.source.id, c.source.name, topic, 44.dp) }
                    Text(c.source.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    c.latest.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
                Text("Show it under", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Topic.entries.forEach { t -> FilterChip(t == topic, { topic = t }, { Text(t.label) }) } }
                val already = c.source.id in have
                Button({ onAdd(c.source.copy(topic = topic)); onClose() }, Modifier.fillMaxWidth(), enabled = !already) { Text(if (already) "Already in your sources" else "Add ${c.source.name}") }
            }
        }
    }
}
