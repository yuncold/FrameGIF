// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.yuncold.framegif.queue.ConversionQueue
import com.yuncold.framegif.queue.ConversionTask
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Size as AndroidSize
import androidx.compose.ui.graphics.lerp as lerpColor

private fun ConversionTask.details(): String {
    val bytes = when {
        sizeBytes >= 1048576L -> String.format(Locale.ROOT, "%.2f MB", sizeBytes / 1048576.0)
        sizeBytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", sizeBytes / 1024.0)
        else -> "$sizeBytes B"
    }
    return if (width > 0 && height > 0) "$width × $height  ·  $bytes" else bytes
}

@Composable
internal fun HistoryScreen(
    history: List<ConversionTask>,
    queue: ConversionQueue,
    settings: SettingsTrigger,
    preview: (ConversionTask, ResultOrigin) -> Unit,
    create: () -> Unit,
    selectedId: String?,
) {
    var clear by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageHeading("我的作品", settings) }
        if (history.isEmpty()) item {
            BlankSlate("还没有作品", "转换成功的 GIF 会保存在相册，也能在这里预览和分享。", create)
        } else {
            item {
                SectionTitle("已保存 · ${history.size}", "清空记录") { clear = true }
                Text("相册 / Pictures / FrameGIF", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(history, key = { it.id }) { task ->
                ResultRow(
                    task,
                    onOpen = { preview(task, it) },
                    modifier = Modifier.animateItem(),
                    hidden = task.id == selectedId,
                )
            }
        }
    }
    if (clear) ConfirmAction(
        title = "清空作品记录？", detail = "从列表中移除全部记录。相册中的 GIF 会保留。",
        positive = "清空记录", dismiss = { clear = false }, accept = { queue.clearHistory() },
    )
}

internal data class ResultOrigin(val bounds: Rect?, val thumbnail: ImageBitmap?)

private class ResultCoordinates(var value: LayoutCoordinates? = null)

@Composable
internal fun ResultRow(
    result: ConversionTask,
    onOpen: (ResultOrigin) -> Unit,
    modifier: Modifier = Modifier,
    savedPhase: State<Float>? = null,
    hidden: Boolean = false,
) {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(initialValue = null, result.outputUri) {
        value = withContext(Dispatchers.IO) {
            result.outputUri?.let { uri ->
                runCatching { context.contentResolver.loadThumbnail(uri, AndroidSize(224, 224), null).asImageBitmap() }
                    .getOrNull()
            }
        }
    }
    val coordinates = remember { ResultCoordinates() }
    val source = remember { MutableInteractionSource() }
    val visibility = if (hidden) Modifier.graphicsLayer { alpha = 0f } else Modifier
    Surface(
        onClick = {
            val bounds = coordinates.value?.takeIf { it.isAttached }?.boundsInRoot()?.takeUnless { it.isEmpty }
            onOpen(ResultOrigin(bounds, thumb))
        },
        modifier = modifier.onGloballyPositioned { coordinates.value = it }.then(visibility).pressFeedback(source),
        interactionSource = source,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) { ResultRowContent(result, thumb, savedPhase) }
}

@Composable
private fun ResultRowContent(result: ConversionTask, image: ImageBitmap?, savedPhase: State<Float>? = null) {
    val date = remember(result.finishedAt, result.createdAt) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(result.finishedAt ?: result.createdAt))
    }
    Row(
        Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(Modifier.size(76.dp), color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Box(contentAlignment = Alignment.Center) {
                if (image == null) Text("GIF", style = MaterialTheme.typography.titleMedium)
                else Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (savedPhase != null) SavedMark(savedPhase)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(result.outputName ?: result.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(result.details(), style = MaterialTheme.typography.bodyMedium)
            Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            result.warning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary) }
        }
        Icon(Icons.Default.PlayArrow, "预览动图", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun SavedMark(phase: State<Float>) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val time = phase.value
        val opacity = ((1f - time) / .24f).coerceIn(0f, 1f)
        val radius = Settle.transform((time / .23f).coerceAtMost(1f)) * size.minDimension * .36f
        drawCircle(colors.secondary, radius, alpha = opacity)
        val a = center + Offset(-.43f, -.01f) * radius
        val b = center + Offset(-.10f, .31f) * radius
        val c = center + Offset(.47f, -.31f) * radius
        val stroke = colors.onSecondary.copy(alpha = opacity)
        val progress = ((time - .12f) / .32f).coerceIn(0f, 1f)
        if (progress > 0f) drawLine(stroke, a, lerp(a, b, (progress * 3f).coerceAtMost(1f)), radius * .14f, StrokeCap.Round)
        if (progress > 1f / 3f) drawLine(stroke, b, lerp(b, c, progress * 1.5f - .5f), radius * .14f, StrokeCap.Round)
    }
}

