package com.zikr.ring.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex

/** Lets a row ignore the tap that ends a long-press drag. */
class DragState {
    var active by mutableStateOf(false)
    var endedAt = 0L
    fun justDragged() = active || System.currentTimeMillis() - endedAt < 400
}

/**
 * A column whose rows can be reordered by long-press and drag (with haptic feedback on pick-up).
 * [onMoved] gets the new order once, when the row is dropped.
 */
@Composable
fun <T> ReorderColumn(
    items: List<T>,
    key: (T) -> Any,
    onMoved: (List<T>) -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (item: T, index: Int, drag: DragState) -> Unit,
) {
    val order = remember { items.toMutableStateList() }
    val drag = remember { DragState() }
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val haptic = LocalHapticFeedback.current

    // follow the database, except while a row is being dragged
    LaunchedEffect(items) { if (draggingKey == null) { order.clear(); order.addAll(items) } }

    Column(modifier) {
        order.forEachIndexed { i, item ->
            val k = key(item)
            val isDragged = k == draggingKey
            Box(
                Modifier
                    .onSizeChanged { heights[k] = it.height }
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragged) offset else 0f; shadowElevation = if (isDragged) 16f else 0f }
                    .scale(if (isDragged) 1.02f else 1f)
                    .pointerInput(k) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                draggingKey = k; offset = 0f; drag.active = true
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                offset += amount.y
                                val idx = order.indexOfFirst { key(it) == k }
                                val next = order.getOrNull(idx + 1)?.let { heights[key(it)] ?: 0 }
                                val prev = order.getOrNull(idx - 1)?.let { heights[key(it)] ?: 0 }
                                if (next != null && offset > next / 2f) {
                                    order.add(idx + 1, order.removeAt(idx)); offset -= next
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (prev != null && offset < -prev / 2f) {
                                    order.add(idx - 1, order.removeAt(idx)); offset += prev
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDragEnd = {
                                val moved = order.map(key) != items.map(key)
                                draggingKey = null; offset = 0f; drag.active = false; drag.endedAt = System.currentTimeMillis()
                                if (moved) onMoved(order.toList())
                            },
                            onDragCancel = {
                                draggingKey = null; offset = 0f; drag.active = false; drag.endedAt = System.currentTimeMillis()
                                order.clear(); order.addAll(items)
                            },
                        )
                    },
            ) { row(item, i, drag) }
        }
    }
}

/** The ≡ handle shown on reorderable rows (long-press anywhere on the row to drag). */
@Composable
fun DragHandle(modifier: Modifier = Modifier) {
    Icon(Icons.Filled.Menu, "Long-press and drag to reorder", modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
}
