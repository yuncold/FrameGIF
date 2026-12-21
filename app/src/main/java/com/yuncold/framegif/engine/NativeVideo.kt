// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.FFprobeSession
import com.arthenica.ffmpegkit.Level
import com.arthenica.ffmpegkit.LogRedirectionStrategy
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal class ConversionError(message: String) : Exception(message)

/** Native FFmpegKit work never blocks the main thread. Keep scarce codec resources bounded. */
internal object NativeVideo {
    private val probeSlots = Semaphore(2)
    private val exportSlot = Semaphore(1)

    private val initialized by lazy {
        FFmpegKitConfig.setLogRedirectionStrategy(LogRedirectionStrategy.NEVER_PRINT_LOGS)
        FFmpegKitConfig.setSessionHistorySize(8)
    }

    suspend fun probe(path: String): VideoInfo = probeSlots.withPermit {
        val context = currentCoroutineContext()
        try {
            GifTimeline.read(path) { context.ensureActive() }?.let { return@withPermit it.info }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw ConversionError("无法读取素材，请检查文件格式和完整性")
        }
        initialized
        val args = listOf("-hide_banner", "-v", "error") + GifCommands.localOptions + listOf(
            "-select_streams", "V:0", "-show_entries",
            "stream=index,codec_name,width,height,duration,sample_aspect_ratio,avg_frame_rate,r_frame_rate" +
                ":stream_tags=rotate:stream_side_data=rotation:format=duration",
            "-of", "json", "-i", path,
        )
        val session = FFprobeSession.create(args.toTypedArray())
        run(session) { FFmpegKitConfig.ffprobeExecute(session) }
        // Like FFmpegKit's media-information parser, exclude decoder error messages from JSON.
        val data = session.allLogs.filter { it.level == Level.AV_LOG_STDERR }.joinToString("") { it.message }
        try {
            metadata(JSONObject(data))
        } catch (_: JSONException) {
            throw ConversionError("无法读取素材信息，请检查文件是否完整")
        }
    }

    private fun metadata(json: JSONObject): VideoInfo {
        val stream = json.optJSONArray("streams")?.optJSONObject(0)
            ?: throw ConversionError("文件中没有可转换的画面")
        val width = stream.optInt("width")
        val height = stream.optInt("height")
        if (width < 2 || height < 2) throw ConversionError("无法读取素材分辨率")
        val duration = sequenceOf(stream, json.optJSONObject("format"))
            .mapNotNull { it?.optDouble("duration") }
            .firstOrNull { it.isFinite() && it > 0.0 }
            ?: throw ConversionError("无法读取时长，请检查素材是否完整")
        val sideData = stream.optJSONArray("side_data_list")
        val rotation = (0 until (sideData?.length() ?: 0)).firstNotNullOfOrNull { index ->
            sideData?.optJSONObject(index)?.optDouble("rotation")?.takeIf { it.isFinite() }
        } ?: stream.optJSONObject("tags")?.optDouble("rotate", 0.0) ?: 0.0
        val transpose = rotation.isFinite() && (rotation / 90).roundToInt() % 2 != 0
        val sar = rational(stream.optString("sample_aspect_ratio"), ':') ?: 1.0
        return VideoInfo(
            width = if (transpose) height else width,
            height = if (transpose) width else height,
            durationMs = (duration * 1000).roundToLong().coerceAtLeast(1),
            fps = rational(stream.optString("avg_frame_rate"), '/')
                ?: rational(stream.optString("r_frame_rate"), '/') ?: 0.0,
            codec = stream.optString("codec_name"),
            streamIndex = stream.optInt("index", -1),
            pixelAspectRatio = if (transpose) 1.0 / sar else sar,
        )
    }

    private fun rational(value: String, separator: Char): Double? {
        val numerator = value.substringBefore(separator).toDoubleOrNull() ?: return null
        val denominator = value.substringAfter(separator, "1").toDoubleOrNull() ?: return null
        return (numerator / denominator).takeIf { it.isFinite() && it > 0.0 }
    }

    suspend fun encode(
        args: List<String>,
        progress: ((Double, Int) -> Unit)? = null,
    ) = exportSlot.withPermit {
        initialized
        // FFmpegKit retains recent sessions. Detach UI/service closures once the pass has finished.
        val callback = AtomicReference(progress)
        val session = FFmpegSession.create(args.toTypedArray(), null, null) { stats ->
            callback.get()?.invoke(stats.time, stats.videoFrameNumber)
        }
        try {
            run(session) { FFmpegKitConfig.ffmpegExecute(session) }
        } finally {
            callback.set(null)
        }
    }

    private suspend fun run(session: Session, execute: () -> Unit) = coroutineScope {
        // Keep a structured child alive for the entire native call. Cleanup must never close or
        // recycle an Android descriptor while the native thread still uses /proc/self/fd/N.
        val worker = async(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            execute()
        }
        try {
            worker.await()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                FFmpegKit.cancel(session.sessionId)
                // A cancellation can race the few instructions between dispatch and JNI startup.
                if (withTimeoutOrNull(100L) { worker.join() } == null) FFmpegKit.cancel(session.sessionId)
            }
            throw cancelled
        }
        currentCoroutineContext().ensureActive()
        if (!ReturnCode.isSuccess(session.returnCode)) {
            val errors = session.getAllLogsAsString(500).lowercase()
            val message = when {
                "no space left" in errors -> "存储空间不足，请清理空间后重试"
                "permission denied" in errors -> "无法读取素材，请重新选择文件并授权"
                "cannot allocate memory" in errors -> "可用内存不足，请降低分辨率或缩短片段"
                "decoder" in errors || "codec not" in errors -> "不支持该素材编码，请更换文件"
                session.isFFprobe -> "无法识别该素材，请检查格式或文件完整性"
                else -> "未能完成素材转换，请检查文件或尝试缩短片段、降低分辨率"
            }
            throw ConversionError(message)
        }
    }
}
