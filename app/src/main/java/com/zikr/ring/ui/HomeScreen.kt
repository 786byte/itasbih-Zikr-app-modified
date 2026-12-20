package com.zikr.ring.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zikr.ring.App
import com.zikr.ring.ble.ConnState
import com.zikr.ring.logic.DHAKA
import com.zikr.ring.logic.PlanItem
import com.zikr.ring.logic.ZikrLogic
import java.time.LocalDate

@Composable
fun HomeScreen(app: App, modifier: Modifier, requestBt: (() -> Unit)?, openPlan: () -> Unit, openLab: () -> Unit = {}) {
    val home by app.engine.home.collectAsStateWithLifecycle()
    val conn by app.conn.state.collectAsStateWithLifecycle()
    val battery by app.conn.battery.collectAsStateWithLifecycle()
    val plan = home.plan
    val day = home.day
    val active = ZikrLogic.activeIndex(plan, day)
    val cs = MaterialTheme.colorScheme
    val orn = LocalOrnament.current
    val payMode by app.engine.payMode.collectAsStateWithLifecycle()
    val ctl = rememberSetController()

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        ScreenHeader("Zikr Ring") {
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(conn, battery)
                TextButton(onClick = openLab) { Text("Lab / log") }
            }
        }
        HijriDate(runCatching { LocalDate.parse(day.date) }.getOrElse { LocalDate.now(DHAKA) }, Modifier.padding(bottom = 10.dp))

        battery?.takeIf { it <= 25 }?.let { SectionCard("Low battery", "Ring battery $it%: the ring vibration may stop. Charge the ring.") {} }
        plan.firstOrNull { it.id == payMode }?.let { z ->
            SectionCard("Paying debt", "Ring counts now pay the debt of ${z.name}. Turn it off in the Debt tab.") {}
        }
        if (requestBt != null) SectionCard("Bluetooth permission needed", "Today, Debt and Analysis work without it. The ring needs it.") {
            Button(onClick = requestBt) { Text("Allow Bluetooth") }
            Text("If Android does not ask again, allow it in system Settings > Apps > Zikr Ring.", style = MaterialTheme.typography.bodySmall)
        }
        if (conn == ConnState.Ready && !home.synced) {
            Pill("Tap the ring once to sync its count", dot = Palette.Warn, modifier = Modifier.align(Alignment.CenterHorizontally))
        }

        // The current zikr, under a mihrab arch
        MihrabCard {
            when {
                plan.isEmpty() -> {
                    Text("Add a zikr in Plan", style = MaterialTheme.typography.titleLarge, color = orn.onArch)
                    FilledTonalButton(onClick = openPlan, modifier = Modifier.padding(top = 12.dp)) { Text("Edit plan") }
                }
                active == -1 -> {
                    Text("الْحَمْدُ لِلَّٰهِ", style = ArabicStyle.copy(fontSize = 36.sp), color = orn.gold)
                    Text("All done for today", style = MaterialTheme.typography.titleMedium, color = orn.onArch)
                    Spacer(Modifier.height(12.dp))
                    BeadRing(1f, 250.dp, orn.gold, orn.beadOff, orn.goldSoft, done = true) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AnimatedCount(plan.sumOf { day.countOf(it.id) } + day.extra, CountStyle, orn.gold)
                            Text(if (day.extra > 0) "+${day.extra} extra" else "today", color = orn.onArchSoft)
                        }
                    }
                }
                else -> {
                    val z = plan[active]
                    val c = day.countOf(z.id)
                    Text(
                        (if (day.playing == z.id) "▶ PLAYING · " else "") + "ZIKR ${active + 1} OF ${plan.size}",
                        style = MaterialTheme.typography.labelSmall, color = orn.gold,
                    )
                    val ar = z.arabicText
                    if (ar.isNotEmpty()) Text(ar, style = ArabicStyle, color = orn.onArch, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
                    Text(z.name, style = MaterialTheme.typography.bodyMedium, color = orn.onArchSoft, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    BeadRing(c.toFloat() / z.target, 250.dp, orn.gold, orn.beadOff, orn.goldSoft, done = c >= z.target) {
                        Column(Modifier.clip(MaterialTheme.shapes.large).clickable { ctl.typing = z }.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AnimatedCount(c, CountStyle, orn.onArch)
                            Text("of ${z.target}", style = MaterialTheme.typography.titleMedium, color = orn.onArchSoft)
                        }
                    }
                    Text("${(z.target - c).coerceAtLeast(0)} to go · tap the number to type", style = MaterialTheme.typography.labelMedium, color = orn.onArchSoft)
                    Spacer(Modifier.height(10.dp))
                    ArchButtons(z, c, ctl)
                }
            }
        }
        UndoBar(app, ctl, Modifier.padding(vertical = 6.dp))

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            StarMark(orn.gold, 10.dp)
            Spacer(Modifier.size(8.dp))
            Text("TODAY'S PLAN", style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
            TextButton(onClick = openPlan) { Text("Edit plan") }
        }
        ReorderColumn(plan, key = { it.id }, onMoved = { l -> app.engine.reorder(l.map { it.id }) }) { z, i, drag ->
            val c = day.countOf(z.id)
            val done = c >= z.target
            val isActive = z.id == plan.getOrNull(active)?.id
            Card(
                onClick = { if (!drag.justDragged()) ctl.typing = z },
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = if (isActive) cs.primaryContainer.copy(alpha = 0.5f) else cs.surfaceContainerLow),
                border = BorderStroke(1.dp, if (isActive) orn.gold else orn.goldSoft),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepBadge(i + 1, isActive, done)
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(z.name, fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal)
                            if (z.arabicText.isNotEmpty()) Text(z.arabicText, style = ArabicStyle.copy(fontSize = 19.sp, lineHeight = 32.sp), color = cs.onSurfaceVariant)
                        }
                        AnimatedCount(c, MaterialTheme.typography.titleLarge, if (done) orn.gold else cs.primary)
                        Text(" / ${z.target}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    Bar(if (z.target > 0) c.toFloat() / z.target else 1f, if (done) orn.gold else cs.primary)
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SetButtons(z, c, ctl, Modifier.weight(1f))
                        if (!done && !isActive) IconButton(onClick = { app.engine.play(z.id) }) { Icon(Icons.Filled.PlayArrow, "Recite ${z.name} now", tint = cs.primary) }
                        DragHandle()
                    }
                }
            }
        }
        Text(
            "▶ = recite that zikr now · Long-press ≡ to reorder · The day changes at midnight (Asia/Dhaka) · $APP_VERSION",
            style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        )
    }
    SetDialogs(app, ctl) { day.countOf(it) }
}

