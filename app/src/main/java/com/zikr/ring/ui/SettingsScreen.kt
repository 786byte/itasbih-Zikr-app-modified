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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TimePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.BuildConfig
import com.zikr.ring.ble.FoundDevice
import com.zikr.ring.ble.Protocol
import com.zikr.ring.ble.Protocol.Cmd
import com.zikr.ring.service.Reminder
import com.zikr.ring.service.RingService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, modifier: Modifier, openLab: () -> Unit, openPlan: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    var deviceName by remember { mutableStateOf(app.prefs.deviceName ?: app.prefs.deviceAddress) }
    val found = remember { mutableStateListOf<FoundDevice>() }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var vib by remember { mutableStateOf(app.prefs.vibrations.toFloat()) }
    var bright by remember { mutableStateOf(app.prefs.brightness.coerceAtLeast(20).toFloat()) }
    var brightResult by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Settings") { StatusPill(conn, null) }

        SectionCard("Zikr and ring tools", "Lab shows every ring message (hex) and the counting log. Share log sends it.") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = openPlan) { Text("Edit zikr plan") }
                FilledTonalButton(onClick = openLab) { Text("Lab (raw commands)") }
            }
        }

        SectionCard("Quick buttons", "The +N buttons on Home and the widget. They change only the app's count, never the ring.") {
            QuickAmountsSetting(app)
        }

        SectionCard("Today reminder", "A notification in the evening if today's checklist is not complete.") {
            var on by remember { mutableStateOf(app.prefs.reminderOn) }
            var minutes by remember { mutableStateOf(app.prefs.reminderMinutes) }
            var pickTime by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Remind me at %02d:%02d".format(minutes / 60, minutes % 60), Modifier.weight(1f))
                Switch(on, { on = it; app.prefs.reminderOn = it; Reminder.schedule(ctx) })
            }
            OutlinedButton(onClick = { pickTime = true }) { Text("Change time") }
            if (pickTime) {
                val st = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = false)
                AlertDialog(
                    onDismissRequest = { pickTime = false },
                    text = { TimePicker(st) },
                    confirmButton = {
                        TextButton(onClick = {
                            minutes = st.hour * 60 + st.minute; app.prefs.reminderMinutes = minutes
                            Reminder.schedule(ctx); pickTime = false
                        }) { Text("OK") }
                    },
                    dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
                )
            }
        }

        BackupCard(app)


        SectionCard("Ring", "Unpair the ring from the original app first, so it is free to connect here.") {
            Text(deviceName ?: "No ring chosen", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = scanJob == null, onClick = {
                    found.clear()
                    scanJob = scope.launch {
                        app.conn.scan().collect { d ->
                            val i = found.indexOfFirst { it.address == d.address }
                            if (i >= 0) found[i] = d.copy(name = d.name ?: found[i].name) else found += d
                        }
                        scanJob = null
                    }
                }) { Text(if (scanJob == null) "Scan" else "Scanning…") }
                OutlinedButton(onClick = {
                    app.prefs.deviceAddress = null; app.prefs.deviceName = null; deviceName = null
                    app.conn.start(null)
                }) { Text("Forget ring") }
            }
            found.sortedWith(compareByDescending<FoundDevice> { it.looksLikeRing }.thenByDescending { it.name != null }.thenByDescending { it.rssi })
                .forEach { d ->
                    Surface(
                        color = if (d.looksLikeRing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().clickable {
                            scanJob?.cancel(); scanJob = null
                            // same ring as the saved count (also after "Forget ring", or an upgrade with the ring already chosen)
                            val same = (app.prefs.countRingAddress ?: app.prefs.deviceAddress) == d.address
                            app.prefs.countRingAddress = d.address
                            app.prefs.deviceAddress = d.address; app.prefs.deviceName = d.name
                            deviceName = d.name ?: d.address
                            app.engine.ringChanged(sameRing = same)
                            app.conn.start(d.address)
                            RingService.start(ctx)
                            found.clear()
                        },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text((d.name ?: "(no name)") + if (d.looksLikeRing) "  · ring service 0x56FF" else "",
                                fontWeight = if (d.looksLikeRing) FontWeight.Bold else FontWeight.Normal)
                            Text("${d.address}${if (d.rssi != 0) " · ${d.rssi} dBm" else " · already connected"}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
        }

        SectionCard("At target", "The ring vibrates with find-ring when a zikr is complete.") {
            Text("Vibrations: ${vib.roundToInt()}", style = MaterialTheme.typography.titleMedium)
            Slider(vib, { vib = it }, valueRange = 1f..100f, onValueChangeFinished = { app.prefs.vibrations = vib.roundToInt() })
            FilledTonalButton(onClick = { app.engine.vibrateTest(vib.roundToInt(), "Settings test button") }) { Text("Test vibration") }
            Text("Only a live tap that reaches a target vibrates. Counts caught up after a reconnect never vibrate.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard("Screen brightness", "The original app used 20–100. Below 20 is untested.") {
            Text("Level ${bright.roundToInt()}", style = MaterialTheme.typography.titleMedium)
            Slider(bright, { bright = it }, valueRange = 0f..100f, onValueChangeFinished = {
                val l = bright.roundToInt()
                app.prefs.brightness = l
                scope.launch { brightResult = sendAndWait(app, "Brightness $l", Cmd.BRIGHTNESS, Protocol.brightnessPayload(l)) }
            })
            FilledTonalButton(onClick = {
                bright = 0f
                app.prefs.brightness = 0
                scope.launch {
                    brightResult = sendAndWait(app, "Brightness 0 (try minimum)", Cmd.BRIGHTNESS, Protocol.brightnessPayload(0)) +
                        "\nCheck the ring: is the LED off or dimmer?"
                }
            }) { Text("Try minimum (0)") }
            if (brightResult.isNotEmpty()) Text(brightResult, style = MaterialTheme.typography.bodySmall)
        }

        SectionCard("Advanced") {
            Text("The 0x39 task is always written with vibration byte 0, so the ring never vibrates by itself every N counts.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmReset = true }) { Text("Reset today") }
                OutlinedButton(onClick = { RingService.stop(ctx) }) { Text("Stop service") }
                OutlinedButton(onClick = { RingService.start(ctx) }) { Text("Start service") }
            }
        }

        SectionCard("About") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Zikr Ring", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                VersionTag()
            }
            Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
            Text("No internet, no account. Everything stays on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset today?") },
        text = { Text("All of today's counts go back to 0 and the ring is set to zikr 1. The history log keeps what was counted.") },
        confirmButton = { TextButton(onClick = { app.engine.resetToday(); confirmReset = false }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}
