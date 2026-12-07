package com.zikr.ring.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.zikr.ring.App
import com.zikr.ring.logic.DayState
import com.zikr.ring.logic.PlanItem
import com.zikr.ring.logic.ZikrLogic
import com.zikr.ring.logic.toState
import com.zikr.ring.logic.today
import com.zikr.ring.ui.MainActivity

/** What the widget shows, read straight from Room (works when the app is closed). */
data class WidgetData(val name: String?, val count: Int, val target: Int, val battery: Int, val amounts: List<Int>, val canUndo: Boolean, val allDone: Boolean)

private suspend fun load(ctx: Context): WidgetData {
    val app = ctx.applicationContext as App
    val plan = app.db.dao().plan().map { PlanItem(it.id, it.name, it.target) }
    val saved = app.db.dao().dayState()?.toState()
    val day = if (saved == null || saved.date != today()) DayState(date = today()) else saved // a new day starts at 0
    val z = plan.getOrNull(ZikrLogic.activeIndex(plan, day))
    return WidgetData(
        name = z?.name ?: plan.lastOrNull()?.name, count = z?.let { day.countOf(it.id) } ?: plan.lastOrNull()?.let { day.countOf(it.id) } ?: 0,
        target = z?.target ?: plan.lastOrNull()?.target ?: 0, battery = app.prefs.lastBattery, amounts = app.prefs.quickAmounts,
        canUndo = day.undo.isNotEmpty(), allDone = plan.isNotEmpty() && z == null,
    )
}

private val Bg = ColorProvider(day = Color(0xFFF6F7F2), night = Color(0xFF14201D))
private val Fg = ColorProvider(day = Color(0xFF16302A), night = Color(0xFFE4EEE9))
private val Sub = ColorProvider(day = Color(0xFF5E6E68), night = Color(0xFF9DB0A9))
private val Accent = ColorProvider(day = Color(0xFF0F6B5A), night = Color(0xFF6FD3BC))
private val Track = ColorProvider(day = Color(0xFFDDE5E0), night = Color(0xFF2A3934))
private val Gold = ColorProvider(day = Color(0xFFB8860B), night = Color(0xFFE2C26A))

/** Home-screen widget. [wide] = the 4x2 size, else 2x2. */
abstract class ZikrWidget(private val wide: Boolean) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent { Content(d) }
    }

    @Composable
    private fun Content(d: WidgetData) {
        Column(GlanceModifier.fillMaxSize().background(Bg).cornerRadius(24.dp).padding(12.dp)) {
            // title: opens the app
            Column(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>())) {
                Text(d.name ?: "Zikr Ring", maxLines = 1, style = TextStyle(color = Fg, fontSize = if (wide) 16.sp else 14.sp, fontWeight = FontWeight.Bold))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (d.allDone) "All done today" else "${d.count} / ${d.target}", style = TextStyle(color = Accent, fontSize = if (wide) 22.sp else 18.sp, fontWeight = FontWeight.Bold))
                    if (d.battery >= 0) {
                        Spacer(GlanceModifier.width(8.dp))
                        Text("Ring ${d.battery}%", style = TextStyle(color = if (d.battery <= 25) Gold else Sub, fontSize = 11.sp))
                    }
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = if (d.target > 0) (d.count.toFloat() / d.target).coerceIn(0f, 1f) else 1f,
                modifier = GlanceModifier.fillMaxWidth().height(6.dp), color = Accent, backgroundColor = Track,
            )
            Spacer(GlanceModifier.defaultWeight())
            val amounts = if (wide) d.amounts else d.amounts.take(2)
            Row(GlanceModifier.fillMaxWidth()) {
                amounts.forEach { n ->
                    Button("+$n", actionRunCallback<QuickAddAction>(actionParametersOf(QuickAddAction.Amount to n)),
                        GlanceModifier.defaultWeight().padding(end = 4.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Track, contentColor = Fg))
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                if (!wide && d.amounts.size > 2) d.amounts.drop(2).take(1).forEach { n ->
                    Button("+$n", actionRunCallback<QuickAddAction>(actionParametersOf(QuickAddAction.Amount to n)),
                        GlanceModifier.defaultWeight().padding(end = 4.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Track, contentColor = Fg))
                }
                Button("Complete", actionStartActivity<CompleteActivity>(), GlanceModifier.defaultWeight().padding(end = 4.dp),
                    enabled = !d.allDone, colors = ButtonDefaults.buttonColors(backgroundColor = Accent, contentColor = Bg))
                if (wide) Button("Undo", actionRunCallback<UndoAction>(), GlanceModifier.defaultWeight(), enabled = d.canUndo,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Track, contentColor = Fg))
            }
        }
    }
}

class SmallZikrWidget : ZikrWidget(wide = false)
class WideZikrWidget : ZikrWidget(wide = true)

class SmallZikrWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallZikrWidget() }
class WideZikrWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WideZikrWidget() }

/** +N from the widget: goes through the engine (saved to Room at once), then every widget is redrawn. */
class QuickAddAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val n = parameters[Amount] ?: return
        (context.applicationContext as App).engine.quickAdd(n)
        ZikrWidgets.updateAll(context)
    }
    companion object { val Amount = ActionParameters.Key<Int>("amount") }
}

class UndoAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        (context.applicationContext as App).engine.undoQuick()
        ZikrWidgets.updateAll(context)
    }
}

object ZikrWidgets {
    /** Redraws all placed widgets (both sizes). Cheap no-op when none is placed. */
    suspend fun updateAll(ctx: Context) {
        val m = GlanceAppWidgetManager(ctx)
        if (m.getGlanceIds(SmallZikrWidget::class.java).isNotEmpty()) SmallZikrWidget().updateAll(ctx)
        if (m.getGlanceIds(WideZikrWidget::class.java).isNotEmpty()) WideZikrWidget().updateAll(ctx)
    }
}
