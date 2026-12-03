package com.zikr.ring.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import com.zikr.ring.logic.DebtLogic
import com.zikr.ring.logic.PlanItem
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class DebtAction(val title: String, val label: String) { Pay("Pay debt", "Amount to pay"), Edit("Edit debt", "Set total debt to") }

/** Qaza debt per zikr: today's remaining, total debt, days that created it, payments. */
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
    var forgiving by remember { mutableStateOf<PlanItem?>(null) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    val byZikr = rows.groupBy { it.zikrId }
    val fmt = DateTimeFormatter.ofPattern("d MMM")

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Debt (Qaza)", "A day's shortfall is added at midnight")
        val totalAll = home.plan.sumOf { DebtLogic.total(byZikr[it.id].orEmpty()) }
        Pill(if (totalAll == 0) "No debt" else "Total debt $totalAll", dot = if (totalAll == 0) Palette.Ok else Palette.Warn)

        home.plan.forEach { z ->
            val mine = byZikr[z.id].orEmpty()
            val total = DebtLogic.total(mine)
            val done = home.day.countOf(z.id)
            val open = DebtLogic.outstanding(mine)
            val paying = payMode == z.id
            SectionCard(z.name) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Today", "$done / ${z.target}")
                    Stat("Remaining today", "${(z.target - done).coerceAtLeast(0)}")
                    Stat("Debt", "$total", strong = true)
                }
                if (total == 0 && !paying) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("No debt", Modifier.weight(1f), color = Palette.Ok)
                    TextButton(onClick = { action = DebtAction.Edit to z }) { Text("Edit") }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = total > 0, onClick = { action = DebtAction.Pay to z }) { Text("Pay") }
                    FilledTonalButton(enabled = total > 0 || paying, onClick = { app.engine.setPayMode(if (paying) -1 else z.id) }) {
                        Text(if (paying) "Stop pay mode" else "Pay with ring")
                    }
                    OutlinedButton(onClick = { action = DebtAction.Edit to z }) { Text("Edit") }
                    OutlinedButton(enabled = total > 0, onClick = { forgiving = z }) { Text("Forgive") }
                }
                if (paying) Text("Pay mode: ring counts go to this debt until it is 0.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                if (open.isNotEmpty()) {
                    TextButton(onClick = { expanded = if (z.id in expanded) expanded - z.id else expanded + z.id }) {
                        Text(if (z.id in expanded) "Hide days" else "Days with debt (${open.size})")
                    }
                    if (z.id in expanded) open.asReversed().forEach { (d, left) ->
                        val orig = mine.filter { it.day == d && it.amount > 0 }.sumOf { it.amount }
                        Row(Modifier.fillMaxWidth()) {
                            Text(LocalDate.parse(d).format(fmt), Modifier.weight(1f))
                            Text(if (left == orig) "$left" else "$left left of $orig", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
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
        var text by remember(kind, z) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { action = null },
            title = { Text("${kind.title}: ${z.name}") },
            text = {
                OutlinedTextField(text, { text = it.filter(Char::isDigit).take(7) }, label = { Text(kind.label) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton(enabled = text.toIntOrNull() != null, onClick = {
                    val n = text.toInt()
                    scope.launch { if (kind == DebtAction.Pay) app.debts.pay(z.id, z.name, n) else app.debts.setTo(z.id, z.name, n) }
                    action = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } },
        )
    }

    forgiving?.let { z ->
        AlertDialog(
            onDismissRequest = { forgiving = null },
            title = { Text("Forgive the debt of ${z.name}?") },
            text = { Text("The debt becomes 0. This is saved in the log and cannot be undone automatically.") },
            confirmButton = { TextButton(onClick = { scope.launch { app.debts.forgive(z.id, z.name) }; forgiving = null }) { Text("Clear debt") } },
            dismissButton = { TextButton(onClick = { forgiving = null }) { Text("Cancel") } },
        )
    }

    if (pickStart) {
        val st = rememberDatePickerState(initialSelectedDateMillis = LocalDate.parse(debtStart).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickStart = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let {
                        debtStart = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        val ns = debtStart
                        scope.launch { app.debts.changeStart(home.plan, ns) }
                    }
                    pickStart = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickStart = false }) { Text("Cancel") } },
        ) { DatePicker(st) }
    }
}

@Composable
private fun Stat(label: String, value: String, strong: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = if (strong) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}
