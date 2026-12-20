package com.zikr.ring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zikr.ring.App
import com.zikr.ring.logic.DHAKA
import com.zikr.ring.logic.Hijri
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The saved Hijri adjustment, as Compose state so every Hijri label updates at once. */
object HijriState {
    var offset by mutableIntStateOf(0)
    fun load(app: App) { offset = app.prefs.hijriOffset }
    fun set(app: App, v: Int) { app.prefs.hijriOffset = v; offset = v.coerceIn(-2, 2) }
}

fun hijri(d: LocalDate) = Hijri.of(d, HijriState.offset)
fun hijriShort(iso: String) = Hijri.short(iso, HijriState.offset)
fun hijriLabel(iso: String) = Hijri.of(iso, HijriState.offset)?.label() ?: iso

private val gregFmt = DateTimeFormatter.ofPattern("EEE, d MMM yyyy")
fun gregorian(d: LocalDate): String = d.format(gregFmt)

/** "11 Rajab 1448" large, the Gregorian date small under it. */
@Composable
fun HijriDate(d: LocalDate, modifier: Modifier = Modifier, center: Boolean = false, suffix: String = "") {
    Column(modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Text(hijri(d).label() + " AH" + suffix, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Text(gregorian(d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Settings: Hijri date adjustment (−2..+2) and "Today is …" buttons for the local moon sighting. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HijriSetting(app: App) {
    val today = LocalDate.now(DHAKA)
    val off = HijriState.offset
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Today is ${Hijri.of(today, off).label()} AH", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = off > -2, onClick = { HijriState.set(app, off - 1) }) { Text("−1 day") }
            Text(if (off == 0) "No adjustment" else "%+d day%s".format(off, if (kotlin.math.abs(off) == 1) "" else "s"))
            OutlinedButton(enabled = off < 2, onClick = { HijriState.set(app, off + 1) }) { Text("+1 day") }
        }
        Text("Moon sighting differs? Tap what today is where you live:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (-2..2).filter { it != off }.map { it to Hijri.of(today, it) }
                // the first of a month first: "Today is 1 Rajab"
                .sortedBy { if (it.second.day == 1) 0 else 1 }
                .forEach { (o, h) ->
                    FilledTonalButton(onClick = { HijriState.set(app, o) }) { Text("Today is ${h.short()}") }
                }
        }
    }
}
