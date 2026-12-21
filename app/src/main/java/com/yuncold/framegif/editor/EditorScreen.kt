// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.queue.ExportRequest
import com.yuncold.framegif.queue.ImportedVideo
import com.yuncold.framegif.ui.ActionButton
import com.yuncold.framegif.ui.Settle
import com.yuncold.framegif.ui.activeDuringTransition
import com.yuncold.framegif.ui.siblingMotion

private enum class Tool(val title: String) { CLIP("截取"), CROP("画面"), MOTION("播放"), COLOR("画质") }
private enum class Dialog { QUIT, RESET, SYNC }

@Composable
fun EditorScreen(
    videos: List<ImportedVideo>,
    onBack: () -> Unit,
    onSubmit: (List<ExportRequest>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (videos.isEmpty()) return
    val ids = remember(videos) { videos.map { it.id } }
    var selectedId by rememberSaveable(ids) { mutableStateOf(videos.first().id) }
    val current = videos.firstOrNull { it.id == selectedId } ?: videos.first()
    val info = current.info
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var tool by rememberSaveable { mutableStateOf(Tool.CLIP) }
    var drafts by rememberSaveable(ids) { mutableStateOf(hashMapOf<String, Draft>()) }
    val default = remember { Draft() }
    val draft = drafts[current.id] ?: default
    val settings = draft.settings
    val player = remember(current.id) { SourcePlayer(current, settings.startMs) }
    val requests = remember(videos, drafts) {
        videos.mapNotNull { video ->
            val edit = drafts[video.id] ?: default
            if (edit.included) ExportRequest(video, edit.settings) else null
        }
    }
    val invalid = remember(requests) {
        requests.firstNotNullOfOrNull { req ->
            req.options.validationError(req.video.info)?.let { req.video to it }
        }
    }
    fun revise(value: Draft) {
        drafts = HashMap(drafts).apply { put(current.id, value) }
    }
    val update: (GifSettings) -> Unit = { revise(draft.copy(settings = it)) }
    fun back() {
        player.pause()
        if (drafts.values.any { it != default }) dialog = Dialog.QUIT else onBack()
    }
    BackHandler { back() }
    val wide = LocalConfiguration.current.screenWidthDp >= 640
    Box(modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = if (wide) 1140.dp else 720.dp).fillMaxSize()) {
            EditorHeader(
                video = current, changed = settings != default.settings,
                onBack = ::back, reset = { player.pause(); dialog = Dialog.RESET },
            )
            key(current.id) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val split = maxWidth >= 620.dp && (maxHeight < 540.dp || maxWidth >= 840.dp)
                    val landscapeHeight = if (split) (maxHeight - 80.dp).coerceIn(108.dp, 520.dp) else null
                    val preview: @Composable () -> Unit = {
                        SourcePreview(current, player, settings, tool == Tool.CROP, landscapeHeight) { crop ->
                            update(settings.copy(crop = crop))
                        }
                    }
                    val controls: @Composable () -> Unit = {
                        if (videos.size > 1) {
                            VideoPicker(
                                videos = videos, drafts = drafts, current = current,
                                onPick = { selectedId = it },
                                onInclude = { revise(draft.copy(included = it)) },
                                onSync = { player.pause(); dialog = Dialog.SYNC },
                            )
                        }
                        if (!split) preview()
                        ToolSelector(tool) { tool = it }
                        AnimatedContent(
                            tool, Modifier.fillMaxWidth(), label = "编辑工具面板",
                            transitionSpec = { siblingMotion(targetState.ordinal > initialState.ordinal) },
                        ) { panel ->
                            Column(
                                Modifier.fillMaxWidth().activeDuringTransition(panel == tool),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                when (panel) {
                                    Tool.CLIP -> ClipPanel(info, player, settings, update)
                                    Tool.CROP -> CropPanel(info, settings, update)
                                    Tool.MOTION -> MotionPanels(info, settings, update)
                                    Tool.COLOR -> QualityPanels(settings, update)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (split) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                                preview()
                            }
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) { controls() }
                    }
                }
            }
            ExportBar(
                video = current,
                draft = draft,
                count = requests.size,
                batch = videos.size > 1,
                invalid = invalid,
                onErrorClick = { selectedId = it.id },
            ) {
                player.pause()
                if (requests.isNotEmpty() && invalid == null) onSubmit(requests)
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        Dialog.QUIT, Dialog.RESET -> {
            val exit = dialog == Dialog.QUIT
            AlertDialog(
                onDismissRequest = close,
                title = { Text(if (exit) "退出编辑？" else "重置当前素材？") },
                text = { Text(if (exit) "已选素材会保留，本次参数调整将丢失。" else "当前素材的截取、裁剪和导出参数都会恢复默认值。") },
                confirmButton = {
                    TextButton(onClick = {
                        close()
                        if (exit) onBack() else {
                            update(default.settings)
                            player.seek(0)
                        }
                    }) { Text(if (exit) "放弃并退出" else "重置") }
                },
                dismissButton = { TextButton(onClick = close) { Text("取消") } },
            )
        }
        Dialog.SYNC -> SyncDialog(videos.size - 1, close) { trim, crop ->
            drafts = HashMap(drafts).apply {
                for (other in videos) {
                    if (current.id == other.id) continue
                    val old = get(other.id) ?: default
                    val value = settings.copyToVideo(info, other.info, old.settings, trim, crop)
                    put(other.id, old.copy(settings = value))
                }
            }
            close()
        }
        null -> Unit
    }
}

