package com.zikr.ring.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App

/** Per-day totals from the local count log (includes counts synced after the phone was away). */
@Composable
fun HistoryScreen(app: App, modifier: Modifier) {
    val totals by app.db.dao().dayTotals().collectAsStateWithLifecycle(emptyList())
    val byDay = totals.groupBy { it.day }
    Column(modifier.padding(16.dp)) {
        Text("History", style = MaterialTheme.typography.headlineSmall)
        if (byDay.isEmpty()) Text("No counts yet.")
        LazyColumn {
            items(byDay.keys.toList()) { d ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(d, style = MaterialTheme.typography.titleMedium)
                        byDay.getValue(d).forEach {
                            Row(Modifier.fillMaxWidth()) {
                                Text(it.zikrName ?: "?", Modifier.weight(1f))
                                Text("${it.total}")
                            }
                        }
                    }
                }
            }
        }
    }
}
