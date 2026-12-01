package com.zikr.ring.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App

/** Per-day totals from the local count log (includes counts synced after the phone was away). */
@Composable
fun HistoryScreen(app: App, modifier: Modifier) {
    val totals by app.db.dao().dayTotals().collectAsStateWithLifecycle(emptyList())
    val byDay = totals.groupBy { it.day }
    Column(modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("History", "Totals per day from the local count log")
        if (byDay.isEmpty()) Text("No counts yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn {
            items(byDay.keys.toList()) { d ->
                val rows = byDay.getValue(d)
                SectionCard(d, "${rows.sumOf { it.total }} in total") {
                    rows.forEach {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(it.zikrName ?: "?", Modifier.weight(1f))
                            Text("${it.total}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
