package io.github.esp32home.nfcreader

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class PlaybackSource(val title: String, val audio: File, val artwork: File?)

internal class PlaybackSync private constructor(private val app: Context) {
    companion object {
        private var instance: PlaybackSync? = null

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

    private data class Local(val revision: PlaybackRevision, val files: File)

    private val prefs = app.getSharedPreferences("playback_sync", Context.MODE_PRIVATE)
    private val mirror = File(app.filesDir, "media-library")
    private val activeFile = AtomicFile(File(app.filesDir, "playback-state/active.json"))
    private val legacy = File(app.filesDir, "drive-playback")
    private val lock = Mutex()
    @Volatile
    private var applied = loadCached() ?: loadLegacy()
    private val current = MutableStateFlow(State(
        active = applied?.revision,
        connected = LibrarySettings.read(app) != null,
        lastCheck = prefs.getLong("last_check", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
    ))
    val state = current.asStateFlow()

    fun track(uid: String): PlaybackSource? {
        val local = applied ?: return null
        val clip = local.revision.clip(uid) ?: return null
        return PlaybackSource(clip.label, File(local.files, clip.audio.filename),
            clip.artwork?.let { File(local.files, it.filename) })
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock {
            val settings = LibrarySettings.read(app)
            current.value = current.value.copy(connected = settings != null)
            if (settings == null) return@withLock
            val checkedAt = Instant.now()
            try {
                val manifest = settings.request("manifest", read = PlaybackManifest::read)
                val previous = applied
                if (previous == null || previous.revision.hash != manifest.revision ||
                    !containsFiles(previous.files, manifest)) {
                    install(settings, manifest, previous)
                }
                current.value = State(applied?.revision, connected = true, lastCheck = checkedAt)
                prefs.edit().putLong("last_check", checkedAt.toEpochMilli()).apply()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                current.value = current.value.copy(lastCheck = checkedAt,
                    message = error.localizedMessage ?: "The library revision could not be applied.")
            }
        }
    }

    private fun install(settings: LibrarySettings, manifest: PlaybackManifest, previous: Local?) {
        Files.createDirectories(mirror.toPath())
        val folder = Files.createTempDirectory(mirror.toPath(), "${manifest.revision.take(12)}-").toFile()
        try {
            manifest.download(settings, previous?.files, folder)
            val revision = PlaybackRevision.readFiles(manifest, folder)
            val record = JSONObject().put("folder", folder.name).put("manifest", manifest.toJson())
            Files.createDirectories(activeFile.baseFile.toPath().parent)
            val output = activeFile.startWrite()
            try {
                output.write(record.toString().toByteArray(Charsets.UTF_8))
                activeFile.finishWrite(output)
            } catch (error: Exception) {
                activeFile.failWrite(output)
                throw error
            }
            applied = Local(revision, folder)
        } finally {
            if (applied?.files != folder) folder.deleteRecursively()
        }
        // A clip from the preceding revision may still be playing.
        mirror.listFiles()?.filter { it != folder && it != previous?.files }?.forEach { it.deleteRecursively() }
        if (previous?.files != File(legacy, "media")) legacy.deleteRecursively()
    }

    private fun loadCached(): Local? = runCatching {
        val record = JSONObject(activeFile.readFully().toString(Charsets.UTF_8))
        val directory = File(mirror, record.getString("folder")).canonicalFile
        require(directory.parentFile == mirror.canonicalFile)
        val manifest = PlaybackManifest.read(record.getJSONObject("manifest").toString().byteInputStream())
        require(containsFiles(directory, manifest))
        Local(PlaybackRevision.readFiles(manifest, directory), directory)
    }.getOrNull()

    private fun loadLegacy(): Local? = runCatching {
        val record = JSONObject(AtomicFile(File(legacy, "active.json")).readFully().toString(Charsets.UTF_8))
        val revision = PlaybackRevision.decode(record.getString("index"), record.getString("document"))
        val media = File(legacy, "media")
        require(revision.isCached(media))
        Local(revision, media)
    }.getOrNull()

    private fun containsFiles(directory: File, manifest: PlaybackManifest): Boolean =
        manifest.files.values.all { asset ->
            val file = File(directory, asset.entry)
            file.isFile && file.length() == asset.size
        }
}
