// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GifTimelineTest {
    @get:Rule val folder = TemporaryFolder()

    private val header = "GIF89a".toByteArray() +
        byteArrayOf(4, 0, 3, 0, -128, 0, 0, 0, 0, 0, -1, -1, -1)
    private fun frame(x: Int, delay: Int, flags: Int) = byteArrayOf(
        0x21, -7, 4, flags.toByte(), delay.toByte(), (delay shr 8).toByte(), 1, 0,
        0x2c, x.toByte(), 0, 1, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0,
    )
    private fun input(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    @Test fun singleIterationUsesRealDelaysAndHalfOpenIntervals() {
        val comment = byteArrayOf(0x21, -2, 3, 0x2c, 0x3b, 0x21, 0)
        val file = input(header + comment + frame(0, 0, 0) + frame(1, 45, 9) + frame(2, 300, 12) + 0x3b.toByte())
        val gif = requireNotNull(GifTimeline.read(file.path))
        assertEquals(3550L, gif.info.durationMs)
        assertEquals("gif", gif.info.codec)
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 2), listOf(0L, 99L, 100L, 549L, 550L, 3549L, 3550L).map(gif::frameAt))
        assertEquals(listOf(0, 2, 3), gif.frames.map { it.disposal })
        assertEquals(listOf(-1, 1, -1), gif.frames.map { it.transparentIndex })
        RandomAccessFile(file, "r").use { reader ->
            val single = input(gif.patch(reader, gif.frames[1])).readBytes()
            assertEquals(1, single[6].toInt())
            assertEquals(1, single[8].toInt())
            assertEquals(0, single[header.size + 9].toInt())
            assertEquals(0, single[header.size + 11].toInt())
            assertEquals(0x3b, single.last().toInt())
        }
    }

    @Test fun preserveTenMillisecondHoldsFromFastExports() {
        val file = input(header + frame(0, 1, 0) + frame(1, 2, 0) + 0x3b.toByte())
        val gif = requireNotNull(GifTimeline.read(file.path))
        assertEquals(30L, gif.info.durationMs)
        assertEquals(1, gif.frameAt(10L))
    }

    @Test fun invalidImagesDoNotFallBackToVideoOrIndexPastBounds() {
        assertNull(GifTimeline.read(input("not-a-gif".toByteArray()).path))
        assertThrows(IllegalArgumentException::class.java) {
            GifTimeline.read(input(header + frame(4, 4, 0) + 0x3b.toByte()).path)
        }
        assertThrows(java.io.EOFException::class.java) {
            GifTimeline.read(input(header + frame(0, 1, 0)).path)
        }
    }

    @Test fun gifUsesOneCyclePreservesAlphaAndCountsTrimFromOriginalClock() {
        val info = VideoInfo(640, 480, 1000, 10.0, "gif", 0)
        val options = GifSettings(startMs = 125, endMs = 975, width = 320)
        val graph = GifCommands.plan("input", "output", "pal", info, options).single()
        assertFalse("-ss" in graph)
        assertEquals("1", graph[graph.indexOf("-ignore_loop") + 1])
        assertEquals("0.975", graph[graph.indexOf("-t") + 1])
        val filters = graph[graph.indexOf("-filter_complex") + 1]
        assertTrue("PTS-STARTPTS-125000" in filters)
        assertTrue("trim=end_frame=11" in filters)
        assertTrue("reserve_transparent=1" in filters)
        assertTrue("max_colors=64:stats_mode=diff" in filters)
        assertTrue("paletteuse=dither=bayer" in filters)
    }
}