@Composable
private fun EditorHeader(video: ImportedVideo, changed: Boolean, onBack: () -> Unit, reset: () -> Unit) {
    val info = video.info
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回创作页") }
        Column(Modifier.weight(1f)) {
            Text(video.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Hint("${info.width} × ${info.height}  ·  ${clock(info.durationMs, false)}  ${info.codec.uppercase()}")
        }
        TextButton(onClick = reset, enabled = changed) { Text("重置") }
    }
}

/** Measured in tab widths, so the two edges can reverse independently on a second tap. */
internal class ToolHighlight(lead: Float, tail: Float) {
    private val start = minOf(lead, tail)
    private val end = maxOf(lead, tail) + 1f
    val width = end - start
    fun left(rtl: Boolean) = if (rtl) Tool.entries.size - end else start

    fun coverage(index: Int): Float {
        val center = index + .5f
        return (.5f + 4f * minOf(center - start, end - center)).coerceIn(0f, 1f)
    }
}

@Composable
private fun ToolSelector(current: Tool, onPick: (Tool) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val target = current.ordinal.toFloat()
    val lead by animateFloatAsState(target, tween(225, easing = Settle), label = "工具指示条前缘")
    val tail by animateFloatAsState(target, tween(315, easing = Settle), label = "工具指示条后缘")
    val indicator = ToolHighlight(lead, tail)
    Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp)) {
        Row(
            modifier = Modifier.selectableGroup().fillMaxWidth().padding(4.dp).drawBehind {
                val column = size.width / Tool.entries.size
                val x = indicator.left(layoutDirection == LayoutDirection.Rtl) * column
                drawRoundRect(
                    scheme.primary, Offset(x, 0f), Size(indicator.width * column, size.height),
                    CornerRadius(size.height / 2f),
                )
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tool.entries.forEach { tool ->
                val coverage = indicator.coverage(tool.ordinal)
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .selectable(current == tool, role = Role.Tab, onClick = { onPick(tool) })
                        .heightIn(min = 44.dp).padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tool.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        color = lerp(scheme.onSurfaceVariant, scheme.onPrimary, coverage),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportBar(
    video: ImportedVideo,
    draft: Draft,
    count: Int,
    batch: Boolean,
    invalid: Pair<ImportedVideo, String>?,
    onErrorClick: (ImportedVideo) -> Unit,
    submit: () -> Unit,
) {
    val options = draft.settings
    val size = options.outputSize(video.info)
    val issue = options.validationError(video.info)
    val message = when {
        count == 0 -> "请至少勾选一个素材导出"
        draft.included && issue != null -> issue
        invalid != null -> "${invalid.first.name.take(16)} · ${invalid.second}，点此切换素材"
        else -> null
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(Modifier.fillMaxWidth().animateContentSize(tween(200, easing = Settle)).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (message != null) {
                val jump = invalid != null && invalid.first.id != video.id && (!draft.included || issue == null)
                Text(
                    message,
                    modifier = Modifier.fillMaxWidth().clickable(enabled = jump) { invalid?.first?.let(onErrorClick) }
                        .padding(bottom = 6.dp),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (draft.included) "${size.width} × ${size.height} · ${options.fps} fps" else "当前素材将跳过",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Hint("保存至相册 / FrameGIF")
                }
                ActionButton(onClick = submit, enabled = message == null, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (batch) "导出 $count 张" else "导出 GIF")
                }
            }
        }
    }
}
