package com.yuncold.framegif.engine

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.math.roundToInt

/** Caller owns its input grant and the final private output file. Cancel the calling job to stop. */
object GifEngine {
    private val probes = ProbeCache()

    private fun stamp(path: String): FileStamp? = try {
        val s = Os.stat(path)
        if (!OsConstants.S_ISREG(s.st_mode) || s.st_size <= 0L || s.st_ino == 0L ||
            s.st_mtim.tv_sec <= 0L || s.st_ctim.tv_sec <= 0L
        ) null else FileStamp(
            s.st_dev, s.st_ino, s.st_size, s.st_mtim.tv_sec, s.st_mtim.tv_nsec,
            s.st_ctim.tv_sec, s.st_ctim.tv_nsec,
        )
    } catch (_: ErrnoException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private suspend fun inspect(uri: Uri, path: String) =
        probes.read(uri.toString(), { stamp(path) }) { NativeVideo.probe(path) }

    private fun memoryHeadroom(context: Context): Long? {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        return when {
            memory.lowMemory -> 0L
            manager.isLowRamDevice -> null
            else -> (memory.availMem - memory.threshold).coerceAtLeast(0L)
        }
    }

    suspend fun probe(file: File): VideoInfo = io {
        NativeVideo.probe(file.absolutePath)
    }

    suspend fun probe(context: Context, uri: Uri): VideoInfo = io {
        withInput(context, uri, context.cacheDir) { inspect(uri, it) }
    }

    /** Fallback frame for videos that the platform player cannot decode. */
    suspend fun previewFrame(
        context: Context,
        uri: Uri,
        timeMs: Long,
        maxSize: Int = 960,
    ): Bitmap = io {
        withInput(context, uri, context.cacheDir) { path ->
            val info = inspect(uri, path)
            val sourceWidth = info.width * info.pixelAspectRatio
            val scale = (maxSize.coerceIn(2, 2048) / maxOf(sourceWidth, info.height.toDouble())).coerceAtMost(1.0)
            val w = (sourceWidth * scale).roundToInt().coerceAtLeast(2)
            val h = (info.height * scale).roundToInt().coerceAtLeast(2)
            val lastFrame = info.durationMs - (1000 / info.fps.takeIf { it > 0.0 }.let { it ?: 10.0 })
                .roundToInt().coerceAtLeast(1)
            val at = timeMs.coerceIn(0L, lastFrame.coerceAtLeast(0))
            val image = File.createTempFile("framegif-preview-", ".png", context.cacheDir)
            try {
                val args = listOf("-v", "error", "-hide_banner", "-nostdin", "-y") +
                    GifCommands.localOptions + listOf(
                        "-ss", GifCommands.seconds(at), "-threads", "2", "-i", path,
                        "-map", GifCommands.stream(info), "-an", "-sn", "-dn", "-frames:v", "1",
                        "-vf", "scale=$w:$h:flags=bilinear,setsar=1", "-threads", "1", "-c:v", "png",
                        "-compression_level", "1", "-f", "image2", "-update", "1", image.absolutePath,
                    )
                NativeVideo.encode(args, preview = true)
                currentCoroutineContext().ensureActive()
                BitmapFactory.decodeFile(image.absolutePath) ?: throw ConversionError("无法提取此处的预览帧")
            } finally {
                image.delete()
            }
        }
    }

    suspend fun convert(
        input: File,
        output: File,
        settings: GifSettings,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): GifResult = io {
        export(input.absolutePath, output.absoluteFile, settings, onProgress)
    }

    suspend fun convert(
        context: Context,
        input: Uri,
        output: File,
        settings: GifSettings,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): GifResult = io {
        val target = output.absoluteFile
        withInput(context, input, target.parentFile ?: context.cacheDir) { source ->
            export(source, target, settings, onProgress, context, input)
        }
    }

    private suspend fun export(
        source: String,
        output: File,
        requested: GifSettings,
        report: (Float, String) -> Unit,
        context: Context? = null,
        inputUri: Uri? = null,
    ): GifResult {
        val directory = output.parentFile ?: throw ConversionError("导出目录无效")
        if (!directory.isDirectory || output.exists()) throw ConversionError("导出路径不可用，请重试")
        report(0f, "读取视频信息")
        val info = if (inputUri == null) NativeVideo.probe(source) else inspect(inputUri, source)
        requested.validationError(info)?.let { throw ConversionError(it) }
        val attempts = if (requested.targetBytes == null) 1 else GifCommands.MAX_ATTEMPTS
        val scratch = mutableListOf<File>()
        var options = requested
        var bestFile: File? = null
        var bestOptions = options
        try {
            for (index in 0 until attempts) {
                currentCoroutineContext().ensureActive()
                val gif = File.createTempFile("framegif-", ".gif", directory).also { scratch += it }
                val palette = File(directory, "${gif.name}.png")
                val spare = if (options.palette == Palette.SINGLE) null else context?.let(::memoryHeadroom)
                val commands = GifCommands.plan(source, gif.absolutePath, palette.absolutePath, info, options, spare)
                if (commands.size > 1) {
                    if (!palette.createNewFile()) throw ConversionError("无法创建临时调色板，请重试")
                    scratch += palette
                }
                val legs = if (options.direction == Direction.PING_PONG) 2 else 1
                val totalFrames = options.frameCount(info).toDouble() * legs
                val duration = options.clipDurationMs(info) / options.speed * legs
                val header = if (index == 0) "" else "优化体积 ${index + 1}/$attempts · "
                for ((pass, args) in commands.withIndex()) {
                    val histogram = pass < commands.lastIndex
                    val stage = header + if (histogram) "生成调色板" else "编码 GIF"
                    val start = if (pass == 0) 0f else 0.35f
                    val weight = if (histogram) 0.35f else 1f - start
                    fun update(fraction: Float) {
                        report((index + start + weight * fraction) / attempts, stage)
                    }
                    update(0f)
                    NativeVideo.encode(args) { time, frames ->
                        if (!histogram) {
                            val progress = maxOf(frames / totalFrames, time / duration)
                            if (progress.isFinite()) update(progress.coerceIn(0.0, 0.995).toFloat())
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    if (histogram && palette.length() == 0L) throw ConversionError("片段中未找到可转换的画面")
                }
                if (commands.size > 1) palette.delete()
                val size = options.outputSize(info)
                checkGif(gif, size)
                val length = gif.length()
                val previous = bestFile
                if (previous == null || length < previous.length()) {
                    previous?.delete()
                    bestFile = gif
                    bestOptions = options
                } else {
                    gif.delete()
                }
                options = GifCommands.nextAttempt(info, options, length) ?: break
            }
            currentCoroutineContext().ensureActive()
            val selected = bestFile ?: throw ConversionError("视频没有生成可用的 GIF")
            val bytes = selected.length()
            val size = bestOptions.outputSize(info)
            val warning = when {
                requested.targetBytes != null && bytes > requested.targetBytes ->
                    "未达到目标大小，已保留本次最小结果。可尝试缩短片段或降低帧率。"
                bestOptions != requested ->
                    "为达到目标大小，已调整为 ${size.width}×${size.height}、${bestOptions.fps} 帧/秒、${bestOptions.colors} 色。"
                else -> null
            }
            // All work is done in the destination's directory. Do not replace any existing file.
            Files.move(selected.toPath(), output.toPath())
            report(1f, "转换完成")
            return GifResult(size.width, size.height, bytes, bestOptions.fps, warning)
        } finally {
            scratch.forEach { it.delete() }
        }
    }

    /** Ignore the native exit status alone: some empty selections produce zero frames and exit 0. */
    private fun checkGif(file: File, size: OutputSize) {
        val valid = RandomAccessFile(file, "r").use { data ->
            if (data.length() < 24) return@use false
            val signature = ByteArray(6).also(data::readFully).toString(Charsets.US_ASCII)
            val width = data.read() or (data.read() shl 8)
            val height = data.read() or (data.read() shl 8)
            data.seek(data.length() - 1)
            signature == "GIF89a" && width == size.width && height == size.height && data.read() == 0x3b
        }
        if (!valid) throw ConversionError("没有得到完整的 GIF，请检查视频片段和可用空间")
    }

    private suspend fun <T> withInput(
        context: Context,
        uri: Uri,
        tempDir: File,
        action: suspend (String) -> T,
    ): T {
        if (uri.scheme == "file") {
            val path = uri.path?.takeIf { it.startsWith('/') } ?: throw ConversionError("本地文件路径无效")
            return action(path)
        }
        if (uri.scheme != "content") throw ConversionError("请选择本地视频文件")
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw ConversionError("无法打开视频，请重新选择文件")
        descriptor.use { pfd ->
            val path = "/proc/self/fd/${pfd.fd}"
            val reopenable = runCatching {
                Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_CUR)
                FileInputStream(path).use { Os.lseek(it.fd, 0L, OsConstants.SEEK_CUR) }
            }.isSuccess
            if (reopenable) return action(path)
        }

        // A document provider can expose a pipe, or a descriptor that cannot be reopened by JNI.
        val copy = File.createTempFile("framegif-source-", ".video", tempDir)
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw ConversionError("无法读取源视频")
            stream.use { input ->
                copy.outputStream().use { sink ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        sink.write(buffer, 0, read)
                    }
                }
            }
            return action(copy.absolutePath)
        } finally {
            copy.delete()
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (_: SecurityException) {
            throw ConversionError("视频读取权限已失效，请重新选择文件")
        } catch (_: IOException) {
            throw ConversionError("文件读写失败，请检查源视频和可用存储空间")
        } catch (error: Error) {
            if (error !is LinkageError && error.cause !is LinkageError) throw error
            throw ConversionError("无法加载视频转换组件，请检查安装包与设备是否兼容")
        }
    }
}
