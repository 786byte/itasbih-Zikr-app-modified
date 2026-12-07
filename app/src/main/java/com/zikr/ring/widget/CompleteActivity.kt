package com.zikr.ring.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.zikr.ring.App
import com.zikr.ring.logic.ZikrLogic
import com.zikr.ring.ui.AppTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Small dialog for the widget's Complete: confirm first, then offer Undo for 5 seconds. */
class CompleteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        setContent {
            AppTheme {
                val scope = rememberCoroutineScope()
                val home by app.engine.home.collectAsStateWithLifecycle()
                var left by remember { mutableStateOf<Int?>(null) }
                var done by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(Unit) { left = app.engine.remaining() }
                LaunchedEffect(done) { if (done != null) { delay(5000); finish() } }
                val z = home.plan.getOrNull(ZikrLogic.activeIndex(home.plan, home.day))
                if (done == null) AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(if (z == null) "All done today" else "Complete ${z.name}?") },
                    text = { Text(if (z == null) "Every zikr has reached its target." else "Adds the remaining ${left ?: "…"} to reach ${z.target}, then moves to the next zikr.") },
                    confirmButton = {
                        TextButton(enabled = z != null && (left ?: 0) > 0, onClick = {
                            val msg = "${z?.name} completed (+$left)"
                            scope.launch { app.engine.complete(); ZikrWidgets.updateAll(app); done = msg }
                        }) { Text("Complete") }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel") } },
                ) else AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(done!!) },
                    text = { Text("Undo is available for 5 seconds.") },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("OK") } },
                    dismissButton = {
                        TextButton(onClick = { scope.launch { app.engine.undoQuick(); ZikrWidgets.updateAll(app); finish() } }) { Text("Undo") }
                    },
                )
            }
        }
    }
}
