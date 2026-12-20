package com.yuncold.framegif.editor

import com.yuncold.framegif.editor.PreviewSeeks.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewSeeksTest {
    private val seeks = PreviewSeeks(0)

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
