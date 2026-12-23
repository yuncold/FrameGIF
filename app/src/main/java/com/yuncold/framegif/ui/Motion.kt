// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.hypot

internal val Settle = CubicBezierEasing(.18f, .85f, .22f, 1f)
private val PageEasing = CubicBezierEasing(.25f, .08f, .17f, 1f)
internal val PageSlideSpec = tween<IntOffset>(365, easing = PageEasing)

internal fun aboutPopupTarget(viewport: Size, margin: Float, maximum: Size): Rect {
    val width = (viewport.width - 2 * margin).coerceIn(minOf(1f, viewport.width), maximum.width)
    val height = (viewport.height - 2 * margin).coerceIn(minOf(1f, viewport.height), maximum.height)
    val size = Size(width, height)
    return Rect(Offset((viewport.width - width) / 2f, (viewport.height - height) / 2f), size)
}

internal fun pageDirection(from: Page, to: Page) =
    if (to.ordinal > from.ordinal) SlideDirection.Start else SlideDirection.End

/** Move both edges by the same distance on the same clock, with no fade between pages. */
internal fun AnimatedContentTransitionScope<Page>.pageSlide(): ContentTransform {
    val direction = pageDirection(initialState, targetState)
    val enter = slideIntoContainer(direction, PageSlideSpec)
    val exit = slideOutOfContainer(direction, PageSlideSpec)
    return (enter togetherWith exit).using(null)
}

/** Start/End follow the layout direction. Keep the editor's top edge still as tools resize. */
internal fun AnimatedContentTransitionScope<*>.siblingMotion(
    forward: Boolean,
): ContentTransform {
    val direction = if (forward) SlideDirection.Start else SlideDirection.End
    val enter = slideIntoContainer(direction, tween(290, 45, Settle)) { it / 7 } + fadeIn(tween(170, 45))
    val exit = slideOutOfContainer(direction, tween(135)) { it / 15 } + fadeOut(tween(105))
    return (enter togetherWith exit).using(SizeTransform { _, _ -> tween(270, easing = Settle) })
}

/** One anchor per tab. During a slide both the incoming and outgoing gear are laid out. */
internal class SettingsTrigger(
    private val navigate: () -> Unit,
) {
    var centerInRoot = Offset.Unspecified
    var origin = Offset.Unspecified
        private set

    fun open() {
        origin = centerInRoot
        navigate()
    }
}

internal fun revealRadius(center: Offset, size: Size): Float =
    hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))

internal val ThemeRevealSpec = tween<Float>(460, easing = PageEasing)

internal data class ThemeSource(val mode: Appearance, val dynamic: Boolean, val systemDark: Boolean) {
    val light = !mode.isDark(systemDark)
}

internal class ThemeWave(val center: Offset, val size: Size) {
    val extent = revealRadius(center, size)
    var radius by mutableFloatStateOf(0f)
    private val status = (center - Offset(size.width / 2f, 0f)).getDistance()
    private val navigation = (center - Offset(size.width / 2f, size.height)).getDistance()
    val coversStatus get() = radius >= status
    val coversNavigation get() = radius >= navigation
}

/** Each wave reveals the next clean frame. Only the newest wave reveals the live page. */
internal class ThemeLayers<T : Any>(private val bars: ThemeBars) {
    private class Layer<T>(val source: ThemeSource, val frame: T, val wave: ThemeWave)
    private var layers by mutableStateOf<List<Layer<T>>>(emptyList())

    fun cached(source: ThemeSource): T? = layers.firstOrNull { it.source == source }?.frame

    fun start(source: ThemeSource, frame: T, wave: ThemeWave) {
        layers = layers + Layer(source, frame, wave)
        updateBars()
    }

    fun advance(wave: ThemeWave, progress: Float) {
        wave.radius = progress * wave.extent
        updateBars()
    }

    fun finish(wave: ThemeWave) {
        val index = layers.indexOfFirst { it.wave === wave }
        if (index < 0) return
        // Once this wave covers the viewport, none of the older layers can be visible.
        layers = layers.drop(index + 1)
        updateBars()
    }

    fun clear() {
        layers = emptyList()
        bars.clear()
    }

    fun draw(paint: (frame: T?, mask: ThemeWave?) -> Unit) {
        var mask: ThemeWave? = null
        for (layer in layers) {
            paint(layer.frame, mask)
            mask = layer.wave
        }
        paint(null, mask)
    }

    private fun updateBars() {
        // The last circle to cover each midpoint determines the visible background there.
        val status = layers.indexOfLast { it.wave.coversStatus } + 1
        val navigation = layers.indexOfLast { it.wave.coversNavigation } + 1
        bars.statusLight = layers.getOrNull(status)?.source?.light
        bars.navigationLight = layers.getOrNull(navigation)?.source?.light
    }
}

