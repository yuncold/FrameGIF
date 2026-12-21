// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import java.math.BigDecimal
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/** Argument vectors for FFmpegKit. Paths never enter a shell, expression, or filter graph. */
object GifCommands {
    const val MAX_ATTEMPTS = 4
    private const val MIB = 1024L * 1024

    // This offline editor only opens individual media files. Reject playlists, concat scripts,
    // image sequences and network protocols, including containers masquerading as local MP4s.
    internal val localOptions = listOf(
        "-protocol_whitelist", "file",
        "-format_whitelist", "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,flv,live_flv," +
            "mpeg,mpegvideo,mpegts,asf,ogg,rm,mxf,dv,nut,ivf,hevc,h264,av1,obu,gif,apng,flac",
    )

    internal fun seconds(ms: Long): String = BigDecimal.valueOf(ms, 3).toPlainString()

    internal fun stream(info: VideoInfo): String =
        if (info.streamIndex >= 0) "0:${info.streamIndex}" else "0:V:0"

    // Only expand the cache when Android reports spare RAM. Reverse already has a separate buffer.
    internal fun paletteBudget(direction: Direction, heap: Long, headroom: Long?): Long {
        val ceiling = if (direction == Direction.FORWARD && headroom != null) 96 * MIB else 36 * MIB
        val spare = headroom?.coerceAtLeast(0L)?.div(16) ?: ceiling
        return minOf(ceiling, heap / 4, spare)
    }

    // FULL/DIFF emit their palette at EOF. The other branch of split has to retain every
    // scaled BGRA frame until then. Include row/height alignment and per-frame overhead.
    private fun canBufferPixels(size: OutputSize, count: Long, info: VideoInfo, crop: PixelCrop, budget: Long): Boolean {
        // A no-op scale on a cropped BGRA source may still reference the entire input frame.
        if (size.width == crop.width && size.height == crop.height &&
            (crop.width != info.width || crop.height != info.height)
        ) return false
        val stride = (size.width * 4 + 63) / 64 * 64L
        val rows = (size.height + 31) / 32 * 32
        return count <= budget / (stride * rows + 4096L)
    }

