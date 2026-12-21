// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.yuncold.framegif.engine.GifTimeline
import java.io.Closeable
import java.io.RandomAccessFile
import java.util.TreeMap

/** Same transport as MediaPlayer, with a single compositor and a conflated playhead. */
internal class GifPreviewDecoder(
    private val context: Context, private val uri: Uri, private val surface: Surface,
    initial: Long, end: Long, initialStamp: Long,
    private val report: (GifPreviewDecoder, Long, PreviewMode, Long?, Boolean) -> Unit,
) : PreviewDecoder {
    private val thread = HandlerThread("FrameGIF-GifPreview").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stamp = initialStamp
    @Volatile private var stopAt = end
    @Volatile private var closed = false
    private var pictures: GifPictures? = null
    private var activeStamp = initialStamp
    private var requested = initial
    private var origin: Long? = null
    private val tick = Runnable { render() }

    init {
        seek(initial, initialStamp, false)
    }

    override fun setEnd(end: Long) { stopAt = end }

    override fun seek(ms: Long, stamp: Long, dragging: Boolean) = request(ms, stamp, false)

    override fun play(ms: Long, end: Long, stamp: Long) {
        stopAt = end
        request(ms, stamp, true)
    }

    override fun pause(stamp: Long) = request(null, stamp, false)

    private fun request(ms: Long?, generation: Long, play: Boolean) {
        stamp = generation
        worker.removeCallbacks(tick)
        worker.post {
            if (generation != stamp) return@post
            activeStamp = generation
            if (ms != null) requested = ms
            origin = if (play) SystemClock.uptimeMillis() - requested else null
            render()
        }
    }

    private fun open(): GifPictures {
        val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
        return descriptor.use {
            val path = "/proc/self/fd/${it.fd}"
            GifPictures(requireNotNull(GifTimeline.read(path) { check(!closed) }), path)
        }
    }

    private fun render() {
        val generation = activeStamp
        if (generation != stamp) return
        try {
            val source = pictures ?: open().also { pictures = it }
            if (generation != stamp) return
            val start = origin
            val end = stopAt
            if (start != null) requested = (SystemClock.uptimeMillis() - start).coerceAtMost(end)
            val ms = requested
            val done = start != null && ms >= end
            val display = if (done) end - 1 else ms
            source.draw(display, surface) { generation != stamp }
            if (generation != stamp) return
            main.post { report(this, generation, PreviewMode.VIDEO, ms, done) }
            if (start != null && !done) {
                val next = minOf(source.nextFrameMs(), ms + 50, end)
                worker.postDelayed(tick, (start + next - SystemClock.uptimeMillis()).coerceAtLeast(1))
            }
        } catch (_: Exception) {
            failed(generation)
        } catch (_: OutOfMemoryError) {
            failed(generation)
        }
    }

    private fun failed(generation: Long) {
        worker.removeCallbacks(tick)
        pictures?.close()
        pictures = null
        main.post { report(this, generation, PreviewMode.RETRY, null, true) }
    }

    override fun pictureTimeout() {
        val generation = stamp
        main.post { report(this, generation, PreviewMode.RETRY, null, true) }
    }

    override fun close() {
        closed = true
        stamp++
        worker.removeCallbacksAndMessages(null)
        worker.post {
            pictures?.close()
            pictures = null
            surface.release()
            thread.quitSafely()
        }
    }
}

/** The bitmap holds the canvas immediately after the current frame. Restore-to-previous
 * only needs one backup. Opaque full frames are independent restart points for seeks. */
private class GifPictures(private val gif: GifTimeline, path: String) : Closeable {
    private val sample = generateSequence(1) { it * 2 }
        .first { maxOf(gif.info.width, gif.info.height) <= 1280 * it }
    private val bitmap = createBitmap(
        (gif.info.width + sample - 1) / sample, (gif.info.height + sample - 1) / sample, Bitmap.Config.ARGB_8888,
    )
    private val canvas = Canvas(bitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val options = BitmapFactory.Options().apply { inSampleSize = sample }
    private var restore: Bitmap? = null
    private var current = -1
    private var displayed = -1
    // Sparse snapshots bound the work of reverse scrubbing through long patch-based GIFs.
    // Skip restore-to-previous frames since they also need a backup of the previous pixels.
    private val snapshots = TreeMap<Int, Bitmap>()
    private val slots = (minOf(8L shl 20, Runtime.getRuntime().maxMemory() / 32) / bitmap.byteCount)
        .toInt().coerceAtMost(16)
    private val stride = maxOf(8, (gif.frames.size + slots) / (slots + 1))
    private val input = RandomAccessFile(path, "r")

    fun nextFrameMs() = gif.frames.getOrNull(current + 1)?.start ?: gif.info.durationMs

    private fun bounds(frame: GifTimeline.Frame) = Rect(
        frame.x / sample, frame.y / sample, (frame.x + frame.width + sample - 1) / sample,
        (frame.y + frame.height + sample - 1) / sample,
    )

    fun draw(ms: Long, surface: Surface, obsolete: () -> Boolean) {
        val target = gif.frameAt(ms)
        if (target == displayed && target == current) return
        val saved = snapshots.floorEntry(target)
        if (target < current || (saved != null && saved.key > current)) {
            bitmap.eraseColor(Color.TRANSPARENT)
            if (saved != null) canvas.drawBitmap(saved.value, 0f, 0f, null)
            current = saved?.key ?: -1
        }
        var next = current + 1
        for (i in target downTo current + 2) {
            val f = gif.frames[i]
            if (f.transparentIndex < 0 && f.disposal != 3 && f.width == gif.info.width && f.height == gif.info.height) {
                next = i
                break
            }
        }
        while (next <= target) {
            if (obsolete()) return
            val previous = gif.frames.getOrNull(current)
            when (previous?.disposal) {
                2 -> canvas.withSave {
                    clipRect(bounds(previous))
                    drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                }
                3 -> restore?.let {
                    bitmap.eraseColor(Color.TRANSPARENT)
                    canvas.drawBitmap(it, 0f, 0f, null)
                }
            }
            val frame = gif.frames[next]
            if (frame.disposal == 3) {
                val backup = restore ?: createBitmap(bitmap.width, bitmap.height).also { restore = it }
                backup.eraseColor(Color.TRANSPARENT)
                Canvas(backup).drawBitmap(bitmap, 0f, 0f, null)
            }
            val bytes = gif.patch(input, frame)
            val patch = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            canvas.drawBitmap(patch, null, bounds(frame), paint)
            patch.recycle()
            current = next++
            if (current > 0 && current % stride == 0 && frame.disposal != 3 &&
                snapshots.size < slots && current !in snapshots
            ) {
                snapshots[current] = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        if (obsolete()) return
        val output = surface.lockCanvas(null)
        try {
            output.drawColor(0xff101015.toInt())
            output.drawBitmap(bitmap, null, Rect(0, 0, output.width, output.height), paint)
        } finally {
            surface.unlockCanvasAndPost(output)
        }
        displayed = current
    }

    override fun close() {
        bitmap.recycle()
        restore?.recycle()
        snapshots.values.forEach { it.recycle() }
        snapshots.clear()
        runCatching { input.close() }
    }
}
