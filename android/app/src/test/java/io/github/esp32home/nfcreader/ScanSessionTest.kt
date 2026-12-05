package io.github.esp32home.nfcreader

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanSessionTest {
    @Test
    fun countsRetapsAndKeepsLastArrivalAfterRemoval() {
        val longTag = TagEvent("00010203040506", true)
        val shortTag = TagEvent("0012ABCD", true)
        val session = ScanSession()
            .update(longTag)
            .update(longTag.copy(present = false))
            .update(longTag)
            .update(shortTag)
            .update(shortTag.copy(present = false))
        assertEquals(3, session.arrivals)
        assertEquals(setOf(longTag.uid, shortTag.uid), session.uids)
        assertEquals(shortTag.uid, session.lastArrival)
    }
}
