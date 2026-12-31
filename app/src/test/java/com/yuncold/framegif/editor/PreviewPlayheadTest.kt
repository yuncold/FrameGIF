// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPlayheadTest {
    @Test
    fun draggedPointerStaysInControlWhileDecoderPositionsArrive() {
        val pointer = 0.75f
        assertEquals(pointer, displayedPreviewFraction(250L, 1_000L, pointer), 0f)
        assertEquals(pointer, displayedPreviewFraction(540L, 1_000L, pointer), 0f)
        assertEquals(750L, previewPositionAtFraction(pointer, 1_000L))
    }

    @Test
    fun releasedPointerResumesFollowingPlayerPosition() {
        assertEquals(0.54f, displayedPreviewFraction(540L, 1_000L, null), 0f)
        assertEquals(0f, displayedPreviewFraction(500L, 0L, null), 0f)
        assertEquals(1f, displayedPreviewFraction(1_500L, 1_000L, null), 0f)
    }

    @Test
    fun pointerToPositionMappingClampsTheSeekRange() {
        assertEquals(0L, previewPositionAtFraction(-0.5f, 1_000L))
        assertEquals(1_000L, previewPositionAtFraction(1.5f, 1_000L))
        assertEquals(0L, previewPositionAtFraction(0.5f, 0L))
    }

    @Test
    fun jitterOnSlowForwardAndBackwardDragsDoesNotReverseTheThumb() {
        val drag = PreviewDrag(412, 12, false, 3f)
        val samples = listOf(106f, 107f, 106.4f, 108f, 106f, 105f, 104f, 105f, 108f)
        val expected = listOf(100, 101, 101, 102, 102, 99, 98, 98, 102)
        samples.zip(expected).forEach { (x, pixel) ->
            assertEquals(pixel / 400f, drag.fractionAt(x), 0f)
        }
    }

    @Test
    fun stationaryPointerAndSkippedEventsDoNotAccumulateError() {
        val drag = PreviewDrag(803, 9, false, 2f)
        for (x in 5..798 step 7) {
            val expected = (x - 4.5f) / 794f
            repeat(5) { assertEquals(expected, drag.fractionAt(x.toFloat()), 0f) }
        }
    }

    @Test
    fun bothDirectionsReachTheEdgesAndNewGesturesHaveNoHistory() {
        for (rtl in listOf(false, true)) {
            val drag = PreviewDrag(110, 10, rtl, 3f)
            assertEquals(if (rtl) 1f else 0f, drag.fractionAt(-50f), 0f)
            assertEquals(0.5f, drag.fractionAt(55f), 0f)
            assertEquals(if (rtl) 0f else 1f, drag.fractionAt(200f), 0f)
            assertEquals(0.5f, drag.fractionAt(55f), 0f)
            val next = PreviewDrag(110, 10, rtl, 3f)
            assertEquals(if (rtl) 0.49f else 0.51f, next.fractionAt(56f), 0.000001f)
        }
    }
}
