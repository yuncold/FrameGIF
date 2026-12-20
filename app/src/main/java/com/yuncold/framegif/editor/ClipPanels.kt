// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.engine.AspectRatio
import com.yuncold.framegif.engine.CropRect
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.VideoInfo
import kotlin.math.abs
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClipPanel(
    info: VideoInfo,
    player: SourcePlayer,
    options: GifSettings,
    update: (GifSettings) -> Unit,
) {
    var editStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val duration = info.durationMs
    val start = options.startMs
    val end = options.endMs ?: duration
    fun applyRange(from: Long, to: Long, moveStart: Boolean, dragging: Boolean = false) {
        if (from !in 0 until to || to > duration) return
        update(options.copy(startMs = from, endMs = to.takeIf { it != duration }))
        player.seek(if (moveStart) from else to - 1, dragging)
    }
    Panel("截取片段", "已选 ${decimal((end - start) / 1000.0)} 秒 · 点时间可精确输入") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TimeButton("开始", start, { editStart = true }, Modifier.weight(1f))
            TimeButton("结束", end, { editStart = false }, Modifier.weight(1f))
        }
        val startFraction = (start.toDouble() / duration).toFloat()
        val endFraction = (end.toDouble() / duration).toFloat()
        RangeSlider(
            value = startFraction..endFraction,
            onValueChange = { range ->
                val movingStart = abs(range.start - startFraction) > abs(range.endInclusive - endFraction)
                if (movingStart) {
                    val value = (range.start * duration.toDouble()).roundToLong().coerceIn(0, end - 1)
                    applyRange(value, end, true, dragging = true)
                } else {
                    val value = (range.endInclusive * duration.toDouble()).roundToLong().coerceIn(start + 1, duration)
                    applyRange(start, value, false, dragging = true)
                }
            },
            onValueChangeFinished = player::finishScrub,
            modifier = Modifier.fillMaxWidth(),
        )
        MarkButtons(player, start, end) { from, to, startMoved -> applyRange(from, to, startMoved) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { applyRange(0L, duration, true) }) { Text("选取全片") }
            if (duration > 5000L) {
                TextButton(onClick = { applyRange(start, minOf(start + 5000L, duration), true) }) {
                    Text("从起点取 5 秒")
                }
            }
        }
        if (options.outputDuration(info) > 30_000) {
            Text(
                "这段 GIF 超过 30 秒，可能占用大量存储空间。建议先缩短片段或降低帧率。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        Hint("预览按原片静音播放所选片段。倍速、倒放和调色会在导出时生效。")
    }
    editStart?.let { isStart ->
        val min = if (isStart) 0L else start + 1
        val max = if (isStart) end - 1 else duration
        fun asMillis(text: String) = text.toDoubleOrNull()?.let { (it * 1000).roundToLong() }
        NumberDialog(
            title = if (isStart) "设置开始时间" else "设置结束时间",
            label = "时间（秒）",
            initial = decimal((if (isStart) start else end) / 1000.0),
            hint = "可输入 ${decimal(min / 1000.0)} 至 ${decimal(max / 1000.0)} 秒，精确到毫秒。",
            onClose = { editStart = null }, decimals = true,
            valid = { text, _ -> asMillis(text)?.let { it in min..max } == true },
        ) { text, _ ->
            val value = checkNotNull(asMillis(text))
            if (isStart) applyRange(value, end, true) else applyRange(start, value, false)
        }
    }
}

@Composable
private fun MarkButtons(
    player: SourcePlayer,
    start: Long,
    end: Long,
    applyRange: (Long, Long, Boolean) -> Unit,
) {
    val position = player.position
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            enabled = position < end,
            onClick = { applyRange(position, end, true) },
        ) { Text("当前设为起点") }
        TextButton(
            enabled = position > start,
            onClick = { applyRange(start, position, false) },
        ) { Text("当前设为终点") }
    }
}

private val ratios = listOf(
    "原始" to null,
    "1:1" to AspectRatio(1, 1),
    "16:9" to AspectRatio(16, 9),
    "9:16" to AspectRatio(9, 16),
    "4:3" to AspectRatio(4, 3),
)

@Composable
internal fun CropPanel(info: VideoInfo, options: GifSettings, update: (GifSettings) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val ratio = options.aspect
    val selection = options.effectiveCrop(info)
    val name = when {
        ratio != null -> "${ratio.x}:${ratio.y}"
        selection == CropRect() -> "原始"
        else -> "自由裁剪"
    }
    Panel("画面比例 · $name", "拖动上方画面边角缩放，拖动选框内部调整位置。") {
        Choices(
            choices = ratios,
            selected = ratio,
            onCustom = { editing = true },
        ) { selected -> update(options.copy(crop = CropRect(), aspect = selected)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = {
                update(options.copy(aspect = null, crop = selection))
            }, enabled = ratio != null) { Text("解除比例锁定") }
            TextButton(onClick = { update(options.copy(crop = CropRect(), aspect = null)) }) {
                Text("重置画面")
            }
        }
        if (options.width > 0 && options.height > 0) {
            Text(
                "当前已指定宽高，裁剪后将缩放到 ${options.width} × ${options.height}，可能拉伸。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        } else {
            Hint(if (ratio == null) "当前可自由调整宽高。" else "已锁定 $name，选框会保持此比例。")
        }
    }
    if (editing) {
        NumberDialog(
            title = "自定义画面比例", label = "宽度比例", initial = (ratio?.x ?: 3).toString(),
            secondLabel = "高度比例", secondInitial = (ratio?.y ?: 2).toString(),
            hint = "两项均为 1 至 65535 的整数，例如 3 和 2。",
            onClose = { editing = false },
            valid = { x, y -> (x.toIntOrNull() ?: 0) in 1..65535 && (y.toIntOrNull() ?: 0) in 1..65535 },
        ) { x, y -> update(options.copy(aspect = AspectRatio(x.toInt(), y.toInt()), crop = CropRect())) }
    }
    SizePanel(info, options, update)
}

@Composable
private fun SizePanel(info: VideoInfo, options: GifSettings, update: (GifSettings) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val size = options.outputSize(info)
    Panel("分辨率 · ${size.width} × ${size.height}", "快捷选项以宽度为准，高度等比计算。") {
        Choices(
            choices = listOf("原尺寸" to 0, "320" to 320, "480" to 480, "720" to 720, "1080" to 1080),
            selected = options.width.takeIf { options.height == 0 },
            onCustom = { editing = true },
        ) { width -> update(options.copy(width = width, height = 0)) }
    }
    if (editing) {
        fun accepted(value: String) = value.isEmpty() || value == "0" || (value.toIntOrNull() ?: 0) in 2..4096
        NumberDialog(
            title = "自定义分辨率", label = "宽度（像素）", initial = options.width.toString(),
            secondLabel = "高度（像素）", secondInitial = options.height.toString(),
            hint = "输入 2–4096。填 0 或留空自动等比计算，两项都填 0 保留裁剪后尺寸。指定宽高可能拉伸画面。",
            onClose = { editing = false },
            valid = { w, h -> accepted(w) && accepted(h) },
        ) { w, h -> update(options.copy(width = w.toIntOrNull() ?: 0, height = h.toIntOrNull() ?: 0)) }
    }
}
