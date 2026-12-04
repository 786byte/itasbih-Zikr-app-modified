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
        val old = DebtLogic.total(w.debtsOf(zikrId))
        DebtLogic.setTo(w.debtsOf(zikrId), value, zikrId, name, today())?.let { r -> write(listOf(r)) { "total debt $old -> ${value.coerceAtLeast(0)}" } }
    }

    /** "Clear debt": the zikr's debt becomes 0. */
    suspend fun forgive(zikrId: Long, name: String) = lock.withLock {
        val old = DebtLogic.total(w.debtsOf(zikrId))
        DebtLogic.setTo(w.debtsOf(zikrId), 0, zikrId, name, today(), kind = "forgive")?.let { r -> write(listOf(r)) { "debt cleared $old -> 0" } }
    }

    /** "Add debt" for a chosen day. */
    suspend fun add(zikrId: Long, name: String, day: String, amount: Int) = lock.withLock {
        if (amount <= 0) return@withLock
        write(listOf(DebtRow(zikrId = zikrId, zikrName = name, day = day, amount = amount, kind = "added"))) { "debt added for $day: 0 -> $amount" }
    }

    /** Change the number of one dated row (0 = delete; the row stays so the day is not closed again). */
    suspend fun editRow(row: DebtRow, amount: Int) = lock.withLock {
        val new = amount.coerceAtLeast(0)
        if (new == row.amount) return@withLock
        val note = "debt of ${row.day} ${row.amount} -> $new${if (new == 0) " (deleted)" else ""}"
        w.setDebtAmount(row.id, new, note)
        event(row.zikrId, row.zikrName, new - row.amount, note)
        log.add("Debt row edited: ${row.zikrName} $note")
        DebtLogic.balance(w.debtsOf(row.zikrId), row.zikrId, row.zikrName, today())?.let { b -> write(listOf(b)) { b.note!! } }
    }

    private suspend fun event(zikrId: Long, name: String, amount: Int, note: String) =
        db.dao().log(listOf(CountLog(time = System.currentTimeMillis(), day = today(), kind = "debt", zikrId = zikrId, zikrName = name, amount = amount, note = note)))
}
