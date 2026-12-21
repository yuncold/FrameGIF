// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yuncold.framegif.queue.ImportedVideo

internal interface PreviewDecoder {
    fun setEnd(end: Long)
    fun seek(ms: Long, stamp: Long, dragging: Boolean)
    fun play(ms: Long, end: Long, stamp: Long)
    fun pause(stamp: Long)
    fun pictureTimeout()
    fun close()
}

internal enum class PreviewMode { LOADING, VIDEO, RETRY }

/** Main-thread presentation state. Each attachment owns one decoder on its own looper. */
internal class SourcePlayer(private val video: ImportedVideo, initialPosition: Long) {
    var mode by mutableStateOf(PreviewMode.LOADING)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(initialPosition)
        private set

    private var scrubbing = false
    private var startMs = initialPosition
    private var endMs = video.info.durationMs
    private var decoder: PreviewDecoder? = null
    private var seekGeneration = 0L
    private val main = Handler(Looper.getMainLooper())
    private val settle = Runnable { finishScrub() }
    private val noPicture = Runnable { decoder?.pictureTimeout() }

    private fun watchForPicture() {
        mode = PreviewMode.LOADING
        main.removeCallbacks(noPicture)
        main.postDelayed(noPicture, 12_000L)
    }

    fun attach(view: TextureView) {
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                release()
                watchForPicture()
                val context = view.context.applicationContext
                val surface = Surface(texture)
                decoder = if (video.info.codec == "gif") {
                    GifPreviewDecoder(context, video.uri, surface, position, endMs, seekGeneration) { owner, stamp, mode, ms, done ->
                        if (decoder === owner && stamp == seekGeneration) {
                            main.removeCallbacks(noPicture)
                            this@SourcePlayer.mode = mode
                            if (ms != null) position = ms
                            if (done) playing = false
                        }
                    }
                } else Decoder(context, video.uri, surface)
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                main.removeCallbacks(noPicture)
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                release()
                return true
            }
        }
    }

    fun setTrim(start: Long, end: Long) {
        startMs = start
        if (endMs != end) {
            endMs = end
            decoder?.setEnd(end)
        }
    }

    fun seek(ms: Long, dragging: Boolean = false) {
        main.removeCallbacks(settle)
        playing = false
        scrubbing = dragging
        position = ms.coerceIn(0L, video.info.durationMs - 1)
        decoder?.seek(position, ++seekGeneration, dragging)
        // Also refine if a pointer stops moving or the gesture gets cancelled.
        if (dragging) main.postDelayed(settle, 100L)
    }

    fun finishScrub() {
        if (scrubbing) seek(position)
    }

    fun toggle() {
        if (mode == PreviewMode.LOADING || decoder == null) return
        if (playing) {
            pause()
            return
        }
        main.removeCallbacks(settle)
        scrubbing = false
        position = playbackStart(position, startMs, endMs)
        if (mode == PreviewMode.RETRY) watchForPicture()
        playing = true
        decoder?.play(position, endMs, ++seekGeneration)
    }

    fun pause() {
        finishScrub()
        playing = false
        decoder?.pause(++seekGeneration)
    }

    fun release() {
        main.removeCallbacks(settle)
        scrubbing = false
        main.removeCallbacks(noPicture)
        playing = false
        decoder?.close()
        decoder = null
    }

    // ContentResolver access, codec setup, position reads and release can all block. Keep
    // them off the UI thread, while observing MediaPlayer's single-looper requirement.
    private inner class Decoder(
        private val context: Context,
        private val uri: Uri,
        private val surface: Surface,
    ) : PreviewDecoder {
        private val thread = HandlerThread("FrameGIF-Preview").apply { start() }
        private val worker = Handler(thread.looper)
        private var media: MediaPlayer? = null
        private var prepared = false
        private var running = false
        private var generation = seekGeneration
        private var requested = position
        private var playAfterSeek = false
        private var seeks = PreviewSeeks(requested)
        private var lastFrame = video.info.durationMs - 1
        private var recovered = false
        private var stopAt = endMs

        private fun report(block: () -> Unit) {
            main.post { if (decoder === this) block() }
        }

        private fun withMedia(action: (MediaPlayer) -> Unit) {
            val mp = media ?: return
            try {
                action(mp)
            } catch (_: Exception) {
                failed()
            }
        }

        // Some codecs render a frame but omit the seek callback near EOF. Unblock the
        // latest request without tearing down a working player or changing the controls.
        private val seekTimeout = Runnable { seekCompleted() }

        private fun dispatch(target: PreviewSeeks.Target?) {
            if (target == null) return
            withMedia {
                val mode = if (target.syncOnly) MediaPlayer.SEEK_CLOSEST_SYNC else MediaPlayer.SEEK_CLOSEST
                it.seekTo(target.ms.coerceAtMost(lastFrame), mode)
                worker.postDelayed(seekTimeout, 1_200L)
            }
        }

        private fun seekCompleted() {
            worker.removeCallbacks(seekTimeout)
            val next = seeks.complete()
            if (next != null) {
                dispatch(next)
            } else if (playAfterSeek) {
                playAfterSeek = false
                withMedia {
                    it.start()
                    running = true
                    worker.post(tick)
                }
            }
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!running) return
                withMedia { mp ->
                    val current = mp.currentPosition.toLong().coerceAtLeast(0L)
                    requested = current
                    if (current >= stopAt) {
                        mp.pause()
                        finishPreview()
                    } else {
                        val stamp = generation
                        report { if (seekGeneration == stamp) position = current }
                        worker.postDelayed(this, (stopAt - current).coerceIn(16L, 80L))
                    }
                }
            }
        }

        init {
            worker.post { open() }
        }

        private fun open() {
            try {
                val mp = MediaPlayer()
                media = mp
                mp.setOnErrorListener { player, _, _ ->
                    if (media === player) failed()
                    true
                }
                mp.setOnCompletionListener { if (media === it && running) finishPreview() }
                mp.setOnSeekCompleteListener { if (media === it) seekCompleted() }
                mp.setOnPreparedListener { player ->
                    if (media === player) withMedia {
                        if (player.trackInfo.none { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO }) {
                            failed()
                        } else {
                            lastFrame = lastPreviewFrame(video.info.durationMs, player.duration.toLong(), video.info.fps)
                            prepared = true
                            dispatch(seeks.request(requested, dragging = false))
                            if (media === player) report { mode = PreviewMode.VIDEO }
                        }
                    }
                }
                mp.setSurface(surface)
                mp.setVolume(0f, 0f)
                mp.setDataSource(context, uri)
                mp.prepareAsync()
            } catch (_: Exception) {
                failed()
            }
        }

        private fun finishPreview() {
            running = false
            worker.removeCallbacks(tick)
            val stamp = generation
            val end = stopAt
            report {
                if (seekGeneration == stamp) {
                    position = end
                    playing = false
                }
            }
        }

        override fun setEnd(end: Long) {
            worker.post { stopAt = end }
        }

        override fun seek(ms: Long, stamp: Long, dragging: Boolean) {
            worker.post {
                if (running) withMedia { it.pause() }
                running = false
                playAfterSeek = false
                worker.removeCallbacks(tick)
                generation = stamp
                requested = ms
                if (prepared) dispatch(seeks.request(ms, dragging))
            }
        }

        override fun play(ms: Long, end: Long, stamp: Long) {
            worker.post {
                generation = stamp
                stopAt = end
                requested = ms
                worker.removeCallbacks(tick)
                playAfterSeek = true
                if (media == null) {
                    recovered = false
                    open()
                } else if (prepared) {
                    dispatch(seeks.request(ms, dragging = false))
                }
            }
        }

        override fun pause(stamp: Long) {
            worker.post {
                playAfterSeek = false
                generation = stamp
                if (running) withMedia { it.pause() }
                running = false
                worker.removeCallbacks(tick)
            }
        }

        override fun pictureTimeout() {
            worker.post { if (media != null) failed() }
        }

        private fun disposePlayer() {
            worker.removeCallbacks(tick)
            worker.removeCallbacks(seekTimeout)
            prepared = false
            running = false
            val previous = media
            media = null
            runCatching { previous?.release() }
            seeks = PreviewSeeks(requested)
        }

        private fun failed() {
            // A transient decoder failure gets a single fresh player on the same surface.
            val retry = prepared && !recovered
            val resume = running || playAfterSeek
            disposePlayer()
            playAfterSeek = retry && resume
            if (retry) {
                recovered = true
                report { watchForPicture() }
                open()
            } else {
                report {
                    main.removeCallbacks(noPicture)
                    playing = false
                    mode = PreviewMode.RETRY
                }
            }
        }

        override fun close() {
            worker.post {
                worker.removeCallbacksAndMessages(null)
                disposePlayer()
                surface.release()
                thread.quitSafely()
            }
        }
    }
}
