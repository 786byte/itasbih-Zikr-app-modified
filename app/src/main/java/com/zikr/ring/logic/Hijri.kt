package com.zikr.ring.logic

import java.time.LocalDate
import java.time.chrono.HijrahChronology
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/**
 * Hijri (Islamic) dates, offline. Uses java.time's HijrahChronology (Umm al-Qura); if that is not available on
 * the phone, the standard arithmetic (tabular) calendar. [offset] (−2..+2 days) follows the local moon sighting.
 * Days still change at local midnight (Asia/Dhaka); only labels and grouping are Hijri.
 */
object Hijri {
    val MONTHS = listOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Ula", "Jumada al-Thani",
        "Rajab", "Shaban", "Ramadan", "Shawwal", "Dhul Qadah", "Dhul Hijjah",
    )

    data class HDate(val year: Int, val month: Int, val day: Int) {
        val monthName get() = MONTHS[month - 1]
        val ym get() = HMonth(year, month)
        /** "12 Rajab 1448" */
        fun label() = "$day $monthName $year"
        /** "12 Rajab" */
        fun short() = "$day $monthName"
    }

    data class HMonth(val year: Int, val month: Int) : Comparable<HMonth> {
        val name get() = MONTHS[month - 1]
        fun label() = "$name $year"
        fun plus(n: Int): HMonth { val i = year * 12 + (month - 1) + n; return HMonth(Math.floorDiv(i, 12), Math.floorMod(i, 12) + 1) }
        override fun compareTo(other: HMonth) = compareValuesBy(this, other, { it.year }, { it.month })
    }

    fun of(g: LocalDate, offset: Int = 0): HDate {
        val d = g.plusDays(offset.toLong())
        return runCatching {
            val h = HijrahChronology.INSTANCE.date(d) as HijrahDate
            HDate(h.get(ChronoField.YEAR_OF_ERA), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
        }.getOrElse { tabular(d) }
    }

    fun of(iso: String, offset: Int = 0): HDate? = runCatching { of(LocalDate.parse(iso), offset) }.getOrNull()

    /** "12 Rajab" for an ISO day string, or the string itself. */
    fun short(iso: String, offset: Int = 0) = of(iso, offset)?.short() ?: iso

    /** The Gregorian days of Hijri month [m], in order. */
    fun days(m: HMonth, offset: Int = 0): List<LocalDate> {
        // a Hijri month starts 0..~11 days earlier each Gregorian year: walk from an estimate
        var g = estimate(m)
        while (of(g, offset).ym >= m) g = g.minusDays(1)
        while (of(g, offset).ym < m) g = g.plusDays(1)
        val out = mutableListOf<LocalDate>()
        while (of(g, offset).ym == m) { out += g; g = g.plusDays(1) }
        return out
    }

    private fun estimate(m: HMonth): LocalDate {
        // 1 Muharram 1446 ≈ 2024-07-07; a Hijri month ≈ 29.53 days
        val months = (m.year - 1446) * 12 + (m.month - 1)
        return LocalDate.of(2024, 7, 7).plusDays((months * 29.530588).toLong())
    }

    /** Arithmetic Islamic calendar (civil epoch), used only when HijrahChronology fails. */
    fun tabular(g: LocalDate): HDate {
        val jd = g.toEpochDay() + 2440588
        var l = jd - 1948440 + 10632
        val n = (l - 1) / 10631
        l = l - 10631 * n + 354
        val j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238)
        l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29
        val m = (24 * l) / 709
        val d = l - (709 * m) / 24
        val y = 30 * n + j - 30
        return HDate(y.toInt(), m.toInt(), d.toInt())
    }
}
