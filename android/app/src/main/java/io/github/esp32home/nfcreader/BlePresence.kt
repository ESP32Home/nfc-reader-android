package io.github.esp32home.nfcreader

internal data class BlePresence(val revision: Int, val uids: Set<String>) {
    companion object {
        fun decode(bytes: ByteArray): BlePresence? {
            if (bytes.size != 20) return null
            val typeALength = bytes[4].toInt()
            val jewelLength = bytes[15].toInt()
            if (typeALength !in setOf(0, 4, 7, 10) || jewelLength !in setOf(0, 4)) return null
            val revision = (0..3).fold(0) { number, index ->
                number or ((bytes[index].toInt() and 0xff) shl (8 * index))
            }
            return BlePresence(revision, buildSet {
                if (typeALength > 0) add(bytes.hexUid(5, typeALength))
                if (jewelLength > 0) add(bytes.hexUid(16, jewelLength))
            })
        }

        private fun ByteArray.hexUid(offset: Int, length: Int): String = buildString(length * 2) {
            val digits = "0123456789ABCDEF"
            for (index in offset until offset + length) {
                val value = this@hexUid[index].toInt() and 0xff
                append(digits[value ushr 4])
                append(digits[value and 0x0f])
            }
        }
    }
}
