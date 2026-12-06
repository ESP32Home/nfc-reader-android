package io.github.esp32home.nfcreader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class ReaderState(
    val connection: String = "Looking for reader",
    val current: TagEvent? = null,
    val session: ScanSession = ScanSession(),
    val playbackError: String = "",
    val track: TrackPlayback? = null,
    val running: Boolean = false,
)

internal class ReaderService : Service() {
    companion object {
        const val RECONNECT = "io.github.esp32home.nfcreader.RECONNECT"
        private const val STOP = "io.github.esp32home.nfcreader.STOP"
        private const val CHANNEL = "reader_connection"
        private const val NOTIFICATION_ID = 1
        private val mutableState = MutableStateFlow(ReaderState())
        val state = mutableState.asStateFlow()
    }

    private lateinit var usb: ReaderUsb
    private lateinit var ble: ReaderBle
    private lateinit var sounds: TagSounds
    private lateinit var history: TagHistory
    private var foreground = false
    private var stopping = false
    private var usbConnected = false
    private var usbStatus = "Looking for USB reader"
    private var bleStatus = "Looking for Bluetooth reader"
    private var blePresence: Set<String>? = null
    private var awaitingBleRead = false
    private var held = emptySet<String>()
    private var carriedOverToUsb = emptySet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        history = TagHistory.get(this)
        sounds = TagSounds(this, { track -> mutableState.update { it.copy(track = track) } }) { error ->
            mutableState.update { it.copy(playbackError = error) }
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "NFC reader connection", NotificationManager.IMPORTANCE_LOW)
        )
        usb = ReaderUsb(this, { usbStatus = it; updateStatus() }, ::usbEvent, ::usbConnectionChanged)
        ble = ReaderBle(this, { bleStatus = it; updateStatus() }, ::blePresenceChanged)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        mutableState.update { it.copy(running = true) }
        promote()
        usb.start()
        ble.start()
        if (intent?.action == RECONNECT) {
            usb.retry()
            ble.refresh()
        }
        return START_NOT_STICKY
    }

    private fun promote() {
        if (foreground || !mutableState.value.running ||
            (!usb.hasAccess() && !ReaderBle.hasPermissions(this))) return
        foreground = runCatching {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        }.isSuccess
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ReaderService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("NFC reader active")
            .setContentText(mutableState.value.connection)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop reader", stop).build())
            .build()
    }

    private fun updateStatus() {
        if (stopping) return
        val status = when {
            usbConnected -> "USB connected"
            blePresence != null -> "Bluetooth connected"
            else -> "$usbStatus\n$bleStatus"
        }
        val changed = mutableState.value.connection != status
        mutableState.update { it.copy(connection = status) }
        if (!foreground) promote()
        else if (changed) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun usbConnectionChanged(connected: Boolean) {
        if (stopping || usbConnected == connected) return
        usbConnected = connected
        if (connected) {
            awaitingBleRead = false
            carriedOverToUsb = if (blePresence == null) emptySet() else held
        } else {
            carriedOverToUsb = emptySet()
            // A BLE indication can trail the last USB frame. Read the current
            // state before reconciling so an older snapshot cannot rearm a held tag.
            awaitingBleRead = blePresence != null && ble.readPresence()
            if (!awaitingBleRead) {
                blePresence?.let(::applyPresence) ?: clearDisplay()
            }
        }
        updateStatus()
    }

    private fun usbEvent(event: TagEvent) {
        if (event.present) {
            val duplicate = event.uid in carriedOverToUsb
            carriedOverToUsb = emptySet()
            held = setOf(event.uid)
            if (duplicate) showPresent(event.uid) else publish(event)
        } else {
            carriedOverToUsb -= event.uid
            held -= event.uid
            publish(event)
        }
    }

    private fun blePresenceChanged(presence: Set<String>?, fromRead: Boolean) {
        if (stopping) return
        blePresence = presence
        if (usbConnected) {
            // Rearm a UID carried over from Bluetooth once the reader reports it gone.
            if (presence != null) carriedOverToUsb = carriedOverToUsb intersect presence
        } else if (presence == null) {
            awaitingBleRead = false
            clearDisplay()
        } else if (!awaitingBleRead || fromRead) {
            awaitingBleRead = false
            applyPresence(presence)
        }
        updateStatus()
    }

    private fun applyPresence(presence: Set<String>) {
        val previous = held
        held = presence
        (previous - presence).forEach { publish(TagEvent(it, false)) }
        (presence - previous).forEach { publish(TagEvent(it, true)) }
        if (mutableState.value.current?.present != true) presence.lastOrNull()?.let(::showPresent)
    }

    private fun clearDisplay() {
        // Keep the last observed presence across outages for reconnect deduplication.
        mutableState.update { it.copy(current = null) }
    }

    private fun showPresent(uid: String) {
        mutableState.update { it.copy(current = TagEvent(uid, true)) }
    }

    private fun publish(event: TagEvent) {
        val state = mutableState.value
        if (!event.appliesTo(state.current)) return
        mutableState.value = state.copy(
            current = event,
            session = state.session.update(event),
            playbackError = if (event.present) "" else state.playbackError,
        )
        if (event.present) {
            history.record(event.uid)
            sounds.play(event.uid)
        }
    }

    override fun onDestroy() {
        stopping = true
        usb.stop()
        ble.stop()
        sounds.close()
        mutableState.update { it.copy(connection = "Reader stopped", current = null, running = false,
            track = it.track?.let { track ->
                if (track.phase == TrackPhase.PLAYING) track.copy(phase = TrackPhase.FINISHED)
                else track.takeIf { previous -> previous.phase != TrackPhase.STARTING }
            }) }
        super.onDestroy()
    }
}
