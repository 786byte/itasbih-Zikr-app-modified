package com.zikr.ring.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zikr.ring.App
import com.zikr.ring.logic.PlanItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class SetKind { Zero, Complete }

/** Shared state of the Set 0 / Set complete buttons, the "type a number" dialog and the 5 s Undo bar. */
class SetController {
    var confirm by mutableStateOf<Pair<SetKind, PlanItem>?>(null)
    var typing by mutableStateOf<PlanItem?>(null)
    var undoMsg by mutableStateOf<String?>(null)
}

@Composable
fun rememberSetController() = remember { SetController() }

/** The two buttons of a zikr. They only change the app's count: never the ring, never a vibration. */
@Composable
fun SetButtons(z: PlanItem, count: Int, ctl: SetController, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = count > 0, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctl.confirm = SetKind.Zero to z }) { Text("Set 0") }
        FilledTonalButton(enabled = count < z.target, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctl.confirm = SetKind.Complete to z }) { Text("Set complete") }
    }
}

/** Confirm dialogs, the number dialog and their actions. [countOf] = today's count of a zikr. */
@Composable
fun SetDialogs(app: App, ctl: SetController, countOf: (Long) -> Int) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    ctl.confirm?.let { (kind, z) ->
        val c = countOf(z.id)
        AlertDialog(
            onDismissRequest = { ctl.confirm = null },
            title = { Text(if (kind == SetKind.Zero) "Set ${z.name} to 0?" else "Set ${z.name} complete?") },
            text = {
                Text(
                    (if (kind == SetKind.Zero) "Today's count $c becomes 0." else "Today's count $c becomes ${z.target}, then the next zikr starts.") +
                        " Only the app's count changes; the ring keeps its own number. Undo is offered for 5 seconds."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ctl.confirm = null
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch {
                        if (kind == SetKind.Zero) app.engine.setZero(z.id) else app.engine.setComplete(z.id)
                        ctl.undoMsg = if (kind == SetKind.Zero) "${z.name}: $c → 0" else "${z.name} complete ($c → ${z.target})"
                    }
                }) { Text(if (kind == SetKind.Zero) "Set 0" else "Set complete") }
            },
            dismissButton = { TextButton(onClick = { ctl.confirm = null }) { Text("Cancel") } },
        )
    }
    ctl.typing?.let { z ->
        val c = countOf(z.id)
        var text by remember(z.id) { mutableStateOf(c.toString()) }
        AlertDialog(
            onDismissRequest = { ctl.typing = null },
            title = { Text(z.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Today: $c / ${z.target}")
                    OutlinedTextField(
                        text, { text = it.filter(Char::isDigit).take(7) }, label = { Text("Today's count") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Only the app's count changes. The ring keeps its own number; new taps are still counted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = text.toIntOrNull() != null, onClick = {
                    val v = text.toInt(); ctl.typing = null
                    scope.launch { app.engine.setCount(z.id, v); ctl.undoMsg = "${z.name}: $c → $v" }
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { ctl.typing = null }) { Text("Cancel") } },
        )
    }
}

/** "… · Undo" for 5 seconds after a Set. */
@Composable
fun UndoBar(app: App, ctl: SetController, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val msg = ctl.undoMsg
    LaunchedEffect(msg) { if (msg != null) { delay(5000); if (ctl.undoMsg == msg) ctl.undoMsg = null } }
    AnimatedVisibility(msg != null, modifier) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(msg ?: "", Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface)
                TextButton(onClick = { ctl.undoMsg = null; scope.launch { app.engine.undo() } }) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) }
            }
        }
    }
}
