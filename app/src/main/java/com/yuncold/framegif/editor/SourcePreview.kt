package com.yuncold.framegif.editor

import android.graphics.Bitmap
import android.view.TextureView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.engine.GifEngine
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.queue.ImportedVideo
import com.yuncold.framegif.ui.Settle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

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
                    if (player.mode == PreviewMode.STILL) {
                        StillPreview(video, player)
                    } else {
                        AndroidView(
                            factory = { TextureView(it).apply { player.attach(this) } },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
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
            PreviewTransport(player, info.durationMs, end)
        }
    }
}

@Composable
private fun PreviewTransport(player: SourcePlayer, duration: Long, end: Long) {
    val pos = player.position
    val still = player.mode == PreviewMode.STILL
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val replay = pos >= end - 1L
        if (!still) {
            FilledIconButton(onClick = player::toggle, enabled = player.mode == PreviewMode.VIDEO) {
                Crossfade(replay && !player.playing, animationSpec = tween(140), label = "重播") { ended ->
                    if (ended) Icon(Icons.Default.Refresh, "重新播放选段")
                    else PlayPauseIcon(player.playing)
                }
            }
        }
        Slider(
            value = (pos.toDouble() / duration).toFloat().coerceIn(0f, 1f),
            onValueChange = { player.seek((it * duration.toDouble()).roundToLong(), dragging = true) },
            onValueChangeFinished = player::finishScrub,
            modifier = Modifier.weight(1f),
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(clock(pos), style = MaterialTheme.typography.labelLarge)
            Text(
                if (still) "单帧预览" else "原片 ${clock(duration, false)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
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

@Composable
private fun StillPreview(video: ImportedVideo, player: SourcePlayer) {
    val context = LocalContext.current.applicationContext
    var frame by remember(video.id) { mutableStateOf<Bitmap?>(null) }
    var error by remember(video.id) { mutableStateOf(false) }
    LaunchedEffect(player) {
        // Let one extraction finish even if more positions arrive, then take the latest.
        snapshotFlow { player.position to player.scrubbing }.conflate().collect { (requested, dragging) ->
            val bitmap = try {
                withContext(Dispatchers.IO) {
                    GifEngine.previewFrame(
                        context, video.uri, requested.coerceAtMost(video.info.durationMs - 1),
                        maxSize = if (dragging) 480 else 960,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!player.scrubbing && (dragging || requested != player.position)) return@collect
            if (bitmap != null || !player.scrubbing) {
                error = bitmap == null
                frame = bitmap
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val current = frame
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(), contentDescription = "当前原片画面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
            )
        } else if (error) {
            Text("此处无法预览\n可拖动进度或尝试导出", Modifier.padding(8.dp), color = Color.White)
        } else {
            CircularProgressIndicator(Modifier.size(30.dp), color = Color.White)
        }
    }
}
