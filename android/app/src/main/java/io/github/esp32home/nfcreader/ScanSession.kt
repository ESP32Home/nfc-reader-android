package io.github.esp32home.nfcreader

internal data class ScanSession(
    val arrivals: Int = 0,
    val uids: Set<String> = emptySet(),
    val lastArrival: String? = null,
) {
    fun update(event: TagEvent): ScanSession = if (event.present) {
        ScanSession(arrivals + 1, uids + event.uid, event.uid)
    } else {
        this
    }
}
