package com.zikr.ring

import android.app.Application
import com.zikr.ring.ble.RingConnection
import com.zikr.ring.data.AppDb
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
    val engine by lazy { ZikrEngine(db, prefs, conn, log, scope, debts) }
}
