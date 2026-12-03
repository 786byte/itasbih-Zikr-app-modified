package com.zikr.ring

import android.app.Application
import com.zikr.ring.ble.RingConnection
import androidx.room.InvalidationTracker
import com.zikr.ring.data.AppDb
import com.zikr.ring.data.Backup
import com.zikr.ring.data.Prefs
import com.zikr.ring.data.RingLog
import com.zikr.ring.logic.DebtRepo
import com.zikr.ring.logic.ZikrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds the single instances shared by the service and the UI. */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { AppDb.create(this) }
    val prefs by lazy { Prefs(this) }
    val log by lazy { RingLog(this) }
    val conn by lazy { RingConnection(this, log, scope) }
    val debts by lazy { DebtRepo(db, prefs, log) }
    val engine by lazy { ZikrEngine(db, prefs, conn, log, scope, debts).also { it.onNewDay = { Backup.now(this) } } }

    override fun onCreate() {
        super.onCreate()
        // Any change in the database -> backup (WorkManager, at most once per minute).
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(
            arrayOf("zikr", "day_state", "count_log", "prayer_day", "todo_item", "todo_check", "dua", "dua_check", "zikr_day", "debt")
        ) {
            override fun onInvalidated(tables: Set<String>) = Backup.schedule(this@App)
        })
    }
}
