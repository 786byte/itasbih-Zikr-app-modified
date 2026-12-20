package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HijriTest {
    @Test fun knownDates() {
        // 1 Ramadan 1446 = 1 March 2025 (Umm al-Qura)
        assertEquals(Hijri.HDate(1446, 9, 1), Hijri.of(LocalDate.of(2025, 3, 1)))
        assertEquals("Ramadan", Hijri.of(LocalDate.of(2025, 3, 1)).monthName)
        // 1 Muharram 1446 = 7 July 2024
        assertEquals(Hijri.HDate(1446, 1, 1), Hijri.of(LocalDate.of(2024, 7, 7)))
    }

    @Test fun offsetShiftsTheDay() {
        val d = LocalDate.of(2025, 3, 1)
        assertEquals(Hijri.of(d.minusDays(1)), Hijri.of(d, -1))
        assertEquals(1446 to 8, Hijri.of(d, -1).let { it.year to it.month }) // the day before 1 Ramadan is in Shaban
        assertEquals(Hijri.of(d.plusDays(2)), Hijri.of(d, 2))
    }

    @Test fun monthDaysAreContiguousAndComplete() {
        val m = Hijri.HMonth(1446, 9)
        val days = Hijri.days(m)
        assertTrue(days.size in 29..30)
        assertEquals(1, Hijri.of(days.first()).day)
        assertEquals(days.size, Hijri.of(days.last()).day)
        days.zipWithNext().forEach { (a, b) -> assertEquals(a.plusDays(1), b) }
        assertEquals(Hijri.HMonth(1447, 1), Hijri.HMonth(1446, 12).plus(1))
        assertEquals(Hijri.HMonth(1445, 12), Hijri.HMonth(1446, 1).plus(-1))
    }

    @Test fun tabularIsWithinTwoDays() {
        var g = LocalDate.of(2024, 1, 1)
        repeat(800) {
            val a = Hijri.of(g); val t = Hijri.tabular(g)
            val diff = (a.year * 354 + (a.month - 1) * 29.5 + a.day) - (t.year * 354 + (t.month - 1) * 29.5 + t.day)
            assertTrue("$g $a $t", kotlin.math.abs(diff) <= 2.5)
            g = g.plusDays(1)
        }
    }
}
