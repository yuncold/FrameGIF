// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.queue.ConversionQueue
import com.yuncold.framegif.queue.ConversionTask
import com.yuncold.framegif.queue.QueueState
import com.yuncold.framegif.queue.TaskStatus

internal val ConversionTask.active: Boolean
    get() = status == TaskStatus.RUNNING || status == TaskStatus.QUEUED

@Composable
internal fun TasksScreen(
    state: QueueState,
    queue: ConversionQueue,
    settings: SettingsTrigger,
    preview: (ConversionTask, ResultOrigin) -> Unit,
    selectedId: String?,
    create: () -> Unit,
) {
    val active = state.tasks.filter { it.active }
    val stopped = state.tasks.filterNot { it.active }.sortedByDescending { it.finishedAt }
    var cancelAll by rememberSaveable { mutableStateOf(false) }
    // Only celebrate a task seen in the queue, never the existing history on page entry.
    val pending = active.map { it.id }
    val latest = state.history.firstOrNull()?.id
    var previous by remember { mutableStateOf(pending) }
    var completed by remember { mutableStateOf<String?>(null) }
    val savedPhase = remember { Animatable(0f) }
    LaunchedEffect(pending, latest) {
        if (latest != null && latest in previous) completed = latest
        previous = pending
    }
    // Run this clock at the screen level so scrolling offscreen cannot replay an old success.
    LaunchedEffect(completed) {
        if (completed != null) {
            savedPhase.snapTo(0f)
            savedPhase.animateTo(1f, tween(1050, easing = LinearEasing))
            completed = null
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("tasks-heading") { PageHeading("转换队列", settings) }
        if (state.tasks.isEmpty() && state.history.isEmpty()) item("empty") {
            BlankSlate("还没有任务", "添加视频或 GIF，选好参数后就能在这里查看进度。", create)
        }
        if (active.isNotEmpty()) {
            item("active") {
                SectionTitle(
                    "进行中 · ${active.size}", if (active.size > 1) "全部取消" else null,
                ) { cancelAll = true }
                Text(
                    "转换会在后台继续，完成后保存到相册 Pictures/FrameGIF。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(active, key = { it.id }) { task -> TaskItem(task, queue, Modifier.animateItem()) }
        }
        if (stopped.isNotEmpty() || state.history.isNotEmpty()) {
            item("recent") { SectionTitle("最近任务", "继续创作", create) }
            val recent = (stopped + state.history.take(3)).sortedByDescending { it.finishedAt }
            items(recent, key = { it.id }) { task ->
                if (task.status == TaskStatus.SUCCEEDED) {
                    ResultRow(
                        task, onOpen = { preview(task, it) }, modifier = Modifier.animateItem(),
                        hidden = task.id == selectedId,
                        savedPhase = if (task.id == completed) savedPhase.asState() else null,
                    )
                } else TaskItem(task, queue, Modifier.animateItem())
            }
        }
    }
    if (cancelAll) ConfirmAction(
        title = "取消全部任务？",
        detail = "正在转换和等待中的素材都会停止，已经保存的 GIF 不受影响。",
        positive = "全部取消",
        dismiss = { cancelAll = false },
        accept = { queue.cancelAll() },
    )
}

@Composable
private fun TaskItem(task: ConversionTask, queue: ConversionQueue, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val running = task.status == TaskStatus.RUNNING
    val failed = task.status == TaskStatus.FAILED
    val progress by animateFloatAsState(
        task.progress.coerceIn(0f, 1f), tween(250, easing = Settle), label = "转换进度",
    )
    val fill by animateColorAsState(
        when {
            failed -> colors.errorContainer
            running -> colors.primaryContainer
            else -> colors.surfaceContainer
        },
        tween(230), label = "任务状态",
    )
    Surface(modifier.animateContentSize(tween(220, easing = Settle)), color = fill, shape = MaterialTheme.shapes.large) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(task.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (running) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimatedContent(
                        task.stage, Modifier.weight(1f), label = "转换步骤",
                        transitionSpec = {
                            val enter = slideInVertically(tween(215, easing = Settle)) { it / 2 } + fadeIn(tween(160))
                            val exit = slideOutVertically(tween(125)) { -it / 3 } + fadeOut(tween(100))
                            enter togetherWith exit
                        },
                    ) { stage -> Text(stage, style = MaterialTheme.typography.bodyMedium) }
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                }
                if (task.progress > 0f) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else {
                val info = when (task.status) {
                    TaskStatus.CANCELLED -> "已取消"
                    TaskStatus.FAILED -> task.error ?: "转换失败，请检查素材格式和剩余空间。"
                    else -> task.stage
                }
                Text(info, style = MaterialTheme.typography.bodyMedium)
            }
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (task.active) {
                    FilledTonalButton(onClick = { queue.cancel(task.id) }) { Text("取消任务") }
                } else {
                    TextButton(onClick = { queue.removeTask(task.id) }) { Text("移除") }
                    FilledTonalButton(onClick = { queue.retry(task.id) }) { Text("重试") }
                }
            }
        }
    }
}

@Composable
internal fun ConfirmAction(
    title: String,
    detail: String,
    positive: String,
    dismiss: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(onClick = { dismiss(); accept() }) {
                Text(positive, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("返回") } },
    )
}
