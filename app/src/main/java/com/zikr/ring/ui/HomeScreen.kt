package com.zikr.ring.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.ble.ConnState
import com.zikr.ring.logic.ZikrLogic

@Composable
fun HomeScreen(app: App, modifier: Modifier) {
    val home by app.engine.home.collectAsStateWithLifecycle()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    val battery by app.conn.battery.collectAsStateWithLifecycle()
    val plan = home.plan
    val day = home.day
    val active = ZikrLogic.activeIndex(plan, day)

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = {}, label = { Text(conn.label) })
            battery?.let { AssistChip(onClick = {}, label = { Text("Battery $it%") }) }
        }
        if (conn == ConnState.Ready && !home.synced) {
            Text("Tap the ring once to sync its count", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(24.dp))
        when {
            plan.isEmpty() -> Text("Add a zikr in Plan.")
            active == -1 -> {
                Text("All done for today", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                if (day.extra > 0) Text("+${day.extra} extra")
            }
            else -> {
                val z = plan[active]
                Text(z.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text("${day.countOf(z.id)}", fontSize = 96.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("${day.countOf(z.id)} / ${z.target}", style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(24.dp))
        plan.forEachIndexed { i, z ->
            val c = day.countOf(z.id)
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${i + 1}. ${z.name}", fontWeight = if (i == active) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        Text("$c / ${z.target}${if (c >= z.target) " ✓" else ""}")
                    }
                    LinearProgressIndicator(
                        progress = { if (z.target > 0) c.toFloat() / z.target else 1f },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
        Text("Day: ${day.date} (resets at midnight, Asia/Dhaka)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
    }
}
