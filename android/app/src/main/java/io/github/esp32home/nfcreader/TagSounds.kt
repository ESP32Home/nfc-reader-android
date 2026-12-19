package io.github.esp32home.nfcreader

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicInteger

internal enum class TrackPhase { STARTING, PLAYING, FINISHED, FAILED }

internal data class TrackPlayback(val source: PlaybackSource, val phase: TrackPhase)

internal class TagSounds(
    context: Context,
    private val onTrack: (TrackPlayback) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val playback = PlaybackSync.get(context)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("Tag audio").apply { start() }
    private val audio = Handler(thread.looper)
    private val generation = AtomicInteger()
    private var player: MediaPlayer? = null

    fun play(uid: String) {
        val source = playback.track(uid) ?: return
        val request = generation.incrementAndGet()
        onTrack(TrackPlayback(source, TrackPhase.STARTING))
        fun report(phase: TrackPhase) {
            main.post {
                if (generation.get() == request) onTrack(TrackPlayback(source, phase))
            }
        }
        audio.post {
            if (request != generation.get()) return@post
            player?.release()
            val next = MediaPlayer()
            player = next
            fun finish(failed: Boolean) {
                if (player !== next) return
                next.release()
                player = null
                report(if (failed) TrackPhase.FAILED else TrackPhase.FINISHED)
                if (failed) main.post {
                    if (generation.get() == request) onError("Could not play the sound for $uid. Check the library playback revision.")
                }
            }
            try {
                next.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                next.setOnCompletionListener { finish(false) }
                next.setOnErrorListener { _, _, _ -> finish(true); true }
                next.setOnPreparedListener {
                    if (generation.get() != request) {
                        finish(false)
                    } else {
                        try {
                            it.start()
                            report(TrackPhase.PLAYING)
                        } catch (_: IllegalStateException) {
                            finish(true)
                        }
                    }
                }
                FileInputStream(source.audio).use { next.setDataSource(it.fd) }
                next.prepareAsync()
            } catch (_: Exception) {
                finish(true)
            }
        }
    }

    fun close() {
        generation.incrementAndGet()
        audio.post {
            player?.release()
            player = null
            thread.quitSafely()
        }
    }
}
