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
 *
 * Detects supported ANC headsets via SDP service UUIDs and known hardware protocol families,
 * and exposes the 关闭 / 降噪 / 通透 switch strictly when a matching hardware protocol is found:
 * 1. Apple AAP (AirPods Pro / Max / 4 ANC, Beats Studio Buds / Fit Pro / Studio Pro)
 * 2. Sony MDR V1/V2 (WH-1000XM3~6, WF-1000XM3~5, LinkBuds S, WH-CH720N, WF-C700N/C710N, ULT Wear)
 * 3. Huawei FreeBuds SPP (persistent read-back session via HuaweiFreeBudsSpp)
 * 4. Samsung Galaxy Buds SPP (Buds Pro / 2 / 2 Pro / 3 / 3 Pro / FE)
 * 5. Bose BMAP (QuietComfort 35/45/Ultra, NC 700, QC Earbuds)
 * 6. Soundcore / Anker ANC (Liberty / Space / Q30~Q45 / P40i / NC series)
 * 7. Nothing Ear / CMF Buds Pro RFCOMM (CRC16/MODBUS)
 * 8. Qualcomm GAIA (Sennheiser Momentum, B&W Px7/Px8, Marshall ANC, Edifier NeoBuds/Stax, Shure, AT)
 * 9. Xiaomi / Redmi / Poco Buds SPP (experimental MiBuds frame)
 */
