package com.zikr.ring.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.data.Zikr
import kotlinx.coroutines.launch

@Composable
fun PlanScreen(app: App, modifier: Modifier) {
    val dao = app.db.dao()
    val plan by dao.planFlow().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Zikr?>(null) }
    var deleting by remember { mutableStateOf<Zikr?>(null) }

    Column(modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Daily plan", "In order. Counts flow to the next zikr when a target is reached. Long-press a zikr and drag to reorder.")
        ReorderColumn(
            plan, key = { it.id }, onMoved = { l -> app.engine.reorder(l.map { it.id }) },
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        ) { z, i, _ ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StepBadge(i + 1, active = false, done = false)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(z.name, fontWeight = FontWeight.SemiBold)
                            Text("Daily target ${z.target}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editing = z }) { Icon(Icons.Filled.Edit, "Edit", tint = MaterialTheme.colorScheme.primary) }
                        DragHandle(Modifier.padding(end = 14.dp))
                    }
                }
        }
        ExtendedFloatingActionButton(
            onClick = { editing = Zikr(name = "", target = 1000, position = plan.size) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add zikr") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.End),
        )
    }

    editing?.let { z ->
        var name by remember(z) { mutableStateOf(z.name) }
        var target by remember(z) { mutableStateOf(z.target.toString()) }
        var arabic by remember(z) { mutableStateOf(z.arabic) }
        val t = target.toIntOrNull()
        val valid = name.isNotBlank() && t != null && t in 1..1_000_000
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (z.id == 0L) "Add zikr" else "Edit zikr") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(
                        target, { target = it.filter(Char::isDigit) }, label = { Text("Daily target") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    OutlinedTextField(
                        arabic, { arabic = it.take(200) }, label = { Text("Arabic (optional)") },
                        placeholder = { Text(com.zikr.ring.logic.ArabicNames.guess(name).ifEmpty { "سُبْحَانَ ٱللَّٰهِ" }, style = ArabicStyle.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize)) },
                        textStyle = ArabicStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize, color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text("Empty = the built-in Arabic for a known name.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val nz = z.copy(name = name.trim(), target = t!!, arabic = arabic.trim())
                    scope.launch { if (nz.id == 0L) dao.insert(nz) else dao.update(nz) }
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (z.id != 0L) TextButton(onClick = { deleting = z; editing = null }) {
                        Icon(Icons.Filled.Delete, null); Text("Delete")
                    }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }

    deleting?.let { z ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${z.name}\"?") },
            text = { Text("Today's count for it is dropped from the plan. The history log keeps it.") },
            confirmButton = { TextButton(onClick = { scope.launch { dao.delete(z.id) }; deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
