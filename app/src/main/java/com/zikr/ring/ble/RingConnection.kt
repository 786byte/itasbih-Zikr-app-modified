package com.zikr.ring.ble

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
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.zikr.ring.ble.Protocol.toHex
import com.zikr.ring.data.RingLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class ConnState(val label: String) {
    Idle("Stopped"),
    NoPermission("Bluetooth permission missing"),
    BluetoothOff("Bluetooth is off"),
    NoDevice("No ring chosen"),
    Connecting("Waiting for ring…"),
    Discovering("Connecting…"),
    Ready("Connected"),
}

data class FoundDevice(val address: String, val name: String?, val rssi: Int, val looksLikeRing: Boolean)

/**
 * One GATT connection to the ring. autoConnect=true lets Android reconnect when the ring comes back in range.
 * GATT operations are serialized (one at a time, waiting for the callback).
 */
@SuppressLint("MissingPermission") // every entry point checks hasPermissions()
class RingConnection(
    private val ctx: Context,
    private val log: RingLog,
    private val scope: CoroutineScope,
) {
    private val manager = ctx.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter

    private val _state = MutableStateFlow(ConnState.Idle)
    val state: StateFlow<ConnState> = _state
    private val _frames = MutableSharedFlow<Frame>(extraBufferCapacity = 256)
    val frames: SharedFlow<Frame> = _frames
    private val _battery = MutableStateFlow<Int?>(null)
    val battery: StateFlow<Int?> = _battery

    /** When false, 0x1D health frames are not written to the log file. */
    @Volatile var logHealthToFile = false

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private val assembler = FrameAssembler()
    private val opLock = Mutex()
    @Volatile private var pending: CompletableDeferred<Int>? = null
    private var address: String? = null
    private var running = false
    private var reconnectJob: Job? = null

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> { log.add("Bluetooth on"); connect() }
                BluetoothAdapter.STATE_OFF -> { log.add("Bluetooth off"); closeGatt(); _state.value = ConnState.BluetoothOff }
            }
        }
    }

    fun hasPermissions(): Boolean {
        val perms = if (Build.VERSION.SDK_INT >= 31)
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        return perms.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    }

    @Synchronized
    fun start(address: String?) {
        val busy = _state.value == ConnState.Connecting || _state.value == ConnState.Discovering || _state.value == ConnState.Ready
        if (running && address == this.address && busy) return
        this.address = address
        if (!running) {
            running = true
            ContextCompat.registerReceiver(
                ctx, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        connect()
    }

    @Synchronized
    fun stop() {
        if (running) runCatching { ctx.unregisterReceiver(btReceiver) }
        running = false
        reconnectJob?.cancel()
        closeGatt()
        _state.value = ConnState.Idle
    }

    @Synchronized
    private fun connect() {
        if (!running) return
        reconnectJob?.cancel()
        closeGatt()
        val a = adapter
        val addr = address
        _state.value = when {
            !hasPermissions() -> ConnState.NoPermission
            a == null || !a.isEnabled -> ConnState.BluetoothOff
            addr == null || !BluetoothAdapter.checkBluetoothAddress(addr) -> ConnState.NoDevice
            else -> {
                log.add("Connecting to $addr")
                gatt = runCatching {
                    a.getRemoteDevice(addr).connectGatt(ctx, true, callback, BluetoothDevice.TRANSPORT_LE)
                }.onFailure { log.add("connectGatt failed: $it") }.getOrNull()
                ConnState.Connecting
            }
        }
    }

    private fun scheduleReconnect(ms: Long) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch { delay(ms); connect() }
    }

    @Synchronized
    private fun closeGatt() {
        pending?.complete(-1); pending = null
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null; writeChar = null; notifyChar = null
        _battery.value = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g != gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log.add("Connected (status $status), requesting MTU")
                _state.value = ConnState.Discovering
                if (!g.requestMtu(247)) g.discoverServices()
                scope.launch { // fallback if onMtuChanged never comes
                    delay(3000)
                    if (_state.value == ConnState.Discovering && writeChar == null) g.discoverServices()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log.add("Disconnected (status $status)")
                closeGatt()
                _state.value = ConnState.Connecting
                scheduleReconnect(if (status == 0) 1000 else 3000)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log.add("MTU $mtu (status $status)")
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (writeChar != null) return // discovery already done
            val service = g.getService(Protocol.SERVICE)
            val w = service?.getCharacteristic(Protocol.WRITE_CHAR)
            val n = service?.getCharacteristic(Protocol.NOTIFY_CHAR)
            if (status != BluetoothGatt.GATT_SUCCESS || w == null || n == null) {
                log.add("Service 0x56FF / 0x33F3 / 0x33F4 not found (status $status). Is this the ring?")
                g.disconnect()
                return
            }
            writeChar = w; notifyChar = n
            scope.launch { setUp(g, n) }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pending?.complete(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            pending?.complete(status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < 33) onRead(c, c.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            onRead(c, value, status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) onNotify(c, c.value ?: ByteArray(0))
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onNotify(c, value)
        }
    }

    private fun onRead(c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (c.uuid == Protocol.BATTERY_LEVEL && status == BluetoothGatt.GATT_SUCCESS && value.isNotEmpty()) {
            _battery.value = value[0].toInt() and 0xFF
        }
        pending?.complete(status)
    }

    private fun onNotify(c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid == Protocol.BATTERY_LEVEL) {
            if (value.isNotEmpty()) _battery.value = value[0].toInt() and 0xFF
            return
        }
        if (c.uuid != Protocol.NOTIFY_CHAR) return
        val isHealth = value.size >= 4 && Protocol.u16(value, 2) == Protocol.Cmd.HEALTH
        log.add("RX ${value.toHex()}", toFile = !isHealth || logHealthToFile)
        assembler.feed(value).forEach { _frames.tryEmit(it) }
    }

    private suspend fun setUp(g: BluetoothGatt, n: BluetoothGattCharacteristic) {
        if (!enableNotify(g, n)) {
            log.add("Could not enable notifications on 0x33F4")
            g.disconnect(); return
        }
        log.add("Notifications on 0x33F4 enabled")
        g.getService(Protocol.BATTERY_SERVICE)?.getCharacteristic(Protocol.BATTERY_LEVEL)?.let { b ->
            op { g.readCharacteristic(b) }
            if (b.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) enableNotify(g, b)
        }
        _state.value = ConnState.Ready
    }

    private suspend fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        if (!g.setCharacteristicNotification(c, true)) return false
        val d = c.getDescriptor(Protocol.CCCD) ?: return false
        val v = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return op {
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS
            else @Suppress("DEPRECATION") run { d.value = v; g.writeDescriptor(d) }
        }
    }

    /** Runs one GATT operation and waits for its callback. */
    private suspend fun op(start: () -> Boolean): Boolean = opLock.withLock {
        val d = CompletableDeferred<Int>()
        pending = d
        val started = runCatching(start).getOrDefault(false)
        val status = if (started) withTimeoutOrNull(4000) { d.await() } else null
        pending = null
        status == BluetoothGatt.GATT_SUCCESS
    }

    /** Sends one framed command to 0x33F3 (write with response). */
    suspend fun send(cmd: Int, payload: ByteArray = ByteArray(0)): Boolean = writeRaw(Protocol.frame(cmd, payload))

    suspend fun writeRaw(bytes: ByteArray): Boolean {
        val g = gatt
        val c = writeChar
        if (g == null || c == null || _state.value != ConnState.Ready) {
            log.add("TX skipped (not connected) ${masked(bytes)}")
            return false
        }
        val ok = op {
            if (Build.VERSION.SDK_INT >= 33)
                g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
            else @Suppress("DEPRECATION") run {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                c.value = bytes
                g.writeCharacteristic(c)
            }
        }
        log.add("TX ${masked(bytes)}${if (ok) "" else "  (write FAILED)"}")
        return ok
    }

    /** The 0x1A payload looks like a bind token: never write it to the log. */
    private fun masked(bytes: ByteArray): String =
        if (bytes.size > 3 && Protocol.u16(bytes, 2) == Protocol.Cmd.BIND) bytes.copyOfRange(0, 10).toHex() + " <token hidden>"
        else bytes.toHex()

    /** Scans for 15 s. Also lists LE devices already connected to the phone. */
    fun scan(): Flow<FoundDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (!hasPermissions() || scanner == null) { close(); return@callbackFlow }
        manager?.getConnectedDevices(BluetoothProfile.GATT)?.forEach {
            trySend(FoundDevice(it.address, it.name, 0, false))
        }
        val ringUuid = ParcelUuid(Protocol.SERVICE)
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                val uuids = r.scanRecord?.serviceUuids.orEmpty()
                trySend(FoundDevice(r.device.address, r.scanRecord?.deviceName ?: r.device.name, r.rssi, ringUuid in uuids))
            }
            override fun onScanFailed(errorCode: Int) { log.add("Scan failed $errorCode"); close() }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(null, settings, cb) }.onFailure { close(it) }
        val timer = launch { delay(15_000); close() }
        awaitClose { timer.cancel(); runCatching { scanner.stopScan(cb) } }
    }
}
