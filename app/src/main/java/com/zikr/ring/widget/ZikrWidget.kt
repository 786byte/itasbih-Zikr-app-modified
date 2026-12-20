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
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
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
data class WidgetData(val zikrId: Long, val name: String?, val count: Int, val target: Int, val battery: Int, val allDone: Boolean)

private suspend fun load(ctx: Context): WidgetData {
    val app = ctx.applicationContext as App
    val plan = app.db.dao().plan().map { PlanItem(it.id, it.name, it.target, it.arabic) }
    val saved = app.db.dao().dayState()?.toState()
    val day = if (saved == null || saved.date != today()) DayState(date = today()) else saved // a new day starts at 0
    val z = plan.getOrNull(ZikrLogic.activeIndex(plan, day)) ?: plan.lastOrNull()
    return WidgetData(z?.id ?: -1, z?.name, z?.let { day.countOf(it.id) } ?: 0, z?.target ?: 0, app.prefs.lastBattery,
        plan.isNotEmpty() && ZikrLogic.activeIndex(plan, day) == -1)
}

private val Bg = ColorProvider(day = Color(0xFFFBF7EE), night = Color(0xFF0E1628))
private val Fg = ColorProvider(day = Color(0xFF0B3D2E), night = Color(0xFFEDE6D3))
private val Sub = ColorProvider(day = Color(0xFF5E6E68), night = Color(0xFFA9B3C6))
private val Accent = ColorProvider(day = Color(0xFF0B6B4F), night = Color(0xFFD4AF37))
private val OnAccent = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF0E1628))
private val Track = ColorProvider(day = Color(0xFFE9E1CC), night = Color(0xFF1E2A44))
private val Gold = ColorProvider(day = Color(0xFFB8860B), night = Color(0xFFE2C26A))

/** Home-screen widget. [wide] = the 4x2 size, else 2x2. */
abstract class ZikrWidget(private val wide: Boolean) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent { Content(context, d) }
    }

    @Composable
    private fun Content(ctx: Context, d: WidgetData) {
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
            if (d.zikrId >= 0) Row(GlanceModifier.fillMaxWidth()) {
                Button("Set 0", androidx.glance.appwidget.action.actionStartActivity(SetActivity.intent(ctx, SetActivity.ZERO, d.zikrId)),
                    GlanceModifier.defaultWeight().padding(end = 4.dp), enabled = d.count > 0,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Track, contentColor = Fg))
                Button(if (wide) "Set complete" else "Complete", androidx.glance.appwidget.action.actionStartActivity(SetActivity.intent(ctx, SetActivity.COMPLETE, d.zikrId)),
                    GlanceModifier.defaultWeight(), enabled = d.count < d.target,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Accent, contentColor = OnAccent))
            }
        }
    }
}

class SmallZikrWidget : ZikrWidget(wide = false)
class WideZikrWidget : ZikrWidget(wide = true)

class SmallZikrWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallZikrWidget() }
class WideZikrWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WideZikrWidget() }

object ZikrWidgets {
    /** Redraws all placed widgets (both sizes). Cheap no-op when none is placed. */
    suspend fun updateAll(ctx: Context) {
        val m = GlanceAppWidgetManager(ctx)
        if (m.getGlanceIds(SmallZikrWidget::class.java).isNotEmpty()) SmallZikrWidget().updateAll(ctx)
        if (m.getGlanceIds(WideZikrWidget::class.java).isNotEmpty()) WideZikrWidget().updateAll(ctx)
    }
}
