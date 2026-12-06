package io.github.esp32home.nfcreader

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ReaderUsb(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onEvent: (TagEvent) -> Unit,
    private val onConnectionChanged: (Boolean) -> Unit
) {
    private companion object {
        // Serialize close/open even across Activity recreation. Each read has a bounded timeout.
        val worker = Executors.newSingleThreadExecutor()
        const val VENDOR_ID = 0x303A
        const val PRODUCT_ID = 0x1001
    }

    private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private val permissionAction = context.packageName + ".USB_PERMISSION." + UUID.randomUUID()
    private var started = false
    private val retryOpen = Runnable { retry() }
    private var deviceId: Int? = null
    private var session: AtomicBoolean? = null
    private var waitingForPermission = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    if (!waitingForPermission || intent.getIntExtra("readerId", -1) != deviceId) return
                    waitingForPermission = false
                    val device = usb.deviceList.values.find { it.deviceId == deviceId }
                    when {
                        device == null -> retry()
                        usb.hasPermission(device) -> connect(device)
                        else -> onStatus("USB permission denied. Tap Reconnect to allow access.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device?.deviceId == deviceId) {
                        reset()
                        retry()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> retry()
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter(permissionAction).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        retry()
    }

    fun stop() {
        if (!started) return
        started = false
        main.removeCallbacks(retryOpen)
        context.unregisterReceiver(receiver)
        reset()
    }

    private fun reset() {
        session?.set(false)
        session = null
        waitingForPermission = false
        deviceId = null
        onConnectionChanged(false)
    }

    private fun readers() =
        usb.deviceList.values.filter { it.vendorId == VENDOR_ID && it.productId == PRODUCT_ID }

    fun hasAccess(): Boolean = readers().any(usb::hasPermission)

    fun retry() {
        if (!started) return
        val readers = readers()
        val device = readers.find { it.deviceId == deviceId } ?: readers.firstOrNull()
        if (device == null) {
            if (deviceId != null) reset()
            onStatus("Connect the reader with a USB data cable.")
            return
        }
        if (device.deviceId != deviceId) {
            reset()
            deviceId = device.deviceId
        }
        if (session != null) return
        if (usb.hasPermission(device)) {
            waitingForPermission = false
            connect(device)
        } else if (!waitingForPermission) {
            waitingForPermission = true
            onStatus("Waiting for USB permission")
            // The immutable intent carries the requested ID. Read the actual grant from UsbManager.
            val intent = Intent(permissionAction).setPackage(context.packageName)
                .putExtra("readerId", device.deviceId)
            val result = PendingIntent.getBroadcast(context, device.deviceId, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            try {
                usb.requestPermission(device, result)
            } catch (e: RuntimeException) {
                waitingForPermission = false
                onStatus("USB permission request failed. Tap Reconnect.")
            }
        }
    }

    private fun connect(device: UsbDevice) {
        if (session != null) return
        val active = AtomicBoolean(true)
        session = active
        onStatus("Opening reader")
        worker.execute {
            if (!active.get()) return@execute
            try {
                readEvents(device, active)
            } catch (e: Exception) {
                main.post {
                    if (session === active) {
                        reset()
                        onStatus("USB connection failed. Retrying.")
                        if (hasAccess()) main.postDelayed(retryOpen, 2_000)
                    }
                }
            }
        }
    }

    private fun readEvents(device: UsbDevice, active: AtomicBoolean) {
        val port = CdcAcmSerialDriver(device).ports.firstOrNull()
            ?: throw IOException("No CDC-ACM port found.")
        val connection = usb.openDevice(device) ?: throw IOException("The USB device could not be opened.")
        try {
            port.open(connection)
            port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port.setDTR(true)
            main.post {
                if (session === active) {
                    onConnectionChanged(true)
                    onStatus("USB connected")
                }
            }
            val parser = TagParser()
            val buffer = ByteArray(1024)
            while (active.get()) {
                val count = port.read(buffer, 250)
                if (count > 0) {
                    val events = parser.feed(buffer.copyOf(count))
                    if (events.isNotEmpty()) main.post {
                        if (session === active) events.forEach(onEvent)
                    }
                }
            }
        } finally {
            // A failed open can leave a connection that the port did not take ownership of.
            try {
                if (port.isOpen) port.close()
            } finally {
                connection.close()
            }
        }
    }
}
