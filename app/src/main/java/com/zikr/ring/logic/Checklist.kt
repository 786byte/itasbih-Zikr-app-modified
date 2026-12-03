package com.zikr.ring.logic

import com.zikr.ring.data.Dua
import com.zikr.ring.data.PrayerDay
import java.time.DayOfWeek
import java.time.LocalDate

/** Today-checklist rules. Pure, so they are unit-tested. */
object Checklist {
    /** Weekday order shown in the app (the week starts on Saturday in Bangladesh). */
    val WEEK = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    fun bit(d: DayOfWeek) = 1 shl (d.value - 1)

    fun isDue(dua: Dua, date: LocalDate): Boolean = when (dua.schedule) {
        1 -> true
        2 -> dua.days and bit(date.dayOfWeek) != 0
        else -> false
    }

    fun scheduleLabel(dua: Dua): String = when (dua.schedule) {
        1 -> "Every day"
        2 -> if (dua.days == 0) "Weekly (no day chosen)" else "Every " + WEEK.filter { dua.days and bit(it) != 0 }
            .joinToString(", ") { it.name.lowercase().replaceFirstChar(Char::uppercase).take(3) }
        else -> "Saved"
    }

    data class Progress(val done: Int, val total: Int) {
        val complete get() = total > 0 && done >= total
    }

    /** 5 prayers + Quran + each to-do + each dua due that day. */
    fun progress(p: PrayerDay?, todoIds: List<Long>, checkedTodos: Set<Long>, dueDuas: List<Long>, readDuas: Set<Long>): Progress {
        val prayed = p?.prayedCount ?: 0
        val quran = if (p?.quran == true) 1 else 0
        val todos = todoIds.count { it in checkedTodos }
        val duas = dueDuas.count { it in readDuas }
        return Progress(prayed + quran + todos + duas, 5 + 1 + todoIds.size + dueDuas.size)
    }
}
