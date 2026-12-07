package com.zikr.ring.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.ble.ConnState
import com.zikr.ring.logic.PlanItem
import com.zikr.ring.logic.ZikrLogic

@Composable
fun HomeScreen(app: App, modifier: Modifier, requestBt: (() -> Unit)?, openPlan: () -> Unit, openLab: () -> Unit = {}) {
    val home by app.engine.home.collectAsStateWithLifecycle()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    val battery by app.conn.battery.collectAsStateWithLifecycle()
    val plan = home.plan
    val day = home.day
    val active = ZikrLogic.activeIndex(plan, day)
    val cs = MaterialTheme.colorScheme
    val payMode by app.engine.payMode.collectAsStateWithLifecycle()
    var adjusting by remember { mutableStateOf<PlanItem?>(null) }

    Box(modifier.background(Brush.verticalGradient(0f to cs.primaryContainer.copy(alpha = 0.55f), 0.45f to cs.background))) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
            ScreenHeader("Zikr Ring", "Today · ${day.date}") {
                Column(horizontalAlignment = Alignment.End) {
                    StatusPill(conn, null)
                    TextButton(onClick = openLab) { Text("Lab / log") }
                }
            }
            battery?.let { b ->
                val low = b <= 25
                Pill("Ring battery $b%", dot = if (low) Palette.Bad else Palette.Ok)
                if (low) SectionCard("Low battery", "Low battery: the ring vibration may stop. Charge the ring.") {}
            }
            home.notice?.let { n ->
                SectionCard("Caught up", "$n. No vibration for zikr finished while the phone was away.") {
                    TextButton(onClick = { app.engine.dismissNotice() }) { Text("OK") }
                }
            }
            plan.firstOrNull { it.id == payMode }?.let { z ->
                SectionCard("Paying debt", "Ring counts now pay the debt of ${z.name}. Turn it off in the Debt tab.") {}
            }

            if (requestBt != null) SectionCard("Bluetooth permission needed", "Today, Debt and Analysis work without it. The ring needs it.") {
                Button(onClick = requestBt) { Text("Allow Bluetooth") }
                Text("If Android does not ask again, allow it in system Settings > Apps > Zikr Ring.", style = MaterialTheme.typography.bodySmall)
            }
            if (conn == ConnState.Ready && !home.synced) {
                Pill("Tap the ring once to sync its count", dot = Palette.Warn, modifier = Modifier.align(Alignment.CenterHorizontally))
            }

            // Hero: the zikr I am on now
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    plan.isEmpty() -> {
                        ProgressRing(0f, 260.dp) { Text("Add a zikr\nin Plan", textAlign = TextAlign.Center) }
                    }
                    active == -1 -> {
                        Text("All done for today", style = MaterialTheme.typography.titleLarge, color = cs.secondary)
                        Text("Alhamdulillah", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        ProgressRing(1f, 260.dp, done = true) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${plan.sumOf { it.target }}", style = CountStyle, color = cs.secondary)
                                Text(if (day.extra > 0) "+${day.extra} extra" else "total", color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    else -> {
                        val z = plan[active]
                        val c = day.countOf(z.id)
                        Text(
                            if (day.playing == z.id) "▶ PLAYING · ZIKR ${active + 1} OF ${plan.size}" else "ZIKR ${active + 1} OF ${plan.size}",
                            style = MaterialTheme.typography.labelSmall, color = cs.primary,
                        )
                        Text(z.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        Spacer(Modifier.height(12.dp))
                        ProgressRing(c.toFloat() / z.target, 260.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$c", style = CountStyle, color = cs.primary)
                                Text("of ${z.target}", style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("${z.target - c} to go", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        QuickButtons(app, home, Modifier.padding(top = 12.dp))
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("TODAY'S PLAN", style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = openPlan) { Text("Edit plan") }
            }
            ReorderColumn(plan, key = { it.id }, onMoved = { l -> app.engine.reorder(l.map { it.id }) }) { z, i, drag ->
                val c = day.countOf(z.id)
                val done = c >= z.target
                val isActive = z.id == plan.getOrNull(active)?.id
                Card(
                    onClick = { if (!drag.justDragged()) adjusting = z },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = if (isActive) cs.primaryContainer.copy(alpha = 0.45f).compositeOver(cs.surface) else cs.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isActive) 2.dp else 0.dp),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        StepBadge(i + 1, isActive, done)
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(z.name, Modifier.weight(1f), fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal)
                                Text("$c / ${z.target}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(8.dp))
                            Bar(if (z.target > 0) c.toFloat() / z.target else 1f, if (done) cs.secondary else cs.primary)
                        }
                        if (!done && !isActive) IconButton(onClick = { app.engine.play(z.id) }, modifier = Modifier.padding(start = 4.dp)) {
                            Icon(Icons.Filled.PlayArrow, "Recite ${z.name} now", tint = cs.primary)
                        }
                        DragHandle(Modifier.padding(start = if (!done && !isActive) 0.dp else 10.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                Text(
                    "▶ = recite that zikr now · Tap a zikr to adjust its count · Long-press to reorder · Resets at midnight (Asia/Dhaka) · $APP_VERSION",
                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                )
            }
        }
    }
    adjusting?.let { z -> AdjustDialog(z, day.countOf(z.id), onDismiss = { adjusting = null }) { v -> app.engine.adjust(z.id, v) } }
}

/** +1 / -1 / set / reset of today's count. Only the app's count changes, never the ring. */
@Composable
fun AdjustDialog(z: PlanItem, current: Int, onDismiss: () -> Unit, set: (Int) -> Unit) {
    var text by remember { mutableStateOf(current.toString()) }
    var confirmReset by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(z.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Today: $current / ${z.target}", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { set(current - 1); onDismiss() }, enabled = current > 0, modifier = Modifier.weight(1f)) { Text("−1") }
                    FilledTonalButton(onClick = { set(current + 1); onDismiss() }, modifier = Modifier.weight(1f)) { Text("+1") }
                }
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(7) }, label = { Text("Set count to…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("Reset to 0") }
                Text("Only the app's count changes. The ring keeps its own number; new taps are still counted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = text.toIntOrNull() != null, onClick = { set(text.toInt()); onDismiss() }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset ${z.name} to 0?") },
        text = { Text("Today's count $current becomes 0. This is saved in the log.") },
        confirmButton = { TextButton(onClick = { set(0); confirmReset = false; onDismiss() }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}