private sealed interface Preview {
    data object Loading : Preview
    data object Failed : Preview
    class Ready(val image: Drawable) : Preview
}

@Composable
private fun rememberGif(uri: Uri?): Preview {
    val resolver = LocalContext.current.contentResolver
    val preview by produceState<Preview>(Preview.Loading, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val source = ImageDecoder.createSource(resolver, requireNotNull(uri))
                // Limit only the displayed bitmap. Shares always refer to the original MediaStore URI.
                val image = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                    val size = info.size
                    val ratio = 1280.0 / maxOf(size.width, size.height)
                    if (ratio < 1.0) decoder.setTargetSize(
                        (size.width * ratio).roundToInt().coerceAtLeast(1),
                        (size.height * ratio).roundToInt().coerceAtLeast(1),
                    )
                }
                Preview.Ready(image)
            }.getOrElse { Preview.Failed }
        }
    }
    return preview
}

internal val ResultOpenSpec = tween<Float>(410, easing = CubicBezierEasing(.19f, .72f, .22f, 1f))
internal val ResultCloseSpec = tween<Float>(300, easing = CubicBezierEasing(.38f, 0f, .25f, 1f))

/** Both directions share the same path. Width leads height as the tile unfolds. */
internal fun resultBounds(origin: Rect, target: Rect, fraction: Float): Rect {
    val p = fraction.coerceIn(0f, 1f)
    val horizontal = lerp(origin, target, p + .48f * p * (1f - p))
    val vertical = lerp(origin, target, p)
    return Rect(horizontal.left, vertical.top, horizontal.right, vertical.bottom)
}

