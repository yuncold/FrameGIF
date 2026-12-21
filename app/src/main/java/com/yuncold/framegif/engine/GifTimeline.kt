// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.engine

import java.io.DataInputStream
import java.io.FileInputStream
import java.io.RandomAccessFile

/** Index one iteration. Only the offsets and timing are kept, never all decoded pixels. */
internal class GifTimeline private constructor(
    val info: VideoInfo,
    val frames: List<Frame>,
    private val header: ByteArray,
) {
    data class Frame(
        val start: Long, val x: Int, val y: Int, val width: Int, val height: Int,
        val disposal: Int, val transparentIndex: Int, val offset: Long, val length: Int,
    )

    fun frameAt(ms: Long): Int {
        val index = frames.binarySearchBy(ms) { it.start }
        return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
    }

    // Wrap the requested patch as a standalone GIF for Android's bitmap decoder.
    // Keep the original palette, interlace flag and compressed image data.
    fun patch(input: RandomAccessFile, frame: Frame): ByteArray {
        val offset = header.size + 8
        val bytes = header.copyOf(offset + frame.length + 1)
        bytes[4] = '9'.code.toByte()
        bytes[6] = frame.width.toByte()
        bytes[7] = (frame.width shr 8).toByte()
        bytes[8] = frame.height.toByte()
        bytes[9] = (frame.height shr 8).toByte()
        bytes[header.size] = 0x21
        bytes[header.size + 1] = 0xf9.toByte()
        bytes[header.size + 2] = 4
        if (frame.transparentIndex >= 0) {
            bytes[header.size + 3] = 1
            bytes[header.size + 6] = frame.transparentIndex.toByte()
        }
        input.seek(frame.offset)
        input.readFully(bytes, offset, frame.length)
        bytes.fill(0, offset + 1, offset + 5) // Local origin, positioned by the compositor.
        bytes[bytes.lastIndex] = 0x3b
        return bytes
    }

    companion object {
        fun read(path: String, checkActive: () -> Unit = {}): GifTimeline? =
            DataInputStream(FileInputStream(path).buffered()).use { input ->
                val signature = ByteArray(6)
                input.readFully(signature)
                if (signature.decodeToString() !in listOf("GIF87a", "GIF89a")) return null
                val screen = ByteArray(7).also(input::readFully)
                val width = screen.word(0)
                val height = screen.word(2)
                require(width > 1 && height > 1)
                val header = signature + screen + ByteArray(tableSize(screen[4])).also(input::readFully)
                val frames = ArrayList<Frame>()
                var offset = header.size.toLong()
                val buffer = ByteArray(768)
                fun read(length: Int) {
                    input.readFully(buffer, 0, length)
                    offset += length
                }
                fun byte(): Int {
                    offset++
                    return input.readUnsignedByte()
                }
                fun skipBlocks() {
                    while (true) {
                        val length = byte()
                        if (length == 0) return
                        read(length)
                    }
                }
                var delay = 10
                var disposal = 0
                var transparent = -1
                var elapsed = 0L
                while (true) {
                    checkActive()
                    when (byte()) {
                        0x3b -> break
                        0x21 -> if (byte() == 0xf9) {
                            require(byte() == 4)
                            read(4)
                            val flags = buffer[0].toInt()
                            disposal = (flags shr 2) and 7
                            transparent = if (flags and 1 != 0) buffer[3].toInt() and 255 else -1
                            // Keep 10 ms holds (e.g. our own 60 fps outputs). Missing delays use 100 ms.
                            delay = buffer.word(1).takeIf { it > 0 } ?: 10
                            require(byte() == 0)
                        } else skipBlocks()
                        0x2c -> {
                            val start = offset - 1
                            read(9)
                            val x = buffer.word(0)
                            val y = buffer.word(2)
                            val w = buffer.word(4)
                            val h = buffer.word(6)
                            require(w > 0 && h > 0 && x + w <= width && y + h <= height)
                            read(tableSize(buffer[8]))
                            byte() // LZW code size
                            skipBlocks()
                            require(offset - start <= 32L * 1024 * 1024 && frames.size < 200_000)
                            frames += Frame(elapsed, x, y, w, h, disposal, transparent, start, (offset - start).toInt())
                            elapsed += delay * 10L
                            delay = 10
                            disposal = 0
                            transparent = -1
                        }
                        0 -> continue
                        else -> error("Invalid GIF block")
                    }
                }
                require(frames.isNotEmpty())
                GifTimeline(VideoInfo(width, height, elapsed, frames.size * 1000.0 / elapsed, "gif", 0), frames, header)
            }

        private fun ByteArray.word(i: Int) = (this[i].toInt() and 255) or ((this[i + 1].toInt() and 255) shl 8)
        private fun tableSize(flags: Byte) = if (flags >= 0) 0 else 6 shl (flags.toInt() and 7)
    }
}
