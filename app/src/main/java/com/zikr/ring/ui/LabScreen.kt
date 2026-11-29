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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
    val conn by app.conn.state.collectAsStateWithLifecycle()
    var reply by remember { mutableStateOf("") }
    var hideHealth by remember { mutableStateOf(true) }
    var bind by remember { mutableStateOf(app.prefs.sendBindToken) }
    var cmdHex by remember { mutableStateOf("25") }
    var payloadHex by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        app.engine.setLabMode(true)
        onDispose { app.engine.setLabMode(false) }
    }

    fun send(label: String, cmd: Int, payload: ByteArray = ByteArray(0), after: () -> Unit = {}) {
        scope.launch { reply = sendAndWait(app, label, cmd, payload); after() }
    }

    fun note(text: String) = app.log.add("LAB RESULT: $text")

    Column(modifier.padding(horizontal = 12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text("Lab", style = MaterialTheme.typography.headlineSmall)
            Text("Zikr counting is paused here. Status: ${conn.label}", style = MaterialTheme.typography.bodySmall)
            Text("Live ring count (0x33): ${labCount ?: "–"}", style = MaterialTheme.typography.titleMedium)
            if (reply.isNotEmpty()) Text(reply, fontFamily = FontFamily.Monospace, fontSize = 12.sp)

            Section("1. Brightness (0x0D)") {
                listOf(0, 5, 20, 100).forEach { l -> Button(onClick = { send("Brightness $l", Cmd.BRIGHTNESS, Protocol.brightnessPayload(l)) }) { Text("$l") } }
            }
            Section("2. Find ring (0x04), N vibrations") {
                listOf(1, 10, 30, 100).forEach { n -> Button(onClick = { send("Find ring $n", Cmd.FIND_RING, Protocol.findRingPayload(n)) }) { Text("$n") } }
            }
            Section("3. Task target 20, vib byte 10 (0x39)") {
                Button(onClick = {
                    send("Task 0/20 vib 10", Cmd.TASK, Protocol.taskPayload(0, 20, 10)) { app.engine.labWroteCount(0) }
                }) { Text("Start test") }
            }
            Text("Then tap the ring 25 times and answer:", style = MaterialTheme.typography.bodySmall)
            listOf("vibrated by itself at 10", "vibrated by itself at 20", "vibrated every 10 (10, 20, …)", "count went past 20 (21, 22…)").forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ring $q?", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { note("ring $q: YES (count ${labCount ?: "?"})") }) { Text("Yes") }
                    OutlinedButton(onClick = { note("ring $q: NO (count ${labCount ?: "?"})") }, Modifier.padding(start = 4.dp)) { Text("No") }
                }
            }
            Section("4. Set count to 0 (task with current = 0)") {
                Button(onClick = { send("Task 0/20", Cmd.TASK, Protocol.taskPayload(0, 20, 10)) { app.engine.labWroteCount(0) } }) { Text("Reset count") }
            }
            Section("Connect commands") {
                Button(onClick = {
                    scope.launch {
                        Protocol.initCommands(System.currentTimeMillis() / 1000).forEach { (c, p) -> reply = sendAndWait(app, "Init 0x%02X".format(c), c, p) }
                    }
                }) { Text("Send all") }
                Button(onClick = { send("Bind token", Cmd.BIND, Protocol.BIND_TOKEN) }) { Text("0x1A token") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(bind, { bind = it; app.prefs.sendBindToken = it })
                Text("Send 0x1A token at every connect (only if the ring ignores writes)", style = MaterialTheme.typography.bodySmall)
            }
            Section("Custom command") {
                OutlinedTextField(cmdHex, { cmdHex = it }, label = { Text("cmd hex") }, singleLine = true, modifier = Modifier.fillMaxWidth(0.3f))
                OutlinedTextField(payloadHex, { payloadHex = it }, label = { Text("payload hex") }, singleLine = true, modifier = Modifier.fillMaxWidth(0.65f))
                Button(onClick = {
                    val c = cmdHex.trim().toIntOrNull(16)
                    val p = runCatching { Protocol.hex(payloadHex) }.getOrNull()
                    if (c == null || p == null) reply = "Bad hex" else send("Custom 0x%02X".format(c), c, p)
                }) { Text("Send") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(hideHealth, { hideHealth = it }); Text("Hide 0x1D")
                Button(onClick = { scope.launch { shareLogs(ctx, app) } }) { Text("Share log") }
                OutlinedButton(onClick = { app.log.clear() }) { Text("Clear") }
            }
        }
        val shown = remember(lines, hideHealth) {
            (if (hideHealth) lines.filterNot { " RX FE FC 1D 00" in it } else lines).asReversed()
        }
        val listState = rememberLazyListState()
        LaunchedEffect(shown.size) { listState.scrollToItem(0) }
        Card(Modifier.fillMaxWidth().height(220.dp).padding(vertical = 4.dp)) {
            LazyColumn(Modifier.padding(6.dp), state = listState) {
                items(shown) { Text(it.substringAfter(' '), fontFamily = FontFamily.Monospace, fontSize = 10.sp) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) { content() }
}

/** Sends one command and waits up to 2 s for a notify with the same cmd. */
suspend fun sendAndWait(app: App, label: String, cmd: Int, payload: ByteArray): String = coroutineScopeOf {
    val replyJob = async { withTimeoutOrNull(2000) { app.conn.frames.first { it.cmd == cmd } } }
    app.log.add("LAB $label")
    val ok = app.conn.send(cmd, payload)
    if (!ok) { replyJob.cancel(); return@coroutineScopeOf "$label: write failed (connected?)" }
    val f = replyJob.await()
    if (f == null) "$label: sent, no reply with cmd 0x%02X in 2 s".format(cmd) else "$label reply: ${f.raw.toHex()}"
}

private suspend fun <T> coroutineScopeOf(block: suspend CoroutineScope.() -> T): T = kotlinx.coroutines.coroutineScope(block)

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
