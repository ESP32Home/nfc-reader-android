package io.github.esp32home.nfcreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlePresenceTest {
    @Test fun decodesMixedModeAtTheDefaultMtu() {
        val frame = byteArrayOf(
            0x78, 0x56, 0x34, 0x12, 10,
            0, 1, 2, 3, 4, 5, 6, 7, 8, 0xFF.toByte(),
            4, 0, 0x12, 0xAB.toByte(), 0xCD.toByte(),
        )
        assertEquals(
            BlePresence(0x12345678, setOf("000102030405060708FF", "0012ABCD")),
            BlePresence.decode(frame),
        )
        frame[4] = 7
        assertEquals(setOf("00010203040506", "0012ABCD"), BlePresence.decode(frame)?.uids)
        frame[4] = 4
        assertEquals(setOf("00010203", "0012ABCD"), BlePresence.decode(frame)?.uids)
    }

    @Test fun decodesTheIdleSnapshotAndRejectsBadLengths() {
        assertEquals(BlePresence(0, emptySet()), BlePresence.decode(ByteArray(20)))
        assertNull(BlePresence.decode(ByteArray(19)))
        assertNull(BlePresence.decode(ByteArray(20).apply { this[4] = 8 }))
        assertNull(BlePresence.decode(ByteArray(20).apply { this[15] = 7 }))
    }
}
