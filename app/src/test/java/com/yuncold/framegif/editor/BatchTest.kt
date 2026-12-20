// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import com.yuncold.framegif.engine.AspectRatio
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.engine.Direction
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.VideoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatchTest {
    private val source = VideoInfo(720, 1280, 8_000)
    private val other = VideoInfo(640, 360, 2_000)
    private val incoming = GifSettings(startMs = 2_000, endMs = 6_000, fps = 15, width = 320,
        crop = CropRect(left = 0.1f, right = 0.9f), speed = 2.0, direction = Direction.PING_PONG)
    private val previous = GifSettings(startMs = 120, endMs = 900, aspect = AspectRatio(4, 3))

    @Test fun keepExistingTrimAndCropByDefault() {
        val result = incoming.copyToVideo(source, other, previous, includeTrim = false, includeCrop = false)
        assertEquals(incoming.copy(startMs = 120, endMs = 900, aspect = AspectRatio(4, 3), crop = CropRect()), result)
        assertEquals(780L, result.outputDuration(other))
        assertNull(result.validationError(other))
    }

    @Test fun mapSelectionAndCropToShorterSource() {
        val result = incoming.copyToVideo(source, other, previous, includeTrim = true, includeCrop = true)
        assertEquals(incoming.copy(startMs = 500, endMs = 1500), result)
        assertEquals(1000L, result.outputDuration(other))
        assertNull(result.validationError(other))
    }

    @Test fun finalMillisecondRemainsValidIfRoundedToEnd() {
        val result = incoming.copy(startMs = 7999, endMs = 8000)
            .copyToVideo(source, other, previous, includeTrim = true, includeCrop = false)
        assertEquals(1999L, result.startMs)
        assertEquals(2000L, requireNotNull(result.endMs))
        assertNull(result.validationError(other))
    }
}
