package com.zikr.ring.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    private val sample = BackupData(
        exportedAt = 1_764_700_000_000,
        zikr = listOf(Zikr(1, "Astaghfirullah Lazim", 1000, 0), Zikr(2, "সুবহানাল্লাহ", 33, 1)),
        dayState = DayStateRow(0, "2026-12-03", "1:900,2:3", 0, 903, false, 1, 1000, -1, 1_764_700_000_500, "1", 1, 1_764_700_000, -1),
        zikrDays = listOf(ZikrDay("2026-12-02", 1, "Astaghfirullah Lazim", 900, 1000)),
        debts = listOf(
            DebtRow(7, 1, "Astaghfirullah Lazim", "2026-12-02", 100, "shortfall", 123, null),
            DebtRow(8, 1, "Astaghfirullah Lazim", "2026-12-03", -40, "extra", 456, "x"),
        ),
        prayers = listOf(PrayerDay("2026-12-03", 3, 2, 1, 0, 0, true, 4, null)),
        todoItems = listOf(TodoItem(1, "Tahajjud", 0)),
        todoChecks = listOf(TodoCheck("2026-12-03", 1)),
        duas = listOf(Dua(1, "Surah Al-Mulk", "تَبَارَكَ الَّذِي بِيَدِهِ الْمُلْكُ", "Mahfil \"Friday\"", "", 2, 16, 99)),
        duaChecks = listOf(DuaCheck("2026-12-04", 1)),
        events = listOf(
            CountLog(1, 5, "2026-12-03", "manual_adjust", 903, 1, "Astaghfirullah Lazim", -50, "950 -> 900"),
            CountLog(2, 6, "2026-12-03", "event", null, null, null, 0, null),
        ),
        settings = mapOf("vibrations" to 20, "countExtraToDebt" to true, "debtStart" to "2026-12-01", "lastClosedDay" to null),
    )

    @Test fun jsonRoundTrip() {
        val back = BackupCodec.fromJson(BackupCodec.toJson(sample))
        assertEquals(sample.copy(settings = emptyMap()), back.copy(settings = emptyMap()))
        assertEquals(20, back.settings["vibrations"])
        assertEquals(true, back.settings["countExtraToDebt"])
        assertEquals("2026-12-01", back.settings["debtStart"])
        assertEquals(null, back.settings["lastClosedDay"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtherJson() { BackupCodec.fromJson("{\"a\":1}") }

    @Test fun csvHasHeaderAndQuotes() {
        val csv = BackupCodec.csv(sample.events) { "T$it" }.lines()
        assertEquals("time,hijri_date,day,kind,ring_count,zikr,amount,note", csv[0])
        assertEquals("T5,\"23 Jumada al-Thani 1448\",2026-12-03,manual_adjust,903,\"Astaghfirullah Lazim\",-50,\"950 -> 900\"", csv[1])
        assertTrue(csv[2].startsWith("T6,\"23 Jumada al-Thani 1448\",2026-12-03,event,,"))
    }

    @Test fun csvHasTheDatedDebtRows() {
        val csv = BackupCodec.csv(sample.events, sample.debts) { "T$it" }.lines()
        assertTrue(csv.contains("T123,\"22 Jumada al-Thani 1448\",2026-12-02,debt_shortfall,,\"Astaghfirullah Lazim\",100,\"\""))
        assertTrue(csv.contains("T456,\"23 Jumada al-Thani 1448\",2026-12-03,debt_extra,,\"Astaghfirullah Lazim\",-40,\"x\""))
    }

    @Test fun jsonKeepsDebtRowsAndEvents() {
        val back = BackupCodec.fromJson(BackupCodec.toJson(sample))
        assertEquals(sample.debts, back.debts)
        assertEquals(sample.events, back.events)
        assertEquals("1", back.dayState!!.vibrated)
    }
}
