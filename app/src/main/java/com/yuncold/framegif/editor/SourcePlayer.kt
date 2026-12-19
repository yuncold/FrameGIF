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

internal enum class PreviewMode { LOADING, VIDEO, STILL }

/** Main-thread presentation state. Each attachment owns one decoder on its own looper. */
internal class SourcePlayer(private val video: ImportedVideo, initialPosition: Long) {
    var mode by mutableStateOf(PreviewMode.LOADING)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(initialPosition)
        private set

    private var startMs = initialPosition
    private var endMs = video.info.durationMs
    private var decoder: Decoder? = null
    private var seekGeneration = 0L
    private val main = Handler(Looper.getMainLooper())
    private val noPicture = Runnable {
        if (decoder != null) {
            mode = PreviewMode.STILL
            release()
        }
    }

    fun attach(view: TextureView) {
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                release()
                mode = PreviewMode.LOADING
                decoder = Decoder(view.context.applicationContext, video.uri, Surface(texture))
                // Some decoders report a valid video track but output audio only. A real
                // TextureView frame, rather than onPrepared, is the readiness signal.
                main.postDelayed(noPicture, 12_000)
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

    fun seek(ms: Long) {
        playing = false
        position = ms.coerceIn(0L, video.info.durationMs - 1)
        seekGeneration++
        decoder?.seek(position, seekGeneration)
    }

    fun toggle() {
        if (mode != PreviewMode.VIDEO) return
        if (playing) {
            pause()
            return
        }
        if (position < startMs || position >= endMs - 1L) seek(startMs)
        playing = true
        decoder?.play(position, endMs, ++seekGeneration)
    }

    fun pause() {
        playing = false
        decoder?.pause(++seekGeneration)
    }

    fun release() {
        main.removeCallbacks(noPicture)
        playing = false
        decoder?.close()
        decoder = null
    }

    // ContentResolver access, codec setup, position reads and release can all block. Keep
    // them off the UI thread, while observing MediaPlayer's single-looper requirement.
    private inner class Decoder(context: Context, uri: Uri, private val surface: Surface) {
        private val thread = HandlerThread("FrameGIF-Preview").apply { start() }
        private val worker = Handler(thread.looper)
        private var media: MediaPlayer? = null
        private var prepared = false
        private var running = false
        private var generation = seekGeneration
        private var requested = position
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

        private val performSeek = Runnable {
            if (prepared) withMedia { it.seekTo(requested, MediaPlayer.SEEK_CLOSEST) }
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!running) return
                withMedia { mp ->
                    val current = mp.currentPosition.toLong().coerceAtLeast(0L)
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
            worker.post {
                try {
                    val mp = MediaPlayer()
                    media = mp
                    mp.setOnErrorListener { _, _, _ -> failed(); true }
                    mp.setOnCompletionListener { if (running) finishPreview() }
                    mp.setOnPreparedListener { player ->
                        if (media === player) withMedia {
                            if (player.trackInfo.none { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO }) {
                                failed()
                            } else {
                                prepared = true
                                performSeek.run()
                                report { mode = PreviewMode.VIDEO }
                            }
                        }
                    }
                    mp.setOnInfoListener { _, what, _ ->
                        if (what == MediaPlayer.MEDIA_INFO_NOT_SEEKABLE) {
                            failed()
                            true
                        } else false
                    }
                    mp.setSurface(surface)
                    mp.setVolume(0f, 0f)
                    mp.setDataSource(context, uri)
                    mp.prepareAsync()
                } catch (_: Exception) {
                    failed()
                }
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

        fun setEnd(end: Long) {
            worker.post { stopAt = end }
        }

        fun seek(ms: Long, stamp: Long) {
            worker.post {
                if (running) withMedia { it.pause() }
                running = false
                worker.removeCallbacks(tick)
                generation = stamp
                requested = ms
                worker.removeCallbacks(performSeek)
                // Coalesce rapid slider updates into a single accurate seek.
                worker.postDelayed(performSeek, 45)
            }
        }

        fun play(ms: Long, end: Long, stamp: Long) {
            worker.post {
                generation = stamp
                stopAt = end
                requested = ms
                worker.removeCallbacks(performSeek)
                worker.removeCallbacks(tick)
                withMedia {
                    it.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
                    it.start()
                    running = true
                    worker.postDelayed(tick, 50)
                }
            }
        }

        fun pause(stamp: Long) {
            worker.post {
                generation = stamp
                if (running) withMedia { it.pause() }
                running = false
                worker.removeCallbacks(tick)
            }
        }

        private fun failed() {
            report {
                mode = PreviewMode.STILL
                release()
            }
        }

        fun close() {
            worker.post {
                worker.removeCallbacksAndMessages(null)
                runCatching { media?.release() }
                media = null
                surface.release()
                thread.quitSafely()
            }
        }
    }
}
