package com.zikr.ring.data

import androidx.room.withTransaction
import com.zikr.ring.App
import com.zikr.ring.logic.today
import java.io.File
import java.time.LocalDate

/**
 * "Start fresh from today": an automatic backup first, then ALL history is deleted (counts, count log, debt,
 * prayers, to-do and dua ticks, daily totals). Kept: the zikr list and targets, settings, to-do item names and
 * saved duas. The ring's current reading becomes the baseline, so old ring numbers are never credited.
 * Nothing is written to the ring.
 */
object FreshStart {
    /** Returns the name of the backup file saved before deleting. */
    suspend fun run(app: App): String {
        val data = Backup.collect(app)
        val stamp = java.time.LocalDateTime.now().toString().take(16).replace(':', '-')
        val name = "zikr-ring-before-fresh-start-$stamp.json"
        File(Backup.localDir(app), name).writeText(BackupCodec.toJson(data))
        File(Backup.localDir(app), name.replace(".json", ".csv")).writeText(Backup.csv(data.events, data.debts, app.prefs.hijriOffset))
        runCatching { Backup.run(app) } // the chosen backup location also gets the last full copy
        val t = today()
        app.engine.freshStart {
            val b = app.db.backup()
            app.db.withTransaction {
                b.clearEvents(); b.clearDebts(); b.clearPrayers(); b.clearTodoChecks(); b.clearDuaChecks(); b.clearZikrDays()
            }
            app.prefs.debtStart = t
            app.prefs.lastClosedDay = LocalDate.parse(t).minusDays(1).toString()
            app.prefs.payDebtZikrId = -1
        }
        app.log.add("Fresh start from $t. Backup saved first: $name")
        return name
    }
}
