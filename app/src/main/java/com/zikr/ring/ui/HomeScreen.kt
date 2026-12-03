package com.zikr.ring.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.ble.ConnState
import com.zikr.ring.logic.ZikrLogic

@Composable
fun HomeScreen(app: App, modifier: Modifier, requestBt: (() -> Unit)?, openPlan: () -> Unit) {
    val home by app.engine.home.collectAsStateWithLifecycle()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    val battery by app.conn.battery.collectAsStateWithLifecycle()
    val plan = home.plan
    val day = home.day
    val active = ZikrLogic.activeIndex(plan, day)
    val cs = MaterialTheme.colorScheme

    Box(modifier.background(Brush.verticalGradient(0f to cs.primaryContainer.copy(alpha = 0.55f), 0.45f to cs.background))) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
            ScreenHeader("Zikr Ring", "Today · ${day.date}") { StatusPill(conn, battery) }

            if (requestBt != null) SectionCard("Bluetooth permission needed", "Today, Debt and Analysis work without it. The ring needs it.") {
                Button(onClick = requestBt) { Text("Allow Bluetooth") }
                Text("If Android does not ask again, allow it in system Settings > Apps > Zikr Ring.", style = MaterialTheme.typography.bodySmall)
            }
            if (conn == ConnState.Ready && !home.synced) {
                Pill("Tap the ring once to sync its count", dot = Palette.Warn, modifier = Modifier.align(Alignment.CenterHorizontally))
            }

            // Hero: the zikr I am on now
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    plan.isEmpty() -> {
                        ProgressRing(0f, 260.dp) { Text("Add a zikr\nin Plan", textAlign = TextAlign.Center) }
                    }
                    active == -1 -> {
                        Text("All done for today", style = MaterialTheme.typography.titleLarge, color = cs.secondary)
                        Text("Alhamdulillah", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        ProgressRing(1f, 260.dp, done = true) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${plan.sumOf { it.target }}", style = CountStyle, color = cs.secondary)
                                Text(if (day.extra > 0) "+${day.extra} extra" else "total", color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    else -> {
                        val z = plan[active]
                        val c = day.countOf(z.id)
                        Text("ZIKR ${active + 1} OF ${plan.size}", style = MaterialTheme.typography.labelSmall, color = cs.primary)
                        Text(z.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        Spacer(Modifier.height(12.dp))
                        ProgressRing(c.toFloat() / z.target, 260.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$c", style = CountStyle, color = cs.primary)
                                Text("of ${z.target}", style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("${z.target - c} to go", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("TODAY'S PLAN", style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = openPlan) { Text("Edit plan") }
            }
            plan.forEachIndexed { i, z ->
                val c = day.countOf(z.id)
                val done = c >= z.target
                val isActive = i == active
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = if (isActive) cs.primaryContainer.copy(alpha = 0.45f).compositeOver(cs.surface) else cs.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isActive) 2.dp else 0.dp),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        StepBadge(i + 1, isActive, done)
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(z.name, Modifier.weight(1f), fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal)
                                Text("$c / ${z.target}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(8.dp))
                            Bar(if (z.target > 0) c.toFloat() / z.target else 1f, if (done) cs.secondary else cs.primary)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                Text(
                    "Resets at midnight (Asia/Dhaka) · Zikr Ring $APP_VERSION",
                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