@Composable
internal fun ResultPreview(
    result: ConversionTask,
    queue: ConversionQueue,
    origin: ResultOrigin,
    hostPosition: Offset,
    edit: ((Uri) -> Unit)?,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val preview = rememberGif(result.outputUri)
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var remove by rememberSaveable { mutableStateOf(false) }
    fun open(share: Boolean) {
        val uri = result.outputUri ?: return
        scope.launch {
            val readable = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true }
                    .getOrDefault(false)
            }
            error = when {
                !readable -> "找不到文件，请确认 GIF 仍然保存在相册中。"
                else -> runCatching {
                    context.startActivity(if (share) queue.shareIntent(uri) else queue.viewIntent(uri))
                    null
                }.getOrElse { "没有可用的应用，或文件无法访问。" }
            }
        }
    }
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val dismiss: () -> Unit = { closing = true }
    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, ResultCloseSpec)
            close()
        } else {
            progress.animateTo(1f, ResultOpenSpec)
        }
    }
    BackHandler(onBack = dismiss)
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val left = safe.getLeft(density, direction).toFloat()
        val top = safe.getTop(density).toFloat()
        val right = constraints.maxWidth - safe.getRight(density, direction).toFloat()
        val bottom = constraints.maxHeight - safe.getBottom(density).toFloat()
        val target = with(density) {
            val width = (right - left - 32.dp.toPx()).coerceIn(1f, 540.dp.toPx())
            val height = (bottom - top - 32.dp.toPx()).coerceAtLeast(1f)
            Rect(Offset((left + right - width) / 2f, (top + bottom - height) / 2f), Size(width, height))
        }
        val source = origin.bounds?.translate(-hostPosition.x, -hostPosition.y) ?: with(density) {
            val width = minOf(target.width, 240.dp.toPx())
            val height = minOf(target.height, 100.dp.toPx())
            Rect(target.center - Offset(width / 2f, height / 2f), Size(width, height))
        }
        val hitSource = remember { MutableInteractionSource() }
        Box(Modifier.matchParentSize()
            .drawBehind { drawRect(colors.scrim.copy(alpha = .40f * progress.value)) }
            .clickable(interactionSource = hitSource, indication = null, onClick = dismiss)
            .clearAndSetSemantics {})

        val phase = progress.value
        val moving = closing || phase < 1f
        val bounds = resultBounds(source, target, phase)
        Surface(
            Modifier.absoluteOffset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                // Keep empty parts of the panel from falling through to the backdrop.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            shape = RoundedCornerShape((16f + 12f * phase).dp),
            color = lerpColor(colors.surfaceContainer, colors.surfaceContainerLow, phase),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (phase < .36f) {
                    Box(Modifier.align(Alignment.TopCenter)
                        .wrapContentSize(Alignment.TopCenter, unbounded = true)
                        .requiredSize(with(density) { source.width.toDp() }, with(density) { source.height.toDp() })
                        .graphicsLayer { alpha = (1f - progress.value / .36f).coerceIn(0f, 1f) }
                        .clearAndSetSemantics {}) {
                        ResultRowContent(result, origin.thumbnail)
                    }
                }
                if (phase > .16f) {
                    // Keep text and the preview at their final layout size while the outline expands.
                    Column(Modifier.align(Alignment.TopCenter)
                        .wrapContentSize(Alignment.TopCenter, unbounded = true)
                        .requiredSize(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                        .graphicsLayer { alpha = ((progress.value - .16f) / .58f).coerceIn(0f, 1f) }
                        .activeDuringTransition(!moving)
                        .padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("作品预览", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            IconButton(onClick = dismiss) { Icon(Icons.Default.Close, "关闭预览") }
                        }
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val height = (LocalConfiguration.current.screenHeightDp * .38f).dp.coerceIn(150.dp, 380.dp)
                            Surface(
                                Modifier.fillMaxWidth().height(height),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    when (preview) {
                                        Preview.Loading -> Busy()
                                        Preview.Failed -> Text("无法预览，请检查文件是否已移动或删除。", Modifier.padding(18.dp))
                                        is Preview.Ready -> {
                                            val drawable = preview.image
                                            AndroidView(
                                                modifier = Modifier.fillMaxSize(),
                                                factory = { owner ->
                                                    ImageView(owner).apply {
                                                        contentDescription = "动图 ${result.outputName ?: result.name}"
                                                        scaleType = ImageView.ScaleType.FIT_CENTER
                                                        setImageDrawable(drawable)
                                                    }
                                                },
                                            )
                                            LifecycleStartEffect(drawable) {
                                                val animation = drawable as? android.graphics.drawable.Animatable
                                                animation?.start()
                                                onStopOrDispose { animation?.stop() }
                                            }
                                        }
                                    }
                                }
                            }
                            Text(result.outputName ?: result.name, style = MaterialTheme.typography.titleMedium)
                            Text(result.details(), style = MaterialTheme.typography.bodyMedium)
                            Text("保存到 Pictures/FrameGIF", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            result.warning?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            ActionButton(
                                onClick = { open(true) }, enabled = result.outputUri != null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            ) {
                                Icon(Icons.Default.Share, null)
                                Spacer(Modifier.width(8.dp))
                                Text("分享 GIF")
                            }
                            OutlinedButton(
                                onClick = { result.outputUri?.let { edit?.invoke(it) } },
                                enabled = edit != null && result.outputUri != null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("再次编辑") }
                            OutlinedButton(
                                onClick = { open(false) }, enabled = result.outputUri != null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("用其他应用打开") }
                            TextButton(onClick = { remove = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text("移除这条记录", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
    if (remove) ConfirmAction(
        title = "移除作品记录？", detail = "相册中的 GIF 会保留。", positive = "移除记录",
        dismiss = { remove = false }, accept = { close(); queue.removeTask(result.id) },
    )
}
