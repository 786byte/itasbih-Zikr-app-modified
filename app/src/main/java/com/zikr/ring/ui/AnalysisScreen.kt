package com.zikr.ring.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.logic.Hijri
import com.zikr.ring.logic.DHAKA
import com.zikr.ring.logic.Stats
import java.time.LocalDate

private val RANGES = listOf("7 days" to 7, "30 days" to 30, "90 days" to 90, "All" to null)

@Composable
fun AnalysisScreen(app: App, modifier: Modifier) {
    val w = app.db.worship()
    val prayersList by w.allPrayersFlow().collectAsStateWithLifecycle(emptyList())
    val zikrRows by w.allZikrDaysFlow().collectAsStateWithLifecycle(emptyList())
    val debts by w.debtFlow().collectAsStateWithLifecycle(emptyList())
    val checks by w.allTodoChecksFlow().collectAsStateWithLifecycle(emptyList())
    val todos by w.todosFlow().collectAsStateWithLifecycle(emptyList())
    val home by app.engine.home.collectAsStateWithLifecycle()
    var rangeIdx by rememberSaveable { mutableStateOf(0) }
    val thisMonth = hijri(LocalDate.now(DHAKA)).ym
    var month by remember(thisMonth) { mutableStateOf(thisMonth) }
    val cs = MaterialTheme.colorScheme

    val today = LocalDate.now(DHAKA)
    val prayers = prayersList.associateBy { it.day }
    val firstDay = (prayersList.map { it.day } + zikrRows.map { it.day }).minOrNull()?.let(LocalDate::parse) ?: today
    val days = Stats.days(today, RANGES[rangeIdx].second, firstDay)
    val zikrByDay = zikrRows.groupBy { it.day }
    val checksByDay = checks.groupBy { it.day }

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Analysis", "Since ${hijri(firstDay).short()} · everything stays on this phone")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RANGES.forEachIndexed { i, (label, _) -> StatusChip(label, cs.primary, rangeIdx == i, Modifier.weight(1f)) { rangeIdx = i } }
        }

        // Prayer
        val week = Stats.prayers(prayers, Stats.days(today, 7, firstDay))
        val monthDays = Hijri.days(thisMonth, HijriState.offset).filter { !it.isAfter(today) && !it.isBefore(firstDay) }
        val mon = Stats.prayers(prayers, monthDays)
        val streak = Stats.streak(Stats.days(today, null, firstDay), Stats.allFive(prayers))
        SectionCard("Prayer") {
            Row(Modifier.fillMaxWidth()) {
                Text("", Modifier.weight(1.3f))
                Text("Last 7 days", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
                Text(thisMonth.name, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
            }
            listOf(
                Triple("Prayed", "${week.prayedPct}%", "${mon.prayedPct}%"),
                Triple("Jamaat (any)", "${week.jamaatPct}%", "${mon.jamaatPct}%"),
                Triple("Jamaat in mosque", "${week.mosquePct}%", "${mon.mosquePct}%"),
                Triple("Missed", "${week.missed}", "${mon.missed}"),
            ).forEach { (l, a, b) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(l, Modifier.weight(1.3f))
                    Text(a, Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold)
                    Text(b, Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider()
            Row { Metric("${streak.current} days", "All 5 prayed: current streak", Modifier.weight(1f), cs.primary); Metric("${streak.best} days", "Best streak", Modifier.weight(1f)) }
            Text("Prayers per day (${RANGES[rangeIdx].first.lowercase()})", style = MaterialTheme.typography.labelMedium)
            BarChart(days.map { prayers[it.toString()]?.prayedCount ?: 0 }, 5, cs.primary.copy(alpha = 0.55f), cs.primary, height = 80)
        }

        // Quran
        val quranMonth = monthDays.count { prayers[it.toString()]?.quran == true }
        val qStreak = Stats.streak(Stats.days(today, null, firstDay), Stats.quranRead(prayers))
        val pages = days.sumOf { prayers[it.toString()]?.quranPages ?: 0 }
        val minutes = days.sumOf { prayers[it.toString()]?.quranMinutes ?: 0 }
        SectionCard("Quran") {
            Row {
                Metric("$quranMonth", "Days read in ${thisMonth.name}", Modifier.weight(1f), cs.primary)
                Metric("${qStreak.current}", "Current streak", Modifier.weight(1f))
                Metric("$pages", "Pages (${RANGES[rangeIdx].first.lowercase()})", Modifier.weight(1f))
            }
            if (minutes > 0) Text("$minutes minutes read in this range", style = MaterialTheme.typography.bodySmall)
        }

        // Zikr
        Stats.zikr(zikrRows, days, home.plan).forEach { z ->
            SectionCard(z.name, "Daily count, target ${z.target}") {
                BarChart(z.values, z.target, cs.secondary.copy(alpha = 0.6f), cs.primary)
                Row {
                    Metric("${z.average}", "Average per day", Modifier.weight(1f))
                    Metric(z.best?.second?.toString() ?: "–", z.best?.let { "Best day (${hijri(it.first).short()})" } ?: "Best day", Modifier.weight(1f))
                    Metric("${z.values.count { it >= z.target }}/${z.values.size}", "Days complete", Modifier.weight(1f))
                }
                val perMonth = zikrRows.filter { it.zikrId == z.zikrId }.groupBy { hijri(LocalDate.parse(it.day)).ym }
                    .mapValues { e -> e.value.sumOf { it.done } }.toSortedMap(compareByDescending { it })
                if (perMonth.isNotEmpty()) {
                    Text("By Hijri month", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    perMonth.entries.take(4).forEach { (m, n) ->
                        Row(Modifier.fillMaxWidth()) { Text(m.label(), Modifier.weight(1f)); Text("$n", fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }

        val trend = Stats.debtTrend(debts, days)
        SectionCard("Total debt trend", "All zikr, end of each day") {
            if (trend.all { it == 0 }) Text("No debt in this range.", color = cs.onSurfaceVariant)
            else {
                LineChart(trend, Palette.Warn)
                Row { Metric("${trend.last()}", "Now", Modifier.weight(1f), Palette.Warn); Metric("${trend.max()}", "Highest", Modifier.weight(1f)) }
            }
        }

        SectionCard("Worship calendar", "Prayers, Quran, zikr and to-do together") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.plus(-1) }) { Icon(Icons.Filled.KeyboardArrowLeft, "Previous month") }
                Text(month.label(), Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { month = month.plus(1) }, enabled = month < thisMonth) { Icon(Icons.Filled.KeyboardArrowRight, "Next month") }
            }
            HeatCalendar(Hijri.days(month, HijriState.offset), today, { hijri(it).day }) { d ->
                if (d.isBefore(firstDay)) null else Stats.dayScore(d, prayers, zikrByDay, checksByDay, todos.size)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Less", style = MaterialTheme.typography.labelSmall)
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { s ->
                    Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(lerp(cs.surfaceVariant, cs.primary, s)))
                }
                Text("More", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
