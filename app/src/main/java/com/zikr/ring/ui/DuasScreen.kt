package com.zikr.ring.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.data.Dua
import com.zikr.ring.logic.Checklist
import kotlinx.coroutines.launch

/** Saved duas: from a mahfil, a book, a teacher. A dua can be scheduled daily or on weekdays (e.g. Surah Al-Mulk on Friday). */
@Composable
fun DuasScreen(app: App, modifier: Modifier) {
    val w = app.db.worship()
    val duas by w.duasFlow().collectAsStateWithLifecycle(emptyList())
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Dua?>(null) }
    var viewing by remember { mutableStateOf<Dua?>(null) }
    val shown = duas.filter { d -> query.isBlank() || listOf(d.title, d.text, d.source, d.note).any { it.contains(query, ignoreCase = true) } }

    Column(modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text("Saved from mahfils, books and teachers", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
        OutlinedTextField(
            query, { query = it }, leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text("Search") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            if (shown.isEmpty()) item { Text("No duas yet. Tap \"Add dua\" to save one.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
            items(shown, key = { it.id }) { d ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { viewing = d },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (d.schedule != 0) Pill(Checklist.scheduleLabel(d), dot = MaterialTheme.colorScheme.secondary)
                        }
                        if (d.text.isNotBlank()) Text(d.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                        if (d.source.isNotBlank()) Text("Source: ${d.source}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { editing = Dua(title = "") }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add dua") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.End),
        )
    }

    viewing?.let { d ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(d.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.text.isNotBlank()) Text(d.text, fontSize = 20.sp, lineHeight = 32.sp)
                    Text(Checklist.scheduleLabel(d), color = MaterialTheme.colorScheme.secondary)
                    if (d.source.isNotBlank()) Text("Source: ${d.source}", style = MaterialTheme.typography.bodySmall)
                    if (d.note.isNotBlank()) Text(d.note, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton(onClick = { editing = d; viewing = null }) { Text("Edit") } },
            dismissButton = { TextButton(onClick = { viewing = null }) { Text("Close") } },
        )
    }

    editing?.let { d -> DuaEditor(d, onDismiss = { editing = null }, app = app) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuaEditor(d: Dua, onDismiss: () -> Unit, app: App) {
    val scope = rememberCoroutineScope()
    val w = app.db.worship()
    var title by remember { mutableStateOf(d.title) }
    var text by remember { mutableStateOf(d.text) }
    var source by remember { mutableStateOf(d.source) }
    var note by remember { mutableStateOf(d.note) }
    var schedule by remember { mutableIntStateOf(d.schedule) }
    var days by remember { mutableIntStateOf(d.days) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (d.id == 0L) "Add dua" else "Edit dua") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title (e.g. Surah Al-Mulk)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(text, { text = it }, label = { Text("Dua text (Arabic / Bangla / meaning)") }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                OutlinedTextField(source, { source = it }, label = { Text("Source (mahfil, book, speaker)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Notes (when, how many times, benefit)") }, modifier = Modifier.fillMaxWidth())
                Text("Remind me in Today", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("No", "Daily", "Weekly").forEachIndexed { i, l ->
                        StatusChip(l, MaterialTheme.colorScheme.primary, schedule == i, Modifier.weight(1f)) { schedule = i }
                    }
                }
                if (schedule == 2) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Checklist.WEEK.forEach { day ->
                        val b = Checklist.bit(day)
                        StatusChip(day.name.take(3).lowercase().replaceFirstChar(Char::uppercase), MaterialTheme.colorScheme.secondary, days and b != 0) {
                            days = days xor b
                        }
                    }
                }
                if (d.id != 0L) TextButton(onClick = { confirmDelete = true }) { Text("Delete this dua", color = Palette.Bad) }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                val nd = d.copy(title = title.trim(), text = text.trim(), source = source.trim(), note = note.trim(), schedule = schedule, days = days)
                scope.launch { if (nd.id == 0L) w.insertDua(nd) else w.updateDua(nd) }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete \"${d.title}\"?") },
        confirmButton = { TextButton(onClick = { scope.launch { w.deleteDua(d.id) }; confirmDelete = false; onDismiss() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
