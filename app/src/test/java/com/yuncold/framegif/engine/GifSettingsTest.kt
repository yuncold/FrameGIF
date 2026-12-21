// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GifSettingsTest {
    private val info = VideoInfo(1920, 1080, 5_000, 30.0, "h264")

    @Test fun defaultsMatchNewAndResetDrafts() {
        val options = GifSettings()
        assertEquals(64, options.colors)
        assertEquals(Palette.DIFF, options.palette)
        assertEquals(Dither.BAYER, options.dither)
        assertEquals(12, options.fps)
    }

    @Test fun scaleHonoursSourcePixelsAndExplicitAxes() {
        assertEquals(OutputSize(480, 270), GifSettings().outputSize(info))
        assertEquals(OutputSize(720, 405), GifSettings(width = 0, height = 405).outputSize(info))
        assertEquals(OutputSize(317, 223), GifSettings(width = 317, height = 223).outputSize(info))
        val dvd = VideoInfo(720, 576, 1_000, pixelAspectRatio = 16.0 / 15.0)
        assertEquals(OutputSize(768, 576), GifSettings(width = 0).outputSize(dvd))
        assertEquals(OutputSize(480, 360), GifSettings().outputSize(dvd))
    }

    @Test fun centerAspectInsideManualSelection() {
        val bounds = CropRect(0.25f, 0.25f, 0.75f, 0.75f)
        val settings = GifSettings(crop = bounds, aspect = AspectRatio(1, 1), width = 0)
        assertEquals(CropRect(0.359375f, 0.25f, 0.640625f, 0.75f), settings.effectiveCrop(info))
        assertEquals(OutputSize(540, 540), settings.outputSize(info))
        assertEquals(OutputSize(360, 640), settings.copy(width = 360, aspect = AspectRatio(9, 16)).outputSize(info))
    }

    @Test fun malformedAndOutOfRangeParametersAreRejected() {
        val invalid = listOf(
            GifSettings(startMs = -1), GifSettings(startMs = 5_000),
            GifSettings(startMs = 2_500, endMs = 2_500), GifSettings(fps = 0), GifSettings(fps = 61),
            GifSettings(speed = Double.NaN), GifSettings(speed = 0.0), GifSettings(speed = 8.1),
            GifSettings(width = -1), GifSettings(width = 1), GifSettings(height = 4097),
            GifSettings(colors = 3), GifSettings(colors = 257), GifSettings(loopCount = -1),
            GifSettings(loopCount = 65537), GifSettings(targetBytes = 0L),
            GifSettings(aspect = AspectRatio(0, 1)), GifSettings(aspect = AspectRatio(1, 65_535)),
            GifSettings(crop = CropRect(left = Float.NaN)), GifSettings(crop = CropRect(right = 1.1f)),
            GifSettings(crop = CropRect(left = 0.5f, right = 0.5f)), GifSettings(crop = CropRect(bottom = 0.0001f)),
        )
        invalid.forEach { assertNotNull(it.toString(), it.validationError(info)) }
        listOf(info.copy(width = 0), info.copy(height = -1), info.copy(durationMs = 0),
            info.copy(pixelAspectRatio = Double.NaN)).forEach { assertNotNull(GifSettings().validationError(it)) }
        assertNull(GifSettings(fps = 60, loopCount = 65536, colors = 4, speed = 0.1).validationError(info))
        assertNull(GifSettings(fps = 1, loopCount = 1, colors = 256, speed = 8.0).validationError(info))
    }

    @Test fun reverseMemoryBudgetDoesNotBlockStreaming() {
        val request = GifSettings(width = 1920, fps = 30)
        assertNull(request.validationError(info))
        for (mode in listOf(Direction.REVERSE, Direction.PING_PONG)) {
            assertNotNull(request.copy(direction = mode).validationError(info))
            assertNull(request.copy(direction = mode, endMs = 500).validationError(info))
        }
    }

    @Test fun inputPathsRemainSingleArgumentsAndFrameRateOptionsAgree() {
        val path = "/data/短片 'test' [1] (2).mp4"
        Palette.entries.forEach { palette ->
            val commands = GifCommands.plan(path, "/data/out.gif", "/data/p.png", info, GifSettings(palette = palette))
            assertEquals(1, commands.size)
            for (argv in commands) {
                assertEquals(path, argv[argv.indexOf("-i") + 1])
                assertEquals("file", argv[argv.indexOf("-protocol_whitelist") + 1])
                assertTrue(argv[argv.indexOf("-filter_complex") + 1].contains(path).not())
            }
            val output = commands.last()
            if ("-fps_mode" in output && output[output.indexOf("-fps_mode") + 1] == "passthrough") {
                assertTrue("-r" !in output && "-fpsmax" !in output)
            }
        }
    }

    @Test fun shortClipsShareScaledFramesWithoutChangingPaletteMode() {
        for (palette in Palette.entries) {
            val settings = GifSettings(endMs = 2_000, palette = palette)
            val args = GifCommands.plan("in.mp4", "out.gif", "pal.png", info, settings).single()
            assertTrue("pal.png" !in args)
            val graph = args[args.indexOf("-filter_complex") + 1]
            assertTrue(graph.contains("format=bgra,split"))
            assertTrue(graph.contains("stats_mode=${palette.name.lowercase()}"))
            assertEquals(palette == Palette.SINGLE, graph.contains(":new=1"))
            assertTrue(graph.contains("paletteuse=dither=bayer"))
        }
    }

    @Test fun largeClipsAndSlowMotionKeepTheBoundedTwoPassPlan() {
        for (palette in listOf(Palette.FULL, Palette.DIFF)) {
            for (settings in listOf(GifSettings(width = 1280), GifSettings(speed = 0.5))) {
                val args = GifCommands.plan("in.mp4", "out.gif", "pal.png", info, settings.copy(palette = palette))
                assertEquals(2, args.size)
                assertEquals("pal.png", args.first().last())
                assertTrue("pal.png" in args.last())
                assertEquals("out.gif", args.last().last())
                assertTrue(args.first().any { "stats_mode=${palette.name.lowercase()}" in it })
                assertTrue(args.last().none { "palettegen" in it })
            }
        }
        val single = GifSettings(width = 1280, palette = Palette.SINGLE)
        assertEquals(1, GifCommands.plan("in.mp4", "out.gif", "pal.png", info, single).size)
    }

    @Test fun cropWithoutScalingDoesNotPinLargeSourceFrames() {
        val settings = GifSettings(width = 0, crop = CropRect(right = 0.25f, bottom = 0.25f))
        assertEquals(OutputSize(480, 270), settings.outputSize(info))
        assertEquals(2, GifCommands.plan("in.mp4", "out.gif", "pal.png", info, settings).size)
        assertEquals(2, GifCommands.plan("in.mp4", "out.gif", "pal.png", info, settings, 2L shl 30).size)
    }

    @Test fun paletteBufferRespectsHeapDevicePressureAndReverseBuffer() {
        val mib = 1024L * 1024
        val ample = 2048 * mib
        fun budget(heap: Long, spare: Long?, mode: Direction = Direction.FORWARD) =
            GifCommands.paletteBudget(mode, heap * mib, spare) / mib
        assertEquals(36L, budget(512, null))
        assertEquals(0L, budget(512, -1))
        assertEquals(16L, budget(512, 256 * mib))
        assertEquals(32L, budget(128, ample))
        assertEquals(64L, budget(256, ample))
        assertEquals(96L, budget(512, ample))
        assertEquals(36L, budget(512, ample, Direction.REVERSE))
        assertEquals(36L, budget(512, ample, Direction.PING_PONG))
    }

    @Test fun largeHistogramIsIdenticalAcrossMemoryPlans() {
        val noisy = VideoInfo(960, 540, 2_000, 12.0)
        for (mode in listOf(Palette.FULL, Palette.DIFF)) {
            val settings = GifSettings(width = 0, fps = 12, palette = mode)
            val two = GifCommands.plan("in", "out", "pal", noisy, settings, 0)
            val one = GifCommands.plan("in", "out", "pal", noisy, settings, 2L shl 30).single()
            val histogram = "format=rgb565le,format=bgra,palettegen="
            assertEquals(2, two.size)
            assertTrue(two.first().any { histogram in it })
            assertTrue(two.last().none { "rgb565le" in it })
            assertTrue(one.any { "[stats]$histogram" in it })
            assertTrue(one.none { it == "pal" })
        }
        val single = GifCommands.plan("in", "out", "pal", noisy, GifSettings(width = 0, palette = Palette.SINGLE), 0)
        assertTrue(single.single().none { "rgb565le" in it })
    }

    @Test fun changedRectangleIsLimitedToIndependentPixelDithers() {
        for (palette in Palette.entries) for (dither in Dither.entries) {
            val options = GifSettings(palette = palette, dither = dither)
            val enabled = palette == Palette.DIFF && dither in listOf(Dither.NONE, Dither.BAYER)
            val output = GifCommands.plan("in", "out", "pal", info, options).last()
            assertEquals(enabled, output.any { "diff_mode=rectangle" in it })
            val large = GifCommands.plan("in", "out", "pal", info, options.copy(width = 1920)).last()
            assertTrue(large.none { "diff_mode=rectangle" in it })
        }
    }

    @Test fun targetSizeOnlyChangesOversizedOutput() {
        val request = GifSettings(targetBytes = 120_000)
        assertNull(GifCommands.nextAttempt(info, request, 120_000))
        assertNull(GifCommands.nextAttempt(info, request.copy(targetBytes = null), 900_000))
        val smaller = requireNotNull(GifCommands.nextAttempt(info, request, 720_000))
        assertNull(smaller.validationError(info))
        assertEquals(request.targetBytes, smaller.targetBytes)
        assertTrue(smaller.outputSize(info).width < request.outputSize(info).width ||
            smaller.fps < request.fps || smaller.colors < request.colors)
    }
}
