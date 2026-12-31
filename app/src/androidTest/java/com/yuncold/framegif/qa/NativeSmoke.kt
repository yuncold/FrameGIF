// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.yuncold.framegif.engine.Direction
import com.yuncold.framegif.engine.GifEngine
import com.yuncold.framegif.engine.GifSettings
import com.yuncold.framegif.engine.Palette
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

/** Exercise the packaged JNI bridge, including auto-rotation and the PNG palette pass. */
class NativeSmoke : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = runCatching {
            val dir = Files.createTempDirectory(targetContext.cacheDir.toPath(), "native-smoke-").toFile()
            val assets = context.assets
            try {
                runBlocking {
                    val video = File(dir, "合成 video.mp4")
                    assets.open("rotated.mp4").use { input ->
                        video.outputStream().use { input.copyTo(it) }
                    }
                    val info = GifEngine.probe(video)
                    check(info.codec == "h264" && info.width == 108 && info.height == 192) { info }
                    val first = File(dir, "first.gif")
                    val settings = GifSettings(width = 108, fps = 10, direction = Direction.PING_PONG)
                    GifEngine.convert(video, first, settings)
                    val bounce = GifEngine.probe(first)
                    check(bounce.width == 108 && bounce.height == 192 && bounce.durationMs == 4000L) { bounce }

                    val second = File(dir, "edit.gif")
                    GifEngine.convert(first, second, GifSettings(startMs = 500, endMs = 1500, width = 54,
                        fps = 10, direction = Direction.REVERSE, palette = Palette.SINGLE))
                    val edit = GifEngine.probe(second)
                    check(edit.width == 54 && edit.height == 96 && edit.durationMs == 1000L) { edit }

                    // 40 BGRA frames at 405 × 720 exceed the 36 MiB one-pass budget.
                    val third = File(dir, "two-pass.gif")
                    GifEngine.convert(video, third, GifSettings(width = 405, fps = 20, palette = Palette.FULL))
                    val full = GifEngine.probe(third)
                    check(full.width == 405 && full.height == 720 && full.durationMs == 2000L) { full }
                }
            } finally {
                dir.deleteRecursively()
            }
        }
        val report = Bundle().apply {
            putString("stream", result.exceptionOrNull()?.stackTraceToString() ?: "FrameGIF native smoke passed")
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
    }
}
