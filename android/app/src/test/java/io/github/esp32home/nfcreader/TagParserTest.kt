package io.github.esp32home.nfcreader

import org.junit.Assert.*
import org.junit.Test

class TagParserTest {
    private val arrival = TagEvent("0012ABCD", true)
    private val removal = arrival.copy(present = false)
    private val tag = "@MANTA/1 TAG 0012ABCD"
    private val removed = "@MANTA/1 REMOVED 0012ABCD"

    @Test fun decodesEveryChunkBoundaryAndBothTerminators() {
        val stream = "$tag\r\n$removed\n".toByteArray()
        for (split in 0..stream.size) {
            val parser = TagParser()
            assertEquals(listOf(arrival, removal),
                parser.feed(stream.copyOfRange(0, split)) +
                    parser.feed(stream.copyOfRange(split, stream.size)))
        }
    }

    @Test fun ignoresNoiseAndRecoversAtNextLine() {
        val bad = listOf("boot", "prefix$tag", tag.lowercase(), tag + " ",
            tag.replace("/1", "/2"), tag.dropLast(1), "x".repeat(512) + tag)
        val stream = (bad + removed).joinToString("\n", postfix = "\n")
        assertEquals(listOf(removal), TagParser().feed(stream.toByteArray()))
    }

    @Test fun newConnectionHasNoPartialFrame() {
        assertTrue(TagParser().feed(tag.take(10).toByteArray()).isEmpty())
        assertEquals(listOf(arrival),
            TagParser().feed((tag.drop(10) + "\n" + tag + "\n").toByteArray()))
    }

    @Test fun statusAcceptsFirstRemovalAndDirectSwap() {
        val swapped = TagEvent("FEEDBEEF", true)
        assertTrue(removal.appliesTo(null))
        assertTrue(removal.appliesTo(arrival))
        assertTrue(swapped.appliesTo(arrival))
        assertFalse(removal.appliesTo(swapped))
    }
}
