package com.zikr.ring.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zikr.ring.BuildConfig
import com.zikr.ring.ble.ConnState
import kotlin.math.cos
import kotlin.math.sin

val APP_VERSION: String = "v${BuildConfig.VERSION_NAME}"

/** Title at the top of every screen, with the app version. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CrescentStar(LocalOrnament.current.gold, 22.dp)
                Spacer(Modifier.size(8.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                VersionTag()
            }
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

@Composable
fun VersionTag() {
    Text(
        APP_VERSION,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Small rounded label with a colored dot. */
@Composable
fun Pill(text: String, dot: Color? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dot?.let { Box(Modifier.size(8.dp).clip(CircleShape).background(it)); Spacer(Modifier.size(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

fun ConnState.color(): Color = when (this) {
    ConnState.Ready -> Palette.Ok
    ConnState.Connecting, ConnState.Discovering -> Palette.Warn
    else -> Palette.Bad
}

@Composable
fun StatusPill(state: ConnState, battery: Int?) {
    Pill(state.label + (battery?.let { " · $it%" } ?: ""), dot = state.color())
}

/** Card with a small caps title. */
@Composable
fun SectionCard(title: String, subtitle: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(1.dp, LocalOrnament.current.goldSoft),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StarMark(LocalOrnament.current.gold, 10.dp)
                Spacer(Modifier.size(8.dp))
                Text(title.uppercase(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

/**
 * Tasbih-style progress ring: 33 beads around a gradient arc.
 * [progress] 0..1. Content (the count) sits in the middle.
 */
@Composable
fun ProgressRing(progress: Float, size: Dp, done: Boolean = false, content: @Composable () -> Unit) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "ring")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val main = if (done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.secondary
    val beadOff = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 16.dp.toPx()
            val beadR = 3.2.dp.toPx()
            val radius = this.size.minDimension / 2 - stroke / 2 - beadR * 4
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)
            drawArc(track, -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            rotate(-90f) {
                drawArc(
                    Brush.sweepGradient(listOf(main, accent, main)), 0f, 360f * p, false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            val beadRadius = radius + stroke / 2 + beadR * 2.4f
            for (i in 0 until 33) {
                val a = Math.toRadians(-90.0 + i * 360.0 / 33)
                val lit = i < (p * 33).toInt() || (p >= 1f)
                drawCircle(
                    if (lit) accent else beadOff, if (lit) beadR else beadR * 0.75f,
                    Offset(center.x + (beadRadius * cos(a)).toFloat(), center.y + (beadRadius * sin(a)).toFloat()),
                )
            }
        }
        content()
    }
}

/** Number badge: filled when active, check when done. */
@Composable
fun StepBadge(number: Int, active: Boolean, done: Boolean) {
    val bg = when {
        done -> MaterialTheme.colorScheme.secondary
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        done -> MaterialTheme.colorScheme.onSecondary
        active -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(Modifier.size(36.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(if (done) "✓" else "$number", color = fg, fontWeight = FontWeight.Bold)
    }
}

/** Rounded progress bar. */
@Composable
fun Bar(progress: Float, color: Color, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(400), label = "bar")
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(p).height(8.dp).clip(RoundedCornerShape(50)).background(color))
    }
}
