package com.prajwal.skylark.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Shorts
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.net.Candidate
import kotlinx.coroutines.launch
import java.net.UnknownHostException

/** @param adding whether the add-a-source sheet is up. */
@Composable
fun SourcesScreen(
    sources: List<Source>, room: PaddingValues, adding: Boolean, onAdding: (Boolean) -> Unit,
    onToggle: (List<Source>, Boolean) -> Unit, onRemove: (Source) -> Unit, onFind: suspend (String) -> Candidate, onAdd: (Source) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    Dawn()
    var open by rememberSaveable { mutableStateOf(emptyList<String>()) }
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
            if (topic != Topic.SHORTS) itemsIndexed(mine, key = { _, s -> s.id }) { i, s -> Slice(i == 0, i == mine.lastIndex) { SourceRow(s, onToggle, onRemove) } }
            else {
                // Hundreds of channels, so they are kept in a folder for each subject.
                val folders = mine.groupBy { Shorts.subjectOf(it.id) }.toSortedMap().toList()
                folders.forEachIndexed { i, (subject, channels) ->
                    val opened = subject.name in open
                    item(subject.name) { Slice(i == 0, i == folders.lastIndex && !opened) { Folder(subject, channels, opened, { open = if (opened) open - subject.name else open + subject.name }) { onToggle(channels, it) } } }
                    if (opened) itemsIndexed(channels, key = { _, s -> s.id }) { n, s -> Slice(false, i == folders.lastIndex && n == channels.lastIndex) { SourceRow(s, onToggle, onRemove, inFolder = true) } }
                }
            }
        }
    }
    if (adding) AddSheet(sources.map { it.id.substringBefore('~') }.toSet(), onFind, onAdd) { onAdding(false) }
}

/** One row of a card that is too long to be drawn in one piece. */
@Composable
private fun Slice(first: Boolean, last: Boolean, row: @Composable () -> Unit) {
    val top = if (first) 24.dp else 0.dp
    val bottom = if (last) 24.dp else 0.dp
    Column(Modifier.widthIn(max = 680.dp).clip(RoundedCornerShape(top, top, bottom, bottom)).background(card())) {
        row()
        if (!last) HorizontalDivider(Modifier.padding(start = 62.dp), .7.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
    }
}

/** A subject's channels, put away. The switch is for all of them at once. */
@Composable
private fun Folder(subject: Subject, channels: List<Source>, opened: Boolean, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = if (opened) "Hide channels" else "Show channels", onClick = onOpen).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val on = channels.count { it.enabled }
    Column(
        Modifier.size(36.dp).clip(RoundedCornerShape(9.7.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .10f)).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) { channels.take(4).chunked(2).forEach { two -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { two.forEach { SourceIcon(it.id, it.name, it.topic, 13.dp) } } } }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(subject.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            val turn by animateFloatAsState(if (opened) 0f else 180f, label = "chevron")
            Icon(painterResource(R.drawable.ic_chevron_up), null, Modifier.padding(start = 5.dp).size(17.dp).rotate(turn), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
        }
        Text(
            when (on) { channels.size -> if (on == 1) "1 channel" else "$on channels"; 0 -> "Off"; else -> "$on of ${channels.size} channels on" },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
        )
    }
    Box(Modifier.toggleable(on > 0, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onToggle).padding(vertical = 6.dp).semantics { contentDescription = "All ${subject.label} Shorts" }) { Toggle(on > 0) }
}

@Composable
private fun SourceRow(s: Source, onToggle: (List<Source>, Boolean) -> Unit, onRemove: (Source) -> Unit, inFolder: Boolean = false) = Row(
    Modifier.fillMaxWidth().toggleable(s.enabled, role = Role.Switch) { onToggle(listOf(s), it) }.padding(start = if (inFolder) 62.dp else 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    SourceIcon(s.id, s.name, s.topic, if (inFolder) 30.dp else 36.dp)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(s.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        val problem = s.lastError?.takeIf { s.enabled }
        val line = problem?.let { "Last update failed: $it" } ?: s.note ?: when { s.official -> "Official"; inFolder -> null; s.kind == Kind.YOUTUBE -> "YouTube"; else -> null }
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
    var subject by rememberSaveable { mutableStateOf(Subject.YOURS) }
    val scope = rememberCoroutineScope()
    fun find() {
        if (busy || link.isBlank()) return
        busy = true; error = null; found = null
        scope.launch {
            runCatching { onFind(link) }.onSuccess {
                found = it
                if (topic == Topic.SHORTS && it.shorts == null) topic = Topic.LEARN
            }.onFailure {
                error = if (it is UnknownHostException) "Couldn’t reach that site. Check the link and your connection." else it.message
            }
            busy = false
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        // The sheet is a window of its own, with a keyboard of its own. That makes room for what is found.
        val focus = LocalFocusManager.current
        val search = { focus.clearFocus(); find() }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Add source", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                link, { link = it; found = null; error = null }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                label = { Text("Channel name or link") }, isError = error != null,
                supportingText = { Text(error ?: "A YouTube channel’s name, or a link to a channel, website or feed") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            val c = found
            if (c == null) Button(search, Modifier.fillMaxWidth(), enabled = !busy && link.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Find")
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalIcons provides mapOf(c.source.id to c.source.icon.orEmpty())) { SourceIcon(c.source.id, c.source.name, topic, 44.dp) }
                    Text(c.source.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
                }
                // A channel's Shorts are followed separately from its longer videos.
                val choice = c.shorts?.takeIf { topic == Topic.SHORTS } ?: c
                val onlyShorts = c.source.topic == Topic.SHORTS
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    choice.latest.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
                if (onlyShorts) Text("This channel makes only Shorts.", style = MaterialTheme.typography.bodyMedium)
                else {
                    Text("Show it under", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Topic.entries.filter { it != Topic.SHORTS || c.shorts != null }.forEach { t -> FilterChip(t == topic, { topic = t }, { Text(t.label) }) } }
                }
                val asShorts = choice.source.topic == Topic.SHORTS
                if (asShorts) {
                    Text("Category", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (Subject.entries - Subject.YOURS + Subject.YOURS).forEach { s -> FilterChip(s == subject, { subject = s }, { Text(if (s == Subject.YOURS) "None" else s.label) }) } }
                }
                val already = choice.source.id in have
                Button({ onAdd(choice.source.let { if (asShorts) Shorts.source(it.id.drop(3), it.name, it.icon, builtIn = false, subject) else it.copy(topic = topic) }); onClose() }, Modifier.fillMaxWidth(), enabled = !already) {
                    Text(if (already) "Already in your sources" else "Add ${choice.source.name}" + if (asShorts) " Shorts" else "")
                }
            }
        }
    }
}
