// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.queue.ConversionTask
import com.yuncold.framegif.queue.ImportedVideo
import com.yuncold.framegif.queue.QueueState
import java.util.Locale

@Composable
internal fun StudioScreen(
    state: QueueState,
    pick: () -> Unit,
    settings: SettingsTrigger,
    edit: () -> Unit,
    remove: (String) -> Unit,
    cancelImport: () -> Unit,
    showTasks: () -> Unit,
    showHistory: () -> Unit,
    preview: (ConversionTask, ResultOrigin) -> Unit,
    selectedId: String?,
) {
    val active = state.tasks.filter { it.active }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("studio-heading") { PageHeading("帧影 GIF", settings, brand = true) }
        when {
            state.importing -> item("importing") {
                val progress = animateFloatAsState(
                    state.imported.toFloat() / state.importTotal.coerceAtLeast(1),
                    tween(195, easing = Settle), label = "素材读取进度",
                )
                Surface(Modifier.animateItem(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Busy()
                            Spacer(Modifier.width(12.dp))
                            Text("读取素材信息", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        }
                        LinearProgressIndicator(
                            progress = { progress.value },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${state.imported} / ${state.importTotal}", Modifier.weight(1f))
                            TextButton(onClick = cancelImport) { Text("取消导入") }
                        }
                    }
                }
            }
            state.videos.isNotEmpty() -> {
                item("sources") {
                    Surface(Modifier.animateItem(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.fillMaxWidth().padding(18.dp)) {
                            SectionTitle("素材 · ${state.videos.size}", "继续添加", pick)
                            Spacer(Modifier.height(12.dp))
                            ActionButton(onClick = edit, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                                Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("编辑素材")
                            }
                        }
                    }
                }
                items(state.videos, key = { "source-${it.id}" }) { source ->
                    VideoItem(source, remove, Modifier.animateItem())
                }
            }
            else -> item("pick") { ImportCard(pick, Modifier.animateItem()) }
        }
        if (active.isNotEmpty()) item("active") {
            Surface(
                modifier = Modifier.animateItem(),
                onClick = showTasks, shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("查看转换队列 · ${active.size} 项", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(active.first().name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (state.history.isNotEmpty()) {
            item("recent") { SectionTitle("最近作品", "查看全部", showHistory) }
            items(state.history.take(3), key = { "result-${it.id}" }) { result ->
                ResultRow(
                    result, onOpen = { preview(result, it) }, modifier = Modifier.animateItem(),
                    hidden = result.id == selectedId,
                )
            }
        } else if (!state.importing && state.videos.isEmpty()) {
            item("hint") {
                Surface(Modifier.animateItem().reveal(delayMillis = 115), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("想让 GIF 更小？", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "先截取精彩片段，再降低宽度或帧率。也可以设置目标大小，让帧影尝试压缩。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportCard(pick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val palette = remember(colors) { FramePalette(colors) }
    val tint = if (palette.light) {
        Modifier.background(Brush.linearGradient(listOf(palette.cardStart, palette.cardEnd)))
    } else Modifier
    Surface(
        modifier = modifier.reveal(lift = 16),
        color = palette.cardStart,
        contentColor = palette.title,
        shape = if (palette.light) MaterialTheme.shapes.extraLarge
        else RoundedCornerShape(topStart = 32.dp, topEnd = 52.dp, bottomEnd = 32.dp, bottomStart = 32.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().then(tint).padding(22.dp)) {
            val wide = maxWidth >= 480.dp && LocalDensity.current.fontScale < 1.4f
            val intro: @Composable () -> Unit = {
                Text(
                    "制作 GIF", Modifier.semantics { heading() },
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "视频转 GIF，也能重新编辑动图", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge, color = palette.subtitle,
                )
                Spacer(Modifier.height(22.dp))
                ActionButton(
                    onClick = pick,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).reveal(lift = 8, delayMillis = 80),
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("选择视频或 GIF", style = MaterialTheme.typography.titleMedium)
                }
            }
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    FrameArt(Modifier.weight(1f))
                    Column(Modifier.weight(1.2f), horizontalAlignment = Alignment.CenterHorizontally) { intro() }
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    FrameArt(Modifier.width(222.dp))
                    Spacer(Modifier.height(12.dp))
                    intro()
                }
            }
        }
    }
}

@Composable
private fun VideoItem(source: ImportedVideo, remove: (String) -> Unit, modifier: Modifier) {
    val seconds = source.info.durationMs / 1000L
    val time = String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L)
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${source.info.width} × ${source.info.height}  ·  $time",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { remove(source.id) }) { Icon(Icons.Default.Close, "移除素材 ${source.name}") }
        }
    }
}
