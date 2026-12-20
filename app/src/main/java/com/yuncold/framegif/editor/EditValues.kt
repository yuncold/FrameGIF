// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.VideoInfo
import java.io.Serializable
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.roundToLong

internal data class Draft(
    val settings: GifSettings = GifSettings(),
    val included: Boolean = true,
) : Serializable

internal fun clock(ms: Long, precise: Boolean = true): String {
    val hours = ms / 3_600_000
    val minutes = ms / 60_000 % 60
    val seconds = ms / 1000 % 60
    val time = String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    return (if (hours > 0) "$hours:" else "") + time +
        if (precise) String.format(Locale.ROOT, ".%03d", ms % 1000) else ""
}

internal fun decimal(value: Number): String =
    BigDecimal(value.toString()).stripTrailingZeros().toPlainString()

internal fun GifSettings.outputDuration(info: VideoInfo): Long {
    val passes = if (direction == com.yuncold.framegif.engine.Direction.PING_PONG) 2 else 1
    return (clipDurationMs(info) / speed * passes).roundToLong()
}

/** By default copy only output settings. A time selection is mapped as a fraction of
 * each source duration, so the shortest input can never inherit an out-of-range end. */
internal fun GifSettings.copyToVideo(
    src: VideoInfo,
    dest: VideoInfo,
    previous: GifSettings,
    includeTrim: Boolean,
    includeCrop: Boolean,
): GifSettings {
    fun mapped(ms: Long) = (ms.toDouble() / src.durationMs * dest.durationMs).roundToLong()
    val start = if (includeTrim) mapped(startMs).coerceIn(0L, dest.durationMs - 1) else previous.startMs
    val end = if (includeTrim) {
        endMs?.let { mapped(it).coerceIn(start + 1, dest.durationMs) }
    } else previous.endMs
    return copy(
        startMs = start,
        endMs = end,
        aspect = if (includeCrop) aspect else previous.aspect,
        crop = if (includeCrop) crop else previous.crop,
    )
}
