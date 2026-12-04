package com.zikr.ring.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.ble.Protocol
import com.zikr.ring.ble.Protocol.Cmd
import com.zikr.ring.ble.Protocol.toHex
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** Raw commands to test what the ring really does. The zikr plan is paused while this screen is open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabScreen(app: App, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines by app.log.lines.collectAsStateWithLifecycle()
    val labCount by app.engine.labCount.collectAsStateWithLifecycle()
    val labOn by app.engine.labMode.collectAsStateWithLifecycle()
    val home by app.engine.home.collectAsStateWithLifecycle()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<String>() }
    var running by remember { mutableStateOf<Job?>(null) }
    var hideHealth by remember { mutableStateOf(true) }
    var bind by remember { mutableStateOf(app.prefs.sendBindToken) }
    var cmdHex by remember { mutableStateOf("25") }
    var payloadHex by remember { mutableStateOf("") }

    // Counting goes on while Lab is open; it pauses only during a test or when switched off here.
    var pause by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { app.engine.setLabMode(false) } }

    fun send(label: String, cmd: Int, payload: ByteArray = ByteArray(0)) {
        if (cmd == Cmd.FIND_RING) app.log.add("VIBRATE: Lab button \"$label\"")
        scope.launch { status = sendAndWait(app, label, cmd, payload) }
    }

    /** Runs probes one after another: send, then wait for the next tap and log what the count did. */
    fun probes(vararg steps: Triple<String, Int, () -> ByteArray>) {
        running?.cancel()
        running = scope.launch {
            app.engine.setLabMode(true)
            try {
                for ((label, cmd, payload) in steps) {
                    val r = probe(app, label, cmd, payload()) { status = it }
                    results.add(0, r)
                    status = r
                }
            } finally {
                if (!pause) app.engine.setLabMode(false)
                running = null
            }
        }
    }

    fun task(id: Int) = Triple("0x39 taskId $id (0/20)", Cmd.TASK) { Protocol.taskPayload(0, 20, 0, taskId = id) }
    val now = { System.currentTimeMillis() / 1000 }

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Lab", "Ring messages and the counting log") { StatusPill(conn, null) }
        SectionCard("Counting") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (pause) "Paused: taps are not credited" else "On: taps are credited as usual")
                    Text("Tests below pause it by themselves while they run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(!pause, { on -> pause = !on; app.engine.setLabMode(!on) })
            }
        }

        SectionCard("Live") {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${(if (labOn) labCount else home.day.lastRingCount.takeIf { it >= 0 }) ?: "–"}", style = CountStyle.copy(fontSize = 48.sp), color = MaterialTheme.colorScheme.primary)
                Text("  ring count (0x33)", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
            }
            if (status.isNotEmpty()) Mono(status)
            if (running != null) OutlinedButton(onClick = { running?.cancel(); running = null; status = "Stopped" }) { Text("Stop test") }
        }

        SectionCard("Does the count go back to 0?", "Each test sends one command, then waits for your next tap and logs the ring's count.") {
            Text("1. 0x39 with taskId 1, 2, 3 (current 0, target 20)", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = running == null, onClick = { probes(task(1), task(2), task(3)) }) { Text("Run 1 → 2 → 3") }
                (1..3).forEach { id -> FilledTonalButton(enabled = running == null, onClick = { probes(task(id)) }) { Text("Id $id") } }
            }
            Text("2. 0x38 with taskId 0 (current 0, target 20)", style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(enabled = running == null, onClick = {
                probes(Triple("0x38 taskId 0 (0/20)", Cmd.C38) { Protocol.taskPayload(0, 20, 0, taskId = 0) })
            }) { Text("Send 0x38") }
            Text("3. 0x3C: time + 00 00 00 00 00 00 07 00 00 00 00 00", style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(enabled = running == null, onClick = {
                probes(Triple("0x3C reset", Cmd.RESET_AFTER) { Protocol.resetPayload(now()) })
            }) { Text("Send 0x3C") }
            Text("4. 0x39 current 0 with taskId 7 (the original app's)", style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(enabled = running == null, onClick = { probes(task(Protocol.TASK_ID)) }) { Text("Send 0x39 id 7") }
        }

        if (results.isNotEmpty()) SectionCard("Results") { results.forEach { Mono("• $it") } }

        SectionCard("Brightness (0x0D)") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 5, 20, 100).forEach { l -> FilledTonalButton(onClick = { send("Brightness $l", Cmd.BRIGHTNESS, Protocol.brightnessPayload(l)) }) { Text("$l") } }
            }
        }
        SectionCard("Vibration test", "Find ring (0x04) with N vibrations; the ring's reply is shown under Live") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 5, 10).forEach { n -> Button(onClick = { send("Vibration test $n", Cmd.FIND_RING, Protocol.findRingPayload(n)) }) { Text("$n") } }
            }
        }
        SectionCard("Find ring (0x04)", "N vibrations") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 10, 30, 100).forEach { n -> FilledTonalButton(onClick = { send("Find ring $n", Cmd.FIND_RING, Protocol.findRingPayload(n)) }) { Text("$n") } }
            }
        }
        SectionCard("Ring vibrates by itself?", "Sends 0x39 target 20 with vib byte 0 (the app always uses 0). Tap 25 times, then answer.") {
            Button(onClick = { send("Task 0/20 vib 0", Cmd.TASK, Protocol.taskPayload(0, 20, 0)) }) { Text("Start test") }
            listOf("vibrated by itself at 10", "vibrated by itself at 20", "vibrated every 10 (10, 20, …)", "count went past 20 (21, 22…)").forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ring $q?", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { note(app, "ring $q: YES (count ${labCount ?: "?"})") }) { Text("Yes") }
                    OutlinedButton(onClick = { note(app, "ring $q: NO (count ${labCount ?: "?"})") }, Modifier.padding(start = 4.dp)) { Text("No") }
                }
            }
        }
        SectionCard("Connect commands") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    scope.launch {
                        Protocol.initCommands(now()).forEach { (c, p) -> status = sendAndWait(app, "Init 0x%02X".format(c), c, p) }
                    }
                }) { Text("Send all") }
                FilledTonalButton(onClick = { send("Bind token", Cmd.BIND, Protocol.BIND_TOKEN) }) { Text("0x1A token") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(bind, { bind = it; app.prefs.sendBindToken = it })
                Text("Send 0x1A at every connect (only if the ring ignores writes)", style = MaterialTheme.typography.bodySmall)
            }
        }
        SectionCard("Custom command") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cmdHex, { cmdHex = it }, label = { Text("cmd") }, singleLine = true, modifier = Modifier.weight(0.3f))
                OutlinedTextField(payloadHex, { payloadHex = it }, label = { Text("payload hex") }, singleLine = true, modifier = Modifier.weight(0.7f))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val c = cmdHex.trim().toIntOrNull(16)
                    val p = runCatching { Protocol.hex(payloadHex) }.getOrNull()
                    if (c == null || p == null) status = "Bad hex" else send("Custom 0x%02X".format(c), c, p)
                }) { Text("Send") }
                FilledTonalButton(enabled = running == null, onClick = {
                    val c = cmdHex.trim().toIntOrNull(16)
                    val p = runCatching { Protocol.hex(payloadHex) }.getOrNull()
                    if (c == null || p == null) status = "Bad hex" else probes(Triple("Custom 0x%02X".format(c), c) { p })
                }) { Text("Send + wait for tap") }
            }
        }
        SectionCard("Hex log", "Every TX and RX is kept in the log file. Share it to send it to yourself.") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(hideHealth, { hideHealth = it }); Text("Hide 0x1D here", Modifier.weight(1f))
                Button(onClick = { scope.launch { shareLogs(ctx, app) } }) { Text("Share") }
                OutlinedButton(onClick = { app.log.clear() }) { Text("Clear") }
            }
            val shown = remember(lines, hideHealth) {
                (if (hideHealth) lines.filterNot { " RX FE FC 1D 00" in it } else lines).asReversed()
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
                LazyColumn(Modifier.fillMaxWidth().height(300.dp).padding(8.dp)) {
                    items(shown) { Text(it.substringAfter(' '), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun Mono(text: String) = Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)

private fun note(app: App, text: String) = app.log.add("LAB RESULT: $text")

/** Sends one command and waits up to 2 s for a notify with the same cmd. */
suspend fun sendAndWait(app: App, label: String, cmd: Int, payload: ByteArray): String = coroutineScope {
    val replyJob = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(2000) { app.conn.frames.first { it.cmd == cmd } } }
    app.log.add("LAB $label")
    if (!app.conn.send(cmd, payload)) {
        replyJob.cancel(); return@coroutineScope "$label: write failed (connected?)"
    }
    val f = replyJob.await()
    if (f == null) "$label: sent, no reply with cmd 0x%02X in 2 s".format(cmd) else "$label reply: ${f.raw.toHex()}"
}

/**
 * Sends a command, then waits up to 60 s for the next tap (0x33) and logs whether the ring's count
 * went back to 0 or kept counting.
 */
suspend fun probe(app: App, label: String, cmd: Int, payload: ByteArray, onStatus: (String) -> Unit): String = coroutineScope {
    val before = app.engine.labCount.value ?: app.engine.home.value.day.lastRingCount.takeIf { it >= 0 }
    val tap = async(start = CoroutineStart.UNDISPATCHED) {
        withTimeoutOrNull(60_000) { app.conn.frames.first { it.cmd == Cmd.TAP } }
    }
    val reply = sendAndWait(app, label, cmd, payload)
    if (reply.endsWith("write failed (connected?)")) { tap.cancel(); return@coroutineScope reply }
    onStatus("$reply\n→ Tap the ring once now…")
    val next = tap.await()?.let { Protocol.tapCount(it.payload) }
    val verdict = when {
        next == null -> "no tap within 60 s"
        next <= 1 -> "count WENT BACK TO 0"
        before != null && next == before + 1 -> "count KEPT going"
        else -> "count changed"
    }
    val result = "$label: before ${before ?: "?"}, next tap ${next ?: "–"} → $verdict"
    app.log.add("LAB RESULT: $result")
    result
}

/** Shares the hex log and a CSV of the count log. */
suspend fun shareLogs(ctx: Context, app: App) {
    val files = withContext(Dispatchers.IO) {
        val dir = File(ctx.filesDir, "logs").apply { mkdirs() }
        val csv = File(dir, "count-log.csv")
        val zone = ZoneId.systemDefault()
        csv.printWriter().use { w ->
            w.println("time,day,kind,ring_count,zikr,amount,note")
            app.db.dao().allLogs().forEach {
                w.println(listOf(Instant.ofEpochMilli(it.time).atZone(zone).toLocalDateTime(), it.day, it.kind, it.ringCount ?: "",
                    "\"${it.zikrName ?: ""}\"", it.amount, it.note ?: "").joinToString(","))
            }
        }
        listOf(app.log.file, File(dir, "ring-log.1.txt"), csv).filter { it.exists() }
    }
    val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", it) })
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "text/plain"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, "Share Zikr Ring log"))
}
