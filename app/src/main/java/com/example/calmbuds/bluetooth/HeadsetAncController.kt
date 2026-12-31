package com.example.calmbuds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.AncMode
import com.example.calmbuds.model.AncUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Hardware Active Noise Cancellation (ANC) & Transparency controller.
 * Detects supported ANC headsets by SDP service UUIDs and known hardware protocols, and ONLY
 * exposes the ANC/Transparency switch for headsets that actually advertise a supported protocol:
 * - Apple AirPods Pro / Max / 4 ANC (AAP protocol over RFCOMM/L2CAP UUID 74EC2172-...)
 * - Sony WH-1000X / WF-1000X / LinkBuds S (Sony MDR RFCOMM UUID 96CC203E-...)
 * - Samsung Galaxy Buds Pro / Buds2 / Buds3 (Samsung SPP UUID 2E73A4AD-...)
 * - Soundcore / Anker ANC series (Soundcore RFCOMM UUID 011CF5DA-...)
 */
class HeadsetAncController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(AncUiState())
    val uiState: StateFlow<AncUiState> = _uiState.asStateFlow()
    private val switchMutex = Mutex()

    private enum class AncProtocol(val displayName: String, val uuid: UUID) {
        APPLE_AAP(
            "Apple AAP 降噪协议",
            UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        ),
        SONY_MDR(
            "Sony MDR 降噪协议",
            UUID.fromString("96cc203e-5068-46ad-b32d-e316f5e069ba")
        ),
        SAMSUNG_BUDS(
            "Galaxy Buds SPP 协议",
            UUID.fromString("2e73a4ad-332d-41fc-90e2-16bef06523f2")
        ),
        SOUNDCORE(
            "Soundcore ANC 协议",
            UUID.fromString("011cf5da-0000-1000-8000-00805f9b34fb")
        ),
        HUAWEI_FREEbuds(
            "华为 FreeBuds 已知协议（SPP）",
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        )
    }

    @Volatile
    private var activeDevice: BluetoothDevice? = null

    @Volatile
    private var activeProtocol: AncProtocol? = null

    @SuppressLint("MissingPermission")
    fun inspectDevice(device: BluetoothDevice?) {
        if (device == null || !hasConnectPermission()) {
            activeDevice = null
            activeProtocol = null
            _uiState.value = AncUiState(isSupported = false)
            return
        }

        val uuids = runCatching { device.uuids?.map { it.uuid }.orEmpty() }.getOrDefault(emptyList())
        val name = runCatching { device.name.orEmpty() }.getOrDefault("").lowercase()

        val detected = detectProtocol(uuids, name)
        activeDevice = if (detected != null) device else null
        activeProtocol = detected

        if (detected == null) {
            _uiState.value = AncUiState(isSupported = false)
        } else {
            if (detected == AncProtocol.HUAWEI_FREEbuds) {
                HuaweiFreeBudsSpp.onAncChanged = { mode ->
                    _uiState.update { it.copy(currentMode = mode) }
                }
            }
            val prevMode = if (detected == AncProtocol.HUAWEI_FREEbuds) {
                HuaweiFreeBudsSpp.state.value.ancMode ?: _uiState.value.currentMode
            } else {
                _uiState.value.currentMode
            }
            _uiState.value = AncUiState(
                isSupported = true,
                protocolName = detected.displayName,
                currentMode = prevMode,
                isSwitching = false,
                statusNote = "已识别 ${detected.displayName}（实验性）· 支持尝试切换降噪 / 通透 / 关闭"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun setAncMode(targetMode: AncMode) {
        val device = activeDevice ?: return
        val protocol = activeProtocol ?: return
        if (!hasConnectPermission()) return

        val prevMode = _uiState.value.currentMode
        _uiState.update {
            it.copy(
                isSwitching = true,
                statusNote = "正在向耳机发送「${targetMode.label}」指令…"
            )
        }

        scope.launch {
            switchMutex.withLock {
                val ok = sendProtocolCommand(device, protocol, targetMode)
                _uiState.update {
                    it.copy(
                        currentMode = if (ok) targetMode else prevMode,
                        isSwitching = false,
                        statusNote = if (ok) {
                            "已发送「${targetMode.label}」指令（${protocol.displayName}，实验性）"
                        } else {
                            "切换失败：通道正忙或被官方 App 占用，已保留原状态"
                        }
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendProtocolCommand(
        device: BluetoothDevice,
        protocol: AncProtocol,
        mode: AncMode
    ): Boolean {
        if (protocol == AncProtocol.HUAWEI_FREEbuds) {
            // Reuse the persistent SPP session; write is confirmed by 2B/2A read-back.
            // Opening a second RFCOMM socket here would fight the battery session.
            return HuaweiFreeBudsSpp.setAncMode(mode)
        }
        var socket: BluetoothSocket? = null
        return try {
            socket = device.createInsecureRfcommSocketToServiceRecord(protocol.uuid)
            socket.connect()
            val out = socket.outputStream
            when (protocol) {
                AncProtocol.APPLE_AAP -> {
                    // Handshake + AAP Listening Mode control packet (0x01 Off, 0x02 ANC, 0x03 Transparency)
                    val handshake = byteArrayOf(
                        0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00,
                        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
                    )
                    out.write(handshake)
                    out.flush()
                    Thread.sleep(60L)
                    val modeByte: Byte = when (mode) {
                        AncMode.OFF -> 0x01
                        AncMode.ANC -> 0x02
                        AncMode.TRANSPARENCY -> 0x03
                    }
                    val packet = byteArrayOf(
                        0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x0D, modeByte, 0x00, 0x00, 0x00
                    )
                    out.write(packet)
                    out.flush()
                }
                AncProtocol.SONY_MDR -> {
                    // Sony MDR V1 NCASM_SET_PARAM (0x68): [0x68, 0x11(NC_ASM), 0x01(value), ncAsmEffect, asmMode, asmLevel]
                    val payload = when (mode) {
                        AncMode.ANC -> byteArrayOf(0x68, 0x11, 0x01, 0x01, 0x00, 0x00)
                        AncMode.TRANSPARENCY -> byteArrayOf(0x68, 0x11, 0x01, 0x01, 0x01, 0x14)
                        AncMode.OFF -> byteArrayOf(0x68, 0x11, 0x00, 0x00, 0x00, 0x00)
                    }
                    val frame = buildSonyMdrFrame(payload)
                    out.write(frame)
                    out.flush()
                }
                AncProtocol.SAMSUNG_BUDS -> {
                    // Samsung Galaxy Buds MSG_ID_NOISE_CONTROLS (0x78): 0=Off, 1=ANC, 2=Ambient
                    val modeByte: Byte = when (mode) {
                        AncMode.OFF -> 0x00
                        AncMode.ANC -> 0x01
                        AncMode.TRANSPARENCY -> 0x02
                    }
                    val frame = buildSamsungBudsFrame(0x78.toByte(), byteArrayOf(modeByte))
                    out.write(frame)
                    out.flush()
                }
                AncProtocol.HUAWEI_FREEbuds -> Unit // handled above
                AncProtocol.SOUNDCORE -> {
                    // Soundcore ANC mode command (0x00=ANC, 0x01=Transparency, 0x02=Normal/Off)
                    val modeByte: Byte = when (mode) {
                        AncMode.ANC -> 0x00
                        AncMode.TRANSPARENCY -> 0x01
                        AncMode.OFF -> 0x02
                    }
                    val raw = byteArrayOf(
                        0x08, 0xEE.toByte(), 0x00, 0x00, 0x00, 0x06, 0x81.toByte(),
                        0x0E, 0x00, modeByte, 0x00, 0x01, 0x00
                    )
                    var sum = 0
                    for (b in raw) sum += (b.toInt() and 0xFF)
                    val packet = raw + (sum and 0xFF).toByte()
                    out.write(packet)
                    out.flush()
                }
            }
            Thread.sleep(90L)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun detectProtocol(uuids: List<UUID>, lowerName: String): AncProtocol? {
        if (uuids.contains(AncProtocol.APPLE_AAP.uuid)) return AncProtocol.APPLE_AAP
        if (uuids.contains(AncProtocol.SONY_MDR.uuid)) return AncProtocol.SONY_MDR
        if (uuids.contains(AncProtocol.SAMSUNG_BUDS.uuid)) return AncProtocol.SAMSUNG_BUDS
        if (uuids.contains(AncProtocol.SOUNDCORE.uuid)) return AncProtocol.SOUNDCORE

        // Fallback name signatures ONLY for well-known ANC-capable models whose SDP cache isn't hydrated yet
        return when {
            lowerName.contains("airpods pro") || lowerName.contains("airpods max") -> AncProtocol.APPLE_AAP
            lowerName.contains("wh-1000xm") || lowerName.contains("wf-1000xm") || lowerName.contains("linkbuds s") -> AncProtocol.SONY_MDR
            lowerName.contains("galaxy buds pro") || lowerName.contains("galaxy buds2") || lowerName.contains("galaxy buds3") -> AncProtocol.SAMSUNG_BUDS
            HuaweiFreeBudsSpp.isHuaweiBuds(lowerName) -> AncProtocol.HUAWEI_FREEbuds
            lowerName.contains("soundcore") && (lowerName.contains("liberty") || lowerName.contains("space") || lowerName.contains("q30") || lowerName.contains("q35") || lowerName.contains("q45")) -> AncProtocol.SOUNDCORE
            else -> null
        }
    }

    private fun buildSonyMdrFrame(payload: ByteArray): ByteArray {
        val len = payload.size
        val body = ByteArray(6 + len)
        body[0] = 0x0C // DATA_MDR
        body[1] = 0x00 // seq
        body[2] = ((len shr 24) and 0xFF).toByte()
        body[3] = ((len shr 16) and 0xFF).toByte()
        body[4] = ((len shr 8) and 0xFF).toByte()
        body[5] = (len and 0xFF).toByte()
        payload.copyInto(body, 6)
        var checksum = 0
        for (b in body) checksum = (checksum + (b.toInt() and 0xFF)) and 0xFF
        val unescaped = body + checksum.toByte()

        val out = ArrayList<Byte>(unescaped.size + 4)
        out.add(0x3E) // Start marker
        for (b in unescaped) {
            if (b == 0x3E.toByte() || b == 0x3C.toByte() || b == 0x3D.toByte()) {
                out.add(0x3D)
                out.add((b.toInt() and 0xEF).toByte())
            } else {
                out.add(b)
            }
        }
        out.add(0x3C) // End marker
        return out.toByteArray()
    }

    private fun buildSamsungBudsFrame(msgId: Byte, payload: ByteArray): ByteArray {
        val payloadLen = 1 + payload.size + 2 // msgId + data + crc16
        val headerLow = (payloadLen and 0xFF).toByte()
        val headerHigh = ((payloadLen shr 8) and 0x03).toByte()
        val crcInput = byteArrayOf(msgId) + payload
        val crc = crc16Ccitt(crcInput)
        val out = ByteArray(4 + crcInput.size + 3)
        out[0] = 0xFD.toByte() // SOM
        out[1] = headerLow
        out[2] = headerHigh
        crcInput.copyInto(out, 3)
        out[3 + crcInput.size] = (crc and 0xFF).toByte()
        out[4 + crcInput.size] = ((crc shr 8) and 0xFF).toByte()
        out[5 + crcInput.size] = 0xDD.toByte() // EOM
        return out.copyOf(6 + crcInput.size)
    }

    private fun crc16Ccitt(data: ByteArray): Int {
        var crc = 0x0000
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
