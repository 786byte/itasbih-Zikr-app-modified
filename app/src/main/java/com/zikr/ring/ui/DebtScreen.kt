package com.zikr.ring.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import com.zikr.ring.logic.Hijri
import com.zikr.ring.data.DebtRow
import com.zikr.ring.logic.DebtLogic
import com.zikr.ring.logic.PlanItem
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class DebtAction(val title: String, val label: String) { Pay("Pay debt", "Amount to pay"), Edit("Set total debt", "Total debt") }

private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
private fun dayLabel(d: String) = hijriShort(d)

/** Qaza debt: total of all zikr, then one card per zikr with its dated rows. Every change is an event. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DebtScreen(app: App, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val home by app.engine.home.collectAsStateWithLifecycle()
    val rows by app.db.worship().debtFlow().collectAsStateWithLifecycle(emptyList())
    val payMode by app.engine.payMode.collectAsStateWithLifecycle()
    var extraToDebt by remember { mutableStateOf(app.prefs.countExtraToDebt) }
    var debtStart by remember { mutableStateOf(app.prefs.debtStart ?: home.day.date) }
    var pickStart by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<Pair<DebtAction, PlanItem>?>(null) }
    var clearing by remember { mutableStateOf<PlanItem?>(null) }
    var adding by remember { mutableStateOf<PlanItem?>(null) }
    var editing by remember { mutableStateOf<DebtRow?>(null) }
    var showAll by remember { mutableStateOf(setOf<Long>()) }
    val byZikr = rows.groupBy { it.zikrId }
    // zikr in the plan, plus any removed zikr that still has debt rows
    val zikr = home.plan + byZikr.filterKeys { id -> home.plan.none { it.id == id } }
        .map { (id, r) -> PlanItem(id, r.last().zikrName, 0) }
    val totalAll = zikr.sumOf { DebtLogic.total(byZikr[it.id].orEmpty()) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Debt (Qaza)", "A day's shortfall is added at midnight")
        SectionCard("Total debt, all zikr") {
            val months = rows.filter { it.amount > 0 && it.kind in DebtLogic.DATED }
                .groupBy { Hijri.of(it.day, HijriState.offset)?.ym }.filterKeys { it != null }
                .mapValues { e -> e.value.sumOf { it.amount } }.toSortedMap(compareByDescending { it })
            Text("$totalAll", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold,
                color = if (totalAll == 0) Palette.Ok else MaterialTheme.colorScheme.primary)
            if (zikr.size > 1) Text(
                zikr.filter { DebtLogic.total(byZikr[it.id].orEmpty()) > 0 }.joinToString(" · ") { "${it.name} ${DebtLogic.total(byZikr[it.id].orEmpty())}" }
                    .ifEmpty { "No debt" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (months.isNotEmpty()) {
                Text("Added by Hijri month", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                months.entries.take(6).forEach { (m, n) ->
                    Row(Modifier.fillMaxWidth()) { Text(m!!.label(), Modifier.weight(1f)); Text("$n", fontWeight = FontWeight.SemiBold) }
                }
            }
        }

        zikr.forEach { z ->
            val mine = byZikr[z.id].orEmpty()
            val total = DebtLogic.total(mine)
            val inPlan = z.target > 0
            val done = home.day.countOf(z.id)
            val paying = payMode == z.id
            val left = DebtLogic.leftByRow(mine)
            val dated = mine.filter { it.amount > 0 && it.kind in DebtLogic.DATED }.sortedWith(compareByDescending<DebtRow> { it.day }.thenByDescending { it.id })
            val paid = -mine.filter { it.amount < 0 }.sumOf { it.amount }
            SectionCard(z.name) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    if (inPlan) {
                        Stat("Today", "$done / ${z.target}")
                        Stat("Left today", "${(z.target - done).coerceAtLeast(0)}")
                    }
                    Column(Modifier.clickable { action = DebtAction.Edit to z }.padding(4.dp), horizontalAlignment = Alignment.End) {
                        Text("Debt (tap to set)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("$total", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                                color = if (total == 0) Palette.Ok else MaterialTheme.colorScheme.primary)
                            Icon(Icons.Filled.Edit, "Set total debt", Modifier.padding(start = 4.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = total > 0, onClick = { action = DebtAction.Pay to z }) { Text("Pay") }
                    if (inPlan) FilledTonalButton(enabled = total > 0 || paying, onClick = { app.engine.setPayMode(if (paying) -1 else z.id) }) {
                        Text(if (paying) "Stop pay mode" else "Pay with ring")
                    }
                    OutlinedButton(onClick = { adding = z }) { Text("Add debt") }
                    OutlinedButton(enabled = total > 0, onClick = { clearing = z }) { Text("Clear debt") }
                }
                if (paying) Text("Pay mode: ring counts go to this debt until it is 0.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)

                if (dated.isEmpty()) Text("No dated debt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Text("Debt by day · tap a row to change or delete it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val shown = if (z.id in showAll) dated else dated.take(7)
                    val monthTotals = dated.groupBy { Hijri.of(it.day, HijriState.offset)?.ym }.mapValues { e -> e.value.sumOf { left[it.id] ?: 0 } }
                    shown.groupBy { Hijri.of(it.day, HijriState.offset)?.ym }.forEach { (m, list) ->
                        Text("${m?.label() ?: "?"} · ${monthTotals[m] ?: 0} left", Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        list.forEach { r ->
                            HorizontalDivider()
                            DatedRow(r, left[r.id] ?: 0) { editing = r }
                        }
                    }
                    if (dated.size > 7) TextButton(onClick = { showAll = if (z.id in showAll) showAll - z.id else showAll + z.id }) {
                        Text(if (z.id in showAll) "Show fewer" else "Show all ${dated.size} days")
                    }
                }
                if (paid > 0) Text("Paid so far: $paid", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionCard("Rules") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Count extra to debt")
                    Text("When all of today's targets are done, extra ring counts pay the oldest debt first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(extraToDebt, { extraToDebt = it; app.prefs.countExtraToDebt = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Debt start date: $debtStart")
                    Text("Days before this never create debt.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { pickStart = true }) { Text("Change") }
            }
        }
    }

    action?.let { (kind, z) ->
        val current = DebtLogic.total(byZikr[z.id].orEmpty())
        AmountDialog("${kind.title}: ${z.name}", kind.label, if (kind == DebtAction.Edit) "$current" else "", onDismiss = { action = null }) { n ->
            scope.launch { if (kind == DebtAction.Pay) app.debts.pay(z.id, z.name, n) else app.debts.setTo(z.id, z.name, n) }
            action = null
        }
    }

    editing?.let { r ->
        var confirmDelete by remember(r.id) { mutableStateOf(false) }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Delete the debt of ${dayLabel(r.day)}?") },
            text = { Text("${r.zikrName}: ${r.amount} becomes 0. The change is saved in the log.") },
            confirmButton = { TextButton(onClick = { scope.launch { app.debts.editRow(r, 0) }; editing = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        ) else AmountDialog("${r.zikrName}, ${dayLabel(r.day)}", "Debt of this day", "${r.amount}", onDismiss = { editing = null },
            extra = { TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) } }) { n ->
            scope.launch { app.debts.editRow(r, n) }
            editing = null
        }
    }

    adding?.let { z -> AddDebtDialog(z, home.day.date, onDismiss = { adding = null }) { day, n -> scope.launch { app.debts.add(z.id, z.name, day, n) }; adding = null } }

    clearing?.let { z ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            title = { Text("Clear the debt of ${z.name}?") },
            text = { Text("The debt becomes 0. This is saved in the log and cannot be undone automatically.") },
            confirmButton = { TextButton(onClick = { scope.launch { app.debts.forgive(z.id, z.name) }; clearing = null }) { Text("Clear debt") } },
            dismissButton = { TextButton(onClick = { clearing = null }) { Text("Cancel") } },
        )
    }

    if (pickStart) DayPicker(debtStart, onDismiss = { pickStart = false }) { d ->
        debtStart = d
        scope.launch { app.debts.changeStart(home.plan, d) }
        pickStart = false
    }
}

@Composable
private fun DatedRow(r: DebtRow, left: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${dayLabel(r.day)}: ${r.amount}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        val (text, color) = when {
            left == 0 -> "paid" to Palette.Ok
            left < r.amount -> "$left left" to MaterialTheme.colorScheme.secondary
            else -> (if (r.kind == "shortfall") "" else r.kind) to MaterialTheme.colorScheme.onSurfaceVariant
        }
        if (text.isNotEmpty()) Text(text, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AmountDialog(
    title: String, label: String, initial: String, onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null, onSave: (Int) -> Unit,
) {
    var text by remember(title) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.filter(Char::isDigit).take(7) }, label = { Text(label) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        },
        confirmButton = { TextButton(enabled = text.toIntOrNull() != null, onClick = { onSave(text.toInt()) }) { Text("Save") } },
        dismissButton = {
            Row {
                extra?.invoke()
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun AddDebtDialog(z: PlanItem, today: String, onDismiss: () -> Unit, onAdd: (String, Int) -> Unit) {
    var day by remember { mutableStateOf(today) }
    var text by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add debt: ${z.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picking = true }) { Text("Day: ${dayLabel(day)} $day".trim()) }
                OutlinedTextField(text, { text = it.filter(Char::isDigit).take(7) }, label = { Text("Amount") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = { TextButton(enabled = (text.toIntOrNull() ?: 0) > 0, onClick = { onAdd(day, text.toInt()) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (picking) DayPicker(day, onDismiss = { picking = false }) { day = it; picking = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(initial: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val st = rememberDatePickerState(initialSelectedDateMillis = LocalDate.parse(initial).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(st) }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
