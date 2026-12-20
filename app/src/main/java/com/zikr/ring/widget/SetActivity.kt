package com.zikr.ring.widget

import android.content.Context
import android.content.Intent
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
import com.zikr.ring.logic.PlanItem
import com.zikr.ring.ui.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The widget's Set 0 / Set complete: a small dialog to confirm, then Undo for 5 seconds. */
class SetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        val zero = intent.getStringExtra(KIND) == ZERO
        val zikrId = intent.getLongExtra(ZIKR, -1)
        setContent {
            AppTheme {
                val scope = rememberCoroutineScope()
                var z by remember { mutableStateOf<PlanItem?>(null) }
                var count by remember { mutableStateOf(0) }
                var done by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(Unit) {
                    val s = app.engine.snapshot()
                    z = s.plan.firstOrNull { it.id == zikrId } ?: run { finish(); return@LaunchedEffect }
                    count = s.day.countOf(zikrId)
                }
                LaunchedEffect(done) { if (done != null) { delay(5000); finish() } }
                val item = z ?: return@AppTheme
                if (done == null) AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(if (zero) "Set ${item.name} to 0?" else "Set ${item.name} complete?") },
                    text = { Text(if (zero) "Today's count $count becomes 0." else "Today's count $count becomes ${item.target}, then the next zikr starts.") },
                    confirmButton = {
                        TextButton(onClick = {
                            scope.launch {
                                if (zero) app.engine.setZero(item.id) else app.engine.setComplete(item.id)
                                ZikrWidgets.updateAll(app)
                                done = if (zero) "${item.name}: $count → 0" else "${item.name} complete ($count → ${item.target})"
                            }
                        }) { Text(if (zero) "Set 0" else "Set complete") }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel") } },
                ) else AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(done!!) },
                    text = { Text("Undo is available for 5 seconds.") },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("OK") } },
                    dismissButton = { TextButton(onClick = { scope.launch { app.engine.undo(); ZikrWidgets.updateAll(app); finish() } }) { Text("Undo") } },
                )
            }
        }
    }

    companion object {
        const val KIND = "kind"
        const val ZIKR = "zikr"
        const val ZERO = "zero"
        const val COMPLETE = "complete"
        fun intent(ctx: Context, kind: String, zikrId: Long) = Intent(ctx, SetActivity::class.java).putExtra(KIND, kind).putExtra(ZIKR, zikrId)
            .setData(android.net.Uri.parse("zikrring://set/$kind/$zikrId")) // one distinct intent per button
    }
}
