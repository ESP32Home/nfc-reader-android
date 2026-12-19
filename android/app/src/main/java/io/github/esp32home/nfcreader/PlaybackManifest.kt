package io.github.esp32home.nfcreader

import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackManifest(
    val revision: String,
    val publishedAt: Instant,
    val files: Map<String, PlaybackAsset>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("revision", revision)
        .put("published_at", publishedAt.toString())
        .put("files", JSONArray(files.values.map { file ->
            JSONObject().put("path", file.entry).put("sha256", file.hash).put("size", file.size)
        }))

    companion object {
        private val hash = Regex("[0-9a-f]{64}")
        private const val METADATA_LIMIT = 4 * 1024 * 1024

        fun read(input: InputStream): PlaybackManifest {
            val data = input.readNBytes(METADATA_LIMIT + 1)
            require(data.size <= METADATA_LIMIT) { "Playback manifest is too large." }
            val record = JSONObject(data.toString(Charsets.UTF_8))
            val revision = record.getString("revision")
            require(hash.matches(revision)) { "Invalid playback revision." }
            val entries = record.getJSONArray("files")
            val files = buildMap {
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val path = entry.getString("path")
                    val digest = entry.getString("sha256")
                    val size = entry.getLong("size")
                    require(safePath(path) && hash.matches(digest) && size > 0) { "Invalid playback file entry." }
                    require(put(path, PlaybackAsset(path, digest, size)) == null) { "Duplicate playback file path." }
                }
            }
            require(listOf("catalog.json", "tag-metadata.json").all { (files[it]?.size ?: 0) in 1..METADATA_LIMIT.toLong() }) {
                "Playback metadata is missing or too large."
            }
            return PlaybackManifest(revision, Instant.parse(record.getString("published_at")), files)
        }

        private fun safePath(path: String): Boolean {
            if (path == "catalog.json" || path == "tag-metadata.json") return true
            return path.startsWith("audio/") &&
                path.none { it == '\\' || it.code < 32 || it.code == 127 } &&
                path.split('/').none { it.isEmpty() || it == "." || it == ".." }
        }
    }

    fun download(settings: LibrarySettings, previous: File?, destination: File) {
        for ((path, asset) in files) {
            val target = File(destination, path)
            Files.createDirectories(target.toPath().parent)
            val old = previous?.let { File(it, path) }
            if (old != null && asset.matches(old)) {
                try {
                    Files.createLink(target.toPath(), old.toPath())
                } catch (_: IOException) {
                    Files.copy(old.toPath(), target.toPath())
                }
                continue
            }
            settings.request("file?revision=$revision&path=${Uri.encode(path)}") { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        size += read
                        if (size > asset.size) throw IOException("A playback file exceeds its stated size.")
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
                if (size != asset.size || digest.digest().hex() != asset.hash) {
                    throw IOException("A playback file did not match the manifest.")
                }
            }
        }
    }
}

private fun PlaybackAsset.matches(file: File): Boolean {
    if (!file.isFile || file.length() != size) return false
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().hex() == hash
}
