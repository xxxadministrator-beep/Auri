package com.example.calmbuds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.AncMode
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * OPPO / OnePlus / realme (HeyMelody / 欢律) OPOv1 RFCOMM protocol client.
 *
 * Implements only documented public OPOv1 wire framing (reference: QuickBuds docs/OPPO-PROTOCOL.md):
 * - Primary SDP UUID: 0000079A-D102-11E1-9B23-00025B00A5A5 (OPPO Enco X2 = 063C10, etc.)
 * - Legacy SDP UUID:  00001107-D102-11E1-9B23-00025B00A5A5 (Buds Z2, Nord Buds 2, Enco Buds2 Pro, etc.)
 * - Read-only fallback: Fast Pair Message Stream (df21fe2c-2515-4fdb-8886-f12c4d67927c) for battery
 *   only when 079A is held exclusively by system Wireless Earphones / HeyMelody app.
 *
 * Wire frame (whole message):
 *   AA | LEB128(len) | 00 | 00 | cmdLE(2B) | seq(1B) | payLenLE(2B) | payload
 *   where len = 2 + 5 + payload.size
 */
object OppoHeyMelodySpp {

    private const val TAG = "OppoHeyMelodySpp"

    val UUID_OPPO_PRIMARY: UUID = UUID.fromString("0000079A-D102-11E1-9B23-00025B00A5A5")
    val UUID_OPPO_LEGACY: UUID = UUID.fromString("00001107-D102-11E1-9B23-00025B00A5A5")
    val UUID_FAST_PAIR_STREAM: UUID = UUID.fromString("df21fe2c-2515-4fdb-8886-f12c4d67927c")

    enum class AncSwitchResult {
        SUCCESS,
        NEED_IN_EAR,
        CHANNEL_OCCUPIED,
        FAILED
    }

    private enum class AncProfile {
        /** Enco X2 (063C10), X3/X3i/X3s/X4, Air3/4/5 Pro, Free3/4, OnePlus Buds 3/4/Pro 2/3/4, Nord Buds 2/3/4 Pro */
        STANDARD,
        /** Enco Air2 Pro (063810), Enco Free2/2i (064010), Enco W51 */
        LEGACY_NC0,
        /** 1st-gen Enco X (061410), OnePlus Buds Z2 (061014), OnePlus Buds Pro (060C14) */
        ENCO_X1,
        /** realme Buds series (Off=0x01, Transparency=0x02, ANC=0x08) */
        REALME
    }

