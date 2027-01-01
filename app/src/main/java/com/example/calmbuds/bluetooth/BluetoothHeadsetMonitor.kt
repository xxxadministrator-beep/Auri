package com.example.calmbuds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothAssignedNumbers
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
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
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.BatterySource
import com.example.calmbuds.model.HeadsetInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Monitors real Bluetooth headset connection state and battery level with Android 17 (API 37) compatibility:
 *
 * Connection tracking:
 * - Official profile proxies: A2DP, HEADSET (HFP), LE_AUDIO (API 33+)
 * - System broadcasts (registered with explicit RECEIVER_EXPORTED flag for API 34+/Android 17)
 * - AudioManager.AudioDeviceCallback for active audio routing confirmation
 *
 * Battery lookup (3-layer fallback):
 * 1. Standard BLE GATT Battery Service (0x180F / 0x2A19) read + notify (works well for BLE & LE Audio)
 * 2. System broadcast android.bluetooth.device.action.BATTERY_LEVEL_CHANGED
 * 3. Safe reflection fallback on BluetoothDevice.getBatteryLevel()
 */
class BluetoothHeadsetMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private val _headsetInfo = MutableStateFlow(HeadsetInfo())
    val headsetInfo: StateFlow<HeadsetInfo> = _headsetInfo.asStateFlow()

    /** Immediate callback fired directly on Bluetooth connect broadcasts (no proxy lag). */
    var onHeadsetConnectedEvent: ((deviceName: String, address: String?, battery: Int?) -> Unit)? = null
    var onHeadsetDisconnectedEvent: ((address: String?) -> Unit)? = null
    var onPrimaryDeviceChanged: ((BluetoothDevice?) -> Unit)? = null

    private var started = false
    private var receiverRegistered = false
    private var vendorReceiverRegistered = false
    private var audioCallbackRegistered = false
    private var audioCallbackReadyAtMs: Long = 0L
    private var advBatteryScanActive = false
    private val stopAdvBurstRunnable = Runnable { stopBleBatteryAdvBurst() }

    private val bleAdvBatteryCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val parsed = BluetoothBatteryAdvParser.parse(result.scanRecord) ?: return
            val cur = _headsetInfo.value
            if (!cur.isConnected) return
            val curAddr = cur.deviceAddress
            val addrMatch = curAddr != null && result.device?.address?.equals(curAddr, ignoreCase = true) == true
            val lowerName = cur.deviceName.orEmpty().lowercase()
            val isAppleDevice = lowerName.contains("airpods") ||
                lowerName.contains("beats") ||
                lowerName.contains("powerbeats") ||
                lowerName.contains("solo") ||
                lowerName.contains("studio buds")
            val isAppleAdv = parsed.protocolLabel.contains("Apple", ignoreCase = true)
            val isOppoAdv = parsed.protocolLabel.contains("OPPO", ignoreCase = true)
            val isOppoDevice = OppoHeyMelodySpp.isOppoFamilyDevice(cur.deviceName, emptyList())
            val knownPid = OppoHeyMelodySpp.state.value.productId
            val pidMatch = knownPid != null && parsed.productId != null &&
                knownPid.equals(parsed.productId, ignoreCase = true)
            val withinActiveWindow = (System.currentTimeMillis() - maxOf(lastConnectedAtMs, lastRefreshAtMs)) in 0L..25_000L

            // Prevent passerby AirPods/OPPO/Fast Pair beacons from spoofing the user's connected headset
            val trusted = when {
                addrMatch -> true
                pidMatch -> true
                isAppleAdv -> isAppleDevice && result.rssi >= -62
                isOppoAdv -> isOppoDevice && result.rssi >= -65
                else -> withinActiveWindow && result.rssi >= -58
            }
            if (trusted) {
                updateSplitBattery(
                    left = parsed.leftPercent,
                    right = parsed.rightPercent,
                    caseBat = parsed.casePercent,
                    source = BatterySource.BLE_ADV,
                    leftCharging = parsed.leftCharging,
                    rightCharging = parsed.rightCharging,
                    caseCharging = parsed.caseCharging
                )
            }
        }
    }

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var leAudioProxy: BluetoothLeAudio? = null

    private var activeGatt: BluetoothGatt? = null
    private var activeGattAddress: String? = null
    private var lastDevice: BluetoothDevice? = null
    @Volatile
    private var lastConnectedAtMs: Long = 0L
    @Volatile
    private var lastRefreshAtMs: Long = 0L

    @SuppressLint("MissingPermission")
    fun currentDeviceClass(): Int? =
        if (hasConnectPermission()) {
            runCatching { lastDevice?.bluetoothClass?.deviceClass }.getOrNull()
        } else null

    // Thread-safe multi-characteristic GATT Battery Service (0x180F / 0x2A19) sequential queue
    private val gattLock = Any()
    private var batteryChars: List<BluetoothGattCharacteristic> = emptyList()
    private val pendingBatteryReadIndices = ArrayDeque<Int>()
    private val pendingNotifyIndices = ArrayDeque<Int>()
    private val gattBatteryValues = mutableMapOf<Int, Int>()

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
                BluetoothProfile.LE_AUDIO -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        leAudioProxy = proxy as? BluetoothLeAudio
                    }
                }
            }
            refresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = null
                BluetoothProfile.HEADSET -> headsetProxy = null
                BluetoothProfile.LE_AUDIO -> leAudioProxy = null
            }
            refresh()
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            // Audio HAL notifies reliably even immediately after Bluetooth toggles OFF -> ON
            val btOutput = addedDevices.firstOrNull { d ->
                d.isSink && when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    else -> false
                }
            }
            if (btOutput != null) {
                val name = btOutput.productName?.toString()?.takeIf { it.isNotBlank() } ?: "蓝牙耳机"
                val addr = runCatching { btOutput.address }.getOrNull()?.takeIf { it.isNotBlank() }
                if (a2dpProxy == null && hasConnectPermission()) {
                    openProfileProxies()
                }
                // Android immediately invokes onAudioDevicesAdded() upon registration for already-connected
                // headsets — ignore that initial snapshot so entering the app never re-triggers the popup!
                if (System.currentTimeMillis() >= audioCallbackReadyAtMs) {
                    val cachedBat = _headsetInfo.value.takeIf { it.deviceAddress == addr }?.batteryPercent
                    onHeadsetConnectedEvent?.invoke(name, addr, cachedBat)
                }
            }
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            when (action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val prev = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    if (state == BluetoothProfile.STATE_CONNECTED && prev != BluetoothProfile.STATE_CONNECTED && dev != null) {
                        val name = safeName(dev) ?: "蓝牙耳机"
                        val addr = safeAddress(dev)
                        val bat = readBatteryViaReflection(dev).takeIf { it in 0..100 }
                        onHeadsetConnectedEvent?.invoke(name, addr, bat)
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED && prev == BluetoothProfile.STATE_CONNECTED) {
                        onHeadsetDisconnectedEvent?.invoke(dev?.let { safeAddress(it) })
                    }
                    refresh()
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    if (dev != null) {
                        val name = safeName(dev) ?: "蓝牙耳机"
                        val addr = safeAddress(dev)
                        if (BluetoothAudioClassifier.isAudioHeadsetImmediate(dev)) {
                            val bat = readBatteryViaReflection(dev).takeIf { it in 0..100 }
                            onHeadsetConnectedEvent?.invoke(name, addr, bat)
                        } else if (BluetoothAudioClassifier.isAmbiguousNeedsAudioCheck(dev)) {
                            // Some earbuds (e.g. Lenovo EA-series) report UNCATEGORIZED at ACL_CONNECTED
                            mainHandler.postDelayed({
                                if (BluetoothAudioClassifier.isAudioHeadsetImmediate(dev) ||
                                    BluetoothAudioClassifier.isPresentInAudioOutputs(appContext, addr, name)
                                ) {
                                    val bat = readBatteryViaReflection(dev).takeIf { it in 0..100 }
                                    onHeadsetConnectedEvent?.invoke(name, addr, bat)
                                    refresh()
                                }
                            }, 900L)
                        }
                    }
                    refresh()
                }
                BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE, -1)
                    val prev = intent.getIntExtra(BluetoothAdapter.EXTRA_PREVIOUS_CONNECTION_STATE, -1)
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    if (state == BluetoothAdapter.STATE_CONNECTED &&
                        prev != BluetoothAdapter.STATE_CONNECTED &&
                        dev != null &&
                        BluetoothAudioClassifier.isAudioHeadsetImmediate(dev)
                    ) {
                        val name = safeName(dev) ?: "蓝牙耳机"
                        val addr = safeAddress(dev)
                        val bat = readBatteryViaReflection(dev).takeIf { it in 0..100 }
                        onHeadsetConnectedEvent?.invoke(name, addr, bat)
                    } else if (state == BluetoothAdapter.STATE_DISCONNECTED && prev == BluetoothAdapter.STATE_CONNECTED) {
                        onHeadsetDisconnectedEvent?.invoke(dev?.let { safeAddress(it) })
                    }
                    refresh()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    onHeadsetDisconnectedEvent?.invoke(dev?.let { safeAddress(it) })
                    refresh()
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (btState == BluetoothAdapter.STATE_ON && hasConnectPermission()) {
                        // Re-acquire profile proxies torn down while Bluetooth was off!
                        openProfileProxies()
                        mainHandler.postDelayed({ refresh() }, 800L)
                        mainHandler.postDelayed({ refresh() }, 2200L)
                    } else if (btState == BluetoothAdapter.STATE_OFF) {
                        closeGatt()
                        a2dpProxy = null
                        headsetProxy = null
                        leAudioProxy = null
                        onHeadsetDisconnectedEvent?.invoke(null)
                    }
                    refresh()
                }
                ACTION_A2DP_ACTIVE_DEVICE_CHANGED,
                ACTION_HEADSET_ACTIVE_DEVICE_CHANGED -> {
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    if (dev != null) {
                        val name = safeName(dev) ?: "蓝牙耳机"
                        val addr = safeAddress(dev)
                        val alreadySame = _headsetInfo.value.isConnected &&
                            addr != null &&
                            addr.equals(_headsetInfo.value.deviceAddress, ignoreCase = true)
                        if (!alreadySame) {
                            val bat = readBatteryViaReflection(dev).takeIf { it in 0..100 }
                            onHeadsetConnectedEvent?.invoke(name, addr, bat)
                        }
                    }
                    refresh()
                }
                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val device = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        val currentAddr = _headsetInfo.value.deviceAddress
                        if (device == null || currentAddr == null || safeAddress(device) == currentAddr) {
                            updateBattery(level, BatterySource.SYSTEM_BROADCAST)
                        }
                    }
                }
                BluetoothDevice.ACTION_UUID -> {
                    val dev = intent.parcelableDevice(BluetoothDevice.EXTRA_DEVICE)
                    val currentAddr = _headsetInfo.value.deviceAddress
                    if (dev != null && currentAddr != null &&
                        safeAddress(dev)?.equals(currentAddr, ignoreCase = true) == true
                    ) {
                        onPrimaryDeviceChanged?.invoke(dev)
                    }
                }
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (!hasConnectPermission()) {
                closeGatt()
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                runCatching { gatt.discoverServices() }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                closeGatt()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS || !hasConnectPermission()) return
            val found = mutableListOf<BluetoothGattCharacteristic>()
            gatt.services.orEmpty().forEach { service ->
                if (service.uuid == BATTERY_SERVICE_UUID) {
                    service.characteristics.orEmpty().forEach { ch ->
                        if (ch.uuid == BATTERY_LEVEL_CHAR_UUID) {
                            found.add(ch)
                        }
                    }
                }
            }
            if (found.isEmpty()) return

            synchronized(gattLock) {
                batteryChars = found
                pendingBatteryReadIndices.clear()
                pendingNotifyIndices.clear()
                gattBatteryValues.clear()
                for (i in found.indices) {
                    pendingBatteryReadIndices.addLast(i)
                }
            }
            readNextQueuedBatteryChar(gatt)
        }

        // API 33+ callback
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == BATTERY_LEVEL_CHAR_UUID) {
                val idx = synchronized(gattLock) {
                    batteryChars.indexOfFirst { it === characteristic }.takeIf { it >= 0 } ?: 0
                }
                parseBatteryBytes(value)?.let { level ->
                    handleGattBatteryValue(idx, level)
                }
            }
            readNextQueuedBatteryChar(gatt)
        }

        // Legacy API 28..32 callback
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == BATTERY_LEVEL_CHAR_UUID) {
                    val idx = synchronized(gattLock) {
                        batteryChars.indexOfFirst { it === characteristic }.takeIf { it >= 0 } ?: 0
                    }
                    val level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    if (level != null && level in 0..100) {
                        handleGattBatteryValue(idx, level)
                    }
                }
                readNextQueuedBatteryChar(gatt)
            }
        }

        // API 33+ notification callback
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == BATTERY_LEVEL_CHAR_UUID) {
                val idx = synchronized(gattLock) {
                    batteryChars.indexOfFirst { it === characteristic }.takeIf { it >= 0 } ?: 0
                }
                parseBatteryBytes(value)?.let { level ->
                    handleGattBatteryValue(idx, level)
                }
            }
        }

        // Legacy API 28..32 notification callback
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == BATTERY_LEVEL_CHAR_UUID
            ) {
                val idx = synchronized(gattLock) {
                    batteryChars.indexOfFirst { it === characteristic }.takeIf { it >= 0 } ?: 0
                }
                val level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                if (level != null && level in 0..100) {
                    handleGattBatteryValue(idx, level)
                }
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                enableNextQueuedBatteryNotification(gatt)
            }
        }
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun start() {
        if (started) {
            refresh()
            return
        }
        started = true

        registerAudioCallback()
        registerReceiverIfNeeded()

        if (!hasConnectPermission()) {
            _headsetInfo.update {
                it.copy(
                    hasPermission = false,
                    statusNote = "需要「附近设备 / 蓝牙连接」权限以读取耳机状态与电量"
                )
            }
            return
        }

        openProfileProxies()
        refresh()
    }

    fun onPermissionGranted() {
        if (!started) {
            start()
            return
        }
        openProfileProxies()
        refresh()
    }

    @SuppressLint("MissingPermission")
    fun refresh() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _headsetInfo.value = HeadsetInfo(
                hasPermission = hasConnectPermission(),
                isBluetoothEnabled = false,
                statusNote = "当前设备不支持蓝牙"
            )
            return
        }

        val permitted = hasConnectPermission()
        if (!permitted) {
            _headsetInfo.value = HeadsetInfo(
                hasPermission = false,
                isBluetoothEnabled = runCatching { adapter.isEnabled }.getOrDefault(false),
                statusNote = "需要授权蓝牙连接权限"
            )
            return
        }

        val btEnabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!btEnabled) {
            closeGatt()
            lastDevice = null
            _headsetInfo.value = HeadsetInfo(
                hasPermission = true,
                isBluetoothEnabled = false,
                isConnected = false,
                statusNote = "蓝牙已关闭"
            )
            return
        }

        // Self-heal proxies if Bluetooth was turned off and back on while in background
        if (a2dpProxy == null && headsetProxy == null) {
            openProfileProxies()
        }

        val a2dpDevices = runCatching { a2dpProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
        val hfpDevices = runCatching { headsetProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
        val leDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { leAudioProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val primaryDevice = leDevices.firstOrNull()
            ?: a2dpDevices.firstOrNull()
            ?: hfpDevices.firstOrNull()

        val activeRouteLabel = findActiveBluetoothOutputRoute()

        if (primaryDevice == null) {
            HuaweiFreeBudsSpp.stop()
            OppoHeyMelodySpp.stop()
            closeGatt()
            stopBleBatteryAdvBurst()
            lastDevice = null
            onPrimaryDeviceChanged?.invoke(null)
            val note = if (activeRouteLabel != null) {
                "检测到音频路由：$activeRouteLabel（等待蓝牙 Profile 同步）"
            } else {
                "未检测到已连接的蓝牙耳机"
            }
            _headsetInfo.value = HeadsetInfo(
                hasPermission = true,
                isBluetoothEnabled = true,
                isConnected = activeRouteLabel != null,
                audioRoute = activeRouteLabel,
                statusNote = note
            )
            return
        }

        val addr = safeAddress(primaryDevice)
        val name = safeName(primaryDevice) ?: "未知蓝牙耳机"
        val profiles = buildList {
            if (a2dpDevices.any { safeAddress(it) == addr }) add("A2DP")
            if (hfpDevices.any { safeAddress(it) == addr }) add("HFP")
            if (leDevices.any { safeAddress(it) == addr }) add("LE Audio")
        }

        val sameDevice = (_headsetInfo.value.deviceAddress == addr && lastDevice != null)
        val nowMs = System.currentTimeMillis()
        lastRefreshAtMs = nowMs
        if (!sameDevice) {
            lastConnectedAtMs = nowMs
        }
        lastDevice = primaryDevice
        onPrimaryDeviceChanged?.invoke(primaryDevice)

        val devUuids = runCatching { primaryDevice.uuids?.map { it.uuid }.orEmpty() }.getOrDefault(emptyList())

        // 华为 FreeBuds 走已知 SPP 协议读精确 L/R/盒电量、佩戴与固件
        if (HuaweiFreeBudsSpp.isHuaweiBuds(name)) {
            OppoHeyMelodySpp.stop()
            HuaweiFreeBudsSpp.onBattery = { st ->
                updateSplitBattery(
                    left = st.left,
                    right = st.right,
                    caseBat = st.caseBat,
                    source = BatterySource.HUAWEI_SPP,
                    leftCharging = st.leftCharging,
                    rightCharging = st.rightCharging,
                    caseCharging = st.caseCharging
                )
                _headsetInfo.update { cur ->
                    cur.copy(
                        firmwareVersion = st.firmware ?: cur.firmwareVersion,
                        leftInEar = st.leftInEar ?: cur.leftInEar,
                        rightInEar = st.rightInEar ?: cur.rightInEar
                    )
                }
            }
            HuaweiFreeBudsSpp.start(appContext, primaryDevice)
        } else if (OppoHeyMelodySpp.isOppoFamilyDevice(name, devUuids)) {
            // OPPO / 一加 / 真我（欢律系）走 OPOv1 SPP 协议读精确 L/R/盒电量、佩戴、开盖与固件
            HuaweiFreeBudsSpp.stop()
            OppoHeyMelodySpp.onBattery = { st ->
                if (st.left != null || st.right != null || st.caseBat != null) {
                    updateSplitBattery(
                        left = st.left,
                        right = st.right,
                        caseBat = st.caseBat,
                        source = BatterySource.OPPO_SPP,
                        leftCharging = st.leftCharging,
                        rightCharging = st.rightCharging,
                        caseCharging = st.caseCharging
                    )
                }
                if (st.firmware != null || st.leftInEar != null || st.rightInEar != null) {
                    _headsetInfo.update { cur ->
                        cur.copy(
                            firmwareVersion = st.firmware ?: cur.firmwareVersion,
                            leftInEar = st.leftInEar ?: cur.leftInEar,
                            rightInEar = st.rightInEar ?: cur.rightInEar
                        )
                    }
                }
            }
            OppoHeyMelodySpp.onLidOpened = {
                mainHandler.post {
                    if (_headsetInfo.value.caseBatteryPercent == null) {
                        startBleBatteryAdvBurst()
                    }
                }
            }
            OppoHeyMelodySpp.start(appContext, primaryDevice)
        } else {
            HuaweiFreeBudsSpp.stop()
            OppoHeyMelodySpp.stop()
        }

        // Start with existing battery if still on same device, otherwise probe fresh
        val prev = _headsetInfo.value
        var battery = if (sameDevice) prev.batteryPercent else null
        var leftBat = if (sameDevice) prev.leftBatteryPercent else null
        var rightBat = if (sameDevice) prev.rightBatteryPercent else null
        var caseBat = if (sameDevice) prev.caseBatteryPercent else null
        var splitIndep = if (sameDevice) prev.isSplitBatteryIndependent else false
        var source = if (sameDevice) prev.batterySource else BatterySource.UNAVAILABLE

        // Layer 2: safe Android metadata reflection (keys 10=L, 11=R, 12=Case)
        val (metaL, metaR, metaC) = readSplitBatteryViaMetadata(primaryDevice)
        if ((metaL != null || metaR != null || metaC != null) &&
            source != BatterySource.HUAWEI_SPP &&
            source != BatterySource.OPPO_SPP
        ) {
            leftBat = metaL ?: leftBat
            rightBat = metaR ?: rightBat
            caseBat = metaC ?: caseBat
            if (metaL != null || metaR != null) {
                splitIndep = true
                battery = listOfNotNull(leftBat, rightBat).minOrNull() ?: battery
            }
            source = BatterySource.REFLECTION
        }

        // Layer 3 immediate fallback: safe reflection if we don't have a live value yet
        if (battery == null || source == BatterySource.REFLECTION) {
            val reflected = readBatteryViaReflection(primaryDevice)
            if (reflected in 0..100 && !splitIndep) {
                battery = reflected
                source = BatterySource.REFLECTION
            }
        }

        val statusNote = when {
            splitIndep -> "左右耳独立上报（来源：${source.label}）"
            battery != null -> "已连接（电量来源：${source.label}）"
            else -> "已连接，暂未拿到电量（正在尝试 GATT 0x180F；部分耳机在 Android 17 上因 HfpBatteryIndicator 策略可能忽略旧式厂商指令上报）"
        }

        _headsetInfo.value = HeadsetInfo(
            hasPermission = true,
            isBluetoothEnabled = true,
            isConnected = true,
            deviceName = name,
            deviceAddress = addr,
            profiles = profiles,
            audioRoute = activeRouteLabel,
            batteryPercent = battery,
            leftBatteryPercent = leftBat,
            rightBatteryPercent = rightBat,
            caseBatteryPercent = caseBat,
            isSplitBatteryIndependent = splitIndep,
            batterySource = source,
            firmwareVersion = if (sameDevice) prev.firmwareVersion else null,
            leftInEar = if (sameDevice) prev.leftInEar else null,
            rightInEar = if (sameDevice) prev.rightInEar else null,
            lastUpdatedMillis = System.currentTimeMillis(),
            statusNote = statusNote
        )

        // Layer 1: attempt standard GATT Battery Service (0x180F / 0x2A19) read & notify
        ensureGattBattery(primaryDevice, addr)
        // Layer 1b: 10-second passive BLE advertisement burst for AirPods/Beats/OPPO/OnePlus/Fast Pair L/R/Case battery
        if (!splitIndep || caseBat == null) {
            startBleBatteryAdvBurst()
        }
    }

    fun stop() {
        started = false
        HuaweiFreeBudsSpp.stop()
        OppoHeyMelodySpp.stop()
        closeGatt()
        stopBleBatteryAdvBurst()
        closeProfileProxies()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(bluetoothReceiver) }
            receiverRegistered = false
        }
        if (vendorReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(vendorBatteryReceiver) }
            vendorReceiverRegistered = false
        }
        if (audioCallbackRegistered) {
            audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
            audioCallbackRegistered = false
        }
    }

    private fun openProfileProxies() {
        val adapter = bluetoothAdapter ?: return
        runCatching {
            if (a2dpProxy == null) {
                adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
            }
            if (headsetProxy == null) {
                adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.HEADSET)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && leAudioProxy == null) {
                adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.LE_AUDIO)
            }
        }
    }

    private fun closeProfileProxies() {
        val adapter = bluetoothAdapter ?: return
        a2dpProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        headsetProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            leAudioProxy?.let { runCatching { adapter.closeProfileProxy(BluetoothProfile.LE_AUDIO, it) } }
        }
        a2dpProxy = null
        headsetProxy = null
        leAudioProxy = null
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(ACTION_A2DP_ACTIVE_DEVICE_CHANGED)
            addAction(ACTION_HEADSET_ACTIVE_DEVICE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addAction(ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            }
        }
        // Explicitly specify RECEIVER_EXPORTED for system broadcasts (required on API 34+ / Android 17)
        ContextCompat.registerReceiver(
            appContext,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true

        // Separate receiver with vendor categories so standard Bluetooth intents remain unfiltered!
        if (!vendorReceiverRegistered) {
            val vendorFilter = IntentFilter(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT).apply {
                addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + "." + BluetoothAssignedNumbers.APPLE)
                addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + "." + BluetoothAssignedNumbers.PLANTRONICS)
                addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + ".1946") // OPPO 0x079A
                addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + ".1839") // OnePlus 0x072F
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    vendorBatteryReceiver,
                    vendorFilter,
                    ContextCompat.RECEIVER_EXPORTED
                )
                vendorReceiverRegistered = true
            }
        }
    }

    private val vendorBatteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT) {
                handleVendorSpecificBatteryEvent(intent)
            }
        }
    }

    private fun registerAudioCallback() {
        if (audioCallbackRegistered) return
        audioCallbackReadyAtMs = System.currentTimeMillis() + 1400L
        audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
        audioCallbackRegistered = true
    }

    @SuppressLint("MissingPermission")
    private fun ensureGattBattery(device: BluetoothDevice, address: String?) {
        if (address == null || !hasConnectPermission()) return
        if (activeGatt != null && activeGattAddress == address) {
            val shouldStart = synchronized(gattLock) {
                if (batteryChars.isNotEmpty() && pendingBatteryReadIndices.isEmpty()) {
                    for (i in batteryChars.indices) {
                        pendingBatteryReadIndices.addLast(i)
                    }
                    true
                } else {
                    false
                }
            }
            if (shouldStart) {
                activeGatt?.let { readNextQueuedBatteryChar(it) }
            }
            return
        }

        closeGatt()
        activeGattAddress = address
        @Suppress("DEPRECATION")
        runCatching {
            activeGatt = device.connectGatt(
                appContext,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_AUTO
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun readNextQueuedBatteryChar(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        val nextChar: BluetoothGattCharacteristic?
        val drained: Boolean
        synchronized(gattLock) {
            val nextIndex = pendingBatteryReadIndices.removeFirstOrNull()
            if (nextIndex == null) {
                nextChar = null
                pendingNotifyIndices.clear()
                for (i in batteryChars.indices) {
                    pendingNotifyIndices.addLast(i)
                }
                drained = batteryChars.isNotEmpty()
            } else {
                nextChar = batteryChars.getOrNull(nextIndex)
                drained = false
            }
        }
        if (drained) {
            // Sequentially enable notifications for ALL battery characteristics (L, R, Case)
            enableNextQueuedBatteryNotification(gatt)
            return
        }
        nextChar?.let { ch -> runCatching { gatt.readCharacteristic(ch) } }
    }

    @SuppressLint("MissingPermission")
    private fun enableNextQueuedBatteryNotification(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        while (true) {
            val ch = synchronized(gattLock) {
                val idx = pendingNotifyIndices.removeFirstOrNull() ?: return
                batteryChars.getOrNull(idx)
            } ?: continue
            if (enableBatteryNotification(gatt, ch)) return
        }
    }

    private fun handleGattBatteryValue(index: Int, level: Int) {
        val snapshot = synchronized(gattLock) {
            if (batteryChars.size >= 2) {
                gattBatteryValues[index] = level.coerceIn(0, 100)
                Triple(gattBatteryValues[0], gattBatteryValues[1], gattBatteryValues[2])
            } else {
                null
            }
        }
        if (snapshot != null) {
            updateSplitBattery(snapshot.first, snapshot.second, snapshot.third, BatterySource.GATT)
        } else {
            updateBattery(level, BatterySource.GATT)
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableBatteryNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): Boolean {
        if (!hasConnectPermission()) return false
        val canNotify = (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
        if (!canNotify) return false

        return runCatching {
            gatt.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(CCCD_UUID) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(
                    descriptor,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                ) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
        activeGattAddress = null
        synchronized(gattLock) {
            batteryChars = emptyList()
            pendingBatteryReadIndices.clear()
            pendingNotifyIndices.clear()
            gattBatteryValues.clear()
        }
    }

    private fun updateSplitBattery(
        left: Int?,
        right: Int?,
        caseBat: Int?,
        source: BatterySource,
        leftCharging: Boolean? = null,
        rightCharging: Boolean? = null,
        caseCharging: Boolean? = null
    ) {
        mainHandler.post {
            _headsetInfo.update { current ->
                val newLeft = left?.coerceIn(0, 100) ?: current.leftBatteryPercent
                val newRight = right?.coerceIn(0, 100) ?: current.rightBatteryPercent
                val newCase = caseBat?.coerceIn(0, 100) ?: current.caseBatteryPercent
                val minEar = listOfNotNull(newLeft, newRight).minOrNull() ?: current.batteryPercent
                val keepPrimarySource =
                    (current.batterySource == BatterySource.HUAWEI_SPP || current.batterySource == BatterySource.OPPO_SPP) &&
                        source != current.batterySource &&
                        source != BatterySource.HUAWEI_SPP &&
                        source != BatterySource.OPPO_SPP
                val finalSource = if (keepPrimarySource) current.batterySource else source
                current.copy(
                    batteryPercent = minEar,
                    leftBatteryPercent = newLeft,
                    rightBatteryPercent = newRight,
                    caseBatteryPercent = newCase,
                    leftCharging = leftCharging ?: current.leftCharging,
                    rightCharging = rightCharging ?: current.rightCharging,
                    caseCharging = caseCharging ?: current.caseCharging,
                    isSplitBatteryIndependent = (newLeft != null || newRight != null),
                    batterySource = finalSource,
                    lastUpdatedMillis = System.currentTimeMillis(),
                    statusNote = "左右耳独立上报（来源：${finalSource.label}）"
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBleBatteryAdvBurst() {
        if (advBatteryScanActive) return
        val hasScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else true
        if (!hasScan) return
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        val ok = runCatching { scanner.startScan(null, settings, bleAdvBatteryCallback) }.isSuccess
        if (ok) {
            advBatteryScanActive = true
            mainHandler.removeCallbacks(stopAdvBurstRunnable)
            mainHandler.postDelayed(stopAdvBurstRunnable, 10_000L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleBatteryAdvBurst() {
        mainHandler.removeCallbacks(stopAdvBurstRunnable)
        if (!advBatteryScanActive) return
        advBatteryScanActive = false
        runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleAdvBatteryCallback) }
    }

    /**
     * Parses HFP vendor-specific AT battery reports (+IPHONEACCEV & +XEVENT) directly from
     * BluetoothHeadset broadcasts — works even on ROMs whose native status bar ignores them!
     */
    private fun handleVendorSpecificBatteryEvent(intent: Intent) {
        val cmd = intent.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD) ?: return
        @Suppress("DEPRECATION")
        val args = intent.extras?.get(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS) as? Array<*> ?: return
        if (cmd.equals("+IPHONEACCEV", ignoreCase = true) && args.size >= 3) {
            // Format: count, key1, val1, key2, val2... (key 1 = battery 0..9 => (val+1)*10%)
            var i = 1
            while (i + 1 < args.size) {
                val key = (args[i] as? Number)?.toInt() ?: args[i]?.toString()?.toIntOrNull()
                val value = (args[i + 1] as? Number)?.toInt() ?: args[i + 1]?.toString()?.toIntOrNull()
                if (key == 1 && value != null && value in 0..9) {
                    updateBattery(((value + 1) * 10).coerceIn(0, 100), BatterySource.HFP_VENDOR)
                    return
                }
                i += 2
            }
        } else if (cmd.equals("+VDBTY", ignoreCase = true) && args.size >= 3) {
            // OPPO / OnePlus / realme HFP vendor battery: [count, id1, pct1, ...] (1=L, 2=R, 3=Case)
            var left: Int? = null
            var right: Int? = null
            var caseBat: Int? = null
            var i = 1
            while (i + 1 < args.size) {
                val id = (args[i] as? Number)?.toInt() ?: args[i]?.toString()?.toIntOrNull()
                val pct = (args[i + 1] as? Number)?.toInt() ?: args[i + 1]?.toString()?.toIntOrNull()
                if (pct != null && pct in 1..100) {
                    when (id) {
                        1 -> left = pct
                        2 -> right = pct
                        3 -> caseBat = pct
                    }
                }
                i += 2
            }
            if (left != null || right != null || caseBat != null) {
                updateSplitBattery(left, right, caseBat, BatterySource.HFP_VENDOR)
            }
        } else if (cmd.equals("+XEVENT", ignoreCase = true) && args.size >= 3) {
            val tag = args[0]?.toString() ?: return
            if (tag.equals("BATTERY", ignoreCase = true)) {
                val lvl = (args[1] as? Number)?.toInt() ?: args[1]?.toString()?.toIntOrNull()
                val scale = (args[2] as? Number)?.toInt() ?: args[2]?.toString()?.toIntOrNull() ?: 9
                if (lvl != null && scale > 0) {
                    val pct = ((lvl.toFloat() / scale.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    updateBattery(pct, BatterySource.HFP_VENDOR)
                }
            }
        }
    }

    private fun updateBattery(level: Int, source: BatterySource) {
        mainHandler.post {
            _headsetInfo.update { current ->
                if (source == BatterySource.REFLECTION &&
                    current.batteryPercent != null &&
                    current.batterySource != BatterySource.REFLECTION
                ) {
                    return@update current
                }
                val keepSplit = current.isSplitBatteryIndependent &&
                    (current.batterySource == BatterySource.GATT ||
                        current.batterySource == BatterySource.HUAWEI_SPP ||
                        current.batterySource == BatterySource.OPPO_SPP ||
                        current.leftBatteryPercent != null)
                current.copy(
                    batteryPercent = level.coerceIn(0, 100),
                    batterySource = if (keepSplit) current.batterySource else source,
                    lastUpdatedMillis = System.currentTimeMillis(),
                    statusNote = if (keepSplit) {
                        "左右耳独立上报（来源：${current.batterySource.label}）"
                    } else {
                        "已连接（电量来源：${source.label}）"
                    }
                )
            }
        }
    }

    private fun findActiveBluetoothOutputRoute(): String? {
        val outputs = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: return null
        val btDevice = outputs.firstOrNull { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                else -> false
            }
        } ?: return null

        val routeName = when (btDevice.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP 输出"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙 SCO 通话输出"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "LE Audio 耳机输出"
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> "LE Audio 音频输出"
            AudioDeviceInfo.TYPE_BLE_BROADCAST -> "LE Audio 广播输出"
            else -> "蓝牙音频输出"
        }
        val product = btDevice.productName?.toString()?.takeIf { it.isNotBlank() }
        return if (product != null) "$routeName · $product" else routeName
    }

    private fun readBatteryViaReflection(device: BluetoothDevice): Int {
        return try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            (method.invoke(device) as? Int) ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    /**
     * Reads Android hidden BluetoothDevice.getMetadata(key) for untethered earbuds:
     * 10 = LEFT_BATTERY, 11 = RIGHT_BATTERY, 12 = CASE_BATTERY.
     */
    private fun readSplitBatteryViaMetadata(device: BluetoothDevice): Triple<Int?, Int?, Int?> {
        return try {
            val method = device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
            fun fetch(key: Int): Int? {
                val bytes = method.invoke(device, key) as? ByteArray ?: return null
                val parsed = String(bytes, Charsets.UTF_8).trim().toIntOrNull() ?: return null
                return parsed.takeIf { it in 0..100 }
            }
            Triple(fetch(10), fetch(11), fetch(12))
        } catch (_: Throwable) {
            Triple(null, null, null)
        }
    }

    private fun parseBatteryBytes(value: ByteArray): Int? {
        if (value.isEmpty()) return null
        val level = value[0].toInt() and 0xFF
        return level.takeIf { it in 0..100 }
    }

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String? {
        return runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun safeAddress(device: BluetoothDevice): String? {
        return runCatching { device.address }.getOrNull()
    }

    private fun Intent.parcelableDevice(key: String): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(key, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(key)
        }
    }

    companion object {
        private const val ACTION_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL"
        private const val ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED =
            "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
        private const val ACTION_A2DP_ACTIVE_DEVICE_CHANGED =
            "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        private const val ACTION_HEADSET_ACTIVE_DEVICE_CHANGED =
            "android.bluetooth.headset.profile.action.ACTIVE_DEVICE_CHANGED"

        private val BATTERY_SERVICE_UUID: UUID =
            UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        private val BATTERY_LEVEL_CHAR_UUID: UUID =
            UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        private val CCCD_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
