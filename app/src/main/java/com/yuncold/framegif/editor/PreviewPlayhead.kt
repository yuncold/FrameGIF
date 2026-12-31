// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import kotlin.math.abs
import kotlin.math.roundToLong

/** Keep pointer input in charge of the thumb until the drag ends. */
internal fun displayedPreviewFraction(position: Long, duration: Long, dragged: Float?): Float =
    (dragged ?: if (duration > 0L) (position.toDouble() / duration).toFloat() else 0f).coerceIn(0f, 1f)

internal fun previewPositionAtFraction(fraction: Float, duration: Long): Long =
    (fraction.coerceIn(0f, 1f) * duration.coerceAtLeast(0L).toDouble()).roundToLong()

/** One gesture, in track-local pixels. Ignore tiny reversals without delaying forward motion. */
internal class PreviewDrag(
    width: Int,
    thumbWidth: Int,
    private val rtl: Boolean,
    private val reversalSlop: Float,
) {
    private val inset = thumbWidth / 2f
    private val travel = (width - thumbWidth).coerceAtLeast(1).toFloat()
    private var last = Float.NaN
    private var direction = 0

    fun fractionAt(x: Float): Float {
        val next = (x - inset).coerceIn(0f, travel)
        val delta = next - last
        val reversing = delta * direction < 0f
        if (!reversing || abs(delta) >= reversalSlop || next == 0f || next == travel) {
            if (delta > 0f) direction = 1
            if (delta < 0f) direction = -1
            last = next
        }
        val fraction = last / travel
        return if (rtl) 1f - fraction else fraction
    }
}
