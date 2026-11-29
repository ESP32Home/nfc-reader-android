package io.github.esp32home.nfcreader

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.util.concurrent.atomic.AtomicInteger

internal class TagSounds(context: Context, private val onError: (String) -> Unit) {
    companion object { const val CHIME = "chime" }

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("tag_sounds", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("Tag audio").apply { start() }
    private val audio = Handler(thread.looper)
    private val generation = AtomicInteger()
    private var player: MediaPlayer? = null

    fun source(uid: String): String? = prefs.getString("source:$uid", null)
    fun label(uid: String): String? = prefs.getString("label:$uid", null)

    fun assign(uid: String, value: String, name: String) {
        val old = source(uid)
        prefs.edit().putString("source:$uid", value).putString("label:$uid", name).apply()
        if (old != null && Uri.parse(old).scheme == "content" && old != value &&
            prefs.all.none { it.key.startsWith("source:") && it.value == old }) {
            runCatching {
                app.contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun play(uid: String) {
        val value = source(uid) ?: return
        val request = generation.incrementAndGet()
        audio.post {
            if (request != generation.get()) return@post
            player?.release()
            val next = MediaPlayer()
            player = next
            fun finish(failed: Boolean) {
                if (player !== next) return
                next.release()
                player = null
                if (failed) main.post {
                    if (generation.get() == request) onError("Could not play the sound for $uid. Choose another audio file.")
                }
            }
            try {
                next.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                next.setOnCompletionListener { finish(false) }
                next.setOnErrorListener { _, _, _ -> finish(true); true }
                next.setOnPreparedListener {
                    if (generation.get() == request) it.start() else finish(false)
                }
                val uri = if (value == CHIME)
                    Uri.parse("android.resource://" + app.packageName + "/" + R.raw.reader_chime)
                else Uri.parse(value)
                next.setDataSource(app, uri)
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
