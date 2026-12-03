package com.zikr.ring.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.zikr.ring.App
import com.zikr.ring.data.Backup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Backup to a file/folder chosen in the system picker (pick Google Drive there), restore, share. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupCard(app: App) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = app.prefs
    var status by remember { mutableStateOf(statusText(app)) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun backupNow() = scope.launch {
        withContext(Dispatchers.IO) { Backup.run(app) }
        status = statusText(app)
    }

    fun chosen(uri: Uri?, folder: Boolean) {
        if (uri == null) return
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, rw) }
        p.backupUri = uri.toString(); p.backupIsFolder = folder
        app.log.add("Backup location chosen (${if (folder) "folder" else "file"})")
        backupNow()
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { chosen(it, true) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { chosen(it, false) }
    val pickRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }

    SectionCard("Backup", "Pick a place in Google Drive once. The Drive app uploads it; this app stays offline.") {
        Text(if (p.backupUri == null) "No backup location chosen" else "Backing up to a ${if (p.backupIsFolder) "folder" else "file"} you chose")
        Text(status, style = MaterialTheme.typography.bodySmall, color = if (p.lastBackupOk || p.lastBackupTime == 0L) MaterialTheme.colorScheme.onSurfaceVariant else Palette.Bad)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pickFolder.launch(null) }) { Text("Choose folder") }
            FilledTonalButton(onClick = { pickFile.launch(Backup.JSON_NAME) }) { Text("Choose file") }
            OutlinedButton(onClick = { backupNow() }) { Text("Back up now") }
        }
        Text("If Drive does not offer folders, use \"Choose file\": the JSON then holds everything, the CSV is in Export.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.launch { share(app, csv = true) } }) { Text("Export CSV") }
            OutlinedButton(onClick = { scope.launch { share(app, csv = false) } }) { Text("Share backup") }
            OutlinedButton(onClick = { pickRestore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Restore…") }
        }
    }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("Restore from this backup?") },
            text = { Text("Everything in the app (zikr, counts, debt, checklist, duas, log) is replaced by the backup. A backup of the current data is written to the app's local folder first.") },
            confirmButton = {
                TextButton(onClick = {
                    restoreUri = null
                    scope.launch {
                        status = runCatching {
                            withContext(Dispatchers.IO) {
                                File(Backup.localDir(app), "before-restore.json").writeText(com.zikr.ring.data.BackupCodec.toJson(Backup.collect(app)))
                                Backup.restore(app, uri)
                            }
                            "Restored. " + statusText(app)
                        }.getOrElse { "Restore failed: ${it.message}" }
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Cancel") } },
        )
    }
}

private fun statusText(app: App): String {
    val p = app.prefs
    if (p.lastBackupTime == 0L) return "Last backup: never"
    val t = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.lastBackupTime))
    return "Last backup: $t · ${p.lastBackupMsg ?: ""}"
}

/** Share sheet fallback: the CSV or the full JSON backup. */
private suspend fun share(app: App, csv: Boolean) {
    val file = withContext(Dispatchers.IO) {
        Backup.run(app)
        // FileProvider serves files/logs/, so copy there
        val dir = File(app.filesDir, "logs").apply { mkdirs() }
        val name = if (csv) Backup.CSV_NAME else Backup.JSON_NAME
        File(Backup.localDir(app), name).copyTo(File(dir, name), overwrite = true)
    }
    val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (csv) "text/csv" else "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    app.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
