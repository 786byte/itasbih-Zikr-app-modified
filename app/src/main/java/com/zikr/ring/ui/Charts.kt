package com.zikr.ring.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zikr.ring.logic.Checklist
import java.time.LocalDate
import java.time.YearMonth

/** Simple bar chart. Bars reaching [target] use [doneColor]. A dashed line marks the target. */
@Composable
fun BarChart(values: List<Int>, target: Int?, color: Color, doneColor: Color, modifier: Modifier = Modifier, height: Int = 120) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(height.dp)) {
        if (values.isEmpty()) return@Canvas
        val max = maxOf(values.max(), target ?: 0, 1).toFloat()
        val slot = size.width / values.size
        val gap = if (slot > 6.dp.toPx()) slot * 0.25f else 0.5f
        values.forEachIndexed { i, v ->
            val h = size.height * v / max
            drawRoundRect(
                if (target != null && v >= target) doneColor else color,
                topLeft = Offset(i * slot + gap / 2, size.height - h), size = Size(slot - gap, h),
                cornerRadius = CornerRadius(minOf(4.dp.toPx(), (slot - gap) / 2)),
            )
        }
        target?.let {
            val y = size.height - size.height * it / max
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
}

/** Line chart with a soft fill below. */
@Composable
fun LineChart(values: List<Int>, color: Color, modifier: Modifier = Modifier, height: Int = 100) {
    Canvas(modifier.fillMaxWidth().height(height.dp)) {
        if (values.size < 2) return@Canvas
        val max = maxOf(values.max(), 1).toFloat()
        val step = size.width / (values.size - 1)
        val pts = values.mapIndexed { i, v -> Offset(i * step, size.height - size.height * 0.9f * v / max) }
        val line = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, color.copy(alpha = 0.15f))
        drawPath(line, color, style = Stroke(2.5.dp.toPx()))
    }
}

/** Month calendar: each day coloured by worship completion (0..1); the week starts on Saturday. */
@Composable
fun HeatCalendar(month: YearMonth, today: LocalDate, score: (LocalDate) -> Float?) {
    val cs = MaterialTheme.colorScheme
    val lead = Checklist.WEEK.indexOf(month.atDay(1).dayOfWeek)
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Checklist.WEEK.forEach { Text(it.name.take(2).lowercase().replaceFirstChar(Char::uppercase), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant) }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (week + List(7 - week.size) { null }).forEach { d ->
                    val s = d?.takeIf { !it.isAfter(today) }?.let(score)
                    val bg = when {
                        d == null -> Color.Transparent
                        s == null -> cs.surfaceVariant.copy(alpha = 0.4f)
                        else -> lerp(cs.surfaceVariant, cs.primary, s.coerceIn(0f, 1f))
                    }
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(bg), contentAlignment = Alignment.Center) {
                        if (d != null) Text(
                            "${d.dayOfMonth}", style = MaterialTheme.typography.labelSmall,
                            color = if ((s ?: 0f) > 0.55f) cs.onPrimary else cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Big number with a small label under it. */
@Composable
fun Metric(value: String, label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.padding(vertical = 2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
