package io.github.esp32home.nfcreader

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.util.UUID

@SuppressLint("MissingPermission") // Entry points check grants. A revoked grant can also end a session.
internal class ReaderBle(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onPresence: (Set<String>?, Boolean) -> Unit,
) {
    companion object {
        private val serviceId = UUID.fromString("9a7ec300-1d3f-4d19-8b31-d2d3117acf60")
        private val presenceId = UUID.fromString("9a7ec301-1d3f-4d19-8b31-d2d3117acf60")
        private val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val permissions = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        fun hasPermissions(context: Context) =
            permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private val main = Handler(Looper.getMainLooper())
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var scan: ScanCallback? = null
    private var connection: BluetoothGatt? = null
    private var latest: BlePresence? = null
    private var presenceCharacteristic: BluetoothGattCharacteristic? = null
    private var readPending = false
    private var initialReadComplete = false
    private var started = false
    private val retry = Runnable { startScan() }
    private val timeout = Runnable { reconnect() }

    private val radio = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> refresh()
                BluetoothAdapter.STATE_OFF -> {
                    closeLink()
                    onStatus("Bluetooth is off")
                }
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        context.registerReceiver(radio, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            Context.RECEIVER_EXPORTED)
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        context.unregisterReceiver(radio)
        closeLink()
    }

    fun refresh() {
        if (!started) return
        if (!hasPermissions(context)) {
            closeLink()
            onStatus("Enable Bluetooth to use a wireless reader")
            return
        }
        main.removeCallbacks(retry)
        startScan()
    }

    private fun startScan() {
        if (!started || scan != null || connection != null || !hasPermissions(context)) return
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            onStatus(if (adapter == null) "Bluetooth LE unavailable" else "Turn on Bluetooth")
            return
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                main.post {
                    if (scan !== this) return@post
                    stopScan()
                    connect(result.device)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                main.post { if (scan === this) reconnect() }
            }
        }
        scan = callback
        onStatus("Looking for Manta over Bluetooth")
        try {
            scanner.startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceId)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(), callback)
        } catch (_: RuntimeException) {
            reconnect()
        }
    }

    private fun stopScan() {
        val callback = scan ?: return
        scan = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
    }

    // This overload dispatches GATT callbacks on the main looper on the API 34 handset.
    @Suppress("DEPRECATION")
    private fun connect(device: BluetoothDevice) {
        onStatus("Connecting over Bluetooth")
        connection = runCatching {
            device.connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, main)
        }.getOrNull()
        if (connection == null) reconnect() else main.postDelayed(timeout, 15_000)
    }

    private val callbacks = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== connection) return
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                reconnect()
            } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (runCatching { gatt.discoverServices() }.getOrDefault(false).not()) reconnect()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== connection) return
            val characteristic = gatt.getService(serviceId)?.getCharacteristic(presenceId)
            val descriptor = characteristic?.getDescriptor(cccdId)
            val subscribed = runCatching {
                status == BluetoothGatt.GATT_SUCCESS && characteristic != null && descriptor != null &&
                    gatt.setCharacteristicNotification(characteristic, true) &&
                    gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) ==
                        BluetoothStatusCodes.SUCCESS
            }.getOrDefault(false)
            if (!subscribed) reconnect()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== connection || descriptor.uuid != cccdId) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                reconnect()
                return
            }
            presenceCharacteristic = descriptor.characteristic
            if (!readPresence()) reconnect()
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
                                          value: ByteArray, status: Int) {
            if (gatt !== connection || characteristic.uuid != presenceId) return
            readPending = false
            if (status != BluetoothGatt.GATT_SUCCESS || !accept(value, fromRead = true)) {
                reconnect()
                return
            }
            main.removeCallbacks(timeout)
            onStatus("Bluetooth connected")
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
                                             value: ByteArray) {
            if (gatt === connection && characteristic.uuid == presenceId && !accept(value, fromRead = false)) reconnect()
        }
    }

    fun readPresence(): Boolean {
        if (readPending) return true
        val gatt = connection ?: return false
        val characteristic = presenceCharacteristic ?: return false
        readPending = runCatching { gatt.readCharacteristic(characteristic) }.getOrDefault(false)
        if (readPending) {
            main.removeCallbacks(timeout)
            main.postDelayed(timeout, 8_000)
        }
        return readPending
    }

    private fun accept(value: ByteArray, fromRead: Boolean): Boolean {
        val next = BlePresence.decode(value) ?: return false
        val previous = latest
        val newest = if (previous == null || next.revision - previous.revision > 0) next else previous
        latest = newest
        if (fromRead) initialReadComplete = true
        if (fromRead || (initialReadComplete && newest !== previous)) onPresence(newest.uids, fromRead)
        return true
    }

    private fun reconnect() {
        closeLink()
        if (started) {
            onStatus("Waiting for Bluetooth reader")
            main.postDelayed(retry, 5_000)
        }
    }

    private fun closeLink() {
        main.removeCallbacks(retry)
        main.removeCallbacks(timeout)
        stopScan()
        val gatt = connection
        connection = null
        presenceCharacteristic = null
        readPending = false
        initialReadComplete = false
        runCatching { gatt?.close() }
        if (latest != null) {
            latest = null
            onPresence(null, false)
        }
    }
}