    /** Run in order, stopping on the first failure. FULL/DIFF use a PNG pass outside the frame budget. */
    fun plan(
        input: String,
        output: String,
        paletteFile: String,
        info: VideoInfo,
        settings: GifSettings,
        memoryHeadroom: Long? = null,
    ): List<List<String>> {
        settings.validationError(info)?.let { throw IllegalArgumentException(it) }
        require(setOf(input, output, paletteFile).size == 3) { "素材、调色板和导出路径不能相同" }
        require(listOf(input, output, paletteFile).all { it.isNotBlank() && '\u0000' !in it }) {
            "素材或导出路径无效"
        }
        val rect = settings.pixelCrop(info)
        val size = settings.outputSize(info)
        val count = settings.frameCount(info)
        val fps = settings.fps
        // A selection shorter than one source frame can sit entirely between two timestamps.
        // Seek to the frame being displayed there, keeping the user's original output count.
        val requested = settings.clipDurationMs(info)
        val frameMs = 1000.0 / (info.fps.takeIf { it.isFinite() && it > 0.0 } ?: 24.0)
        val subFrame = requested < frameMs
        val start = if (subFrame) {
            val aligned = floor(settings.startMs / frameMs + 1e-8) * frameMs
            minOf(aligned, info.durationMs - frameMs).toLong().coerceAtLeast(0)
        } else settings.startMs
        val duration = if (subFrame) ceil(frameMs).toLong() else requested
        val perFrame = settings.palette == Palette.SINGLE
        val budget = paletteBudget(settings.direction, Runtime.getRuntime().maxMemory(), memoryHeadroom)
        val shared = perFrame || canBufferPixels(size, count, info, rect, budget)
        val cores = Runtime.getRuntime().availableProcessors()
        // Frame threads hold additional decoded pictures. Keep large sources on the smaller pool.
        val decoderThreads = if (info.width.toLong() * info.height > 2_100_000L) 2 else (cores - 1).coerceIn(1, 4)
        val filterThreads = when {
            shared && cores >= 8 && rect.width.toLong() * rect.height >= 2_000_000 && size.width < rect.width -> "3"
            cores >= 4 -> "2"
            else -> "1"
        }
        // GIF frames may depend on earlier patches. Decode from the start and
        // sample original timestamps, including the frame held across a trim point.
        val gif = info.codec == "gif"
        val inputOptions = if (gif) {
            listOf("-f", "gif", "-ignore_loop", "1", "-min_delay", "1", "-t", seconds(settings.startMs + requested))
        } else listOf("-ss", seconds(start), "-t", seconds(duration))
        val source = listOf(
            "-hide_banner", "-loglevel", "error", "-nostdin", "-y", "-filter_complex_threads", filterThreads,
        ) + localOptions + inputOptions + listOf("-threads", decoderThreads.toString(), "-i", input)
        val origin = if (gif) "PTS-STARTPTS-${settings.startMs * 1000}" else "PTS-STARTPTS"
        val sampling = if (gif) {
            "fps=fps=$fps:start_time=0:round=up:eof_action=pass,tpad=stop_mode=clone:stop=$count"
        } else "fps=fps=$fps:start_time=0:eof_action=pass"
        val picture = "[${stream(info)}]settb=AVTB,setpts=($origin)/${settings.speed}," +
            "$sampling,trim=end_frame=$count," +
            "crop=w=${rect.width}:h=${rect.height}:x=${rect.x}:y=${rect.y}:exact=1," +
            "scale=${size.width}:${size.height}:flags=lanczos,setsar=1,format=bgra"
        // Keep the same histogram whether we reuse frames or run the two passes separately.
        val histogram = if (!gif && !perFrame && count > 12_000_000L / (size.width * size.height)) {
            "format=rgb565le,format=bgra,"
        } else ""
        // DIFF counts pixels from the earlier of two differing frames. Flush the final
        // held color on the statistics branch only, without extending playback.
        val flush = if (gif && settings.palette == Palette.DIFF) "tpad=stop=1:color=black@0," else ""
        val generate = histogram + flush + "palettegen=max_colors=${settings.colors}:stats_mode=${settings.palette.name.lowercase()}" +
            ":reserve_transparent=${if (gif) 1 else 0}"
        // Error diffusion depends on earlier pixels. Only reuse unchanged regions for independent pixels.
        val rectangle = shared && settings.palette == Palette.DIFF && size.width * size.height <= 1_048_576 &&
            (settings.dither == Dither.BAYER || settings.dither == Dither.NONE)
        val use = "paletteuse=dither=${settings.dither.name.lowercase()}" + if (rectangle) ":diff_mode=rectangle" else ""
        val out = listOf("-map", "[out]", "-map_metadata", "-1", "-map_chapters", "-1", "-an", "-sn", "-dn")
        val commands = mutableListOf<List<String>>()
        val extraInput: List<String>
        val indexed: String
        if (shared) {
            // Split after trim and scaling, so both branches reuse the same decoded pixels.
            // SINGLE consumes palettes immediately and never queues the clip.
            extraInput = emptyList()
            val refresh = if (perFrame) ":new=1" else ""
            indexed = "$picture,split[stats][pixels];[stats]$generate[pal];[pixels][pal]$use$refresh"
        } else {
            commands += source + listOf("-filter_complex", "$picture,$generate[out]") +
                out + listOf("-frames:v", "1", "-c:v", "png", "-threads", "1", "-f", "image2", "-update", "1", paletteFile)
            extraInput = listOf("-protocol_whitelist", "file", "-f", "png_pipe", "-i", paletteFile)
            indexed = "$picture[pixels];[pixels][1:v]$use"
        }

        // Do time reversal only after conversion to pal8. End frames are included on both legs.
        val timeline = when (settings.direction) {
            Direction.FORWARD -> indexed
            Direction.REVERSE -> "$indexed,reverse"
            Direction.PING_PONG -> "$indexed,split[fwd][b];[b]reverse[rev];[fwd][rev]concat=n=2:v=1:a=0"
        }
        val graph = "$timeline,settb=1/$fps,setpts=N[out]"
        val repeats = when (settings.loopCount) {
            0 -> 0
            1 -> -1
            else -> settings.loopCount - 1
        }
        commands += source + extraInput + listOf("-filter_complex", graph) + out + listOf(
            "-fps_mode", "passthrough", "-threads", "1", "-c:v", "gif",
            "-loop", repeats.toString(), "-final_delay", (100.0 / fps).roundToInt().toString(),
            "-f", "gif", output,
        )
        return commands
    }

    /** Keep the entire selection and playback speed. A request is a budget, not a byte guarantee. */
    fun nextAttempt(info: VideoInfo, settings: GifSettings, actualBytes: Long): GifSettings? {
        val target = settings.targetBytes ?: return null
        if (actualBytes <= target || target <= 0) return null
        val (w, h) = settings.outputSize(info)
        val ratio = (target.toDouble() / actualBytes * 0.94).coerceIn(0.01, 0.94)
        val scale = ratio.pow(0.38).coerceIn(0.28, 0.95)
        val candidate = settings.copy(
            width = (w * scale).roundToInt().coerceIn(2, w),
            height = (h * scale).roundToInt().coerceIn(2, h),
            fps = (settings.fps * ratio.pow(0.14)).toInt().coerceIn(1, settings.fps),
            colors = (settings.colors * ratio.pow(0.25)).toInt().coerceIn(4, settings.colors),
        )
        return candidate.takeUnless {
            it.width == w && it.height == h && it.fps == settings.fps && it.colors == settings.colors
        }
    }
}
