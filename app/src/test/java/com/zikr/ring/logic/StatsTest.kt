package com.zikr.ring.logic

import com.zikr.ring.data.DebtRow
import com.zikr.ring.data.PrayerDay
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StatsTest {
    private val today = LocalDate.parse("2026-12-10")

    @Test fun rangeNeverStartsBeforeFirstDay() {
        assertEquals(7, Stats.days(today, 7, LocalDate.parse("2026-01-01")).size)
        assertEquals(3, Stats.days(today, 30, LocalDate.parse("2026-12-08")).size)
        assertEquals(10, Stats.days(today, null, LocalDate.parse("2026-12-01")).size)
    }

    @Test fun streakIgnoresUnfinishedToday() {
        val days = Stats.days(today, null, LocalDate.parse("2026-12-01"))
        val ok = setOf(1, 2, 3, 4, 6, 7, 8, 9).map { LocalDate.parse("2026-12-0$it") }.toSet()
        assertEquals(Stats.Streak(4, 4), Stats.streak(days) { it in ok }) // 6..9, today still open
        assertEquals(Stats.Streak(0, 4), Stats.streak(days) { it in ok - LocalDate.parse("2026-12-09") })
    }

    @Test fun prayerPercentages() {
        val d = LocalDate.parse("2026-12-10")
        val p = mapOf(d.toString() to PrayerDay(d.toString(), 3, 2, 1, 0, 0))
        assertEquals(Stats.PrayerStats(1, 60, 40, 20, 2), Stats.prayers(p, listOf(d)))
    }

    @Test fun debtTrendIsCumulative() {
        val days = Stats.days(today, 3, LocalDate.parse("2026-01-01"))
        val rows = listOf(
            DebtRow(zikrId = 1, zikrName = "a", day = "2026-12-01", amount = 100, kind = "shortfall"),
            DebtRow(zikrId = 1, zikrName = "a", day = "2026-12-09", amount = 50, kind = "shortfall"),
            DebtRow(zikrId = 1, zikrName = "a", day = "2026-12-10", amount = -120, kind = "extra"),
        )
        assertEquals(listOf(100, 150, 30), Stats.debtTrend(rows, days))
    }
}
