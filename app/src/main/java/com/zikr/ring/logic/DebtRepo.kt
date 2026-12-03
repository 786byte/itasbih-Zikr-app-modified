package com.zikr.ring.logic

import com.zikr.ring.data.AppDb
import com.zikr.ring.data.CountLog
import com.zikr.ring.data.DebtRow
import com.zikr.ring.data.Prefs
import com.zikr.ring.data.RingLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** All debt changes go through here; each one is also written to the count log as a "debt" event. */
class DebtRepo(private val db: AppDb, private val prefs: Prefs, private val log: RingLog) {
    private val w = db.worship()
    private val lock = Mutex()

    private suspend fun write(rows: List<DebtRow>, note: (DebtRow) -> String) {
        if (rows.isEmpty()) return
        w.insertDebt(rows)
        db.dao().log(rows.map {
            CountLog(time = it.time, day = today(), kind = "debt", zikrId = it.zikrId, zikrName = it.zikrName, amount = it.amount, note = note(it))
        })
        rows.forEach { log.add("Debt ${it.kind}: ${it.zikrName} ${if (it.amount > 0) "+" else ""}${it.amount} (${it.day})") }
    }

    /** End of day: every closed day's shortfall becomes its own debt row. [plan] = current zikr list. */
    suspend fun closeDays(plan: List<PlanItem>, today: String = today()) = lock.withLock {
        val start = prefs.debtStart ?: today
        val days = DebtLogic.daysToClose(prefs.lastClosedDay, start, today)
        val alreadyClosed = w.debts().filter { it.kind == "shortfall" }.map { it.day }.toSet()
        for (d in days) {
            if (d in alreadyClosed) continue
            val snap = w.zikrDays(d)
            val rows = DebtLogic.shortfalls(d, plan, snap.associate { it.zikrId to it.done }, snap.associate { it.zikrId to it.target })
            write(rows) { "shortfall of $d" }
        }
        val last = java.time.LocalDate.parse(today).minusDays(1).toString()
        if (prefs.lastClosedDay == null || prefs.lastClosedDay!! < last) prefs.lastClosedDay = last
    }

    /** Debt start date changed: days from the new start that were never closed are closed now. */
    suspend fun changeStart(plan: List<PlanItem>, newStart: String) {
        prefs.debtStart = newStart
        val before = java.time.LocalDate.parse(newStart).minusDays(1).toString()
        if (prefs.lastClosedDay == null || before < prefs.lastClosedDay!!) prefs.lastClosedDay = before
        log.add("Debt start date set to $newStart")
        db.dao().log(listOf(CountLog(time = System.currentTimeMillis(), day = today(), kind = "debt", note = "debt start date set to $newStart")))
        closeDays(plan)
    }

    suspend fun totals(): Map<Long, Int> = w.debts().groupBy { it.zikrId }.mapValues { DebtLogic.total(it.value) }

    /** Extra ring counts after all targets: pay the oldest debt first. Returns what was used. */
    suspend fun payExtra(amount: Int): Int = lock.withLock {
        if (amount <= 0) return@withLock 0
        val byZikr = w.debts().groupBy { it.zikrId }
        val names = byZikr.mapValues { it.value.last().zikrName }
        val paid = DebtLogic.payOldest(amount, byZikr)
        write(paid.map { (id, a) -> DebtRow(zikrId = id, zikrName = names[id] ?: "?", day = today(), amount = -a, kind = "extra") }) { "extra ring counts" }
        paid.values.sum()
    }

    /** Manual payment or pay-debt mode. Capped at the zikr's debt. Returns what was used. */
    suspend fun pay(zikrId: Long, name: String, amount: Int, kind: String = "payment"): Int = lock.withLock {
        val owe = DebtLogic.total(w.debtsOf(zikrId))
        val p = minOf(owe, amount)
        if (p > 0) write(listOf(DebtRow(zikrId = zikrId, zikrName = name, day = today(), amount = -p, kind = kind))) { kind }
        p
    }

    suspend fun setTo(zikrId: Long, name: String, value: Int) = lock.withLock {
        DebtLogic.setTo(w.debtsOf(zikrId), value, zikrId, name, today())?.let { r -> write(listOf(r)) { "debt set to $value" } }
    }

    suspend fun forgive(zikrId: Long, name: String) = lock.withLock {
        DebtLogic.setTo(w.debtsOf(zikrId), 0, zikrId, name, today(), kind = "forgive")?.let { r -> write(listOf(r)) { "debt forgiven" } }
    }
}
