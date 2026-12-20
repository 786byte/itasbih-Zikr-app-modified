package com.zikr.ring.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** An eight-point star (two squares, one turned 45°) as one outline path. */
private fun eightPointStar(cx: Float, cy: Float, r: Float): Path {
    val inner = r * 0.7654f // where the two squares cross
    return Path().apply {
        for (i in 0 until 16) {
            val a = -PI / 2 + i * PI / 8
            val rr = if (i % 2 == 0) r else inner
            val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/** A very faint tiling of eight-point stars and the octagons between them, drawn behind the content. */
fun Modifier.islamicPattern(color: Color, tile: Dp = 64.dp): Modifier = drawWithCache {
    val t = tile.toPx()
    val path = Path()
    var y = 0f
    var row = 0
    while (y < size.height + t) {
        var x = if (row % 2 == 0) 0f else t / 2
        while (x < size.width + t) {
            path.addPath(eightPointStar(x, y, t * 0.32f))
            path.addPath(eightPointStar(x, y, t * 0.14f))
            x += t
        }
        y += t / 2; row++
    }
    val stroke = Stroke(1.dp.toPx())
    onDrawBehind { drawPath(path, color, style = stroke) }
}

/** A small eight-point star (section titles). */
@Composable
fun StarMark(color: Color, size: Dp = 10.dp) {
    Canvas(Modifier.size(size)) { drawPath(eightPointStar(center.x, center.y, this.size.minDimension / 2), color) }
}

/** Crescent and star, for the top bar. */
@Composable
fun CrescentStar(color: Color, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension * 0.42f
        val c = Offset(this.size.width * 0.42f, this.size.height / 2)
        val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
        val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.42f, c.y - r * 0.12f), r * 0.86f)) }
        drawPath(Path.combine(PathOperation.Difference, outer, cut), color)
        // five-point star in the opening
        val sc = Offset(c.x + r * 0.78f, c.y - r * 0.1f)
        val sr = r * 0.34f
        val star = Path().apply {
            for (i in 0 until 10) {
                val a = -PI / 2 + i * PI / 5
                val rr = if (i % 2 == 0) sr else sr * 0.42f
                val x = sc.x + (rr * cos(a)).toFloat(); val y = sc.y + (rr * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(star, color)
    }
}

/** A mihrab arch: straight sides and a pointed (two-centred) arch on top. */
class MihrabShape(private val archHeight: Dp = 56.dp, private val bottomCorner: Dp = 22.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val ah = with(density) { archHeight.toPx() }.coerceAtMost(size.height / 2)
        val bc = with(density) { bottomCorner.toPx() }
        val w = size.width; val h = size.height
        val p = Path().apply {
            moveTo(0f, h - bc)
            lineTo(0f, ah)
            // left half of the pointed arch: from the spring line up to the apex
            cubicTo(0f, ah * 0.45f, w * 0.30f, ah * 0.10f, w / 2, 0f)
            cubicTo(w * 0.70f, ah * 0.10f, w, ah * 0.45f, w, ah)
            lineTo(w, h - bc)
            quadraticTo(w, h, w - bc, h)
            lineTo(bc, h)
            quadraticTo(0f, h, 0f, h - bc)
            close()
        }
        return Outline.Generic(p)
    }
}

/**
 * Progress as a tasbih: [beads] beads on a thread around the count. Beads light up in gold as the count grows;
 * the next bead glows softly; a finished round gives one gentle gold pulse. [content] sits in the middle.
 */
@Composable
fun BeadRing(
    progress: Float, size: Dp, gold: Color, beadOff: Color, thread: Color,
    done: Boolean = false, beads: Int = 33, content: @Composable () -> Unit,
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(500), label = "beads")
    val glow by rememberInfiniteTransition(label = "glow").animateFloat(
        0.25f, 0.65f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "glow",
    )
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(done) {
        if (done) { pulse.snapTo(0f); pulse.animateTo(1f, tween(500)); pulse.animateTo(0f, tween(1100)) }
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val beadR = this.size.minDimension * 0.034f
            val radius = this.size.minDimension / 2 - beadR * 2.2f
            if (pulse.value > 0f) drawCircle(
                Brush.radialGradient(listOf(gold.copy(alpha = 0.45f * pulse.value), Color.Transparent), center, radius * 1.15f),
                radius * 1.15f,
            )
            drawCircle(thread, radius, style = Stroke(1.2.dp.toPx()))
            val lit = if (p >= 1f) beads else (p * beads).toInt()
            for (i in 0 until beads) {
                val a = -PI / 2 + (i + 0.5) * 2 * PI / beads
                val c = Offset(center.x + (radius * cos(a)).toFloat(), center.y + (radius * sin(a)).toFloat())
                if (i < lit) {
                    drawCircle(gold, beadR, c)
                    drawCircle(Color.White.copy(alpha = 0.35f), beadR * 0.35f, Offset(c.x - beadR * 0.3f, c.y - beadR * 0.3f))
                } else {
                    if (i == lit && !done) drawCircle(Brush.radialGradient(listOf(gold.copy(alpha = glow), Color.Transparent), c, beadR * 2.4f), beadR * 2.4f, c)
                    drawCircle(beadOff, beadR * 0.82f, c)
                }
            }
            // the imam bead and tassel at the top
            val top = Offset(center.x, center.y - radius)
            drawRoundRect(gold, Offset(top.x - beadR * 0.75f, top.y - beadR * 1.9f), Size(beadR * 1.5f, beadR * 2.6f), CornerRadius(beadR))
        }
        content()
    }
}

/** A number that changes with a small upward slide. */
@Composable
fun AnimatedCount(value: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    AnimatedContent(
        value, modifier,
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(tween(220)) { if (up) it / 3 else -it / 3 } + fadeIn(tween(220))) togetherWith
                (slideOutVertically(tween(180)) { if (up) -it / 3 else it / 3 } + fadeOut(tween(180)))
        },
        label = "count",
    ) { Text("$it", style = style, color = color) }
}
