package com.zikr.ring.logic

import com.zikr.ring.data.Dua
import com.zikr.ring.data.PrayerDay
import com.zikr.ring.data.PrayerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ChecklistTest {
    private val friday = LocalDate.parse("2026-12-04")

    @Test fun weeklyDuaDueOnlyOnItsDay() {
        val mulk = Dua(title = "Surah Al-Mulk", schedule = 2, days = Checklist.bit(DayOfWeek.FRIDAY))
        assertTrue(Checklist.isDue(mulk, friday))
        assertFalse(Checklist.isDue(mulk, friday.plusDays(1)))
        assertEquals("Every Fri", Checklist.scheduleLabel(mulk))
        assertFalse(Checklist.isDue(mulk.copy(schedule = 0), friday))
        assertTrue(Checklist.isDue(mulk.copy(schedule = 1), friday.plusDays(3)))
    }

    @Test fun progressCountsEverything() {
        val p = PrayerDay("2026-12-04").with(0, PrayerStatus.Mosque).with(1, PrayerStatus.Alone).copy(quran = true)
        val pr = Checklist.progress(p, listOf(1, 2), setOf(2), listOf(9), emptySet())
        assertEquals(Checklist.Progress(2 + 1 + 1 + 0, 5 + 1 + 2 + 1), pr)
        assertFalse(pr.complete)
        val full = PrayerDay("d", 1, 2, 3, 1, 1, quran = true)
        assertTrue(Checklist.progress(full, listOf(1), setOf(1), listOf(9), setOf(9)).complete)
    }
}
