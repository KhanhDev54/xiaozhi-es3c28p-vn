package vn.hudbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.util.ArrayDeque
import java.util.UUID

/**
 * Kết nối tới HUD chạy firmware wazehud-esp32 qua BLE và gửi các dòng HLP/1.
 *
 * Điện thoại là central, HUD là peripheral. Tìm HUD theo UUID dịch vụ
 * 8a7e0001-…; ghi vào characteristic có quyền ghi (trong firmware là 8a7e0002),
 * bật notify ở characteristic còn lại (8a7e0003) để nhận `dev` / `pong`.
 */
@SuppressLint("MissingPermission") // Quyền được kiểm tra ở MainActivity trước khi chạy dịch vụ.
class HudBleClient(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onLine: (String) -> Unit,
) {
    companion object {
        val SERVICE: UUID = UUID.fromString("8a7e0001-4d6e-4c48-9a9d-484c504c0001")
        /** Kênh thống kê chuyến đi của firmware (trip_link.h). */
        private val TRIP: UUID = UUID.fromString("8a7e0012-4d6e-4c48-9a9d-484c504c0001")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val WANT_MTU = 247
        private const val WATCH_MS = 5_000L
        private const val WRITE_TIMEOUT_MS = 8_000L
        private const val SETUP_TIMEOUT_MS = 40_000L
        /** Android lặng lẽ hạ cấp lần quét kéo dài 30 phút, nên phải quét lại trước mốc đó. */
        private const val RESCAN_MS = 10 * 60_000L
        private const val FAST_SCAN_MS = 2 * 60_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var tripChar: BluetoothGattCharacteristic? = null
    /** Kênh của các mảnh đang gửi. */
    private var target: BluetoothGattCharacteristic? = null
    private var pendingTrip: String? = null
    private var mtu = 23
    private var running = false
    private var scanning = false
    private var scanStartedAt = 0L
    private var searchingSince = 0L
    private var connectStartedAt = 0L
    private var writeStartedAt = 0L
    /** Frame trước bị đứt giữa chừng: gửi "\n" để HUD bỏ phần dở. */
    private var needResync = false

    private fun now() = android.os.SystemClock.elapsedRealtime()

    /** Tắt Bluetooth hoặc kẹt lệnh ghi thường không có callback nào, nên phải tự kiểm tra. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            val t = now()
            val btOff = adapter?.isEnabled != true
            if (gatt != null) {
                if (btOff || (writing && t - writeStartedAt > WRITE_TIMEOUT_MS) ||
                    (!ready && t - connectStartedAt > SETUP_TIMEOUT_MS)
                ) dropLink()
            } else if (scanning && (btOff || t - scanStartedAt > RESCAN_MS ||
                    (scanStartedAt - searchingSince < FAST_SCAN_MS && t - searchingSince > FAST_SCAN_MS))
            ) {
                stopScan()
                startScan()
            }
            main.postDelayed(this, WATCH_MS)
        }
    }

    private fun dropLink() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        resetLink()
        onStatus("Mất kết nối HUD, đang tìm lại…")
        retryLater(2000)
    }

    @Volatile var ready = false
        private set

    // Hàng đợi ghi: mảnh của frame đang gửi, và frame state mới nhất đang chờ.
    private val chunks = ArrayDeque<ByteArray>()
    private var writing = false
    private var pendingState: String? = null
    private val pendingOther = ArrayDeque<String>()
    /** Giao dịch cấu hình, hình mũi tên: mất một dòng là hỏng cả lượt nên không bị giới hạn như [pendingOther]. */
    private val pendingInOrder = ArrayDeque<String>()

    fun start() {
        if (running) return
        running = true
        searchingSince = now()
        startScan()
        main.postDelayed(watchdog, WATCH_MS)
    }

    fun stop() {
        running = false
        stopScan()
        main.removeCallbacksAndMessages(null)
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        resetLink()
        onStatus("Đã dừng")
    }

    /** Gửi trạng thái dẫn đường. Nếu đang bận, chỉ giữ lại trạng thái mới nhất. */
    fun sendState(line: String) = main.post {
        if (!ready) return@post
        pendingState = line
        pump()
    }

    fun sendOther(line: String) = main.post {
        if (!ready) return@post
        if (pendingOther.size >= 4) pendingOther.pollFirst()
        pendingOther.addLast(line)
        pump()
    }

    fun sendInOrder(lines: List<String>) = main.post {
        if (!ready) return@post
        pendingInOrder.addAll(lines)
        pump()
    }

    fun sendTrip(line: String) = main.post {
        if (!ready || tripChar == null) return@post
        pendingTrip = line
        pump()
    }

    // ---------- Quét ----------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                if (!scanning) return@post
                stopScan()
                connect(result.device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            main.post {
                scanning = false
                onStatus("Quét BLE lỗi ($errorCode), thử lại sau 5 giây")
                retryLater(5000)
            }
        }
    }

    private fun startScan() {
        if (!running) return
        if (adapter == null || !adapter.isEnabled) {
            onStatus("Bluetooth đang tắt")
            retryLater(3000)
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run { retryLater(3000); return }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(
            // Tìm nhanh 2 phút đầu, sau đó quét thưa hơn cho đỡ tốn pin.
            if (now() - searchingSince < FAST_SCAN_MS) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED,
        ).build()
        try {
            scanner.startScan(listOf(filter), settings, scanCallback)
        } catch (e: Exception) {
            onStatus("Không quét được BLE (${e.javaClass.simpleName}); kiểm tra quyền Bluetooth")
            retryLater(10_000)
            return
        }
        scanning = true
        scanStartedAt = now()
        onStatus("Đang tìm HUD…")
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private fun retryLater(ms: Long) {
        if (!running) return
        main.postDelayed({ if (running && gatt == null && !scanning) startScan() }, ms)
    }

    // ---------- Kết nối ----------

    private fun connect(device: BluetoothDevice) {
        connectStartedAt = now()
        gatt = try {
            onStatus("Đang kết nối ${device.name ?: device.address}…")
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            null
        }
        if (gatt == null) retryLater(5000)
    }

    private fun resetLink() {
        ready = false
        searchingSince = now()
        needResync = false
        rxBuffer.setLength(0)
        writeChar = null
        tripChar = null
        target = null
        pendingTrip = null
        writing = false
        chunks.clear()
        pendingState = null
        pendingOther.clear()
        pendingInOrder.clear()
        mtu = 23
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = post {
            if (g !== gatt) { // callback muộn của kết nối cũ
                if (newState == BluetoothProfile.STATE_DISCONNECTED) g.close()
                return@post
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onStatus("Đã kết nối, đang thiết lập…")
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                if (!g.requestMtu(WANT_MTU)) g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                g.close()
                gatt = null
                resetLink()
                onStatus("Mất kết nối HUD, đang tìm lại…")
                retryLater(2000)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) = post {
            if (g !== gatt) return@post
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = post {
            if (g !== gatt) return@post
            val svc = g.getService(SERVICE)
            if (svc == null) {
                onStatus("Thiết bị không có dịch vụ HLP")
                g.disconnect()
                return@post
            }
            val writable = BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
            writeChar = svc.characteristics.firstOrNull { it.properties and writable != 0 }
            val notifyChar = svc.characteristics.firstOrNull {
                it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
            }
            tripChar = g.services.firstNotNullOfOrNull { it.getCharacteristic(TRIP) }
            if (writeChar == null) {
                onStatus("Không tìm thấy kênh ghi của HUD")
                g.disconnect()
                return@post
            }
            if (notifyChar != null && enableNotify(g, notifyChar)) {
                // Chờ onDescriptorWrite rồi mới coi là sẵn sàng.
            } else {
                markReady()
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = post {
            if (g !== gatt) return@post
            markReady()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = post {
            if (g !== gatt) return@post
            writing = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                chunks.clear()
                if (c.uuid != TRIP) needResync = true
            }
            pump()
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val v = c.value ?: return
            received(v)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            received(value)
        }
    }

    private fun post(block: () -> Unit) { main.post(block) }

    private val rxBuffer = StringBuilder()
    private fun received(bytes: ByteArray) = post {
        rxBuffer.append(String(bytes, Charsets.UTF_8))
        while (true) {
            val i = rxBuffer.indexOf("\n")
            if (i < 0) break
            val line = rxBuffer.substring(0, i).trim()
            rxBuffer.delete(0, i + 1)
            if (line.isNotEmpty()) onLine(line)
        }
        if (rxBuffer.length > 2048) rxBuffer.setLength(0)
    }

    private fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return false
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            d.value = value
            @Suppress("DEPRECATION")
            g.writeDescriptor(d)
        }
    }

    private fun markReady() {
        if (ready) return
        ready = true
        onStatus("Đã kết nối HUD (MTU $mtu)")
    }

    // ---------- Ghi ----------

    private fun pump() {
        val g = gatt ?: return
        if (writing) return
        if (chunks.isEmpty()) {
            val next = pendingOther.pollFirst() ?: pendingInOrder.pollFirst() ?: pendingState?.also { pendingState = null }
            val bytes = if (next != null) {
                target = writeChar
                ((if (needResync) "\n" else "") + next).toByteArray(Charsets.UTF_8).also { needResync = false }
            } else {
                val t = pendingTrip ?: return
                pendingTrip = null
                target = tripChar
                byteArrayOf(2) + t.toByteArray(Charsets.UTF_8) // 0x02 = mảnh đầu
            }
            val size = (mtu - 3).coerceAtLeast(20)
            var i = 0
            while (i < bytes.size) {
                chunks.addLast(bytes.copyOfRange(i, minOf(bytes.size, i + size)))
                i += size
            }
        }
        val c = target ?: return
        val chunk = chunks.pollFirst() ?: return
        writing = true
        writeStartedAt = now()
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, chunk, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = type
            @Suppress("DEPRECATION")
            c.value = chunk
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) {
            writing = false
            chunks.clear()
            if (c.uuid != TRIP) needResync = true
            main.postDelayed({ pump() }, 50)
        }
    }
}
