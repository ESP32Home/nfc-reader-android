package io.github.esp32home.nfcreader

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant

internal data class PlaybackAsset(val entry: String, val hash: String, val size: Long) {
    val filename: String get() = if (entry.startsWith("audio/")) entry else entry.substringAfter('/')
}

internal data class PlaybackClip(val label: String, val audio: PlaybackAsset, val artwork: PlaybackAsset?)
internal data class PlaybackTag(val label: String, val clipId: String)

internal class PlaybackRevision private constructor(
    val hash: String,
    val publishedAt: Instant,
    val assignmentHash: String,
    val clips: Map<String, PlaybackClip>,
    private val assignments: Map<String, PlaybackTag>,
) {
    fun clip(uid: String): PlaybackClip? = clips[assignments[uid]?.clipId]
    fun tagLabel(uid: String): String? = assignments[uid]?.label?.takeIf { it.isNotBlank() }

    private val assets = clips.values.flatMap { listOfNotNull(it.audio, it.artwork) }.associateBy { it.entry }

    companion object {
        private val hashPattern = Regex("[0-9a-f]{64}")
        private val uidPattern = Regex("[0-9A-F]{8}(?:[0-9A-F]{6}){0,2}")
        private val clipId = Regex("[a-z0-9][a-z0-9_-]{0,79}")
        private val media = Regex("media/[0-9a-f]{64}\\.(wav|mp3|ogg|opus|flac|m4a)")
        private val artwork = Regex("artwork/[0-9a-f]{64}\\.(png|jpg|jpeg|webp)")

        fun readFiles(manifest: PlaybackManifest, directory: File): PlaybackRevision {
            val catalog = JSONObject(File(directory, "catalog.json").readText())
            val metadata = JSONObject(File(directory, "tag-metadata.json").readText())
            require(catalog.getInt("schema_version") == 1 && metadata.getInt("schema_version") == 1) {
                "Unsupported playback metadata version."
            }
            val tags = metadata.getJSONObject("tags")
            val assignments = tags.keys().asSequence().associateWith { uid ->
                require(uidPattern.matches(uid)) { "Invalid tag UID in playback metadata." }
                val tag = tags.getJSONObject(uid)
                PlaybackTag(tag.optString("label"), tag.getString("clip_id"))
            }
            val records = catalog.getJSONObject("clips")
            val clips = assignments.values.map { it.clipId }.filter { it.isNotEmpty() }.distinct().associateWith { id ->
                require(clipId.matches(id)) { "Invalid clip ID." }
                val record = records.getJSONObject(id)
                val audio = record.getString("path")
                val cover = record.optString("cover_path", "").takeUnless { it.isBlank() || it == "null" }
                PlaybackClip(record.getString("label"), manifest.files.getValue(audio),
                    cover?.let(manifest.files::getValue))
            }
            return PlaybackRevision(manifest.revision, manifest.publishedAt,
                manifest.files.getValue("tag-metadata.json").hash, clips, assignments)
        }

        fun decode(index: String, document: String): PlaybackRevision {
            val header = JSONObject(index)
            val hash = header.getString("revision")
            if (header.getInt("schema_version") != 1 || !hashPattern.matches(hash) ||
                sha256(document.toByteArray(Charsets.UTF_8)) != hash) {
                throw IOException("The playback revision hash does not match.")
            }
            val publishedAt = Instant.parse(header.getString("published_at"))
            val body = JSONObject(document)
            require(body.optString("profile", "manta") == "manta") { "Choose the Manta playback package." }
            val assignmentHash = body.getString("assignments_sha256")
            require(hashPattern.matches(assignmentHash)) { "Invalid assignment hash." }
            val mediaTable = body.getJSONObject("clips")
            val clips = mediaTable.keys().asSequence().associateWith { id ->
                require(clipId.matches(id)) { "Invalid clip ID." }
                val record = mediaTable.getJSONObject(id)
                val cover = record.optJSONObject("artwork")?.let { readAsset(it, artwork) }
                PlaybackClip(record.getString("label"), readAsset(record, media), cover)
            }
            val tags = body.getJSONObject("tags")
            val assignments = tags.keys().asSequence().associateWith { uid ->
                require(uidPattern.matches(uid)) { "Invalid tag UID in playback package." }
                val tag = tags.getJSONObject(uid)
                val id = tag.getString("clip_id")
                require(id.isEmpty() || id in clips) { "A tag references a missing audio file." }
                PlaybackTag(tag.optString("label"), id)
            }
            return PlaybackRevision(hash, publishedAt, assignmentHash, clips, assignments)
        }

        private fun readAsset(record: JSONObject, pattern: Regex): PlaybackAsset {
            val entry = record.getString("entry")
            val digest = record.getString("sha256")
            val size = record.getLong("bytes")
            require(pattern.matches(entry) && hashPattern.matches(digest) &&
                entry.substringAfter('/').substringBefore('.') == digest && size > 0) {
                "Invalid playback file record."
            }
            return PlaybackAsset(entry, digest, size)
        }

    }

    fun isCached(directory: File): Boolean = assets.values.all {
        val file = File(directory, it.filename)
        file.isFile && file.length() == it.size
    }
}

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

internal fun ByteArray.hex(): String = buildString(size * 2) {
    val digits = "0123456789abcdef"
    for (byte in this@hex) {
        val value = byte.toInt() and 0xff
        append(digits[value ushr 4])
        append(digits[value and 0x0f])
    }
}