    data class State(
        val connected: Boolean = false,
        val channelOccupied: Boolean = false,
        val productId: String? = null,
        val left: Int? = null,
        val right: Int? = null,
        val caseBat: Int? = null,
        val leftCharging: Boolean? = null,
        val rightCharging: Boolean? = null,
        val caseCharging: Boolean? = null,
        val ancMode: AncMode? = null,
        val leftInEar: Boolean? = null,
        val rightInEar: Boolean? = null,
        val lidOpen: Boolean? = null,
        val firmware: String? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    var onBattery: ((State) -> Unit)? = null
    var onAncChanged: ((AncMode) -> Unit)? = null
    var onLidOpened: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val seqCounter = AtomicInteger(1)

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var activeAddress: String? = null
    @Volatile private var activeDeviceName: String = ""
    @Volatile private var activeDevice: BluetoothDevice? = null
    @Volatile private var running = false
    @Volatile private var gotHandshake = false
    @Volatile private var gotOfferedCodes = false
    @Volatile private var lastOfferedCodes: List<Int> = emptyList()
    @Volatile private var pendingAncAck: CompletableDeferred<Int>? = null
    @Volatile private var appContext: Context? = null
    private var job: Job? = null

    fun normalizeName(name: String?): String {
        if (name.isNullOrBlank()) return ""
        return name.lowercase()
            .replace('×', 'x')
            .replace('✕', 'x')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isOppoFamilyDevice(name: String?, uuids: List<UUID> = emptyList()): Boolean {
        if (uuids.contains(UUID_OPPO_PRIMARY)) return true
        val n = normalizeName(name)
        if (n.isEmpty()) return false
        if ("band" in n || "watch" in n || "手环" in n || "手表" in n) return false
        return "oppo enco" in n ||
            "enco x" in n ||
            "enco free" in n ||
            "enco air" in n ||
            "enco r" in n ||
            "enco w" in n ||
            "enco buds" in n ||
            "enco clip" in n ||
            "enco m3" in n ||
            "oneplus buds" in n ||
            "nord buds" in n ||
            "bullets wireless" in n ||
            "realme buds" in n
    }

    fun isOppoFamilyAncCandidate(name: String?, uuids: List<UUID> = emptyList()): Boolean {
        val n = normalizeName(name)
        if ("band" in n || "watch" in n || "手环" in n || "手表" in n) return false

        val isKnownNonAncModel =
            ("enco buds" in n && "pro" !in n) ||
                ("enco air2" in n && "pro" !in n) ||
                ("enco air3" in n && "pro" !in n) ||
                ("enco air" in n && ("lite" in n || "play" in n)) ||
                "enco w11" in n ||
                ("enco w31" in n) ||
                "enco clip" in n ||
                "nord buds 2r" in n ||
                "nord buds 3r" in n

        if (uuids.contains(UUID_OPPO_PRIMARY) && !isKnownNonAncModel) {
            return true
        }
        if (n.isEmpty() || isKnownNonAncModel) return false

        return when {
            // OPPO Enco flagship / ANC lines (note: normalizeName turns "Enco×2" -> "enco x2")
            "enco x" in n -> true
            "enco free" in n -> true
            "enco air2 pro" in n || "enco air3 pro" in n || "enco air4" in n || "enco air5" in n -> true
            "enco w51" in n -> true
            "enco r pro" in n || "enco r3 pro" in n -> true
            "enco buds2 pro" in n || "enco buds3 pro" in n -> true
            // OnePlus Buds lines
            "oneplus buds" in n && (
                "pro" in n || "buds 3" in n || "buds 4" in n || "z2" in n
                ) -> true
            "nord buds 2" in n || "nord buds 3" in n || "nord buds 4" in n -> true
            "bullets wireless z2 anc" in n -> true
            // realme Buds ANC lines
            "realme buds" in n && (
                "air" in n || "pro" in n || "t300" in n || "t310" in n ||
                    "t500" in n || "anc" in n || "wireless 3" in n || "wireless 5" in n
                ) -> true
            else -> false
        }
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context, device: BluetoothDevice) {
        appContext = context.applicationContext
        val addr = runCatching { device.address }.getOrNull() ?: return
        if (running && activeAddress == addr) {
            // Refresh battery quietly if already connected
            if (socket?.isConnected == true) {
                scope.launch { writeCommand(CMD_GET_BATTERY, ByteArray(0)) }
            }
            return
        }
        stop()
        running = true
        activeAddress = addr
        activeDevice = device
        activeDeviceName = runCatching { device.name.orEmpty() }.getOrDefault("")
        job = scope.launch { loop(device) }
    }

    fun stop() {
        running = false
        activeAddress = null
        activeDevice = null
        activeDeviceName = ""
        gotHandshake = false
        gotOfferedCodes = false
        lastOfferedCodes = emptyList()
        pendingAncAck?.cancel()
        pendingAncAck = null
        job?.cancel()
        job = null
        runCatching { socket?.close() }
        socket = null
        output = null
        _state.value = State()
    }

    @SuppressLint("MissingPermission")
    private suspend fun loop(device: BluetoothDevice) {
        while (running) {
            val s = connectOppoSocket(device)
            if (s == null) {
                _state.value = _state.value.copy(connected = false, channelOccupied = true)
                // Read-only Fast Pair Message Stream fallback for battery when 079A is held by another app
                if (running) {
                    tryReadFastPairBatteryFallback(device)
                }
                if (running) {
                    delay(20_000L)
                }
                continue
            }

            socket = s
            output = s.outputStream
            gotHandshake = false
            gotOfferedCodes = false
            lastOfferedCodes = emptyList()
            _state.value = _state.value.copy(connected = true, channelOccupied = false)

            val reader = scope.launch { readLoop(s.inputStream) }
            try {
                runInitSequence()
                while (running && s.isConnected) {
                    delay(90_000L)
                    if (!running || !s.isConnected) break
                    writeCommand(CMD_GET_BATTERY, ByteArray(0))
                }
            } catch (_: Throwable) {
                // fall through to close + retry
            } finally {
                reader.cancel()
                runCatching { s.close() }
                socket = null
                output = null
            }

            if (running) {
                _state.value = _state.value.copy(connected = false)
                delay(20_000L)
            }
        }
    }

    private suspend fun runInitSequence() {
        delay(300L)
        // Step 1: Handshake (0x0100) with gentle retries if buds are still booting
        repeat(3) { attempt ->
            if (!running || gotHandshake) return@repeat
            writeCommand(CMD_HANDSHAKE, ByteArray(0))
            if (attempt == 0) {
                delay(200L)
                writeCommand(CMD_GET_PRODUCT_ID, ByteArray(0))
                delay(200L)
                writeCommand(CMD_GET_OFFERED_EVENTS, ByteArray(0))
            }
            val waitStart = System.currentTimeMillis()
            while (running && !gotHandshake && System.currentTimeMillis() - waitStart < 1_000L) {
                delay(100L)
            }
        }

        // Step 2: Subscribe to battery (0x01), wearing/lid (0x02), ANC (0x03)
        val desired = listOf(EVENT_BATTERY, EVENT_WEARING, EVENT_ANC)
        val toSubscribe = if (gotOfferedCodes && lastOfferedCodes.isNotEmpty()) {
            desired.filter { it in lastOfferedCodes }
        } else {
            desired
        }
        if (toSubscribe.isNotEmpty()) {
            val payload = ByteArray(1 + toSubscribe.size)
            payload[0] = toSubscribe.size.toByte()
            toSubscribe.forEachIndexed { idx, code -> payload[idx + 1] = code.toByte() }
            writeCommand(CMD_SUBSCRIBE, payload)
            delay(200L)
            if (!gotOfferedCodes) {
                // Some older firmware expects per-code 0x0201 instead of 0x0205
                for (code in toSubscribe) {
                    writeCommand(CMD_SUBSCRIBE_LEGACY, byteArrayOf(code.toByte()))
                    delay(120L)
                }
            }
        }

        // Step 3: Authoritative initial reads
        writeCommand(CMD_GET_BATTERY, ByteArray(0))
        delay(200L)
        writeCommand(CMD_GET_WEARING, ByteArray(0))
        delay(200L)
        writeCommand(CMD_GET_ANC, byteArrayOf(0x01, 0x01))
        delay(200L)
        writeCommand(CMD_GET_FIRMWARE, ByteArray(0))
    }

    @SuppressLint("MissingPermission")
    private fun connectOppoSocket(device: BluetoothDevice): BluetoothSocket? {
        if (!hasConnectPermission()) return null
        val cachedUuids = runCatching { device.uuids?.map { it.uuid }.orEmpty() }.getOrDefault(emptyList())
        val hasPrimary = cachedUuids.contains(UUID_OPPO_PRIMARY)
        val hasLegacy = cachedUuids.contains(UUID_OPPO_LEGACY)

        val candidates = buildList {
            add("primary-secure" to { device.createRfcommSocketToServiceRecord(UUID_OPPO_PRIMARY) })
            if (!hasPrimary || hasLegacy) {
                add("legacy-secure" to { device.createRfcommSocketToServiceRecord(UUID_OPPO_LEGACY) })
            }
            add("primary-insecure" to { device.createInsecureRfcommSocketToServiceRecord(UUID_OPPO_PRIMARY) })
            if (!hasPrimary || hasLegacy) {
                add("legacy-insecure" to { device.createInsecureRfcommSocketToServiceRecord(UUID_OPPO_LEGACY) })
            }
            add("ch15-reflection" to {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 15) as BluetoothSocket
            })
        }

        for ((label, factory) in candidates) {
            if (!running) return null
            var candidate: BluetoothSocket? = null
            try {
                candidate = factory()
                candidate.connect()
                Log.i(TAG, "Connected via $label")
                return candidate
            } catch (e: Throwable) {
                runCatching { candidate?.close() }
                Log.d(TAG, "Connect attempt $label failed: ${e.message}")
            }
        }
        return null
    }

    /**
     * Read-only Fast Pair Message Stream fallback: receives unsolicited 0x03 0x03 battery pushes
     * without writing anything to the headset. Safe when another app holds 0x079A exclusively.
     */
    @SuppressLint("MissingPermission")
    private fun tryReadFastPairBatteryFallback(device: BluetoothDevice) {
        if (!hasConnectPermission()) return
        val cachedUuids = runCatching { device.uuids?.map { it.uuid }.orEmpty() }.getOrDefault(emptyList())
        if (cachedUuids.isNotEmpty() && !cachedUuids.contains(UUID_FAST_PAIR_STREAM)) return

        var fpSocket: BluetoothSocket? = null
        try {
            fpSocket = device.createRfcommSocketToServiceRecord(UUID_FAST_PAIR_STREAM)
            fpSocket.connect()
            val input = fpSocket.inputStream
            val acc = ByteArrayOutputStream()
            val buf = ByteArray(256)
            val deadline = System.currentTimeMillis() + 3_000L
            while (running && System.currentTimeMillis() < deadline) {
                if (input.available() <= 0) {
                    Thread.sleep(80L)
                    continue
                }
                val n = input.read(buf)
                if (n <= 0) break
                acc.write(buf, 0, n)
                if (parseFastPairMessages(acc.toByteArray())) break
            }
        } catch (_: Throwable) {
            // Unavailable or held by Play Services — ignore quietly
        } finally {
            runCatching { fpSocket?.close() }
        }
    }

    private fun parseFastPairMessages(data: ByteArray): Boolean {
        var idx = 0
        var gotBattery = false
        while (idx + 4 <= data.size) {
            val group = data[idx].toInt() and 0xFF
            val code = data[idx + 1].toInt() and 0xFF
            val len = ((data[idx + 2].toInt() and 0xFF) shl 8) or (data[idx + 3].toInt() and 0xFF)
            if (idx + 4 + len > data.size) break
            if (group == 0x03 && code == 0x03 && len >= 3) {
                fun decodeFp(rawByte: Int): Pair<Int?, Boolean?> {
                    val v = rawByte and 0x7F
                    if (v == 0x7F || v !in 1..100) return null to null
                    val chg = (rawByte and 0x80) != 0
                    return v to chg
                }
                val (l, lChg) = decodeFp(data[idx + 4].toInt() and 0xFF)
                val (r, rChg) = decodeFp(data[idx + 5].toInt() and 0xFF)
                val (c, cChg) = decodeFp(data[idx + 6].toInt() and 0xFF)
                if (l != null || r != null || c != null) {
                    _state.value = _state.value.copy(
                        left = l ?: _state.value.left,
                        right = r ?: _state.value.right,
                        caseBat = c ?: _state.value.caseBat,
                        leftCharging = lChg ?: _state.value.leftCharging,
                        rightCharging = rChg ?: _state.value.rightCharging,
                        caseCharging = cChg ?: _state.value.caseCharging
                    )
                    onBattery?.invoke(_state.value)
                    gotBattery = true
                }
            }
            idx += 4 + len
        }
        return gotBattery
    }

    /**
     * Switch hardware ANC / Transparency / Off mode, wait for 0x8404 ack, and read back 0x010C.
     */
    suspend fun setAncMode(mode: AncMode): AncSwitchResult {
        if (output == null || socket?.isConnected != true) {
            val dev = activeDevice
            if (dev != null && running) {
                val quickSock = connectOppoSocket(dev)
                if (quickSock != null) {
                    socket = quickSock
                    output = quickSock.outputStream
                    _state.value = _state.value.copy(connected = true, channelOccupied = false)
                    scope.launch { readLoop(quickSock.inputStream) }
                    runInitSequence()
                } else {
                    return AncSwitchResult.CHANNEL_OCCUPIED
                }
            } else {
                return AncSwitchResult.CHANNEL_OCCUPIED
            }
        }

        val profile = resolveAncProfile(_state.value.productId, activeDeviceName)
        val setBit = ancSetBit(profile, mode)
        val ackDeferred = CompletableDeferred<Int>()
        pendingAncAck = ackDeferred

        val sent = writeCommand(CMD_SET_ANC, byteArrayOf(0x01, 0x01, setBit.toByte()))
        if (!sent) {
            pendingAncAck = null
            return AncSwitchResult.CHANNEL_OCCUPIED
        }

        val ackStatus = withTimeoutOrNull(2_000L) { ackDeferred.await() }
        if (pendingAncAck === ackDeferred) pendingAncAck = null

        when (ackStatus) {
            0x0E -> return AncSwitchResult.NEED_IN_EAR
            null -> Unit // Firmware may still push 0x0204 03 without ack; proceed to read-back
            0x00 -> Unit
            else -> return AncSwitchResult.FAILED
        }

        delay(300L)
        writeCommand(CMD_GET_ANC, byteArrayOf(0x01, 0x01))
        repeat(20) {
            if (_state.value.ancMode == mode) return AncSwitchResult.SUCCESS
            delay(100L)
        }
        return if (ackStatus == 0x00) {
            // Device accepted the write (some firmware lags read-back slightly after ack 0x00)
            AncSwitchResult.SUCCESS
        } else {
            AncSwitchResult.FAILED
        }
    }

    private suspend fun writeCommand(cmd: Int, payload: ByteArray): Boolean = writeMutex.withLock {
        val out = output ?: return false
        val seq = seqCounter.getAndIncrement() and 0xFF
        val frame = encodeFrame(cmd, seq, payload)
        return try {
            out.write(frame)
            out.flush()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun readLoop(input: InputStream) {
        val buf = ByteArray(1024)
        val reassembler = OpoReassembler()
        try {
            while (running) {
                val n = input.read(buf)
                if (n <= 0) break
                val messages = reassembler.push(buf, n)
                for (msg in messages) {
                    handleMessage(msg)
                }
            }
        } catch (_: Throwable) {
            // Socket closed / disconnected; loop() handles reconnection
        }
    }

    private fun handleMessage(msg: OpoMessage) {
        val p = msg.payload
        when (msg.cmd) {
            CMD_HANDSHAKE_REPLY -> {
                gotHandshake = true
            }
            CMD_PRODUCT_ID_REPLY -> {
                if (p.size >= 4 && (p[0].toInt() and 0xFF) == 0x00) {
                    val pid = String.format(
                        "%02X%02X%02X",
                        p[3].toInt() and 0xFF,
                        p[2].toInt() and 0xFF,
                        p[1].toInt() and 0xFF
                    )
                    _state.value = _state.value.copy(productId = pid)
                    Log.i(TAG, "Detected productId=$pid")
                }
            }
            CMD_OFFERED_EVENTS_REPLY -> {
                if (p.size >= 2 && (p[0].toInt() and 0xFF) == 0x00) {
                    val count = (p[1].toInt() and 0xFF).coerceAtMost(p.size - 2)
                    val codes = ArrayList<Int>(count)
                    for (i in 0 until count) {
                        codes.add(p[2 + i].toInt() and 0xFF)
                    }
                    lastOfferedCodes = codes
                    gotOfferedCodes = true
                }
            }
            CMD_BATTERY_REPLY -> {
                // Reply: 00 <count> <part> <raw>...
                if (p.size >= 2 && (p[0].toInt() and 0xFF) == 0x00) {
                    parseBatteryPairs(p, startOffset = 1)
                }
            }
            CMD_WEARING_REPLY -> {
                // Reply may include leading status byte 00 before count
                if (p.size >= 2) {
                    val offset = if ((p[0].toInt() and 0xFF) == 0x00 && p.size >= 4) 1 else 0
                    parseWearingPairs(p, startOffset = offset)
                }
            }
            CMD_ANC_REPLY -> {
                // Reply: 00 01 01 <mask LE 1..4B>
                if (p.size >= 4 &&
                    (p[0].toInt() and 0xFF) == 0x00 &&
                    (p[1].toInt() and 0xFF) == 0x01 &&
                    (p[2].toInt() and 0xFF) == 0x01
                ) {
                    parseAncMask(p, offset = 3)
                }
            }
            CMD_SET_ANC_REPLY -> {
                val status = if (p.isNotEmpty()) p[0].toInt() and 0xFF else 0x01
                pendingAncAck?.complete(status)
            }
            CMD_FIRMWARE_REPLY -> {
                if (p.size >= 3 && (p[0].toInt() and 0xFF) == 0x00) {
                    val text = runCatching {
                        String(p, 2, p.size - 2, Charsets.UTF_8).trim().trim('\u0000')
                    }.getOrNull()
                    if (!text.isNullOrBlank()) {
                        val tokens = text.split(',')
                        val fwParts = mutableListOf<String>()
                        var idx = 0
                        while (idx + 2 < tokens.size) {
                            val verType = tokens[idx + 1].trim()
                            val ver = tokens[idx + 2].trim()
                            if (verType == "2" && ver.isNotEmpty()) {
                                fwParts.add(ver)
                            }
                            idx += 3
                        }
                        if (fwParts.isNotEmpty()) {
                            _state.value = _state.value.copy(firmware = fwParts.joinToString("."))
                            onBattery?.invoke(_state.value)
                        }
                    }
                }
            }
            CMD_PUSH -> {
                if (p.isEmpty()) return
                when (p[0].toInt() and 0xFF) {
                    EVENT_BATTERY -> parseBatteryPairs(p, startOffset = 1)
                    EVENT_WEARING -> parseWearingPairs(p, startOffset = 1)
                    EVENT_ANC -> {
                        // Strict check: only 03 01 01 <mask> is current ANC mode (03 02 is hold cycle!)
                        if (p.size >= 4 &&
                            (p[1].toInt() and 0xFF) == 0x01 &&
                            (p[2].toInt() and 0xFF) == 0x01
                        ) {
                            parseAncMask(p, offset = 3)
                        }
                    }
                }
            }
        }
    }

    private fun parseBatteryPairs(payload: ByteArray, startOffset: Int) {
        if (startOffset >= payload.size) return
        val count = payload[startOffset].toInt() and 0xFF
        if (count <= 0) return
        var pos = startOffset + 1
        var updated = false
        var left = _state.value.left
        var right = _state.value.right
        var caseBat = _state.value.caseBat
        var leftChg = _state.value.leftCharging
        var rightChg = _state.value.rightCharging
        var caseChg = _state.value.caseCharging

        repeat(count) {
            if (pos + 1 >= payload.size) return@repeat
            val part = payload[pos].toInt() and 0xFF
            val raw = payload[pos + 1].toInt() and 0xFF
            pos += 2
            val level = (raw and 0x7F).takeIf { it in 1..100 }
            val chg = (raw and 0x80) != 0
            when (part) {
                1 -> if (level != null) {
                    left = level
                    leftChg = chg
                    updated = true
                }
                2 -> if (level != null) {
                    right = level
                    rightChg = chg
                    updated = true
                }
                3 -> if (level != null) {
                    caseBat = level
                    caseChg = chg
                    updated = true
                }
            }
        }

        if (updated) {
            _state.value = _state.value.copy(
                left = left,
                right = right,
                caseBat = caseBat,
                leftCharging = leftChg,
                rightCharging = rightChg,
                caseCharging = caseChg
            )
            onBattery?.invoke(_state.value)
        }
    }

    private fun parseWearingPairs(payload: ByteArray, startOffset: Int) {
        if (startOffset >= payload.size) return
        val count = payload[startOffset].toInt() and 0xFF
        if (count <= 0) return
        var pos = startOffset + 1
        var leftInEar = _state.value.leftInEar
        var rightInEar = _state.value.rightInEar
        var anyLidOpen = false
        var sawPart = false
        val prevLidOpen = _state.value.lidOpen ?: false

        repeat(count) {
            if (pos + 1 >= payload.size) return@repeat
            val part = payload[pos].toInt() and 0xFF
            val st = payload[pos + 1].toInt() and 0xFF
            pos += 2
            if (part !in 1..3) return@repeat
            sawPart = true
            // Bit 0: out of case, Bit 1: in ear, Bit 2: lid open
            if ((st and 0x04) != 0) anyLidOpen = true
            when (part) {
                1 -> leftInEar = (st and 0x02) != 0
                2 -> rightInEar = (st and 0x02) != 0
            }
        }

        if (sawPart) {
            _state.value = _state.value.copy(
                leftInEar = leftInEar,
                rightInEar = rightInEar,
                lidOpen = anyLidOpen
            )
            onBattery?.invoke(_state.value)
            if (anyLidOpen && !prevLidOpen) {
                onLidOpened?.invoke()
                scope.launch {
                    delay(350L)
                    writeCommand(CMD_GET_BATTERY, ByteArray(0))
                }
            }
        }
    }

    private fun parseAncMask(payload: ByteArray, offset: Int) {
        val len = (payload.size - offset).coerceIn(1, 4)
        var mask = 0
        for (i in 0 until len) {
            mask = mask or ((payload[offset + i].toInt() and 0xFF) shl (8 * i))
        }
        val profile = resolveAncProfile(_state.value.productId, activeDeviceName)
        val mode = decodeAncReport(profile, mask) ?: return
        val changed = _state.value.ancMode != mode
        _state.value = _state.value.copy(ancMode = mode)
        if (changed) onAncChanged?.invoke(mode)
    }

    private fun resolveAncProfile(productId: String?, name: String): AncProfile {
        val pid = productId?.uppercase()
        val n = normalizeName(name)
        return when {
            pid in setOf("063810", "064010") ||
                "enco air2 pro" in n || "enco free2" in n || "enco w51" in n -> AncProfile.LEGACY_NC0
            pid in setOf("061410", "061014", "060C14") ||
                (n.contains("enco x") && !n.contains("enco x2") && !n.contains("enco x3") && !n.contains("enco x4")) ||
                "buds z2" in n ||
                ("oneplus buds pro" in n && "pro 2" !in n && "pro 3" !in n && "pro 4" !in n) -> AncProfile.ENCO_X1
            "realme buds" in n || (pid != null && pid.endsWith("12")) -> AncProfile.REALME
            else -> AncProfile.STANDARD // Includes OPPO Enco X2 (063C10)
        }
    }

    private fun ancSetBit(profile: AncProfile, mode: AncMode): Int = when (profile) {
        AncProfile.STANDARD -> when (mode) {
            AncMode.OFF -> 0x01
            AncMode.ANC -> 0x02
            AncMode.TRANSPARENCY -> 0x04
        }
        AncProfile.LEGACY_NC0 -> when (mode) {
            AncMode.ANC -> 0x01
            AncMode.OFF -> 0x02
            AncMode.TRANSPARENCY -> 0x04
        }
        AncProfile.ENCO_X1, AncProfile.REALME -> when (mode) {
            AncMode.OFF -> 0x01
            AncMode.TRANSPARENCY -> 0x02
            AncMode.ANC -> 0x08
        }
    }

    private fun decodeAncReport(profile: AncProfile, mask: Int): AncMode? = when (profile) {
        AncProfile.STANDARD -> when {
            (mask and 0x0009) != 0 -> AncMode.OFF
            (mask and 0x0304) != 0 -> AncMode.TRANSPARENCY
            (mask and 0x08F2) != 0 -> AncMode.ANC
            else -> null
        }
        AncProfile.LEGACY_NC0 -> when {
            (mask and 0x0002) != 0 -> AncMode.OFF
            (mask and 0x000C) != 0 -> AncMode.TRANSPARENCY
            (mask and 0x0001) != 0 -> AncMode.ANC
            else -> null
        }
        AncProfile.ENCO_X1 -> when {
            (mask and 0x0001) != 0 -> AncMode.OFF
            (mask and 0x0002) != 0 -> AncMode.TRANSPARENCY
            (mask and 0x001C) != 0 -> AncMode.ANC
            else -> null
        }
        AncProfile.REALME -> when {
            (mask and 0x0001) != 0 -> AncMode.OFF
            (mask and 0x0002) != 0 -> AncMode.TRANSPARENCY
            (mask and 0x003C) != 0 -> AncMode.ANC
            else -> null
        }
    }

    internal fun encodeFrame(cmd: Int, seq: Int, payload: ByteArray): ByteArray {
        val bodyLen = 2 + 5 + payload.size
        val out = ByteArrayOutputStream(1 + 3 + bodyLen)
        out.write(0xAA)
        var rem = bodyLen
        while (true) {
            val b = rem and 0x7F
            rem = rem ushr 7
            out.write(if (rem != 0) b or 0x80 else b)
            if (rem == 0) break
        }
        out.write(0x00) // Slice: whole message
        out.write(0x00) // Reserved zero
        out.write(cmd and 0xFF)
        out.write((cmd ushr 8) and 0xFF)
        out.write(seq and 0xFF)
        out.write(payload.size and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    internal data class OpoMessage(val cmd: Int, val seq: Int, val payload: ByteArray)

    internal class OpoReassembler {
        private val buf = ArrayList<Byte>(256)
        private var sliceBuf: ByteArrayOutputStream? = null

        fun push(bytes: ByteArray, length: Int = bytes.size): List<OpoMessage> {
            for (i in 0 until length) buf.add(bytes[i])
            val out = ArrayList<OpoMessage>()
            while (true) {
                val startIdx = buf.indexOfFirst { (it.toInt() and 0xFF) == 0xAA }
                if (startIdx < 0) {
                    buf.clear()
                    break
                }
                if (startIdx > 0) {
                    buf.subList(0, startIdx).clear()
                }
                val lenRes = readLeb128Len()
                if (lenRes == null) {
                    if (buf.size >= 4) {
                        buf.removeAt(0)
                        continue
                    }
                    break
                }
                val (len, lenBytes) = lenRes
                if (len < 2 || len > MAX_FRAME_LEN) {
                    buf.removeAt(0)
                    continue
                }
                val end = 1 + lenBytes + len
                if (buf.size < end) break
                val body = ByteArray(len)
                for (i in 0 until len) body[i] = buf[1 + lenBytes + i]
                buf.subList(0, end).clear()
                parseBody(body)?.let(out::add)
            }
            return out
        }

        private fun readLeb128Len(): Pair<Int, Int>? {
            var value = 0
            val maxBytes = minOf(3, buf.size - 1)
            for (i in 0 until maxBytes) {
                val x = buf[1 + i].toInt() and 0xFF
                value = value or ((x and 0x7F) shl (7 * i))
                if ((x and 0x80) == 0) return value to (i + 1)
            }
            return null
        }

        private fun parseBody(body: ByteArray): OpoMessage? {
            if (body.size < 2) return null
            val slice = body[0].toInt() and 0xFF
            return when (slice) {
                0, 8 -> parseMessage(body, offset = 2)
                1 -> {
                    if (body.size >= 3) {
                        sliceBuf = ByteArrayOutputStream().apply { write(body, 3, body.size - 3) }
                    }
                    null
                }
                2, 3 -> {
                    val acc = sliceBuf ?: return null
                    if (body.size < 3) return null
                    acc.write(body, 3, body.size - 3)
                    if (slice == 3) {
                        val merged = acc.toByteArray()
                        sliceBuf = null
                        parseMessage(merged, offset = 0)
                    } else null
                }
                else -> null
            }
        }

        private fun parseMessage(data: ByteArray, offset: Int): OpoMessage? {
            if (data.size - offset < 5) return null
            val cmd = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            val seq = data[offset + 2].toInt() and 0xFF
            val payLen = (data[offset + 3].toInt() and 0xFF) or ((data[offset + 4].toInt() and 0xFF) shl 8)
            val avail = data.size - (offset + 5)
            val actualLen = if (cmd == CMD_HANDSHAKE_REPLY) avail else minOf(payLen, avail)
            val payload = data.copyOfRange(offset + 5, offset + 5 + actualLen)
            return OpoMessage(cmd, seq, payload)
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext ?: return false,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private const val MAX_FRAME_LEN = 4096

    private const val CMD_HANDSHAKE = 0x0100
    private const val CMD_HANDSHAKE_REPLY = 0x8100
    private const val CMD_GET_PRODUCT_ID = 0x0103
    private const val CMD_PRODUCT_ID_REPLY = 0x8103
    private const val CMD_GET_FIRMWARE = 0x0105
    private const val CMD_FIRMWARE_REPLY = 0x8105
    private const val CMD_GET_BATTERY = 0x0106
    private const val CMD_BATTERY_REPLY = 0x8106
    private const val CMD_GET_WEARING = 0x0109
    private const val CMD_WEARING_REPLY = 0x8109
    private const val CMD_GET_ANC = 0x010C
    private const val CMD_ANC_REPLY = 0x810C
    private const val CMD_GET_OFFERED_EVENTS = 0x0200
    private const val CMD_OFFERED_EVENTS_REPLY = 0x8200
    private const val CMD_SUBSCRIBE_LEGACY = 0x0201
    private const val CMD_PUSH = 0x0204
    private const val CMD_SUBSCRIBE = 0x0205
    private const val CMD_SET_ANC = 0x0404
    private const val CMD_SET_ANC_REPLY = 0x8404

    private const val EVENT_BATTERY = 0x01
    private const val EVENT_WEARING = 0x02
    private const val EVENT_ANC = 0x03
}
