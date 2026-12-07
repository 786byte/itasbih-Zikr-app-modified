package com.zikr.ring

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.zikr.ring.service.Notices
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.zikr.ring.widget.ZikrWidgets

/** Holds the single instances shared by the service and the UI. */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { AppDb.create(this) }
    val prefs by lazy { Prefs(this) }
    val log by lazy { RingLog(this) }
    val conn by lazy { RingConnection(this, log, scope) }
    val debts by lazy { DebtRepo(db, prefs, log) }
    val engine by lazy {
        ZikrEngine(db, prefs, conn, log, scope, debts).also {
            it.onNewDay = { Backup.now(this) }
            it.onCatchUp = { text -> if (visible == 0) Notices.catchUp(this, text) }
        }
    }

    /** Started activities; 0 = the app is in the background. */
    @Volatile private var visible = 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { visible++ }
            override fun onActivityStopped(a: Activity) { visible = maxOf(0, visible - 1) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        // Any change in the database -> backup (WorkManager, at most once per minute).
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(
            arrayOf("zikr", "day_state", "count_log", "prayer_day", "todo_item", "todo_check", "dua", "dua_check", "zikr_day", "debt")
        ) {
            override fun onInvalidated(tables: Set<String>) = Backup.schedule(this@App)
        })
        // Widgets: redraw when what they show changes (a ring count, a quick add, a new day, the battery).
        scope.launch {
            engine.home.map { h -> Triple(h.day.counts, h.day.date, h.plan) to h.day.undo.isEmpty() }.distinctUntilChanged()
                .collectLatest { delay(300); runCatching { ZikrWidgets.updateAll(this@App) } }
        }
        scope.launch {
            conn.battery.collectLatest { b -> if (b != null && b != prefs.lastBattery) { prefs.lastBattery = b; runCatching { ZikrWidgets.updateAll(this@App) } } }
        }
    }
}
