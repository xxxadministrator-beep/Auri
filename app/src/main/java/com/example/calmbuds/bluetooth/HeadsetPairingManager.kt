package com.example.calmbuds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.DiscoveredHeadset
import com.example.calmbuds.model.PairingUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-app scanning & pairing for any standard Bluetooth headset (brand independent).
 *
 * - Uses classic discovery (BluetoothAdapter.startDiscovery), which finds headsets in pairing mode
 *   (classic BR/EDR and dual-mode TWS earbuds).
 * - Pairs with BluetoothDevice.createBond(); the system shows its own confirmation dialog.
 * - After bonding, Android normally auto-connects A2DP/HFP for audio devices. Third-party apps
 *   cannot force-connect profiles (BluetoothA2dp.connect is a privileged system API), so the UI
 *   offers a shortcut to system Bluetooth settings as a fallback.
 */
class HeadsetPairingManager(
    context: Context,
    private val onBonded: (BluetoothDevice) -> Unit
) {
    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _state = MutableStateFlow(PairingUiState())
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    private val found = LinkedHashMap<String, DiscoveredHeadset>()
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = intent.device() ?: return
                    val rssiRaw = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                    val rssi = if (rssiRaw == Short.MIN_VALUE) null else rssiRaw.toInt()
                    val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: safeName(device)
                    val major = intent.bluetoothClass()?.majorDeviceClass ?: safeMajorClass(device)
                    upsert(device, name, rssi, major)
                }

                BluetoothDevice.ACTION_NAME_CHANGED -> {
                    val device = intent.device() ?: return
                    val addr = safeAddress(device) ?: return
                    val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: return
                    found[addr]?.let { found[addr] = it.copy(name = name) }
                    publish()
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _state.update { it.copy(isScanning = true, message = "正在扫描附近的蓝牙设备（约 12 秒）…") }
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    val visible = visibleDiscovered(_state.value.showAllDevices).size
                    _state.update {
                        it.copy(
                            isScanning = false,
                            message = if (visible == 0) {
                                "没有发现耳机。请确认耳机处于配对模式（指示灯快闪），且没有连着别的手机，然后再扫描一次。"
                            } else {
                                "扫描完成，发现 $visible 个设备，点击「配对」连接。"
                            }
                        )
                    }
                }

                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> handleBondChange(intent)
            }
        }
    }

    fun hasScanPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN) && granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun requiredScanPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun isBluetoothEnabled(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    fun isBluetoothSupported(): Boolean = adapter != null

    @SuppressLint("MissingPermission")
    fun startScan() {
        val bt = adapter
        if (bt == null) {
            setMessage("当前设备不支持蓝牙")
            return
        }
        if (!hasScanPermissions()) {
            setMessage("需要「附近设备」权限才能扫描耳机")
            return
        }
        if (!isBluetoothEnabled()) {
            setMessage("蓝牙已关闭，请先打开蓝牙")
            return
        }

        ensureReceiver()
        refreshBonded()
        found.clear()
        publish()

        try {
            if (bt.isDiscovering) bt.cancelDiscovery()
            val started = bt.startDiscovery()
            if (started) {
                _state.update { it.copy(isScanning = true, message = "正在扫描附近的蓝牙设备（约 12 秒）…") }
            } else {
                setMessage("启动扫描失败。部分系统需要同时打开「定位服务」才能扫描蓝牙，请检查后重试。")
            }
        } catch (e: SecurityException) {
            setMessage("扫描被系统拒绝：${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        try {
            if (hasScanPermissions() && adapter?.isDiscovering == true) {
                adapter.cancelDiscovery()
            }
        } catch (_: SecurityException) {
        }
        _state.update { it.copy(isScanning = false) }
    }

    @SuppressLint("MissingPermission")
    fun pair(address: String) {
        val bt = adapter ?: return
        if (!hasScanPermissions()) {
            setMessage("需要「附近设备」权限才能配对")
            return
        }
        ensureReceiver()
        // Discovery slows down / interferes with bonding, always cancel first.
        stopScan()

        try {
            val device = bt.getRemoteDevice(address)
            val label = found[address]?.name ?: safeName(device) ?: address
            when (device.bondState) {
                BluetoothDevice.BOND_BONDED -> {
                    setMessage("「$label」已经配对过了。如果没有声音，请打开系统蓝牙设置点击它连接。")
                    return
                }
                BluetoothDevice.BOND_BONDING -> {
                    setMessage("「$label」正在配对中…")
                    return
                }
            }
            val ok = device.createBond()
            _state.update {
                it.copy(
                    pairingAddress = if (ok) address else null,
                    message = if (ok) {
                        "正在与「$label」配对，如果弹出确认窗口请点「配对」。"
                    } else {
                        "无法发起配对，请确认耳机仍处于配对模式后重试。"
                    }
                )
            }
        } catch (e: IllegalArgumentException) {
            setMessage("设备地址无效：$address")
        } catch (e: SecurityException) {
            setMessage("配对被系统拒绝：${e.message}")
        }
    }

    fun setShowAllDevices(showAll: Boolean) {
        _state.update { it.copy(showAllDevices = showAll) }
        refreshBonded()
        publish()
    }

    @SuppressLint("MissingPermission")
    fun refreshBonded() {
        val bt = adapter ?: return
        if (!hasScanPermissions()) return
        val showAll = _state.value.showAllDevices
        val bonded = runCatching { bt.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .mapNotNull { device ->
                val addr = safeAddress(device) ?: return@mapNotNull null
                val major = safeMajorClass(device)
                val fullClass = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
                DiscoveredHeadset(
                    address = addr,
                    name = safeName(device),
                    rssi = null,
                    majorClass = major,
                    isAudioDevice = BluetoothAudioClassifier.isAudioHeadsetImmediate(device),
                    bondState = BluetoothDevice.BOND_BONDED,
                    typeLabel = typeLabel(device),
                    deviceClass = fullClass
                )
            }
            .filter { showAll || it.isAudioDevice }
            .sortedBy { it.name ?: it.address }
        _state.update { it.copy(bondedAudio = bonded) }
    }

    fun release() {
        stopScan()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
    }

    // ---------------------------------------------------------------------

    private fun handleBondChange(intent: Intent) {
        val device = intent.device() ?: return
        val addr = safeAddress(device) ?: return
        val newState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
        val prevState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
        val label = found[addr]?.name ?: safeName(device) ?: addr

        found[addr]?.let { found[addr] = it.copy(bondState = newState) }

        when (newState) {
            BluetoothDevice.BOND_BONDING -> _state.update {
                it.copy(pairingAddress = addr, message = "正在与「$label」配对，如果弹出确认窗口请点「配对」。")
            }

            BluetoothDevice.BOND_BONDED -> {
                _state.update {
                    it.copy(
                        pairingAddress = null,
                        message = "配对成功：「$label」。系统一般会自动连接音频；如果几秒后还没连上，请点下面的「打开系统蓝牙设置」手动连接。"
                    )
                }
                refreshBonded()
                onBonded(device)
            }

            BluetoothDevice.BOND_NONE -> {
                if (prevState == BluetoothDevice.BOND_BONDING) {
                    _state.update {
                        it.copy(
                            pairingAddress = null,
                            message = "与「$label」配对失败或已取消。请让耳机重新进入配对模式后再试。"
                        )
                    }
                } else {
                    refreshBonded()
                }
            }
        }
        publish()
    }

    private fun upsert(device: BluetoothDevice, name: String?, rssi: Int?, major: Int?) {
        val addr = safeAddress(device) ?: return
        val old = found[addr]
        val fullClass = try {
            device.bluetoothClass?.deviceClass
        } catch (_: SecurityException) {
            null
        } ?: old?.deviceClass
        val currentBondState = try {
            device.bondState
        } catch (_: SecurityException) {
            BluetoothDevice.BOND_NONE
        }
        found[addr] = DiscoveredHeadset(
            address = addr,
            name = name ?: old?.name,
            rssi = rssi ?: old?.rssi,
            majorClass = major ?: old?.majorClass,
            isAudioDevice = BluetoothAudioClassifier.isAudioHeadsetImmediate(device) ||
                (major ?: old?.majorClass) == BluetoothClass.Device.Major.AUDIO_VIDEO,
            bondState = currentBondState,
            typeLabel = typeLabel(device),
            deviceClass = fullClass
        )
        publish()
    }

    private fun publish() {
        val showAll = _state.value.showAllDevices
        _state.update { it.copy(discovered = visibleDiscovered(showAll)) }
    }

    /**
     * By default hide unnamed devices and devices that clearly are not audio (phones, PCs, TVs…).
     * Devices with unknown / uncategorized / wearable class are kept because many cheap TWS earbuds
     * report odd class-of-device values.
     */
    private fun visibleDiscovered(showAll: Boolean): List<DiscoveredHeadset> {
        return found.values
            .filter { d ->
                if (showAll) return@filter true
                val nameOk = !d.name.isNullOrBlank()
                val classOk = d.majorClass == null ||
                    d.majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                    d.majorClass == BluetoothClass.Device.Major.UNCATEGORIZED ||
                    d.majorClass == BluetoothClass.Device.Major.WEARABLE
                nameOk && classOk
            }
            .sortedWith(
                compareByDescending<DiscoveredHeadset> { it.isAudioDevice }
                    .thenByDescending { !it.name.isNullOrBlank() }
                    .thenByDescending { it.rssi ?: Int.MIN_VALUE }
            )
    }

    private fun ensureReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        // System broadcasts: must be exported on API 34+ / Android 17
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private fun setMessage(msg: String) {
        _state.update { it.copy(message = msg) }
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String? =
        runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun safeAddress(device: BluetoothDevice): String? =
        runCatching { device.address }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun safeMajorClass(device: BluetoothDevice): Int? =
        runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun typeLabel(device: BluetoothDevice): String =
        when (runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)) {
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> "经典"
            BluetoothDevice.DEVICE_TYPE_LE -> "BLE"
            BluetoothDevice.DEVICE_TYPE_DUAL -> "双模"
            else -> "未知"
        }

    private fun Intent.device(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun Intent.bluetoothClass(): BluetoothClass? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_CLASS, BluetoothClass::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_CLASS)
        }
}
