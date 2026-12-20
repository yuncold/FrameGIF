// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import com.yuncold.framegif.editor.PreviewSeeks.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewSeeksTest {
    private val seeks = PreviewSeeks(0)

    @Test fun endOfHevcClipTargetsLastDecodableFrame() {
        assertEquals(8_366L, lastPreviewFrame(8_383, 8_383, 60.0))
        assertEquals(7_966L, lastPreviewFrame(8_383, 8_000, 30.0))
        assertEquals(7_966L, lastPreviewFrame(8_000, 8_383, 30.0))
    }

    @Test fun unknownFrameRateOrDurationStillHasSafeEndpoint() {
        assertEquals(966L, lastPreviewFrame(1_000, -1, 0.0))
        assertEquals(966L, lastPreviewFrame(1_000, 0, Double.NaN))
        assertEquals(0L, lastPreviewFrame(1, 1, 30.0))
    }

    @Test fun playFromRightEdgeRestartsSelectedRange() {
        assertEquals(3_139L, playbackStart(8_382, 3_139, 8_383))
        assertEquals(3_139L, playbackStart(8_383, 3_139, 8_383))
        assertEquals(3_139L, playbackStart(8_382, 3_139, 5_000))
        assertEquals(3_139L, playbackStart(0, 3_139, 8_383))
    }

    @Test fun playInsideSelectionKeepsExactPosition() {
        assertEquals(3_145L, playbackStart(3_145, 3_139, 8_383))
        assertEquals(7L, playbackStart(7, 7, 8))
    }

    @Test fun lateCallbackDoesNotRepeatSeekAfterTimeout() {
        seeks.request(8_382, true)
        seeks.request(3_139, false)
        assertEquals(Target(3_139, false), seeks.complete())
        assertNull(seeks.complete())
        assertNull(seeks.complete())
        assertEquals(Target(0, false), seeks.request(0, false))
    }

    @Test fun continuousDragStartsNowAndSkipsSupersededPositions() {
        assertEquals(Target(10, false), seeks.request(10, true))
        for (i in 11L..990L) assertNull(seeks.request(i, true))
        assertEquals(Target(990, true), seeks.complete())
        assertNull(seeks.complete())
    }

    @Test fun releaseOnSameKeyframeRequestStillRefinesIt() {
        assertEquals(Target(8_000, true), seeks.request(8_000, true))
        assertNull(seeks.request(8_000, false))
        assertEquals(Target(8_000, false), seeks.complete())
        assertNull(seeks.complete())
    }

    @Test fun rapidReverseDragEndsAtLatestExactTarget() {
        seeks.request(8_000, true)
        seeks.request(6_000, true)
        seeks.request(1, false)
        assertEquals(Target(1, false), seeks.complete())
        assertNull(seeks.complete())
    }

    @Test fun exactSeekAlreadyInProgressNeedsNoRepeat() {
        seeks.request(125, true)
        seeks.request(600, true)
        seeks.request(125, false)
        assertNull(seeks.complete())
    }

    @Test fun longJumpsAlsoProduceAccurateFramesDuringDrag() {
        assertEquals(Target(900, true), seeks.request(900, true))
        seeks.request(2_700, true)
        assertEquals(Target(2_700, false), seeks.complete())
        seeks.request(3_600, true)
        assertEquals(Target(3_600, true), seeks.complete())
    }

    @Test fun numericInputAndPlaybackNeverSnapToKeyframes() {
        assertEquals(Target(100_000, false), seeks.request(100_000, false))
        seeks.request(0, false)
        assertEquals(Target(0, false), seeks.complete())
    }
}
