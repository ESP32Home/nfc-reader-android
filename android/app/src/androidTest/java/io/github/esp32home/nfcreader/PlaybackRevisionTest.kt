package io.github.esp32home.nfcreader

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class PlaybackRevisionTest {
    @Test fun validatesTheRevisionAndAudioBeforeUsingTheAssignment() {
        val audio = byteArrayOf(1, 2, 3, 4)
        val digest = sha256(audio)
        val name = "media/$digest.wav"
        val artwork = byteArrayOf(5, 6, 7, 8)
        val artworkHash = sha256(artwork)
        val artworkName = "artwork/$artworkHash.png"
        val body = """{"assignments_sha256":"$digest","clips":{"frog":{"artwork":{"bytes":4,"entry":"$artworkName","sha256":"$artworkHash"},"bytes":4,"entry":"$name","label":"Frog","sha256":"$digest"}},"tags":{"0012ABCD":{"clip_id":"frog","label":"Sticker One"},"00123456":{"clip_id":""}}}"""
        val hash = sha256(body.toByteArray())
        val header = """{"schema_version":1,"revision":"$hash","published_at":"2026-12-06T12:00:00Z"}"""
        fun archive(audioBytes: ByteArray, artworkBytes: ByteArray = artwork) = ZipInputStream(ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                for ((path, bytes) in listOf("index.json" to header.toByteArray(),
                    "revision.json" to body.toByteArray(), name to audioBytes, artworkName to artworkBytes)) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }.toByteArray().inputStream())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "playback-test-").toFile()
        try {
            archive(audio).use { zip ->
                val revision = PlaybackRevision.read(zip)
                assertEquals(hash, revision.hash)
                assertEquals("Frog", revision.clip("0012ABCD")?.label)
                assertEquals("Sticker One", revision.tagLabel("0012ABCD"))
                assertNull(revision.clip("00123456"))
                revision.cacheAssets(zip, directory)
                assertArrayEquals(audio, File(directory, "$digest.wav").readBytes())
            }
            assertArrayEquals(artwork, File(directory, "$artworkHash.png").readBytes())
            archive(audio, byteArrayOf(4, 3, 2, 1)).use { zip ->
                val revision = PlaybackRevision.read(zip)
                assertThrows(IOException::class.java) { revision.cacheAssets(zip, directory) }
                assertArrayEquals(artwork, File(directory, "$artworkHash.png").readBytes())
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
