package com.zikr.ring.logic

import com.zikr.ring.data.DebtRow
import com.zikr.ring.data.PrayerDay
import com.zikr.ring.data.PrayerStatus
import com.zikr.ring.data.TodoCheck
import com.zikr.ring.data.ZikrDay
import java.time.LocalDate

/** Numbers for the Analysis tab. Pure, so they are unit-tested. */
object Stats {
    /** The days of a range ending [today]. [range] null = all, starting at [firstDay]. Never before [firstDay]. */
    fun days(today: LocalDate, range: Int?, firstDay: LocalDate): List<LocalDate> {
        val start = if (range == null) firstDay else maxOf(firstDay, today.minusDays(range - 1L))
        return generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    }

    data class PrayerStats(val days: Int, val prayedPct: Int, val jamaatPct: Int, val mosquePct: Int, val missed: Int)

    fun prayers(byDay: Map<String, PrayerDay>, days: List<LocalDate>): PrayerStats {
        val all = days.flatMap { d -> byDay[d.toString()]?.statuses() ?: List(5) { PrayerStatus.None } }
        if (all.isEmpty()) return PrayerStats(0, 0, 0, 0, 0)
        fun pct(n: Int) = n * 100 / all.size
        return PrayerStats(
            days.size,
            pct(all.count { it != PrayerStatus.None }),
            pct(all.count { it == PrayerStatus.Jamaat || it == PrayerStatus.Mosque }),
            pct(all.count { it == PrayerStatus.Mosque }),
            all.count { it == PrayerStatus.None },
        )
    }

    data class Streak(val current: Int, val best: Int)

    /** Today still in progress: the current streak counts today only when it is already done. */
    fun streak(days: List<LocalDate>, ok: (LocalDate) -> Boolean): Streak {
        var best = 0; var run = 0
        for (d in days) { run = if (ok(d)) run + 1 else 0; best = maxOf(best, run) }
        var cur = 0
        val rev = days.asReversed()
        for ((i, d) in rev.withIndex()) {
            if (ok(d)) cur++ else if (i == 0) continue else break
        }
        return Streak(cur, best)
    }

    fun allFive(byDay: Map<String, PrayerDay>) = { d: LocalDate -> (byDay[d.toString()]?.prayedCount ?: 0) == 5 }
    fun quranRead(byDay: Map<String, PrayerDay>) = { d: LocalDate -> byDay[d.toString()]?.quran == true }

    data class ZikrSeries(val zikrId: Long, val name: String, val target: Int, val values: List<Int>, val average: Int, val best: Pair<LocalDate, Int>?)

    fun zikr(rows: List<ZikrDay>, days: List<LocalDate>, plan: List<PlanItem>): List<ZikrSeries> {
        val map = rows.associateBy { it.day to it.zikrId }
        return plan.map { z ->
            val values = days.map { d -> map[d.toString() to z.id]?.done ?: 0 }
            val best = values.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let { days[it.index] to it.value }
            ZikrSeries(z.id, z.name, z.target, values, if (values.isEmpty()) 0 else values.sum() / values.size, best)
        }
    }

    /** Total debt (all zikr) at the end of each day. */
    fun debtTrend(debts: List<DebtRow>, days: List<LocalDate>): List<Int> {
        val byDay = debts.groupBy { it.day }.mapValues { e -> e.value.sumOf { it.amount } }
        val before = debts.filter { days.isNotEmpty() && it.day < days.first().toString() }.sumOf { it.amount }
        var total = before
        return days.map { d -> total += byDay[d.toString()] ?: 0; maxOf(0, total) }
    }

    /**
     * Worship completion of a day, 0..1: average of prayers (x/5), Quran, zikr (each capped at its target)
     * and the to-do list (when there are items).
     */
    fun dayScore(
        d: LocalDate, prayers: Map<String, PrayerDay>, zikrRows: Map<String, List<ZikrDay>>,
        checks: Map<String, List<TodoCheck>>, todoCount: Int,
    ): Float {
        val k = d.toString()
        val p = prayers[k]
        val parts = mutableListOf((p?.prayedCount ?: 0) / 5f, if (p?.quran == true) 1f else 0f)
        zikrRows[k]?.takeIf { it.isNotEmpty() }?.let { rows ->
            parts += rows.map { if (it.target > 0) minOf(1f, it.done.toFloat() / it.target) else 1f }.average().toFloat()
        } ?: run { parts += 0f }
        if (todoCount > 0) parts += minOf(1f, (checks[k]?.size ?: 0).toFloat() / todoCount)
        return parts.average().toFloat()
    }
}
