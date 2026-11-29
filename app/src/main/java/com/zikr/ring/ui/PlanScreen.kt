package com.zikr.ring.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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

    fun move(i: Int, by: Int) = scope.launch {
        val l = plan.toMutableList()
        val j = i + by
        if (j !in l.indices) return@launch
        l.add(j, l.removeAt(i))
        dao.update(*l.mapIndexed { p, z -> z.copy(position = p) }.toTypedArray())
    }

    Column(modifier.padding(16.dp)) {
        Text("Daily plan", style = MaterialTheme.typography.headlineSmall)
        Text("In order. Counts flow to the next zikr when a target is reached.", style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) {
            itemsIndexed(plan, key = { _, z -> z.id }) { i, z ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${i + 1}. ${z.name}")
                            Text("Target ${z.target}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { move(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Up") }
                        IconButton(onClick = { move(i, 1) }, enabled = i < plan.lastIndex) { Icon(Icons.Filled.KeyboardArrowDown, "Down") }
                        IconButton(onClick = { editing = z }) { Icon(Icons.Filled.Edit, "Edit") }
                        IconButton(onClick = { deleting = z }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { editing = Zikr(name = "", target = 1000, position = plan.size) },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add zikr") },
            modifier = Modifier.align(Alignment.End),
        )
    }

    editing?.let { z ->
        var name by remember(z) { mutableStateOf(z.name) }
        var target by remember(z) { mutableStateOf(z.target.toString()) }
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
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val nz = z.copy(name = name.trim(), target = t!!)
                    scope.launch { if (nz.id == 0L) dao.insert(nz) else dao.update(nz) }
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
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
