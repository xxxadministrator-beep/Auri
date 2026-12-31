package com.example.calmbuds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.AncMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Huawei FreeBuds known-protocol client (华为适配).
 *
 * Protocol facts from public open-source implementations (OpenFreebuds / LibreBuds,
 * both GPL — only protocol facts used here, code written from scratch) plus our own
 * on-device verification on FreeBuds Pro 2+ for the battery query:
 * - SPP RFCOMM, standard SPP UUID, 5A frames: 5A | len(BE)=cmd+TLV+1 | 00 | cmd(2B) | TLVs | CRC16/XMODEM(BE)
 * - Battery: read 01/08 TLV1,2,3; reply TLV2=[L,R,Case], TLV3=charging flags; push 01/27
 * - ANC: read 2B/2A TLV1=[level,mode]; write 2B/04 TLV1=[mode,level], level 0xFF = device default
 *   mode 0=off, 1=cancellation, 2=awareness. Verified on FreeBuds Pro 2 by LibreBuds;
 *   Pro 2+ same family, write is always confirmed by read-back.
 * - Wear: read 2B/25 TLV1=left in-ear, TLV2=right in-ear
 * - Device info: read 01/07, TLV7=firmware version string
 */
object HuaweiFreeBudsSpp {

    data class State(
        val connected: Boolean = false,
        val left: Int? = null,
        val right: Int? = null,
        val caseBat: Int? = null,
        val leftCharging: Boolean? = null,
        val rightCharging: Boolean? = null,
        val caseCharging: Boolean? = null,
        val ancMode: AncMode? = null,
        val ancLevel: Int? = null,
        val leftInEar: Boolean? = null,
        val rightInEar: Boolean? = null,
        val firmware: String? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    var onBattery: ((State) -> Unit)? = null
    var onAncChanged: ((AncMode) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var activeAddress: String? = null
    @Volatile private var running = false
    private var job: Job? = null
    private var appContext: Context? = null

    fun isHuaweiBuds(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        if (n.contains("band") || n.contains("watch") || n.contains("手环") || n.contains("手表")) return false
        return n.contains("freebuds") || n.contains("freeclip") ||
            (n.contains("huawei") && n.contains("buds")) ||
            (n.contains("honor") && n.contains("earbuds"))
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context, device: BluetoothDevice) {
        appContext = context.applicationContext
        val addr = runCatching { device.address }.getOrNull() ?: return
        if (running && activeAddress == addr) return
        stop()
        running = true
        activeAddress = addr
        job = scope.launch { loop(device) }
    }

    fun stop() {
        running = false
        activeAddress = null
        job?.cancel()
        job = null
        runCatching { socket?.close() }
        socket = null
        output = null
        _state.value = State()
        cancelBatteryNotification()
    }

    @SuppressLint("MissingPermission")
    private suspend fun loop(device: BluetoothDevice) {
        while (running) {
            try {
                val s = connectAny(device)
                socket = s
                output = s.outputStream
                _state.value = _state.value.copy(connected = true)
                val reader = scope.launch { readLoop(s.inputStream) }
                // Initial queries: battery (verified), ANC state, wear, firmware (narrow request)
                queryAll()
                var ticks = 0
                while (running && s.isConnected) {
                    delay(30_000)
                    ticks++
                    if (!running || !s.isConnected) break
                    writeFrame(buildFrame(0x01, 0x08, listOf(1 to null, 2 to null, 3 to null)))
                    if (ticks % 2 == 0) {
                        writeFrame(buildFrame(0x2B, 0x2A, listOf(1 to null)))
                        writeFrame(buildFrame(0x2B, 0x25, listOf(1 to null, 2 to null)))
                    }
                }
                reader.cancel()
                runCatching { s.close() }
            } catch (_: Throwable) {
                // fall through to retry
            }
            socket = null
            output = null
            if (running) {
                _state.value = _state.value.copy(connected = false)
                delay(15_000)
            }
        }
    }

    private suspend fun queryAll() {
        writeFrame(buildFrame(0x01, 0x08, listOf(1 to null, 2 to null, 3 to null)))
        delay(300)
        writeFrame(buildFrame(0x2B, 0x2A, listOf(1 to null)))
        delay(300)
        writeFrame(buildFrame(0x2B, 0x25, listOf(1 to null, 2 to null)))
        delay(300)
        writeFrame(buildFrame(0x01, 0x07, listOf(7 to null)))
    }

    @SuppressLint("MissingPermission")
    private fun connectAny(device: BluetoothDevice): BluetoothSocket {
        var last: Exception? = null
        try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            return s
        } catch (e: Exception) { last = e }
        for (ch in intArrayOf(1, 4, 5, 2, 3)) {
            try {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = m.invoke(device, ch) as BluetoothSocket
                s.connect()
                return s
            } catch (e: Exception) { last = e }
        }
        try {
            val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            return s
        } catch (e: Exception) { last = e }
        throw last ?: Exception("connect failed")
    }

    private suspend fun writeFrame(frame: ByteArray): Boolean = writeMutex.withLock {
        val out = output ?: return false
        return try {
            out.write(frame)
            out.flush()
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Switch ANC mode via known protocol, then read back 2B/2A to confirm
     * (ack alone is not proof — invalid writes are also acked on some models).
     */
    suspend fun setAncMode(mode: AncMode): Boolean {
        val modeByte = when (mode) {
            AncMode.OFF -> 0
            AncMode.ANC -> 1
            AncMode.TRANSPARENCY -> 2
        }
        if (!writeFrame(buildFrame(0x2B, 0x04, listOf(1 to byteArrayOf(modeByte.toByte(), 0xFF.toByte()))))) {
            return false
        }
        delay(400)
        writeFrame(buildFrame(0x2B, 0x2A, listOf(1 to null)))
        // Wait up to 2.5s for read-back to report the target mode
        repeat(25) {
            if (_state.value.ancMode == mode) return true
            delay(100)
        }
        return _state.value.ancMode == mode
    }

    private fun readLoop(input: InputStream) {
        val buf = ByteArray(1024)
        val acc = ByteArrayOutputStream()
        try {
            while (running) {
                val n = input.read(buf)
                if (n <= 0) break
                acc.write(buf, 0, n)
                val data = acc.toByteArray()
                val consumed = parsePackets(data)
                acc.reset()
                if (consumed < data.size) acc.write(data, consumed, data.size - consumed)
            }
        } catch (_: Throwable) {
            // socket closed / disconnected; loop() will retry
        }
    }

    private fun parsePackets(d: ByteArray): Int {
        var i = 0
        while (i + 6 <= d.size) {
            if ((d[i].toInt() and 0xFF) != 0x5A) { i++; continue }
            val len = ((d[i + 1].toInt() and 0xFF) shl 8) or (d[i + 2].toInt() and 0xFF)
            val total = len + 5
            if (len <= 0 || total > 1024) { i++; continue }
            if (i + total > d.size) break
            val service = d[i + 4].toInt() and 0xFF
            val command = d[i + 5].toInt() and 0xFF
            val tlvs = mutableMapOf<Int, ByteArray>()
            var p = i + 6
            val end = i + total - 2
            while (p + 2 <= end) {
                val type = d[p].toInt() and 0xFF
                val l = d[p + 1].toInt() and 0xFF
                if (p + 2 + l > end) break
                tlvs[type] = d.copyOfRange(p + 2, p + 2 + l)
                p += 2 + l
            }
            handlePacket(service, command, tlvs)
            i += total
        }
        return i
    }

    private fun handlePacket(service: Int, command: Int, tlvs: Map<Int, ByteArray>) {
        when {
            service == 0x01 && (command == 0x08 || command == 0x27) -> {
                val bat = tlvs[2]
                val chg = tlvs[3]
                if (bat != null && bat.size >= 3) {
                    fun v(idx: Int): Int? = (bat[idx].toInt() and 0xFF).takeIf { it in 0..100 }
                    fun c(idx: Int): Boolean? = chg?.getOrNull(idx)?.let { (it.toInt() and 0xFF) != 0 }
                    _state.value = _state.value.copy(
                        left = v(0) ?: _state.value.left,
                        right = v(1) ?: _state.value.right,
                        caseBat = v(2) ?: _state.value.caseBat,
                        leftCharging = c(0) ?: _state.value.leftCharging,
                        rightCharging = c(1) ?: _state.value.rightCharging,
                        caseCharging = c(2) ?: _state.value.caseCharging
                    )
                    onBattery?.invoke(_state.value)
                    postBatteryNotification()
                }
            }
            service == 0x2B && command == 0x2A -> {
                val v = tlvs[1]
                if (v != null && v.size >= 2) {
                    val level = v[0].toInt() and 0xFF
                    val mode = when (v[1].toInt() and 0xFF) {
                        0 -> AncMode.OFF
                        1 -> AncMode.ANC
                        2 -> AncMode.TRANSPARENCY
                        else -> null
                    }
                    if (mode != null) {
                        val changed = _state.value.ancMode != mode
                        _state.value = _state.value.copy(ancMode = mode, ancLevel = level)
                        if (changed) onAncChanged?.invoke(mode)
                    }
                }
            }
            service == 0x2B && command == 0x25 -> {
                val l = tlvs[1]?.firstOrNull()?.let { (it.toInt() and 0xFF) != 0 }
                val r = tlvs[2]?.firstOrNull()?.let { (it.toInt() and 0xFF) != 0 }
                if (l != null || r != null) {
                    _state.value = _state.value.copy(
                        leftInEar = l ?: _state.value.leftInEar,
                        rightInEar = r ?: _state.value.rightInEar
                    )
                }
            }
            service == 0x01 && command == 0x07 -> {
                val fw = tlvs[7]?.let { String(it, Charsets.UTF_8).trim().trim('\u0000') }
                if (!fw.isNullOrBlank()) {
                    _state.value = _state.value.copy(firmware = fw)
                }
            }
            service == 0x2B && command == 0x03 -> {
                // Device-side change hint (pinch switch etc.): re-read authoritative state
                scope.launch {
                    writeFrame(buildFrame(0x2B, 0x2A, listOf(1 to null)))
                    delay(300)
                    writeFrame(buildFrame(0x2B, 0x25, listOf(1 to null, 2 to null)))
                }
            }
        }
    }

    // ---- Notification bar precise battery ----

    private fun postBatteryNotification() {
        val ctx = appContext ?: return
        val s = _state.value
        if (s.left == null && s.right == null && s.caseBat == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "耳机精确电量", NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        fun show(v: Int?, charging: Boolean?): String =
            (v?.let { "$it%" } ?: "--") + if (charging == true) "⚡" else ""
        val text = "左 ${show(s.left, s.leftCharging)} · 右 ${show(s.right, s.rightCharging)} · 盒 ${show(s.caseBat, s.caseCharging)}"
        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("FreeBuds 电量")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notif) }
    }

    private fun cancelBatteryNotification() {
        val ctx = appContext ?: return
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }

    // ---- Frame building / CRC-16/XMODEM ----

    internal fun buildFrame(service: Int, command: Int, tlvs: List<Pair<Int, ByteArray?>>): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(service)
        body.write(command)
        for ((type, value) in tlvs) {
            body.write(type)
            if (value == null) {
                body.write(0)
            } else {
                body.write(value.size)
                body.write(value)
            }
        }
        val payload = body.toByteArray()
        val len = payload.size + 1
        val frame = ByteArrayOutputStream()
        frame.write(0x5A)
        frame.write((len shr 8) and 0xFF)
        frame.write(len and 0xFF)
        frame.write(0x00)
        frame.write(payload)
        val crc = crc16Xmodem(frame.toByteArray())
        frame.write((crc shr 8) and 0xFF)
        frame.write(crc and 0xFF)
        return frame.toByteArray()
    }

    internal fun crc16Xmodem(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private const val CHANNEL_ID = "auri_huawei_battery"
    private const val NOTIFICATION_ID = 1003
}
