package io.github.esp32home.nfcreader

data class TagEvent(val uid: String, val present: Boolean) {
    fun appliesTo(current: TagEvent?): Boolean =
        present || current?.present != true || current.uid == uid
}

/** One parser per open USB connection. Oversized lines are discarded through LF. */
class TagParser {
    private val line = StringBuilder(64)
    private var overflow = false

    fun feed(bytes: ByteArray): List<TagEvent> = buildList {
        for (byte in bytes) {
            when {
                byte == 10.toByte() -> {
                    if (!overflow) {
                        val match = frame.matchEntire(line.toString().removeSuffix("\r"))
                        if (match != null) {
                            add(TagEvent(match.groupValues[2], match.groupValues[1] == "TAG"))
                        }
                    }
                    line.clear()
                    overflow = false
                }
                line.length == 64 -> overflow = true
                else -> line.append((byte.toInt() and 0xff).toChar())
            }
        }
    }

    private companion object {
        val frame = Regex("@MANTA/1 (TAG|REMOVED) ([0-9A-F]{8}(?:[0-9A-F]{6}){0,2})")
    }
}
