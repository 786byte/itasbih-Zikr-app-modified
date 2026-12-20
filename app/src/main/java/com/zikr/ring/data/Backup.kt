package com.zikr.ring.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zikr.ring.App
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Backup without internet permission: the user picks a file or folder with the system picker
 * (Google Drive shows up there). We only write to that document; the Drive app uploads it.
 * A local copy is always written first, so nothing is lost if the Drive write fails.
 */
object Backup {
    const val JSON_NAME = "zikr-ring-backup.json"
    const val CSV_NAME = "zikr-ring-count-log.csv"
    private const val WORK = "backup"

    fun localDir(ctx: Context) = File(ctx.filesDir, "backup").apply { mkdirs() }

    /** After a change: at most one backup per minute. */
    fun schedule(ctx: Context) = enqueue(ctx, 60, ExistingWorkPolicy.KEEP)

    /** Day end or "Back up now". */
    fun now(ctx: Context) = enqueue(ctx, 0, ExistingWorkPolicy.REPLACE)

    private fun enqueue(ctx: Context, delaySec: Long, policy: ExistingWorkPolicy) {
        runCatching {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                WORK, policy, OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(delaySec, TimeUnit.SECONDS).build()
            )
        }
    }

    suspend fun collect(app: App): BackupData {
        val b = app.db.backup()
        val w = app.db.worship()
        return BackupData(
            zikr = b.zikr(), dayState = app.db.dao().dayState(), zikrDays = w.allZikrDays(), debts = w.debts(),
            prayers = w.allPrayers(), todoItems = w.todos(), todoChecks = w.allTodoChecks(), duas = w.duas(),
            duaChecks = w.allDuaChecks(), events = b.events(), settings = app.prefs.exportable(),
        )
    }

    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    fun csv(events: List<CountLog>, debts: List<DebtRow>, hijriOffset: Int = 0) =
        BackupCodec.csv(events, debts, hijriOffset) { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(timeFmt) }

    /** Writes the local copy and then the chosen document(s). Saves the result for Settings. */
    suspend fun run(app: App): Boolean {
        val data = collect(app)
        val json = BackupCodec.toJson(data)
        val csv = csv(data.events, data.debts, app.prefs.hijriOffset)
        val dir = localDir(app)
        File(dir, JSON_NAME).writeText(json)
        File(dir, CSV_NAME).writeText(csv)
        val target = app.prefs.backupUri
        val result = if (target == null) Result.success("local copy only (no Drive location chosen)")
        else runCatching {
            val uri = Uri.parse(target)
            if (app.prefs.backupIsFolder) {
                write(app, fileInFolder(app, uri, JSON_NAME, "application/json"), json)
                write(app, fileInFolder(app, uri, CSV_NAME, "text/csv"), csv)
                "folder: $JSON_NAME + $CSV_NAME"
            } else {
                write(app, uri, json)
                "file: $JSON_NAME"
            }
        }
        app.prefs.lastBackupTime = System.currentTimeMillis()
        app.prefs.lastBackupOk = result.isSuccess
        app.prefs.lastBackupMsg = result.fold({ "OK, $it" }, { "Error: ${it.message ?: it.javaClass.simpleName}. Local copy kept; will retry." })
        app.log.add("Backup ${app.prefs.lastBackupMsg}")
        return result.isSuccess
    }

    private fun write(ctx: Context, uri: Uri, text: String) {
        val r = ctx.contentResolver
        val out = runCatching { r.openOutputStream(uri, "wt") }.getOrNull() ?: r.openOutputStream(uri, "w")
        requireNotNull(out) { "cannot open the backup file" }.use { it.write(text.toByteArray()) }
    }

    /** Finds [name] in the chosen folder or creates it. */
    private fun fileInFolder(ctx: Context, tree: Uri, name: String, mime: String): Uri {
        val r = ctx.contentResolver
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        r.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        return requireNotNull(DocumentsContract.createDocument(r, parent, mime, name)) { "cannot create $name in the folder" }
    }

    /** Replaces everything with the backup. */
    suspend fun restore(app: App, uri: Uri) {
        val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("cannot read the file")
        val d = BackupCodec.fromJson(text)
        val b = app.db.backup()
        app.engine.stop()
        app.db.withTransaction {
            b.clearZikr(); b.clearDayState(); b.clearEvents(); b.clearPrayers(); b.clearTodos(); b.clearTodoChecks()
            b.clearDuas(); b.clearDuaChecks(); b.clearZikrDays(); b.clearDebts()
            b.putZikr(d.zikr); d.dayState?.let { b.putDayState(it) }; b.putEvents(d.events); b.putPrayers(d.prayers)
            b.putTodos(d.todoItems); b.putTodoChecks(d.todoChecks); b.putDuas(d.duas); b.putDuaChecks(d.duaChecks)
            b.putZikrDays(d.zikrDays); b.putDebts(d.debts)
        }
        app.prefs.import(d.settings)
        app.prefs.seeded = true
        app.log.add("Restored backup from ${Instant.ofEpochMilli(d.exportedAt)}")
        app.engine.start()
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Backup.run(applicationContext as App) }
        return Result.success() // errors are shown in Settings and retried at the next change
    }
}
