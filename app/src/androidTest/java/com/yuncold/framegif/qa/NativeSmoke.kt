// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.qa

import android.app.Activity
import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.graphics.Color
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
                    fun fixture(name: String) = File(dir, "合成 $name").also { file ->
                        assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                    val video = fixture("rotated.mp4")
                    val info = GifEngine.probe(video)
                    check(info.codec == "h264" && info.width == 108 && info.height == 192) { info }
                    val first = File(dir, "first.gif")
                    val settings = GifSettings(width = 108, fps = 10, direction = Direction.PING_PONG)
                    GifEngine.convert(video, first, settings)
                    val bounce = GifEngine.probe(first)
                    check(bounce.width == 108 && bounce.height == 192 && bounce.durationMs == 4000L) { bounce }

                    val blue = BitmapFactory.decodeFile(first.path).getPixel(18, 32)
                    check(Color.blue(blue) > 140 && Color.red(blue) < 100) { "Wrong video orientation" }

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

                    // Phone recording with an AAC track, VP9 WebM, then transparent GIF patches.
                    for ((name, codec) in listOf("camera.mp4" to "hevc", "screen.webm" to "vp9",
                        "transparent.gif" to "gif")) {
                        val source = fixture(name)
                        val sourceInfo = GifEngine.probe(source)
                        check(sourceInfo.codec == codec) { sourceInfo }
                        val exported = File(dir, "export-$codec.gif")
                        GifEngine.convert(source, exported, GifSettings(width = 0, endMs = 1000, fps = 10))
                        val clip = GifEngine.probe(exported)
                        check(clip.width == sourceInfo.width && clip.height == sourceInfo.height &&
                            clip.durationMs == 1000L) { clip }
                        if (codec == "gif") {
                            val image = BitmapFactory.decodeFile(exported.path)
                            check(Color.alpha(image.getPixel(0, 0)) == 0) { "Lost GIF transparency" }
                        }
                    }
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
