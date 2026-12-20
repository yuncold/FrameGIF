// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.ui.Settle
import kotlin.math.abs
import kotlin.math.min

/** Work in normalized, post-rotation coordinates, including for a portrait source. */
private class CropGesture(
    private val initial: CropRect,
    touch: Offset,
    private val width: Float,
    private val height: Float,
    private val locked: Boolean,
    private val hitSize: Float,
) {
    private val spanX = initial.right - initial.left
    private val spanY = initial.bottom - initial.top
    private val startX = touch.x / width
    private val startY = touch.y / height
    private val leftHandle = startX < (initial.left + initial.right) / 2f
    private val topHandle = startY < (initial.top + initial.bottom) / 2f
    private val handleX = if (leftHandle) initial.left else initial.right
    private val handleY = if (topHandle) initial.top else initial.bottom
    private val nearX = abs(handleX - startX) * width <= min(hitSize, spanX * width * .34f)
    private val nearY = abs(handleY - startY) * height <= min(hitSize, spanY * height * .34f)

    fun drag(delta: Offset): CropRect {
        if (spanX <= 0f || spanY <= 0f || width <= 0f || height <= 0f) return initial
        val dx = delta.x / width
        val dy = delta.y / height
        if (!nearX && !nearY) {
            val left = (initial.left + dx).coerceIn(0f, (1f - spanX).coerceAtLeast(0f))
            val top = (initial.top + dy).coerceIn(0f, (1f - spanY).coerceAtLeast(0f))
            return CropRect(left, top, (left + spanX).coerceAtMost(1f), (top + spanY).coerceAtMost(1f))
        }
        val x = if (leftHandle) initial.right else initial.left
        val y = if (topHandle) initial.bottom else initial.top
        val maxW = if (leftHandle) x else 1f - x
        val maxH = if (topHandle) y else 1f - y
        val changeW = if (nearX) (if (leftHandle) -dx else dx) else 0f
        val changeH = if (nearY) (if (topHandle) -dy else dy) else 0f
        val minW = (hitSize * 1.2f / width).coerceAtMost(spanX)
        val minH = (hitSize * 1.2f / height).coerceAtMost(spanY)
        val w: Float
        val h: Float
        if (locked) {
            // Project the requested movement onto the current aspect, anchoring the
            // opposite corner. Do not let edge clamping distort the selected aspect.
            val factor = if (abs(changeW * width) >= abs(changeH * height)) {
                1f + changeW / spanX
            } else 1f + changeH / spanY
            val scale = factor.coerceAtLeast(maxOf(minW / spanX, minH / spanY))
                .coerceAtMost(min(maxW / spanX, maxH / spanY))
            w = spanX * scale
            h = spanY * scale
        } else {
            w = (spanX + changeW).coerceAtLeast(minW).coerceAtMost(maxW)
            h = (spanY + changeH).coerceAtLeast(minH).coerceAtMost(maxH)
        }
        return CropRect(
            left = (if (leftHandle) x - w else x).coerceAtLeast(0f),
            top = (if (topHandle) y - h else y).coerceAtLeast(0f),
            right = (if (leftHandle) x else x + w).coerceAtMost(1f),
            bottom = (if (topHandle) y else y + h).coerceAtMost(1f),
        )
    }
}

@Composable
internal fun CropOverlay(
    rect: CropRect,
    editing: Boolean,
    locked: Boolean,
    onCrop: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(rect)
    val change by rememberUpdatedState(onCrop)
    val guides = animateFloatAsState(
        if (editing) 1f else 0f, tween(if (editing) 280 else 145, easing = Settle), label = "裁剪辅助线",
    )
    val gestures = if (!editing) Modifier else Modifier
        .semantics { contentDescription = "裁剪画面，拖动边角缩放，拖动框内移动" }
        .pointerInput(locked) {
            var gesture: CropGesture? = null
            var delta = Offset.Zero
            detectDragGestures(
                onDragStart = {
                    delta = Offset.Zero
                    gesture = CropGesture(
                        current, it, size.width.toFloat(), size.height.toFloat(), locked, 24.dp.toPx(),
                    )
                },
                onDrag = { event, distance ->
                    event.consume()
                    delta += distance
                    gesture?.drag(delta)?.let(change)
                },
            )
        }
    Canvas(modifier.then(gestures)) {
        val l = rect.left * size.width
        val r = rect.right * size.width
        val t = rect.top * size.height
        val b = rect.bottom * size.height
        val w = r - l
        val h = b - t
        if (w <= 0f || h <= 0f) return@Canvas
        val veil = Color.Black.copy(alpha = .64f)
        drawRect(veil, size = Size(size.width, t))
        drawRect(veil, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(veil, Offset(0f, t), Size(l, h))
        drawRect(veil, Offset(r, t), Size(size.width - r, h))
        // Only animate the guides. The actual crop and gesture coordinates always match.
        val phase = guides.value
        if (phase <= 0f) return@Canvas
        val outline = Color.White.copy(alpha = phase)
        drawRect(outline, Offset(l, t), Size(w, h), style = Stroke(1.5.dp.toPx()))
        val grid = Color.White.copy(alpha = .65f * phase)
        val insetX = (1f - phase) * w / 2
        val insetY = (1f - phase) * h / 2
        for (i in 1..2) {
            val x = l + w * i / 3f
            val y = t + h * i / 3f
            drawLine(grid, Offset(x, t + insetY), Offset(x, b - insetY), 1.dp.toPx())
            drawLine(grid, Offset(l + insetX, y), Offset(r - insetX, y), 1.dp.toPx())
        }
        val reach = min(16.dp.toPx(), min(w, h) / 4) * phase
        val stroke = 5.dp.toPx()
        for (x in listOf(l, r)) for (y in listOf(t, b)) {
            val corner = Offset(x, y)
            drawLine(outline, corner, Offset(x + if (x == l) reach else -reach, y), stroke, StrokeCap.Round)
            drawLine(outline, corner, Offset(x, y + if (y == t) reach else -reach), stroke, StrokeCap.Round)
        }
    }
}
