package io.github.esp32home.nfcreader

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipInputStream

internal data class PlaybackAsset(val entry: String, val hash: String, val size: Long) {
    val filename: String get() = entry.substringAfter('/')
}

internal data class PlaybackClip(val label: String, val audio: PlaybackAsset, val artwork: PlaybackAsset?)
internal data class PlaybackTag(val label: String, val clipId: String)

internal class PlaybackRevision private constructor(
    val hash: String,
    val publishedAt: Instant,
    val assignmentHash: String,
    val clips: Map<String, PlaybackClip>,
    private val assignments: Map<String, PlaybackTag>,
    val index: String,
    val document: String,
) {
    fun clip(uid: String): PlaybackClip? = clips[assignments[uid]?.clipId]
    fun tagLabel(uid: String): String? = assignments[uid]?.label?.takeIf { it.isNotBlank() }

    private val assets = clips.values.flatMap { listOfNotNull(it.audio, it.artwork) }.associateBy { it.entry }
    val cachedNames: Set<String> get() = assets.values.mapTo(hashSetOf()) { it.filename }

    companion object {
        private val hashPattern = Regex("[0-9a-f]{64}")
        private val uidPattern = Regex("[0-9A-F]{8}(?:[0-9A-F]{6}){0,2}")
        private val clipId = Regex("[a-z0-9][a-z0-9_-]{0,79}")
        private val media = Regex("media/[0-9a-f]{64}\\.(wav|mp3|ogg|opus|flac|m4a)")
        private val artwork = Regex("artwork/[0-9a-f]{64}\\.(png|jpg|jpeg|webp)")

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
            return PlaybackRevision(hash, publishedAt, assignmentHash, clips, assignments, index, document)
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

        fun read(zip: ZipInputStream): PlaybackRevision {
            val index = readTextEntry(zip, "index.json", 8 * 1024)
            val document = readTextEntry(zip, "revision.json", 4 * 1024 * 1024)
            return decode(index, document)
        }

        private fun readTextEntry(zip: ZipInputStream, name: String, limit: Int): String {
            if (zip.nextEntry?.name != name) throw IOException("Choose the Drive playback.zip package.")
            val bytes = zip.readNBytes(limit + 1)
            if (bytes.size > limit) throw IOException("Playback metadata is too large.")
            zip.closeEntry()
            return bytes.toString(Charsets.UTF_8)
        }
    }

    fun cacheAssets(zip: ZipInputStream, mediaFolder: File) {
        val expected = assets.toMutableMap()
        while (true) {
            val entry = zip.nextEntry ?: break
            val asset = expected.remove(entry.name) ?: throw IOException("Unexpected file in playback package.")
            stageAsset(zip, mediaFolder, asset)
            zip.closeEntry()
        }
        if (expected.isNotEmpty()) throw IOException("The playback package is missing files.")
    }

    private fun stageAsset(input: InputStream, directory: File, asset: PlaybackAsset) {
        val destination = File(directory, asset.filename)
        val temporary = File.createTempFile("clip-", ".pending", directory)
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        try {
            temporary.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    count += read
                    if (count > asset.size) throw IOException("A playback file exceeds its stated size.")
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
            if (count != asset.size || digest.digest().hex() != asset.hash) {
                throw IOException("The playback file hash does not match.")
            }
            java.nio.file.Files.move(temporary.toPath(), destination.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    fun isCached(directory: File): Boolean = assets.values.all {
        val file = File(directory, it.filename)
        file.isFile && file.length() == it.size
    }
}

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

private fun ByteArray.hex(): String = buildString(size * 2) {
    val digits = "0123456789abcdef"
    for (byte in this@hex) {
        val value = byte.toInt() and 0xff
        append(digits[value ushr 4])
        append(digits[value and 0x0f])
    }
}
