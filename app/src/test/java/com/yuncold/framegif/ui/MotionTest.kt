// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntOffset
import com.yuncold.framegif.editor.ToolHighlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test fun lightArtworkKeepsContrastWithWallpaperAndDefaultColors() {
        val periwinkle = Day.copy(
            primary = Color(0xFF545D88), primaryContainer = Color(0xFFBDC7FA),
            onPrimaryContainer = Color(0xFF37416F), tertiary = Color(0xFF6A587B),
            surface = Color(0xFFFBF9FE),
        )
        val monochrome = periwinkle.copy(tertiary = periwinkle.primary)
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance() + .05f
            val y = b.luminance() + .05f
            return maxOf(x, y) / minOf(x, y)
        }
        for (scheme in listOf(Day, periwinkle, monochrome)) with(FramePalette(scheme)) {
            assertTrue(light)
            assertEquals(disc, border)
            assertEquals(1f, border.alpha, 0f)
            assertTrue(cardStart.luminance() > scheme.primaryContainer.luminance())
            assertTrue(title.luminance() < subtitle.luminance())
            for (background in listOf(cardStart, cardEnd)) {
                assertTrue(contrast(title, background) >= 4.5f)
                assertTrue(contrast(subtitle, background) >= 4.5f)
            }
            assertTrue(rightSheet.luminance() - leftSheet.luminance() > .10f)
            assertTrue(contrast(disc, face) >= 4.5f && contrast(arrow, disc) >= 4.5f)
        }
    }

    @Test fun darkArtworkRetainsTheOriginalPalette() {
        with(FramePalette(Night)) {
            assertTrue(!light)
            assertEquals(Night.primaryContainer, cardStart)
            assertEquals(cardStart, cardEnd)
            assertEquals(Night.secondary, leftSheet)
            assertEquals(Night.tertiary, rightSheet)
            assertEquals(Night.primary, face)
            assertEquals(Night.surface, border)
            assertEquals(Night.onPrimary, disc)
            assertEquals(Night.primary, arrow)
        }
    }

    @Test fun systemSettingResolvesToTheMatchingManualTheme() {
        for (systemDark in listOf(false, true)) {
            assertEquals(systemDark, Appearance.System.isDark(systemDark))
            assertTrue(Appearance.Dark.isDark(systemDark))
            assertTrue(!Appearance.Light.isDark(systemDark))
        }
    }

    @Test fun themeRevealExpandsContinuouslyFromTheSelectedControl() {
        val animation = TargetBasedAnimation(ThemeRevealSpec, Float.VectorConverter, 0f, 1f)
        val size = Size(1080f, 2400f)
        val origin = Offset(926f, 684f)
        val full = ThemeWave(origin, size).extent
        var previous = 0f
        for (ms in 0..ThemeRevealSpec.durationMillis) {
            val radius = animation.getValueFromNanos(ms * 1_000_000L) * full
            assertTrue(radius in previous..full)
            assertTrue(radius - previous < .02f * full)
            previous = radius
        }
        assertEquals((Offset(0f, size.height) - origin).getDistance(), previous, .001f)
    }

    @Test fun systemBarIconsChangeWhenTheWaveReachesEachEdge() {
        for (light in listOf(true, false)) for (fromTop in listOf(true, false)) {
            val bars = ThemeBars()
            val layers = ThemeLayers<Boolean>(bars)
            val wave = ThemeWave(Offset(700f, if (fromTop) 400f else 1600f), Size(800f, 2000f))
            layers.start(ThemeSource(Appearance.System, false, !light), light, wave)
            layers.advance(wave, 499f / wave.extent)
            assertEquals(light, bars.statusLight)
            assertEquals(light, bars.navigationLight)
            layers.advance(wave, 500f / wave.extent)
            assertEquals(if (fromTop) null else light, bars.statusLight)
            assertEquals(if (fromTop) light else null, bars.navigationLight)
            layers.advance(wave, 1f)
            assertEquals(null, bars.statusLight)
            assertEquals(null, bars.navigationLight)
        }
    }

    private fun ThemeLayers<Boolean>.lightAt(point: Offset, liveLight: Boolean): Boolean {
        var light = liveLight
        draw { frame, mask ->
            if (mask == null || (point - mask.center).getDistance() <= mask.radius) light = frame ?: liveLight
        }
        return light
    }

    @Test fun secondTapDoesNotFreezeTheFirstCircle() {
        val bars = ThemeBars()
        val layers = ThemeLayers<Boolean>(bars)
        val size = Size(1080f, 2400f)
        val first = ThemeWave(Offset(950f, 820f), size)
        val second = ThemeWave(Offset(950f, 650f), size)
        val point = Offset(540f, 0f)
        layers.start(ThemeSource(Appearance.Light, true, false), true, first)
        layers.advance(first, .25f)
        layers.start(ThemeSource(Appearance.Dark, true, false), false, second)
        layers.advance(second, .1f)
        assertTrue(layers.lightAt(point, true))
        // The first wave must still cross this point while the second is in flight.
        layers.advance(first, .65f)
        layers.advance(second, .2f)
        assertTrue(!layers.lightAt(point, true))
        assertEquals(false, bars.statusLight)
        assertEquals(true, bars.navigationLight)
        layers.finish(first)
        assertTrue(!layers.lightAt(point, true))
        layers.advance(second, .6f)
        assertTrue(layers.lightAt(point, true))
        assertEquals(null, bars.statusLight)
        layers.finish(second)
        assertEquals(null, bars.navigationLight)
    }

    @Test fun rapidAlternationKeepsMovingAndReleasesEveryFrame() {
        val bars = ThemeBars()
        val layers = ThemeLayers<Boolean>(bars)
        val size = Size(1080f, 2400f)
        val animation = TargetBasedAnimation(ThemeRevealSpec, Float.VectorConverter, 0f, 1f)
        val sources = listOf(ThemeSource(Appearance.Light, false, false), ThemeSource(Appearance.Dark, false, false))
        val starts = listOf(0, 86, 146, 270, 353, 482, 576, 650, 722)
        val waves = starts.mapIndexed { i, _ -> ThemeWave(Offset(950f, if (i % 2 == 0) 820f else 650f), size) }
        val probes = listOf(Offset.Zero, Offset(540f, 0f), Offset(540f, 2400f), Offset(950f, 700f))
        var captures = 0
        var liveLight = true
        for (ms in 0..starts.last() + ThemeRevealSpec.durationMillis) {
            for ((i, start) in starts.withIndex()) {
                val age = ms - start
                if (age !in 0..ThemeRevealSpec.durationMillis) continue
                if (age == 0) {
                    val source = sources[i % 2]
                    val frame = layers.cached(source) ?: liveLight.also { captures++ }
                    layers.start(source, frame, waves[i])
                    liveLight = !liveLight
                }
                layers.advance(waves[i], animation.getValueFromNanos(age * 1_000_000L))
                if (age == ThemeRevealSpec.durationMillis) layers.finish(waves[i])
            }
            for (point in probes) {
                val newest = starts.indices.lastOrNull { i ->
                    ms >= starts[i] && (point - waves[i].center).getDistance() <= waves[i].radius
                }
                val expected = newest == null || newest % 2 == 1
                assertEquals("at $ms ms, $point", expected, layers.lightAt(point, liveLight))
            }
            assertEquals(layers.lightAt(probes[1], liveLight), bars.statusLight ?: liveLight)
            assertEquals(layers.lightAt(probes[2], liveLight), bars.navigationLight ?: liveLight)
        }
        assertEquals(2, captures)
        assertTrue(!liveLight)
        assertTrue(sources.all { layers.cached(it) == null })
        assertEquals(null, bars.statusLight)
        assertEquals(null, bars.navigationLight)
    }

    @Test fun lateCompletionCannotClearANewerWaveAfterResize() {
        val bars = ThemeBars()
        val layers = ThemeLayers<String>(bars)
        val source = ThemeSource(Appearance.Light, true, false)
        val old = ThemeWave(Offset(900f, 700f), Size(1080f, 2400f))
        layers.start(source, "portrait", old)
        layers.clear()
        val current = ThemeWave(Offset(1580f, 400f), Size(2400f, 1080f))
        layers.start(source, "landscape", current)
        layers.finish(old)
        assertEquals("landscape", layers.cached(source))
        assertEquals(null, layers.cached(source.copy(dynamic = false)))
        assertEquals(true, bars.statusLight)
        layers.clear()
        assertEquals(null, bars.statusLight)
        assertEquals(null, bars.navigationLight)
    }

    @Test fun resultDetailsOpenFromTheTileAndReturnToIt() {
        for (tile in listOf(Rect(18f, 92f, 374f, 194f), Rect(320f, 680f, 1000f, 795f))) {
            val details = Rect(16f, 44f, 416f, 780f)
            val open = TargetBasedAnimation(ResultOpenSpec, Float.VectorConverter, 0f, 1f)
            val close = TargetBasedAnimation(ResultCloseSpec, Float.VectorConverter, 1f, 0f)
            assertEquals(tile, resultBounds(tile, details, open.getValueFromNanos(0)))
            assertEquals(details, resultBounds(tile, details, open.getValueFromNanos(open.durationNanos)))
            assertEquals(details, resultBounds(tile, details, close.getValueFromNanos(0)))
            assertEquals(tile, resultBounds(tile, details, close.getValueFromNanos(close.durationNanos)))
            for (step in 0..100) {
                val f = step / 100f
                val bounds = resultBounds(tile, details, f)
                assertTrue(bounds.left in minOf(tile.left, details.left)..maxOf(tile.left, details.left))
                assertTrue(bounds.right in minOf(tile.right, details.right)..maxOf(tile.right, details.right))
                assertTrue(bounds.width > 0f && bounds.height > 0f)
            }
        }
    }

    @Test fun resultDetailsCanReverseBeforeTheyOpenWithoutMovingTheStartFrame() {
        val tile = Rect(18f, 630f, 374f, 732f)
        val details = Rect(16f, 48f, 416f, 780f)
        val open = TargetBasedAnimation(ResultOpenSpec, Float.VectorConverter, 0f, 1f)
        for (age in listOf(40L, 80L, 170L, 320L)) {
            val phase = open.getValueFromNanos(age * 1_000_000)
            val close = TargetBasedAnimation(ResultCloseSpec, Float.VectorConverter, phase, 0f)
            assertEquals(resultBounds(tile, details, phase), resultBounds(tile, details, close.getValueFromNanos(0)))
            assertEquals(tile, resultBounds(tile, details, close.getValueFromNanos(close.durationNanos)))
        }
        val middle = resultBounds(tile, details, .5f)
        assertTrue(middle.width > (tile.width + details.width) / 2f)
        assertEquals((tile.height + details.height) / 2f, middle.height, .001f)
    }

    @Test fun aboutPopupStaysCenteredAndFitsPhoneLandscapeAndTabletViewports() {
        val maximum = Size(400f, 248f)
        val margin = 20f
        for (viewport in listOf(Size(360f, 780f), Size(780f, 264f), Size(1200f, 1024f))) {
            val bounds = aboutPopupTarget(viewport, margin, maximum)
            assertEquals(Offset(viewport.width / 2, viewport.height / 2), bounds.center)
            assertEquals(minOf(viewport.width - 2 * margin, maximum.width), bounds.width, 0f)
            assertEquals(minOf(viewport.height - 2 * margin, maximum.height), bounds.height, 0f)
        }
    }

    @Test fun aboutPopupCanShrinkBackToAPartiallyVisibleRow() {
        val viewport = Size(380f, 740f)
        val row = Rect(18f, 702f, 362f, 740f)
        val popup = aboutPopupTarget(viewport, 20f, Size(400f, 248f))
        val opening = TargetBasedAnimation(ResultOpenSpec, Float.VectorConverter, 0f, 1f)
        val phase = opening.getValueFromNanos(83_000_000L)
        val closing = TargetBasedAnimation(ResultCloseSpec, Float.VectorConverter, phase, 0f)
        assertEquals(row, resultBounds(row, popup, opening.getValueFromNanos(0)))
        assertEquals(popup, resultBounds(row, popup, opening.getValueFromNanos(opening.durationNanos)))
        assertEquals(resultBounds(row, popup, phase), resultBounds(row, popup, closing.getValueFromNanos(0)))
        assertEquals(row, resultBounds(row, popup, closing.getValueFromNanos(closing.durationNanos)))
    }

    @Test fun navigationFollowsTabOrderIncludingDirectJumps() {
        val tabs = listOf(Page.Studio, Page.Tasks, Page.History)
        for (index in tabs.indices) for (next in tabs.drop(index + 1)) {
            assertEquals(SlideDirection.Start, pageDirection(tabs[index], next))
            assertEquals(SlideDirection.End, pageDirection(next, tabs[index]))
        }
    }

    @Test fun neighboringPagesTravelTogetherAcrossTheViewport() {
        for (width in listOf(375, 720, 1080, 1440)) for (sign in listOf(1, -1)) {
            val distance = IntOffset(width * sign, 0)
            val enter = TargetBasedAnimation(PageSlideSpec, IntOffset.VectorConverter, distance, IntOffset.Zero)
            val exit = TargetBasedAnimation(PageSlideSpec, IntOffset.VectorConverter, IntOffset.Zero, -distance)
            for (ms in 0..PageSlideSpec.durationMillis) {
                val time = ms * 1_000_000L
                val a = enter.getValueFromNanos(time)
                val b = exit.getValueFromNanos(time)
                assertEquals(0, a.y)
                assertEquals(0, b.y)
                assertEquals(distance.x.toDouble(), (a.x - b.x).toDouble(), 1.0)
            }
            assertEquals(IntOffset.Zero, enter.getValueFromNanos(enter.durationNanos))
            assertEquals(-distance, exit.getValueFromNanos(exit.durationNanos))
        }
    }

    @Test fun circularRevealReachesTheFarthestCornerFromTheActualGear() {
        for (size in listOf(Size(1080f, 2400f), Size(2400f, 1080f), Size(1536f, 1536f))) {
            val w = size.width
            val h = size.height
            val corners = listOf(Offset.Zero, Offset(w, 0f), Offset(0f, h), Offset(w, h))
            for (gear in listOf(Offset(w - 68f, 130f), Offset(64f, 143f), Offset(w * .72f, 90f), Offset(w, 0f))) {
                val farthest = corners.maxOf { (it - gear).getDistance() }
                assertEquals(farthest, revealRadius(gear, size), .001f)
            }
        }
    }

    @Test fun frameArtStaggersTheFramesPlayButtonAndSparks() {
        val early = FramePose(.12f)
        assertTrue(early.left > 0f && early.right == 0f && early.play == 0f)
        val mid = FramePose(.37f)
        assertTrue(mid.play > 0f && mid.sparkle == 0f)
        var previousFront = 0f
        for (ms in 0..820) {
            val pose = FramePose(ms / 820f)
            assertTrue(pose.front in previousFront..1f)
            previousFront = pose.front
            assertTrue(listOf(pose.left, pose.right, pose.play, pose.sparkle, pose.smallSpark).all { it in 0f..1.2f })
        }
        // Disabled system animations go straight to this pose.
        with(FramePose(1f)) {
            assertTrue(listOf(front, left, right, play, sparkle, smallSpark).all { it == 1f })
        }
    }

    @Test fun indicatorStaysInsideBothLayoutsEvenWhenDirectionReverses() {
        for (a in 0..60) for (b in 0..60) {
            val marker = ToolHighlight(a / 20f, b / 20f)
            assertTrue(marker.width >= .99999f)
            val left = marker.left(rtl = false)
            val mirrored = marker.left(rtl = true)
            assertTrue(left >= 0f && mirrored >= 0f)
            assertEquals(4f, left + marker.width + mirrored, .00001f)
            for (tab in 0..3) assertTrue(marker.coverage(tab) in 0f..1f)
        }
    }

    @Test fun stationaryIndicatorHighlightsOnlyTheSelectedLabel() {
        for (target in 0..3) {
            val marker = ToolHighlight(target.toFloat(), target.toFloat())
            for (tab in 0..3) {
                assertEquals(if (tab == target) 1f else 0f, marker.coverage(tab), 0f)
            }
        }
    }
}
