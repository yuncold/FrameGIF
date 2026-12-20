// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.yuncold.framegif.engine.Direction
import com.yuncold.framegif.engine.Dither
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.Palette
import com.yuncold.framegif.engine.VideoInfo
import kotlin.math.roundToLong

private enum class Field { RATE, SPEED, PLAYS, COLORS, BYTES }

@Composable
internal fun MotionPanels(info: VideoInfo, options: GifSettings, update: (GifSettings) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Field?>(null) }
    val source = if (info.fps > 0 && info.fps.isFinite()) {
        "原片 ${decimal((info.fps * 100).roundToLong() / 100.0)} 帧/秒。"
    } else ""
    Panel("帧率 · ${options.fps} 帧/秒", "${source}帧率越高，动画越流畅，文件通常越大。") {
        Choices(
            choices = listOf(6, 10, 12, 15, 20, 24, 30).map { "$it" to it },
            selected = options.fps,
            onCustom = { editing = Field.RATE },
        ) { update(options.copy(fps = it)) }
    }
    Panel("播放速度 · ${decimal(options.speed)}×", "每次播放约 ${clock(options.outputDuration(info))}") {
        Choices(
            choices = listOf(.25, .5, 1.0, 1.5, 2.0, 4.0).map { "${decimal(it)}×" to it },
            selected = options.speed,
            onCustom = { editing = Field.SPEED },
        ) { update(options.copy(speed = it)) }
    }
    Panel("播放方向", "往返会在正放后接一段倒放。较长的倒放片段需要更多内存。") {
        Choices(
            choices = listOf("正放" to Direction.FORWARD, "倒放" to Direction.REVERSE, "往返" to Direction.PING_PONG),
            selected = options.direction,
        ) { update(options.copy(direction = it)) }
    }
    val count = if (options.loopCount == 0) "无限循环" else "播放 ${options.loopCount} 次"
    Panel("循环次数 · $count") {
        Choices(
            choices = listOf("无限" to 0, "1 次" to 1, "3 次" to 3, "5 次" to 5),
            selected = options.loopCount,
            onCustom = { editing = Field.PLAYS },
        ) { update(options.copy(loopCount = it)) }
    }
    val close = { editing = null }
    when (editing) {
        Field.RATE -> NumberDialog(
            title = "自定义帧率", label = "每秒帧数", initial = options.fps.toString(),
            hint = "输入 1–60 的整数。GIF 以 0.01 秒计时，个别帧间隔会取整。",
            onClose = close, valid = { text, _ -> (text.toIntOrNull() ?: 0) in 1..60 },
        ) { text, _ -> update(options.copy(fps = text.toInt())) }
        Field.SPEED -> NumberDialog(
            title = "自定义速度", label = "倍速", initial = decimal(options.speed),
            hint = "输入 0.1 至 8，1 表示原速。", decimals = true,
            onClose = close, valid = { text, _ -> (text.toDoubleOrNull() ?: 0.0) in 0.1..8.0 },
        ) { text, _ -> update(options.copy(speed = text.toDouble())) }
        Field.PLAYS -> NumberDialog(
            title = "设置循环次数", label = "总播放次数", initial = options.loopCount.toString(),
            hint = "输入 1–65536 的整数，0 表示无限循环。",
            onClose = close, valid = { text, _ -> (text.toIntOrNull() ?: -1) in 0..65536 },
        ) { text, _ -> update(options.copy(loopCount = text.toInt())) }
        else -> Unit
    }
}

private const val MIB = 1_048_576L

