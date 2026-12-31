// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.queue.ImportedVideo
import com.yuncold.framegif.ui.Settle
import kotlin.math.abs

@Composable
internal fun SourcePreview(
    video: ImportedVideo,
    player: SourcePlayer,
    settings: GifSettings,
    cropMode: Boolean,
    landscapeHeight: Dp?,
    onCrop: (CropRect) -> Unit,
) {
    val info = video.info
    val end = settings.endMs ?: info.durationMs
    SideEffect { player.setTrim(settings.startMs, end) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    // Keep the video surface and touch coordinates stationary while tools slide underneath.
    val height = landscapeHeight ?: (LocalConfiguration.current.screenHeightDp * .31f).coerceIn(158f, 320f).dp
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(height).background(Color(0xff101015)).padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                val aspect = (info.width * info.pixelAspectRatio / info.height).toFloat().coerceIn(.01f, 100f)
                val width = minOf(maxWidth, maxHeight * aspect)
                Box(Modifier.size(width, width / aspect)) {
                    AndroidView(
                        factory = { TextureView(it).apply { player.attach(this) } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (player.mode == PreviewMode.LOADING) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White)
                    }
                    CropOverlay(
                        rect = settings.effectiveCrop(info),
                        editing = cropMode,
                        locked = settings.aspect != null,
                        onCrop = onCrop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (player.mode == PreviewMode.RETRY) {
                Text(
                    "暂时无法播放。点播放键重试，或继续编辑并导出。",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            PreviewTransport(player, info.durationMs, info.codec == "gif")
        }
    }
}

@Composable
private fun PreviewTransport(player: SourcePlayer, duration: Long, gif: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledIconButton(onClick = player::toggle, enabled = player.mode != PreviewMode.LOADING) {
            PlayPauseIcon(player.playing)
        }
        PreviewSlider(player, duration, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            PreviewTime(player, duration)
            Text(
                remember(duration, gif) { if (gif) "GIF ${clock(duration)}" else "原片 ${clock(duration, false)}" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun PreviewTime(player: SourcePlayer, duration: Long) {
    // Timestamp changes must never resize the weighted slider, even across the hour boundary.
    val style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val width = remember(duration, style, measurer, density) {
        with(density) { measurer.measure(clock(duration), style, softWrap = false).size.width.toDp() }
    }
    Text(clock(player.position), Modifier.width(width), style = style, textAlign = TextAlign.End, maxLines = 1)
}

private val PreviewThumbWidth = 4.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSlider(player: SourcePlayer, duration: Long, modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var dragged by remember(player) { mutableStateOf<Float?>(null) }
    Box(modifier) {
        // Retain the Material track, keyboard controls and accessibility actions.
        Slider(
            value = displayedPreviewFraction(player.position, duration, dragged),
            onValueChange = { player.seek(previewPositionAtFraction(it, duration)) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "预览进度" },
            interactionSource = remember { MutableInteractionSource() },
            thumb = {
                Box(Modifier.size(PreviewThumbWidth, 44.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
            },
        )
        // This sibling owns touch input exclusively. Keep geometry stable for the entire gesture.
        Box(Modifier.matchParentSize().pointerInput(player, duration, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val drag = PreviewDrag(size.width, PreviewThumbWidth.roundToPx(), rtl, 1.25.dp.toPx())
                val tap = drag.fractionAt(down.position.x)
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (!change.pressed) {
                            if (dragged == null) player.seek(previewPositionAtFraction(tap, duration))
                            change.consume()
                            break
                        }
                        if (dragged == null) {
                            val delta = change.position - down.position
                            if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                            if (abs(delta.x) < viewConfiguration.touchSlop) continue
                        }
                        change.consume()
                        val target = drag.fractionAt(change.position.x)
                        if (target != dragged) {
                            dragged = target
                            player.seek(previewPositionAtFraction(target, duration), dragging = true)
                        }
                    }
                } finally {
                    if (dragged != null) player.finishScrub()
                    dragged = null
                }
            }
        })
    }
}

@Composable
private fun PlayPauseIcon(playing: Boolean) {
    val tint = LocalContentColor.current
    val phase = animateFloatAsState(if (playing) 1f else 0f, tween(205, easing = Settle), label = "播放与暂停")
    val path = remember { Path() }
    Canvas(Modifier.size(24.dp).semantics { contentDescription = if (playing) "暂停预览" else "播放原片选段" }) {
        // Split the triangle into two trapezoids and open the gap between the bars.
        val t = phase.value
        fun bar(x1: Float, x2: Float, inset1: Float, inset2: Float) {
            val left = x1 * size.width
            val right = x2 * size.width
            val y1 = inset1 * size.height
            val y2 = inset2 * size.height
            path.reset()
            path.moveTo(left, y1)
            path.lineTo(right, y2)
            path.lineTo(right, size.height - y2)
            path.lineTo(left, size.height - y1)
            path.close()
            drawPath(path, tint)
        }
        bar(.25f, .54f - .12f * t, .15f, .32f - .17f * t)
        bar(.53f + .05f * t, .84f - .09f * t, .32f - .17f * t, .5f - .35f * t)
    }
}
