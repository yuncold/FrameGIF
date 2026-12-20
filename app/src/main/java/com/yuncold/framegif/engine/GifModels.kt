// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import java.io.Serializable
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Pixel axes and pixel aspect ratio are measured after the video's display rotation. */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fps: Double = 0.0,
    val codec: String = "",
    val streamIndex: Int = -1,
    val pixelAspectRatio: Double = 1.0,
) : Serializable

data class AspectRatio(val x: Int, val y: Int) : Serializable

/** Normalized edges on the displayed picture, before any resize. */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) : Serializable

data class OutputSize(val width: Int, val height: Int) : Serializable

enum class Direction { FORWARD, REVERSE, PING_PONG }
enum class Dither { NONE, BAYER, FLOYD_STEINBERG, SIERRA2_4A }
enum class Palette { FULL, DIFF, SINGLE }

/** Both dimensions zero keeps the cropped size. One zero keeps its aspect ratio.
 * Loop count is the number of plays, with zero reserved for endless replay.
 */
data class GifSettings(
    val startMs: Long = 0,
    val endMs: Long? = null,
    val fps: Int = 12,
    val width: Int = 480,
    val height: Int = 0,
    val aspect: AspectRatio? = null,
    val crop: CropRect = CropRect(),
    val speed: Double = 1.0,
    val direction: Direction = Direction.FORWARD,
    val loopCount: Int = 0,
    val colors: Int = 256,
    val dither: Dither = Dither.SIERRA2_4A,
    val palette: Palette = Palette.FULL,
    val targetBytes: Long? = null,
) : Serializable {

    fun clipDurationMs(info: VideoInfo): Long =
        minOf(endMs ?: info.durationMs, info.durationMs) - startMs

    internal fun frameCount(info: VideoInfo): Long =
        ceil(clipDurationMs(info) * fps.toDouble() / (1000.0 * speed) - 1e-8)
            .toLong().coerceAtLeast(1L)

    /** Center the requested aspect inside the user's own bounds without shifting them. */
    fun effectiveCrop(info: VideoInfo): CropRect {
        val ratio = aspect ?: return crop
        if (ratio.x <= 0 || ratio.y <= 0 || info.width <= 0 || info.height <= 0) return crop
        val source = info.width * info.pixelAspectRatio / info.height
        val target = ratio.x.toDouble() / ratio.y / source
        val w = (crop.right - crop.left).toDouble()
        val h = (crop.bottom - crop.top).toDouble()
        return if (w > h * target) {
            val inset = ((w - h * target) / 2).toFloat()
            crop.copy(left = crop.left + inset, right = crop.right - inset)
        } else {
            val inset = ((h - w / target) / 2).toFloat()
            crop.copy(top = crop.top + inset, bottom = crop.bottom - inset)
        }
    }

    internal fun pixelCrop(info: VideoInfo): PixelCrop {
        val bounds = effectiveCrop(info)
        fun edge(position: Float, length: Int): Int =
            if (position.isFinite() && length > 0) (position * length).roundToInt().coerceIn(0, length)
            else 0
        val x = edge(bounds.left, info.width)
        val y = edge(bounds.top, info.height)
        return PixelCrop(x, y, edge(bounds.right, info.width) - x, edge(bounds.bottom, info.height) - y)
    }

    fun outputSize(info: VideoInfo): OutputSize {
        val source = pixelCrop(info)
        val displayWidth = source.width.coerceAtLeast(1) *
            info.pixelAspectRatio.takeIf { it.isFinite() && it > 0.0 }.let { it ?: 1.0 }
        val displayHeight = source.height.coerceAtLeast(1)
        val ratio = aspect?.takeIf { it.x > 0 && it.y > 0 }?.let { it.x.toDouble() / it.y }
            ?: (displayWidth / displayHeight)
        return when {
            width > 0 && height > 0 -> OutputSize(width, height)
            width > 0 -> OutputSize(width, (width / ratio).roundToInt().coerceAtLeast(2))
            height > 0 -> OutputSize((height * ratio).roundToInt().coerceAtLeast(2), height)
            else -> OutputSize(displayWidth.roundToInt().coerceAtLeast(2), displayHeight)
        }
    }

    /** Returns the first user-correctable issue. Also called before a native session is started. */
    fun validationError(info: VideoInfo): String? {
        if (info.width < 2 || info.height < 2 || info.durationMs <= 0 ||
            !info.pixelAspectRatio.isFinite() || info.pixelAspectRatio <= 0.0
        ) return "无法读取视频尺寸或时长，请更换视频"
        if (startMs !in 0 until info.durationMs || clipDurationMs(info) <= 0) {
            return "请选择视频范围内的片段，结束时间须晚于开始时间"
        }
        if (fps !in 1..60) return "帧率须为 1–60 帧/秒"
        if (speed !in 0.1..8.0) return "播放速度须为 0.1–8 倍"
        if (width != 0 && width !in 2..4096 || height != 0 && height !in 2..4096) {
            return "宽高须为 2–4096 像素，或设为自动"
        }
        if (loopCount !in 0..65536) return "播放次数须为 1–65536，0 表示无限循环"
        if (colors !in 4..256) return "颜色数须为 4–256"
        if (targetBytes != null && targetBytes <= 0) return "目标文件大小须大于 0"
        if (aspect != null && (aspect.x !in 1..65535 || aspect.y !in 1..65535)) {
            return "宽高比例的两项须为 1–65535"
        }
        if (crop.left !in 0f..1f || crop.right !in 0f..1f || crop.left >= crop.right ||
            crop.top !in 0f..1f || crop.bottom !in 0f..1f || crop.top >= crop.bottom
        ) return "裁剪区域超出画面或为空"
        val rectangle = pixelCrop(info)
        if (rectangle.width < 2 || rectangle.height < 2) return "裁剪区域过小，请放大选区或调整比例"
        val (w, h) = outputSize(info)
        if (w !in 2..4096 || h !in 2..4096) return "输出尺寸过大，请将宽高控制在 4096 像素以内"

        // reverse buffers complete frames. Feed it indexed GIF pixels only and budget for
        // aligned scanlines, the per-frame palette and AVFrame overhead, not source RGBA.
        if (direction != Direction.FORWARD) {
            val bytesPerFrame = ((w + 63) / 64 * 64L) * h + 4096L
            if (frameCount(info) > REVERSE_BUFFER_BYTES / bytesPerFrame) {
                return "倒放或往返需要缓存过多画面，请缩短片段、降低分辨率或帧率"
            }
        }
        return null
    }

    private companion object {
        const val REVERSE_BUFFER_BYTES = 96L * 1024 * 1024
    }
}

internal data class PixelCrop(val x: Int, val y: Int, val width: Int, val height: Int)

data class GifResult(
    val width: Int,
    val height: Int,
    val bytes: Long,
    val fps: Int,
    val warning: String? = null,
) : Serializable
