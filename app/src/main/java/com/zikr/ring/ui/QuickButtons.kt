package com.zikr.ring.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.zikr.ring.App
import com.zikr.ring.logic.HomeState
import com.zikr.ring.logic.ZikrLogic
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * +1 / +10 / +100 (amounts from Settings), Complete (with confirm and a 5 s Undo) and Undo last.
 * Only the app's counts change: never the ring's count, never a vibration.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickButtons(app: App, home: HomeState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val amounts = remember { app.prefs.quickAmounts }
    val active = home.plan.getOrNull(ZikrLogic.activeIndex(home.plan, home.day))
    val left = ZikrLogic.remaining(home.plan, home.day)
    var confirm by remember { mutableStateOf(false) }
    var undoBar by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(undoBar) { if (undoBar != null) { delay(5000); undoBar = null } }

    fun tap(block: suspend () -> Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch { block() }
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            amounts.forEach { n -> FilledTonalButton(onClick = { tap { app.engine.quickAdd(n) } }) { Text("+$n") } }
            Button(enabled = active != null && left > 0, onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); confirm = true }) { Text("Complete") }
        }
        if (home.day.undo.isNotEmpty() && undoBar == null) {
            TextButton(onClick = { tap { app.engine.undoQuick() } }) {
                Text("Undo last (${home.day.undo.joinToString { "+${it.amount}" }})")
            }
        }
        AnimatedVisibility(undoBar != null) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(undoBar ?: "", Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface)
                    TextButton(onClick = { undoBar = null; tap { app.engine.undoQuick() } }) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) }
                }
            }
        }
    }

    if (confirm && active != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Complete ${active.name}?") },
        text = { Text("Adds the remaining $left to reach ${active.target}, then moves to the next zikr. The ring's count is not changed.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                val msg = "${active.name} completed (+$left)"
                tap { app.engine.complete(); undoBar = msg }
            }) { Text("Complete") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

/** Settings: which amounts the quick buttons add. */
@Composable
fun QuickAmountsSetting(app: App) {
    var text by remember { mutableStateOf(app.prefs.quickAmounts.joinToString(", ")) }
    val parsed = text.split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..100_000 }.distinct()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.OutlinedTextField(
            text, { text = it.filter { c -> c.isDigit() || c == ',' || c == ' ' }.take(40) },
            label = { Text("Amounts, comma separated") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = parsed.isNotEmpty(), onClick = { app.prefs.quickAmounts = parsed.take(5); text = parsed.take(5).joinToString(", ") }) { Text("Save") }
            TextButton(onClick = { app.prefs.quickAmounts = listOf(1, 10, 100); text = "1, 10, 100" }) { Text("Default") }
        }
        Text("Up to 5 buttons. Used on Home and the widget after the next refresh.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
