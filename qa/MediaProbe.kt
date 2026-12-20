// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.qa

import com.yuncold.framegif.engine.*
import java.io.File

/** Run the application's actual argv builder without Android, a shell or any user files. */
fun main(args: Array<String>) {
    val (ffmpeg, workPath) = args
    val work = File(workPath)
    val standard = VideoInfo(192, 108, 2_000, 20.0)
    val base = GifSettings(width = 160, fps = 10)
    fun run(name: String, extension: String, settings: GifSettings, info: VideoInfo = standard, spare: Long? = null) {
        var current = settings
        val input = File(work, "合成 video.$extension").absolutePath
        val sizes = mutableListOf<Long>()
        for (attempt in 1..GifCommands.MAX_ATTEMPTS) {
            check(current.validationError(info) == null) { current.validationError(info).orEmpty() }
            val out = File(work, "$name-$attempt.gif")
            val palette = File(work, "palette $name-$attempt.png")
            val commands = GifCommands.plan(input, out.absolutePath, palette.absolutePath, info, current, spare)
            check(commands.isNotEmpty())
            if (name == "noise") check(commands.size == 2)
            if (name == "noise-shared") check(commands.size == 1)
            commands.forEach { cmd ->
                val process = ProcessBuilder(listOf(ffmpeg) + cmd)
                    .directory(work).redirectError(ProcessBuilder.Redirect.INHERIT)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                check(process.waitFor() == 0) { "$name failed\n$cmd" }
            }
            check(out.isFile && out.length() > 0)
            sizes += out.length()
            val next = GifCommands.nextAttempt(info, current, out.length())
            if (next == null || attempt == GifCommands.MAX_ATTEMPTS) {
                val size = current.outputSize(info)
                println(listOf(name, out.name, size.width, size.height, current.fps, sizes.joinToString(",")).joinToString("\t"))
                return
            }
            current = next
        }
    }
    run("mp4", "mp4", base)
    run("mkv", "mkv", base.copy(startMs = 500, endMs = 1500, width = 100, aspect = AspectRatio(1, 1),
        loopCount = 1, dither = Dither.NONE, colors = 32))
    run("mov", "mov", base.copy(speed = 2.0, loopCount = 3, width = 111, height = 65,
        palette = Palette.SINGLE, dither = Dither.BAYER))
    run("webm", "webm", base.copy(direction = Direction.REVERSE, palette = Palette.DIFF,
        dither = Dither.FLOYD_STEINBERG))
    run("avi", "avi", base.copy(endMs = 1000, direction = Direction.PING_PONG))
    run("crop", "mp4", base.copy(crop = CropRect(left = 0.5f), width = 0, fps = 12, colors = 4))
    run("slow", "mp4", base.copy(startMs = 1000, speed = 0.5, fps = 5, width = 0, height = 54))
    run("budget", "mp4", base.copy(width = 288, fps = 20, targetBytes = 65_536))
    run("tiny", "mp4", base.copy(targetBytes = 1))
    run("rotate", "rotated.mp4", base.copy(width = 0, fps = 15), VideoInfo(108, 192, 2_000, 20.0))
    run("noise", "noise.mp4", base.copy(width = 0, fps = 12), VideoInfo(960, 540, 2_000, 12.0))
    run("noise-shared", "noise.mp4", base.copy(width = 0, fps = 12), VideoInfo(960, 540, 2_000, 12.0), 2L shl 30)
    run("compact", "mp4", base.copy(fps = 8, colors = 64, palette = Palette.DIFF, dither = Dither.BAYER))
    run("fast", "mp4", base.copy(endMs = 1000, fps = 60, width = 80))
    run("short", "mp4", base.copy(endMs = 10, loopCount = 1))
    run("tail", "mp4", base.copy(startMs = 1999, endMs = 2000, loopCount = 1))
}