class HeadsetAncController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(AncUiState())
    val uiState: StateFlow<AncUiState> = _uiState.asStateFlow()
    private val switchMutex = Mutex()

    private enum class AncProtocol(val displayName: String, val uuid: UUID, val altUuids: List<UUID> = emptyList()) {
        APPLE_AAP(
            "Apple AAP 降噪协议",
            UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        ),
        SONY_MDR(
            "Sony MDR 降噪协议",
            UUID.fromString("96cc203e-5068-46ad-b32d-e316f5e069ba"),
            listOf(UUID.fromString("956c7b26-d49a-4ba8-b03f-b17d393cb6e2"))
        ),
        SAMSUNG_BUDS(
            "Galaxy Buds SPP 协议",
            UUID.fromString("2e73a4ad-332d-41fc-90e2-16bef06523f2")
        ),
        BOSE_BMAP(
            "Bose BMAP 降噪协议",
            UUID.fromString("d417c028-9818-4354-99d1-2ac09d074591")
        ),
        SOUNDCORE(
            "Soundcore ANC 协议",
            UUID.fromString("011cf5da-0000-1000-8000-00805f9b34fb"),
            listOf(UUID.fromString("0cf12d31-fac3-4553-bd80-d6832e7b3158"))
        ),
        NOTHING_EAR(
            "Nothing Ear ANC 协议",
            UUID.fromString("aeac4a03-dff5-498f-843a-34487cf133eb")
        ),
        QUALCOMM_GAIA(
            "Qualcomm GAIA 降噪协议",
            UUID.fromString("00001107-d102-11e1-9b23-00025b00a5a5"),
            listOf(UUID.fromString("00001100-d102-11e1-9b23-00025b00a5a5"))
        ),
        XIAOMI_MMA(
            "小米/Redmi 降噪协议",
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        ),
        HUAWEI_FREEBUDS(
            "华为 FreeBuds 协议（SPP）",
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        ),
        OPPO_HEYMELODY(
            "OPPO / 欢律降噪协议（SPP）",
            OppoHeyMelodySpp.UUID_OPPO_PRIMARY,
            listOf(OppoHeyMelodySpp.UUID_OPPO_LEGACY)
        )
    }

    @Volatile
    private var activeDevice: BluetoothDevice? = null

    @Volatile
    private var activeProtocol: AncProtocol? = null

    @Volatile
    private var activeSocketUuid: UUID? = null

    @Volatile
    private var lastSdpFetchAddress: String? = null

    @SuppressLint("MissingPermission")
    fun inspectDevice(device: BluetoothDevice?) {
        if (device == null || !hasConnectPermission()) {
            activeDevice = null
            activeProtocol = null
            activeSocketUuid = null
            _uiState.value = AncUiState(isSupported = false)
            return
        }

        val addr = try { device.address } catch (_: SecurityException) { null }
        val rawUuids = try { device.uuids } catch (_: SecurityException) { null }
        val uuids = rawUuids?.map { it.uuid }.orEmpty()
        val name = try { device.name.orEmpty() } catch (_: SecurityException) { "" }.lowercase()

        // Hydrate SDP UUIDs once per device when cache is still empty so ACTION_UUID can re-inspect
        if (uuids.isEmpty() && !addr.isNullOrBlank() && addr != lastSdpFetchAddress) {
            lastSdpFetchAddress = addr
            try {
                device.fetchUuidsWithSdp()
            } catch (_: SecurityException) {
            }
        }

        val detected = detectProtocol(uuids, name)
        activeDevice = if (detected != null) device else null
        activeProtocol = detected?.first
        activeSocketUuid = detected?.second

        if (detected == null) {
            _uiState.value = AncUiState(isSupported = false)
        } else {
            val protocol = detected.first
            when (protocol) {
                AncProtocol.HUAWEI_FREEBUDS -> {
                    HuaweiFreeBudsSpp.onAncChanged = { mode ->
                        _uiState.update { it.copy(currentMode = mode) }
                    }
                }
                AncProtocol.OPPO_HEYMELODY -> {
                    OppoHeyMelodySpp.onAncChanged = { mode ->
                        _uiState.update { it.copy(currentMode = mode) }
                    }
                }
                else -> Unit
            }
            val prevMode = when (protocol) {
                AncProtocol.HUAWEI_FREEBUDS -> HuaweiFreeBudsSpp.state.value.ancMode ?: _uiState.value.currentMode
                AncProtocol.OPPO_HEYMELODY -> OppoHeyMelodySpp.state.value.ancMode ?: _uiState.value.currentMode
                else -> _uiState.value.currentMode
            }
            val note = if (protocol == AncProtocol.OPPO_HEYMELODY && OppoHeyMelodySpp.state.value.channelOccupied) {
                "已识别 ${protocol.displayName} · 如切换无响应可先退出「欢律」后台"
            } else {
                "已识别 ${protocol.displayName} · 可切换关闭 / 降噪 / 通透"
            }
            _uiState.value = AncUiState(
                isSupported = true,
                protocolName = protocol.displayName,
                currentMode = prevMode,
                isSwitching = false,
                statusNote = note
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun setAncMode(targetMode: AncMode) {
        val device = activeDevice ?: return
        val protocol = activeProtocol ?: return
        val uuid = activeSocketUuid ?: protocol.uuid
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
                if (protocol == AncProtocol.OPPO_HEYMELODY) {
                    val result = OppoHeyMelodySpp.setAncMode(targetMode)
                    _uiState.update {
                        it.copy(
                            currentMode = if (result == OppoHeyMelodySpp.AncSwitchResult.SUCCESS) targetMode else prevMode,
                            isSwitching = false,
                            statusNote = when (result) {
                                OppoHeyMelodySpp.AncSwitchResult.SUCCESS ->
                                    "已切换至「${targetMode.label}」（${protocol.displayName}）"
                                OppoHeyMelodySpp.AncSwitchResult.NEED_IN_EAR ->
                                    "请至少佩戴一只耳机后再切换「${targetMode.label}」"
                                OppoHeyMelodySpp.AncSwitchResult.CHANNEL_OCCUPIED ->
                                    "通道被系统「无线耳机」或「欢律」占用，暂时无法写入（可退出欢律后重试）"
                                OppoHeyMelodySpp.AncSwitchResult.FAILED ->
                                    "切换未生效：请确认耳机已佩戴且未被官方 App 占用"
                            }
                        )
                    }
                    return@withLock
                }

                val ok = sendProtocolCommand(device, protocol, uuid, targetMode)
                _uiState.update {
                    it.copy(
                        currentMode = if (ok) targetMode else prevMode,
                        isSwitching = false,
                        statusNote = if (ok) {
                            "已切换至「${targetMode.label}」（${protocol.displayName}）"
                        } else {
                            "切换失败：耳机通道被官方 App 占用或暂不支持该指令"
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
        uuid: UUID,
        mode: AncMode
    ): Boolean {
        if (protocol == AncProtocol.HUAWEI_FREEBUDS) {
            return HuaweiFreeBudsSpp.setAncMode(mode)
        }
        var socket: BluetoothSocket? = null
        return try {
            socket = device.createInsecureRfcommSocketToServiceRecord(uuid)
            socket.connect()
            val out = socket.outputStream
            when (protocol) {
                AncProtocol.APPLE_AAP -> {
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
                    out.write(
                        byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x0D, modeByte, 0x00, 0x00, 0x00)
                    )
                    out.flush()
                }
                AncProtocol.SONY_MDR -> {
                    val payload = when (mode) {
                        AncMode.ANC -> byteArrayOf(0x68, 0x11, 0x01, 0x01, 0x00, 0x00)
                        AncMode.TRANSPARENCY -> byteArrayOf(0x68, 0x11, 0x01, 0x01, 0x01, 0x14)
                        AncMode.OFF -> byteArrayOf(0x68, 0x11, 0x00, 0x00, 0x00, 0x00)
                    }
                    out.write(buildSonyMdrFrame(payload))
                    out.flush()
                }
                AncProtocol.SAMSUNG_BUDS -> {
                    val modeByte: Byte = when (mode) {
                        AncMode.OFF -> 0x00
                        AncMode.ANC -> 0x01
                        AncMode.TRANSPARENCY -> 0x02
                    }
                    out.write(buildSamsungBudsFrame(0x78.toByte(), byteArrayOf(modeByte)))
                    out.flush()
                }
                AncProtocol.BOSE_BMAP -> {
                    // Bose BMAP ANR SetGet: FB=0x01 (NoiseCancellation), FC=0x06, op=0x02 (SET)
                    // level: 0x00=Off, 0x01=Full ANC, 0x03=Low/Aware (varies slightly by model)
                    val levelByte: Byte = when (mode) {
                        AncMode.OFF -> 0x00
                        AncMode.ANC -> 0x01
                        AncMode.TRANSPARENCY -> 0x03
                    }
                    out.write(byteArrayOf(0x01, 0x06, 0x02, 0x01, levelByte))
                    out.flush()
                }
                AncProtocol.SOUNDCORE -> {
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
                    out.write(raw + (sum and 0xFF).toByte())
                    out.flush()
                }
                AncProtocol.NOTHING_EAR -> {
                    // Nothing Ear RFCOMM packet: 55 60 01 0F F0 03 00 01 <cmd> <mode> <crc16_modbus>
                    // mode: 0x01=ANC On, 0x05=Off, 0x07=Transparency
                    val modeByte: Byte = when (mode) {
                        AncMode.ANC -> 0x01
                        AncMode.OFF -> 0x05
                        AncMode.TRANSPARENCY -> 0x07
                    }
                    val body = byteArrayOf(
                        0x55, 0x60, 0x01, 0x0F, 0xF0.toByte(),
                        0x03, 0x00, 0x01, 0x01, modeByte, 0x00
                    )
                    val crc = crc16Modbus(body)
                    out.write(body + byteArrayOf((crc and 0xFF).toByte(), ((crc shr 8) and 0xFF).toByte()))
                    out.flush()
                }
                AncProtocol.QUALCOMM_GAIA -> {
                    // Qualcomm GAIA v2 Set ANC mode frame (FF 01 00 02 <vendor=000A> <cmd=0219> <mode>)
                    val modeByte: Byte = when (mode) {
                        AncMode.OFF -> 0x00
                        AncMode.ANC -> 0x01
                        AncMode.TRANSPARENCY -> 0x02
                    }
                    val frame = byteArrayOf(
                        0xFF.toByte(), 0x01, 0x00, 0x01,
                        0x00, 0x0A, 0x02, 0x19, modeByte
                    )
                    out.write(frame)
                    out.flush()
                }
                AncProtocol.XIAOMI_MMA -> {
                    // Experimental Xiaomi/Redmi Buds SPP ANC control packet (0=Off, 1=ANC, 2=Transparency)
                    val modeByte: Byte = when (mode) {
                        AncMode.OFF -> 0x00
                        AncMode.ANC -> 0x01
                        AncMode.TRANSPARENCY -> 0x02
                    }
                    val frame = byteArrayOf(
                        0xFD.toByte(), 0x08, 0x00, 0x05, 0x12, 0x02, 0x01, modeByte, 0xEF.toByte()
                    )
                    out.write(frame)
                    out.flush()
                }
                AncProtocol.HUAWEI_FREEBUDS,
                AncProtocol.OPPO_HEYMELODY -> Unit // handled above
            }
            Thread.sleep(90L)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun detectProtocol(uuids: List<UUID>, lowerName: String): Pair<AncProtocol, UUID>? {
        val normName = OppoHeyMelodySpp.normalizeName(lowerName)

        // Check OPPO / OnePlus / realme HeyMelody (OPOv1) BEFORE Qualcomm GAIA so 0x1107 is never misclassified
        if (uuids.contains(OppoHeyMelodySpp.UUID_OPPO_PRIMARY) &&
            OppoHeyMelodySpp.isOppoFamilyAncCandidate(normName, uuids)
        ) {
            return AncProtocol.OPPO_HEYMELODY to OppoHeyMelodySpp.UUID_OPPO_PRIMARY
        }
        if (OppoHeyMelodySpp.isOppoFamilyAncCandidate(normName, emptyList())) {
            val uuid = if (uuids.contains(OppoHeyMelodySpp.UUID_OPPO_LEGACY) &&
                !uuids.contains(OppoHeyMelodySpp.UUID_OPPO_PRIMARY)
            ) {
                OppoHeyMelodySpp.UUID_OPPO_LEGACY
            } else {
                OppoHeyMelodySpp.UUID_OPPO_PRIMARY
            }
            return AncProtocol.OPPO_HEYMELODY to uuid
        }

        val exactUuidOrder = listOf(
            AncProtocol.APPLE_AAP,
            AncProtocol.SONY_MDR,
            AncProtocol.SAMSUNG_BUDS,
            AncProtocol.BOSE_BMAP,
            AncProtocol.SOUNDCORE,
            AncProtocol.NOTHING_EAR,
            AncProtocol.QUALCOMM_GAIA
        )
        for (p in exactUuidOrder) {
            if (uuids.contains(p.uuid)) return p to p.uuid
            for (alt in p.altUuids) {
                if (uuids.contains(alt)) return p to alt
            }
        }

        // Model-name fallback strictly for verified ANC-capable hardware families
        return when {
            "airpods pro" in lowerName || "airpods max" in lowerName ||
                ("airpods 4" in lowerName && "anc" in lowerName) ||
                "beats studio buds" in lowerName || "beats fit pro" in lowerName ||
                "beats studio pro" in lowerName ->
                AncProtocol.APPLE_AAP to AncProtocol.APPLE_AAP.uuid

            "wh-1000xm" in lowerName || "wf-1000xm" in lowerName ||
                "linkbuds s" in lowerName || "wh-ch720n" in lowerName ||
                "wf-c700n" in lowerName || "wf-c710n" in lowerName ||
                "wh-xb910n" in lowerName || "ult wear" in lowerName ->
                AncProtocol.SONY_MDR to AncProtocol.SONY_MDR.uuid

            HuaweiFreeBudsSpp.isHuaweiBuds(lowerName) ->
                AncProtocol.HUAWEI_FREEBUDS to AncProtocol.HUAWEI_FREEBUDS.uuid

            "galaxy buds pro" in lowerName || "galaxy buds2" in lowerName ||
                "galaxy buds3" in lowerName || "galaxy buds fe" in lowerName ->
                AncProtocol.SAMSUNG_BUDS to AncProtocol.SAMSUNG_BUDS.uuid

            "quietcomfort" in lowerName || "qc35" in lowerName || "qc45" in lowerName ||
                "qc ultra" in lowerName || "nc 700" in lowerName || "bose 700" in lowerName ->
                AncProtocol.BOSE_BMAP to AncProtocol.BOSE_BMAP.uuid

            "soundcore" in lowerName && (
                "liberty" in lowerName || "space" in lowerName || "q30" in lowerName ||
                    "q35" in lowerName || "q45" in lowerName || "p40i" in lowerName || "nc" in lowerName
                ) ->
                AncProtocol.SOUNDCORE to AncProtocol.SOUNDCORE.uuid

            "nothing ear" in lowerName || "ear (1)" in lowerName || "ear (2)" in lowerName ||
                "ear (a)" in lowerName || "cmf buds" in lowerName ->
                AncProtocol.NOTHING_EAR to AncProtocol.NOTHING_EAR.uuid

            ("momentum" in lowerName && "sennheiser" in lowerName) ||
                "px7" in lowerName || "px8" in lowerName ||
                "motif" in lowerName || "monitor" in lowerName ||
                "neobuds" in lowerName || "stax spirit" in lowerName ->
                AncProtocol.QUALCOMM_GAIA to AncProtocol.QUALCOMM_GAIA.uuid

            ("xiaomi buds" in lowerName || "redmi buds" in lowerName || "poco buds" in lowerName) &&
                ("pro" in lowerName || "3" in lowerName || "4" in lowerName || "5" in lowerName || "6" in lowerName) ->
                AncProtocol.XIAOMI_MMA to AncProtocol.XIAOMI_MMA.uuid

            else -> null
        }
    }

    private fun buildSonyMdrFrame(payload: ByteArray): ByteArray {
        val len = payload.size
        val body = ByteArray(6 + len)
        body[0] = 0x0C
        body[1] = 0x00
        body[2] = ((len shr 24) and 0xFF).toByte()
        body[3] = ((len shr 16) and 0xFF).toByte()
        body[4] = ((len shr 8) and 0xFF).toByte()
        body[5] = (len and 0xFF).toByte()
        payload.copyInto(body, 6)
        var checksum = 0
        for (b in body) checksum = (checksum + (b.toInt() and 0xFF)) and 0xFF
        val unescaped = body + checksum.toByte()

        val out = ArrayList<Byte>(unescaped.size + 4)
        out.add(0x3E)
        for (b in unescaped) {
            if (b == 0x3E.toByte() || b == 0x3C.toByte() || b == 0x3D.toByte()) {
                out.add(0x3D)
                out.add((b.toInt() and 0xEF).toByte())
            } else {
                out.add(b)
            }
        }
        out.add(0x3C)
        return out.toByteArray()
    }

    private fun buildSamsungBudsFrame(msgId: Byte, payload: ByteArray): ByteArray {
        val payloadLen = 1 + payload.size + 2
        val headerLow = (payloadLen and 0xFF).toByte()
        val headerHigh = ((payloadLen shr 8) and 0x03).toByte()
        val crcInput = byteArrayOf(msgId) + payload
        val crc = crc16Ccitt(crcInput)
        val out = ByteArray(4 + crcInput.size + 3)
        out[0] = 0xFD.toByte()
        out[1] = headerLow
        out[2] = headerHigh
        crcInput.copyInto(out, 3)
        out[3 + crcInput.size] = (crc and 0xFF).toByte()
        out[4 + crcInput.size] = ((crc shr 8) and 0xFF).toByte()
        out[5 + crcInput.size] = 0xDD.toByte()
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

    private fun crc16Modbus(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x0001) != 0) ((crc ushr 1) xor 0xA001) else (crc ushr 1)
            }
        }
        return crc and 0xFFFF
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
