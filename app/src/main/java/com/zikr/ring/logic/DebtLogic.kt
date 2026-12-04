package com.zikr.ring.logic

import com.zikr.ring.data.DebtRow
import java.time.LocalDate

/**
 * Qaza debt rules. Pure, so they are unit-tested.
 * Debt is a ledger: shortfalls add (+), payments subtract (−). Payments always cover the oldest day first.
 */
object DebtLogic {
    /** Never close more than this many days in one go (e.g. after a long time without opening the app). */
    const val MAX_DAYS = 400

    /**
     * Days whose shortfall becomes debt now: the days after [lastClosed], not before [debtStart], before [today].
     */
    fun daysToClose(lastClosed: String?, debtStart: String, today: String): List<String> {
        val start = maxOf(LocalDate.parse(debtStart), lastClosed?.let { LocalDate.parse(it).plusDays(1) } ?: LocalDate.MIN)
        val end = LocalDate.parse(today).minusDays(1)
        val out = mutableListOf<String>()
        var d = start
        while (!d.isAfter(end) && out.size < MAX_DAYS) { out += d.toString(); d = d.plusDays(1) }
        return out
    }

    /** One shortfall row per zikr that did not reach its target on [day]. */
    fun shortfalls(day: String, plan: List<PlanItem>, done: Map<Long, Int>, targets: Map<Long, Int> = emptyMap()): List<DebtRow> =
        plan.mapNotNull { z ->
            val target = targets[z.id] ?: z.target
            val short = target - (done[z.id] ?: 0)
            if (short > 0) DebtRow(zikrId = z.id, zikrName = z.name, day = day, amount = short, kind = "shortfall") else null
        }

    fun total(rows: List<DebtRow>): Int = maxOf(0, rows.sumOf { it.amount })

    /** What is still unpaid of each day that created debt (oldest paid first). */
    fun outstanding(rows: List<DebtRow>): List<Pair<String, Int>> =
        unpaid(rows).mapNotNull { (r, left) -> if (left > 0) r.day to left else null }

    /** Unpaid part of every positive row, by row id (saved rows only). */
    fun leftByRow(rows: List<DebtRow>): Map<Long, Int> = unpaid(rows).associate { (r, left) -> r.id to left }

    /** Positive rows, oldest first, each with its unpaid part (payments cover the oldest day first). */
    private fun unpaid(rows: List<DebtRow>): List<Pair<DebtRow, Int>> {
        var credit = -rows.filter { it.amount < 0 }.sumOf { it.amount }
        return rows.filter { it.amount > 0 }.sortedWith(compareBy({ it.day }, { it.id })).map { r ->
            val paid = minOf(credit, r.amount)
            credit -= paid
            r to r.amount - paid
        }
    }

    /**
     * Spreads [amount] over all zikr debts, oldest unpaid day first (across zikr).
     * Returns zikrId to amount paid. Anything beyond the total debt is not used.
     */
    fun payOldest(amount: Int, rowsByZikr: Map<Long, List<DebtRow>>): Map<Long, Int> {
        val open = rowsByZikr.flatMap { (id, rows) -> outstanding(rows).map { (day, left) -> Triple(day, id, left) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
        val paid = linkedMapOf<Long, Int>()
        var left = amount
        for ((_, id, owe) in open) {
            if (left <= 0) break
            val p = minOf(owe, left)
            paid[id] = (paid[id] ?: 0) + p
            left -= p
        }
        return paid
    }

    /** Row that sets the debt of a zikr to [value]. Null when nothing changes. */
    fun setTo(rows: List<DebtRow>, value: Int, zikrId: Long, zikrName: String, day: String, kind: String = "edit"): DebtRow? {
        val diff = value.coerceAtLeast(0) - total(rows)
        return if (diff == 0) null else DebtRow(zikrId = zikrId, zikrName = zikrName, day = day, amount = diff, kind = kind)
    }

    /** Kinds that create debt for a day (shown as dated rows in the Debt tab). */
    val DATED = setOf("shortfall", "added", "edit")

    /**
     * After a dated row was lowered below what was already paid, the ledger sum would be negative and would
     * silently swallow future debt. Returns a row that brings the sum back to 0, or null.
     */
    fun balance(rows: List<DebtRow>, zikrId: Long, zikrName: String, day: String): DebtRow? {
        val sum = rows.sumOf { it.amount }
        return if (sum >= 0) null else DebtRow(zikrId = zikrId, zikrName = zikrName, day = day, amount = -sum, kind = "edit", note = "payments above the edited debt dropped")
    }
}