@Composable
internal fun QualityPanels(options: GifSettings, update: (GifSettings) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Field?>(null) }
    val limit = options.targetBytes?.let { decimal((it * 1000.0 / MIB).roundToLong() / 1000.0) + " MB" } ?: "不限"
    Panel("目标体积 · $limit", "按每张 GIF 计算。为接近目标，转换时可能下调尺寸、帧率和色数，成品仍可能超出目标。") {
        Choices(
            choices = listOf("不限" to null, "1 MB" to MIB, "3 MB" to 3 * MIB, "5 MB" to 5 * MIB, "10 MB" to 10 * MIB),
            selected = options.targetBytes,
            onCustom = { editing = Field.BYTES },
        ) { update(options.copy(targetBytes = it)) }
    }
    Panel("压缩优化", "快捷调整帧率、色数、调色板和抖动，保留已设定的分辨率与目标体积。") {
        val compact = options.copy(fps = 8, colors = 64, palette = Palette.DIFF, dither = Dither.BAYER)
        val balanced = options.copy(fps = 12, colors = 128, palette = Palette.FULL, dither = Dither.SIERRA2_4A)
        val vivid = options.copy(fps = 20, colors = 256, palette = Palette.FULL, dither = Dither.SIERRA2_4A)
        Choices(
            choices = listOf("小体积" to compact, "均衡" to balanced, "高清" to vivid),
            selected = options,
            onPick = update,
        )
    }
    Panel("颜色数量 · ${options.colors} 色", "减少颜色可压缩体积，渐变区域可能出现色带。") {
        Choices(
            choices = listOf(16, 32, 64, 128, 256).map { "$it" to it },
            selected = options.colors,
            onCustom = { editing = Field.COLORS },
        ) { update(options.copy(colors = it)) }
    }
    val paletteHint = when (options.palette) {
        Palette.FULL -> "根据全部画面生成统一调色板，适合大多数素材。"
        Palette.DIFF -> "优先统计变化区域，适合背景静止的片段。"
        Palette.SINGLE -> "为每帧单独生成调色板，适合色彩变化大的片段，文件可能增大。"
    }
    Panel("调色板", paletteHint) {
        Choices(
            choices = listOf("全局" to Palette.FULL, "差异区域" to Palette.DIFF, "逐帧" to Palette.SINGLE),
            selected = options.palette,
        ) { update(options.copy(palette = it)) }
    }
    val ditherHint = when (options.dither) {
        Dither.NONE -> "适合纯色图形或界面录屏。"
        Dither.BAYER -> "有序网格抖动，适合强调小体积的动画。"
        Dither.FLOYD_STEINBERG -> "扩散量化误差，适合色彩渐变的视频。"
        Dither.SIERRA2_4A -> "平衡色彩过渡与颗粒感，适合大多数视频。"
    }
    Panel("抖动算法", ditherHint) {
        Choices(
            choices = listOf(
                "关闭" to Dither.NONE, "Bayer" to Dither.BAYER,
                "Floyd–Steinberg" to Dither.FLOYD_STEINBERG, "Sierra Lite" to Dither.SIERRA2_4A,
            ),
            selected = options.dither,
        ) { update(options.copy(dither = it)) }
    }
    val close = { editing = null }
    when (editing) {
        Field.COLORS -> NumberDialog(
            title = "自定义颜色数量", label = "最大色数", initial = options.colors.toString(),
            hint = "输入 4 至 256 的整数。",
            onClose = close, valid = { text, _ -> (text.toIntOrNull() ?: 0) in 4..256 },
        ) { text, _ -> update(options.copy(colors = text.toInt())) }
        Field.BYTES -> NumberDialog(
            title = "自定义目标体积", label = "每张 GIF 大小（MB）",
            initial = options.targetBytes?.let { decimal((it * 1000.0 / MIB).roundToLong() / 1000.0) } ?: "2",
            hint = "输入 0.001 至 4096，可使用小数，1 MB 按 1024 KB 计算。",
            decimals = true, onClose = close,
            valid = { text, _ -> (text.toDoubleOrNull() ?: 0.0) in 0.001..4096.0 },
        ) { text, _ -> update(options.copy(targetBytes = (text.toDouble() * MIB).roundToLong())) }
        else -> Unit
    }
}