/** The mihrab-arch card: emerald (light) or midnight blue (dark) with a thin gold outline. */
@Composable
private fun MihrabCard(content: @Composable () -> Unit) {
    val orn = LocalOrnament.current
    val shape = MihrabShape(64.dp)
    Box(
        Modifier.fillMaxWidth().padding(top = 4.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(orn.archTop, orn.archBottom)))
            .islamicPattern(orn.gold.copy(alpha = 0.10f), 48.dp)
            .border(1.5.dp, orn.gold.copy(alpha = 0.8f), shape)
            .padding(start = 16.dp, end = 16.dp, top = 52.dp, bottom = 20.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** Set 0 / Set complete on the dark arch. */
@Composable
private fun ArchButtons(z: PlanItem, count: Int, ctl: SetController) {
    val orn = LocalOrnament.current
    val haptic = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            enabled = count > 0, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctl.confirm = SetKind.Zero to z },
            border = BorderStroke(1.dp, orn.gold.copy(alpha = if (count > 0) 0.9f else 0.3f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = orn.onArch, disabledContentColor = orn.onArchSoft.copy(alpha = 0.4f)),
        ) { Text("Set 0") }
        Button(
            enabled = count < z.target, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); ctl.confirm = SetKind.Complete to z },
            colors = ButtonDefaults.buttonColors(containerColor = orn.gold, contentColor = Palette.EmeraldDeep),
        ) { Text("Set complete") }
    }
}