@Composable
internal fun rememberThemeReveal(bars: ThemeBars): ThemeReveal {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    return remember(layer, scope, bars) { ThemeReveal(layer, scope, bars) }
}

/** Record just the live settings page, never a composite containing a partially drawn circle. */
internal class ThemeReveal(
    private val layer: GraphicsLayer,
    private val scope: CoroutineScope,
    bars: ThemeBars,
) {
    private val layers = ThemeLayers<ImageBitmap>(bars)
    private var origin = Offset.Zero
    private var viewport = Size.Zero

    val modifier = Modifier.onGloballyPositioned {
        origin = it.positionInRoot()
        if (viewport != it.size.toSize()) {
            viewport = it.size.toSize()
            layers.clear()
        }
    }.drawWithCache {
        val mask = Path()
        onDrawWithContent {
            layer.record { this@onDrawWithContent.drawContent() }
            layers.draw { frame, wave ->
                if (wave == null) {
                    if (frame == null) drawLayer(layer) else drawImage(frame)
                } else if (wave.radius > 0f) {
                    mask.reset()
                    mask.addOval(Rect(wave.center, wave.radius))
                    clipPath(mask) {
                        if (frame == null) drawLayer(layer) else drawImage(frame)
                    }
                }
            }
        }
    }

    private suspend fun capture(source: ThemeSource): ImageBitmap? {
        if (viewport.isEmpty() || layer.size.toSize() != viewport) return null
        layers.cached(source)?.let { return it }
        // If the renderer cannot retain a frame, the setting should still take effect.
        return try {
            layer.toImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun change(centerInRoot: Offset, source: ThemeSource, apply: () -> Unit) {
        scope.launch {
            val enabled = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
            val previous = if (enabled && centerInRoot.isSpecified) capture(source) else null
            if (previous == null) {
                layers.clear()
                apply()
                return@launch
            }
            val wave = ThemeWave(centerInRoot - origin, viewport)
            layers.start(source, previous, wave)
            try {
                apply()
                animate(0f, 1f, animationSpec = ThemeRevealSpec) { progress, _ ->
                    layers.advance(wave, progress)
                }
            } finally {
                layers.finish(wave)
            }
        }
    }
}

@Composable
internal fun SettingsLayer(visible: Boolean, trigger: SettingsTrigger, content: @Composable (Boolean) -> Unit) {
    AnimatedVisibility(
        visible, enter = EnterTransition.None, exit = ExitTransition.None, label = "设置圆形展开",
    ) {
        // The visibility transition retains the surface for the reverse animation, even when
        // Back interrupts the opening animation. The page underneath keeps its scroll state.
        val phase = transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) tween(430, easing = PageEasing)
                else tween(320, easing = CubicBezierEasing(.44f, 0f, .58f, 1f))
            },
            label = "设置展开半径",
        ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
        var origin by remember { mutableStateOf(Offset.Zero) }
        Surface(
            modifier = Modifier.fillMaxSize()
                .activeDuringTransition(visible && transition.currentState == EnterExitState.Visible)
                .onGloballyPositioned { origin = it.positionInRoot() }
                .drawWithCache {
                    val gear = trigger.origin
                    val center = if (gear.isSpecified) gear - origin else Offset(size.width, 0f)
                    val extent = revealRadius(center, size)
                    val mask = Path()
                    onDrawWithContent {
                        val value = phase.value
                        if (value >= 1f) {
                            drawContent()
                        } else if (value > 0f) {
                            mask.reset()
                            mask.addOval(Rect(center, extent * value))
                            clipPath(mask) { this@onDrawWithContent.drawContent() }
                        }
                    }
                },
        ) { content(visible && transition.currentState == EnterExitState.Visible) }
    }
}

// Outgoing surfaces may still be on screen when a second tap lands.
internal fun Modifier.activeDuringTransition(active: Boolean): Modifier =
    if (active) this else clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/** One-shot reveal. The frame clock handles system animation scaling, including disabled motion. */
@Composable
internal fun Modifier.reveal(lift: Int = 12, delayMillis: Int = 0, initialScale: Float = .97f): Modifier {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(Unit) { phase.animateTo(1f, tween(320, delayMillis, Settle)) }
    return graphicsLayer {
        val remaining = 1f - phase.value
        alpha = phase.value
        translationY = lift.dp.toPx() * remaining
        scaleX = 1f - (1f - initialScale) * remaining
        scaleY = scaleX
    }
}

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) .965f else 1f,
        if (pressed) tween(85) else spring(dampingRatio = .62f, stiffness = 580f),
        label = "按下与回弹",
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

@Composable
internal fun ActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick, modifier = modifier.pressFeedback(source),
        enabled = enabled, interactionSource = source, content = content,
    )
}
