package com.prajwal.skylark.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prajwal.skylark.R
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.net.Candidate
import kotlinx.coroutines.launch
import java.net.UnknownHostException

@Composable
fun SourcesScreen(sources: List<Source>, onToggle: (Source, Boolean) -> Unit, onRemove: (Source) -> Unit, onFind: suspend (String) -> Candidate, onAdd: (Source) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sources", style = MaterialTheme.typography.titleLarge)
                    Text("${sources.count { it.enabled }} of ${sources.size} on", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton({ adding = true }) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add source")
                }
            }
        }
        Topic.entries.forEach { topic ->
            item(topic) { Text(topic.label, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = topic.tint) }
            items(sources.filter { it.topic == topic }, key = { it.id }) { SourceRow(it, onToggle, onRemove) }
        }
    }
    if (adding) AddSheet(sources.map { it.id }.toSet(), onFind, onAdd) { adding = false }
}

@Composable
private fun SourceRow(s: Source, onToggle: (Source, Boolean) -> Unit, onRemove: (Source) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(s.enabled, role = Role.Switch) { onToggle(s, it) }.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(s.name, style = MaterialTheme.typography.bodyLarge)
        val problem = s.lastError?.takeIf { s.enabled }
        val line = problem?.let { "Last update failed: ${it.replaceFirstChar(Char::lowercase)}" } ?: s.note ?: if (s.official) "Official" else null
        if (line != null) Text(line, style = MaterialTheme.typography.bodySmall, color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!s.builtIn) IconButton({ onRemove(s) }) { Icon(painterResource(R.drawable.ic_delete), "Delete ${s.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    Switch(s.enabled, null, Modifier.padding(start = 8.dp))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddSheet(have: Set<String>, onFind: suspend (String) -> Candidate, onAdd: (Source) -> Unit, onClose: () -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Candidate?>(null) }
    var topic by rememberSaveable { mutableStateOf(Topic.TECH) }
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
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Add source", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                link, { link = it; found = null; error = null }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(12.dp),
                label = { Text("Website, feed or YouTube channel link") }, isError = error != null, supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
            )
            val c = found
            if (c == null) Button({ find() }, Modifier.fillMaxWidth(), enabled = !busy && link.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Find")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.source.name, style = MaterialTheme.typography.titleMedium)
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
