package io.github.esp32home.nfcreader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

internal data class PlaybackSource(val title: String, val audio: File, val artwork: File?)

internal class PlaybackSync private constructor(private val app: Context) {
    companion object {
        private var instance: PlaybackSync? = null
        private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION

        @Synchronized
        fun get(context: Context): PlaybackSync =
            instance ?: PlaybackSync(context.applicationContext).also { instance = it }
    }

    data class State(
        val active: PlaybackRevision?,
        val connected: Boolean,
        val lastCheck: Instant? = null,
        val message: String = "",
    )

    private val prefs = app.getSharedPreferences("playback_sync", Context.MODE_PRIVATE)
    private val directory = File(app.filesDir, "drive-playback")
    private val media = File(directory, "media")
    private val activeFile = AtomicFile(File(directory, "active.json"))
    private val lock = Mutex()
    private val current = MutableStateFlow(State(
        active = loadCached(),
        connected = source() != null,
        lastCheck = prefs.getLong("last_check", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
    ))
    val state = current.asStateFlow()

    private fun source(): Uri? = prefs.getString("source", null)?.let(Uri::parse)

    fun track(uid: String): PlaybackSource? = state.value.active?.clip(uid)?.let { clip ->
        PlaybackSource(clip.label, File(media, clip.audio.filename),
            clip.artwork?.let { File(media, it.filename) })
    }

    suspend fun connect(uri: Uri) = withContext(Dispatchers.IO) {
        lock.withLock {
            val old = source()
            try {
                app.contentResolver.takePersistableUriPermission(uri, READ)
                check(prefs.edit().putString("source", uri.toString()).commit())
                if (old != null && old != uri) {
                    runCatching { app.contentResolver.releasePersistableUriPermission(old, READ) }
                }
                current.value = current.value.copy(connected = true)
                checkDocument(uri)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                current.value = current.value.copy(message = when (error) {
                    is SecurityException -> "Drive did not grant ongoing read access. Choose the file again."
                    else -> error.localizedMessage ?: "The Drive document could not be connected."
                })
            }
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock {
            source()?.let { checkDocument(it) }
        }
    }

    private fun checkDocument(uri: Uri) {
        val checkedAt = Instant.now()
        val previous = current.value.active
        try {
            val input = app.contentResolver.openInputStream(uri)
                ?: throw IOException("Could not read the selected Drive document.")
            val next = ZipInputStream(input.buffered()).use { zip ->
                val revision = PlaybackRevision.read(zip)
                if (previous?.hash != revision.hash || !revision.isCached(media)) {
                    if (!media.isDirectory && !media.mkdirs()) throw IOException("Could not create the audio cache.")
                    revision.cacheAssets(zip, media)
                }
                revision
            }
            val changed = previous?.hash != next.hash || previous.publishedAt != next.publishedAt
            if (changed) saveActive(next)
            current.value = current.value.copy(active = if (changed) next else previous,
                lastCheck = checkedAt, message = "")
            prefs.edit().putLong("last_check", checkedAt.toEpochMilli()).apply()
            // Keep artwork and audio for the last revision through the next swap.
            if (changed) pruneMedia(next, previous)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            current.value = current.value.copy(
                lastCheck = checkedAt,
                message = if (error is SecurityException)
                    "Drive read access expired. Choose the playback file again."
                    else error.localizedMessage ?: "The Drive revision could not be applied.",
            )
        }
    }

    private fun loadCached(): PlaybackRevision? = runCatching {
        val record = JSONObject(activeFile.readFully().toString(Charsets.UTF_8))
        PlaybackRevision.decode(record.getString("index"), record.getString("document"))
            .takeIf { it.isCached(media) }
    }.getOrNull()

    private fun saveActive(revision: PlaybackRevision) {
        val record = JSONObject().put("index", revision.index).put("document", revision.document)
        val output = activeFile.startWrite()
        try {
            output.write(record.toString().toByteArray(Charsets.UTF_8))
            activeFile.finishWrite(output)
        } catch (error: Exception) {
            activeFile.failWrite(output)
            throw error
        }
    }

    private fun pruneMedia(active: PlaybackRevision, previous: PlaybackRevision?) {
        val retained = active.cachedNames + previous?.cachedNames.orEmpty()
        media.listFiles()?.filter { it.name !in retained }?.forEach { it.delete() }
    }
}
