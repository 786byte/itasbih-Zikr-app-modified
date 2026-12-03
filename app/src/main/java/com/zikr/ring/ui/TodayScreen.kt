package com.zikr.ring.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.data.DuaCheck
import com.zikr.ring.data.PRAYERS
import com.zikr.ring.data.PrayerDay
import com.zikr.ring.data.PrayerStatus
import com.zikr.ring.data.TodoCheck
import com.zikr.ring.data.TodoItem
import com.zikr.ring.logic.Checklist
import com.zikr.ring.logic.DHAKA
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun PrayerStatus.color(): Color = when (this) {
    PrayerStatus.None -> MaterialTheme.colorScheme.outline
    PrayerStatus.Alone -> Palette.Warn
    PrayerStatus.Jamaat -> Palette.Jamaat
    PrayerStatus.Mosque -> Palette.Ok
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(app: App, modifier: Modifier, openDuas: () -> Unit) {
    val w = app.db.worship()
    val scope = rememberCoroutineScope()
    val today = LocalDate.now(DHAKA)
    var dateStr by rememberSaveable { mutableStateOf(today.toString()) }
    val date = LocalDate.parse(dateStr)
    val day = date.toString()

    val prayer by remember(day) { w.prayerFlow(day) }.collectAsStateWithLifecycle(null)
    val todos by w.todosFlow().collectAsStateWithLifecycle(emptyList())
    val checks by remember(day) { w.todoChecksFlow(day) }.collectAsStateWithLifecycle(emptyList())
    val duas by w.duasFlow().collectAsStateWithLifecycle(emptyList())
    val duaChecks by remember(day) { w.duaChecksFlow(day) }.collectAsStateWithLifecycle(emptyList())
    val p = prayer ?: PrayerDay(day)
    val checked = checks.map { it.itemId }.toSet()
    val due = duas.filter { Checklist.isDue(it, date) }
    val read = duaChecks.map { it.duaId }.toSet()
    val progress = Checklist.progress(prayer, todos.map { it.id }, checked, due.map { it.id }, read)

    var pickDate by remember { mutableStateOf(false) }
    var editList by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TodoItem?>(null) }

    fun save(np: PrayerDay) = scope.launch { w.savePrayer(np) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Today", if (date == today) "Daily worship checklist" else "Editing a past day")

        // Date bar
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { dateStr = date.minusDays(1).toString() }) { Icon(Icons.Filled.KeyboardArrowLeft, "Previous day") }
                Text(
                    date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")) + if (date == today) " · today" else "",
                    Modifier.weight(1f).clickable { pickDate = true }, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = { dateStr = date.plusDays(1).toString() }, enabled = date < today) { Icon(Icons.Filled.KeyboardArrowRight, "Next day") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${progress.done} of ${progress.total} done", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (progress.complete) Pill("Complete", dot = Palette.Ok)
        }
        Spacer(Modifier.height(6.dp))
        Bar(if (progress.total > 0) progress.done.toFloat() / progress.total else 0f, if (progress.complete) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)

        SectionCard("Prayers", "Tap a status for each prayer") {
            PRAYERS.forEachIndexed { i, name ->
                val st = p.statuses()[i]
                Column(Modifier.padding(vertical = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).padding(end = 0.dp)) { Surface(Modifier.size(10.dp), shape = RoundedCornerShape(50), color = st.color()) {} }
                        Text(name, Modifier.padding(start = 8.dp).weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(st.label, style = MaterialTheme.typography.labelMedium, color = st.color())
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PrayerStatus.entries.forEach { s ->
                            StatusChip(if (s == PrayerStatus.None) "Not" else s.label, s.color(), selected = s == st, Modifier.weight(1f)) {
                                save(p.with(i, s))
                            }
                        }
                    }
                }
            }
        }

        SectionCard("Quran") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(p.quran, { save(p.copy(quran = it)) })
                Text("Read Quran today", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Pages", p.quranPages, Modifier.weight(1f)) { save(p.copy(quranPages = it, quran = p.quran || (it ?: 0) > 0)) }
                NumberField("Minutes", p.quranMinutes, Modifier.weight(1f)) { save(p.copy(quranMinutes = it, quran = p.quran || (it ?: 0) > 0)) }
            }
        }

        SectionCard("To-do") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (editList) "Edit the list" else "Tick what you did", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { editList = !editList }) {
                    Icon(if (editList) Icons.Filled.Check else Icons.Filled.Edit, null); Text(if (editList) " Done" else " Edit")
                }
            }
            if (todos.isEmpty()) Text("No items. Tap Edit to add one.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            todos.forEachIndexed { i, t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!editList) {
                        Checkbox(t.id in checked, { on ->
                            scope.launch { if (on) w.check(TodoCheck(day, t.id)) else w.uncheck(TodoCheck(day, t.id)) }
                        })
                        Text(t.name, Modifier.weight(1f))
                    } else {
                        Text(t.name, Modifier.weight(1f).padding(start = 12.dp))
                        IconButton(onClick = { scope.launch { reorder(app, todos, i, -1) } }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Up") }
                        IconButton(onClick = { scope.launch { reorder(app, todos, i, 1) } }, enabled = i < todos.lastIndex) { Icon(Icons.Filled.KeyboardArrowDown, "Down") }
                        IconButton(onClick = { renaming = t }) { Icon(Icons.Filled.Edit, "Rename") }
                        IconButton(onClick = { scope.launch { w.deleteTodo(t.id) } }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
            if (editList) FilledTonalButton(onClick = { renaming = TodoItem(name = "", position = todos.size) }) {
                Icon(Icons.Filled.Add, null); Text(" Add item")
            }
        }

        SectionCard("Duas", if (due.isEmpty()) "No dua is scheduled for this day" else "Scheduled for this day") {
            due.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(d.id in read, { on -> scope.launch { if (on) w.checkDua(DuaCheck(day, d.id)) else w.uncheckDua(DuaCheck(day, d.id)) } })
                    Column(Modifier.weight(1f)) {
                        Text(d.title, fontWeight = FontWeight.SemiBold)
                        Text(Checklist.scheduleLabel(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            FilledTonalButton(onClick = openDuas) { Text("My duas (${duas.size})") }
        }
    }

    if (pickDate) {
        val zone = ZoneOffset.UTC
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(zone).toLocalDate().isAfter(today)
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { dateStr = Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }

    renaming?.let { t ->
        var name by remember(t) { mutableStateOf(t.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(if (t.id == 0L) "Add item" else "Rename item") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { if (t.id == 0L) w.insertTodo(t.copy(name = name.trim())) else w.updateTodos(t.copy(name = name.trim())) }
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

private suspend fun reorder(app: App, list: List<TodoItem>, i: Int, by: Int) {
    val l = list.toMutableList()
    val j = i + by
    if (j !in l.indices) return
    l.add(j, l.removeAt(i))
    app.db.worship().updateTodos(*l.mapIndexed { p, t -> t.copy(position = p) }.toTypedArray())
}

@Composable
fun StatusChip(label: String, color: Color, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(50),
        color = if (selected) color else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) color else MaterialTheme.colorScheme.outlineVariant),
        contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        }
    }
}

/** Number field that may stay empty. Saves when the text changes. */
@Composable
fun NumberField(label: String, value: Int?, modifier: Modifier = Modifier, onChange: (Int?) -> Unit) {
    var text by remember { mutableStateOf(value?.toString() ?: "") }
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = value?.toString() ?: "" }
    OutlinedTextField(
        text, { t -> text = t.filter(Char::isDigit).take(6); onChange(text.toIntOrNull()) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
