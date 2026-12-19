package io.github.esp32home.nfcreader

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Instant
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class PlaybackRevisionTest {
    private val catalog = """{"schema_version":1,"clips":{"frog":{
        "label":"Frog","path":"audio/effects/frog.wav","cover_path":"audio/effects/frog.png"}}}""".toByteArray()
    private val tags = """{"schema_version":1,"tags":{"0012ABCD":{"clip_id":"frog","label":"Sticker One"}}}""".toByteArray()
    private val audio = byteArrayOf(1, 2, 3, 4)
    private val artwork = byteArrayOf(5, 6, 7, 8)

    @Test fun reusesVerifiedFilesAndKeepsPreviousFilesAfterFailedDownload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "playback-test-").toFile()
        val files = mapOf("catalog.json" to catalog, "tag-metadata.json" to tags,
            "audio/effects/frog.wav" to audio, "audio/effects/frog.png" to artwork)
        val current = File(directory, "current")
        val staging = File(directory, "staging")
        try {
            for ((path, bytes) in files) {
                val file = File(current, path)
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
            }
            val manifest = manifest(files)
            val parsed = PlaybackManifest.read(manifest.toJson().toString().byteInputStream())
            // Port 1 has no sync service. This staging run must reuse every file.
            parsed.download(LibrarySettings("http://127.0.0.1:1", "test"), current, staging)
            val revision = PlaybackRevision.readFiles(parsed, staging)
            assertEquals("Frog", revision.clip("0012ABCD")?.label)
            assertEquals("Sticker One", revision.tagLabel("0012ABCD"))
            assertNull(revision.clip("00123456"))
            assertArrayEquals(audio, File(staging, "audio/effects/frog.wav").readBytes())
            assertArrayEquals(artwork, File(staging, "audio/effects/frog.png").readBytes())

            val changed = manifest(files + ("audio/effects/frog.wav" to byteArrayOf(9, 9, 9, 9)))
            withOneResponse(audio) { server ->
                assertThrows(IOException::class.java) {
                    changed.download(server, current, File(directory, "failed"))
                }
            }
            assertArrayEquals(audio, File(current, "audio/effects/frog.wav").readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun rejectsTraversalInManifest() {
        val invalid = manifest(mapOf("catalog.json" to catalog, "tag-metadata.json" to tags,
            "audio/../outside.wav" to audio))
        assertThrows(IllegalArgumentException::class.java) {
            PlaybackManifest.read(invalid.toJson().toString().byteInputStream())
        }
    }

    private fun manifest(files: Map<String, ByteArray>): PlaybackManifest = PlaybackManifest(
        "1".repeat(64), Instant.parse("2026-12-06T12:00:00Z"),
        files.mapValues { (path, bytes) -> PlaybackAsset(path, sha256(bytes), bytes.size.toLong()) },
    )

    private fun withOneResponse(payload: ByteArray, test: (LibrarySettings) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 5_000
            val worker = thread(isDaemon = true) {
                listener.accept().use { peer ->
                    peer.soTimeout = 5_000
                    val reader = peer.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    peer.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(payload)
                        flush()
                    }
                }
            }
            test(LibrarySettings("http://127.0.0.1:${listener.localPort}", "test"))
            worker.join(5_000)
        }
    }
}
