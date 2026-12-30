package com.example.calmbuds.bluetooth

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.regex.Pattern

data class CompanionPresenceState(
    val isSupported: Boolean = false,
    val associatedAddresses: Set<String> = emptySet(),
    val associatedNames: Map<String, String> = emptyMap(),
    val observingActive: Boolean = false,
    val statusNote: String = ""
) {
    fun isDeviceAssociated(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        return associatedAddresses.any { it.equals(address, ignoreCase = true) }
    }
}

/**
 * Manages Android's official CompanionDeviceManager presence observation (API 31-37).
 * Once a Bluetooth headset is associated once via the system confirmation dialog, Android
 * System Server itself watches the Bluetooth radio and wakes CalmCompanionDeviceService
 * whenever the earbuds connect — even if ColorOS / OEM killed CalmBuds from Recents!
 */
object CompanionPresenceManager {

    private const val TAG = "CalmPopup"
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(CompanionPresenceState())
    val state: StateFlow<CompanionPresenceState> = _state.asStateFlow()

    fun isSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
    }

    fun refresh(context: Context): CompanionPresenceState {
        val appCtx = context.applicationContext
        if (!isSupported(appCtx)) {
            val s = CompanionPresenceState(
                isSupported = false,
                statusNote = "当前系统不支持系统级伴侣设备唤醒"
            )
            _state.value = s
            return s
        }

        val cdm = appCtx.getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) {
            val s = CompanionPresenceState(isSupported = false, statusNote = "CompanionDeviceManager 不可用")
            _state.value = s
            return s
        }

        val addresses = linkedSetOf<String>()
        val names = linkedMapOf<String, String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val list = runCatching { cdm.myAssociations }.getOrDefault(emptyList())
            list.forEach { info ->
                val mac = info.deviceMacAddress?.toString()?.uppercase()
                if (!mac.isNullOrBlank()) {
                    addresses.add(mac)
                    val label = info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: mac
                    names[mac] = label
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val list = runCatching { cdm.associations }.getOrDefault(emptyList())
            list.forEach { mac ->
                if (!mac.isNullOrBlank()) {
                    val up = mac.uppercase()
                    addresses.add(up)
                    names[up] = up
                }
            }
        }

        val note = if (addresses.isNotEmpty()) {
            "已启用系统级开盒唤醒（已绑定 ${addresses.size} 台耳机，划掉后台也可弹出）"
        } else {
            "未绑定系统级唤醒：在 ColorOS / realme 上划掉后台后，需绑定此项才能在开盒时唤醒桌面弹窗"
        }

        val next = CompanionPresenceState(
            isSupported = true,
            associatedAddresses = addresses,
            associatedNames = names,
            observingActive = addresses.isNotEmpty(),
            statusNote = note
        )
        _state.value = next
        return next
    }

    fun ensureObservingAll(context: Context) {
        val appCtx = context.applicationContext
        if (!isSupported(appCtx)) return
        val cdm = appCtx.getSystemService(CompanionDeviceManager::class.java) ?: return

        if (Build.VERSION.SDK_INT >= 36) {
            val assocs = runCatching { cdm.myAssociations }.getOrDefault(emptyList())
            assocs.forEach { info ->
                val modernOk = runCatching {
                    val req = ObservingDevicePresenceRequest.Builder()
                        .setAssociationId(info.id)
                        .build()
                    cdm.startObservingDevicePresence(req)
                    Log.i(TAG, "Started API36+ presence observation for id=${info.id} mac=${info.deviceMacAddress}")
                    true
                }.onFailure { err ->
                    Log.w(TAG, "API36+ startObservingDevicePresence(req) failed for id=${info.id}", err)
                }.getOrDefault(false)

                if (!modernOk) {
                    val mac = info.deviceMacAddress?.toString()
                    if (!mac.isNullOrBlank()) {
                        @Suppress("DEPRECATION")
                        runCatching {
                            cdm.startObservingDevicePresence(mac)
                            Log.i(TAG, "Fallback presence observation started for $mac")
                        }.onFailure { err2 ->
                            Log.w(TAG, "Fallback startObservingDevicePresence($mac) failed", err2)
                        }
                    }
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val assocs = runCatching { cdm.myAssociations }.getOrDefault(emptyList())
            assocs.forEach { info ->
                val mac = info.deviceMacAddress?.toString() ?: return@forEach
                @Suppress("DEPRECATION")
                runCatching {
                    cdm.startObservingDevicePresence(mac)
                    Log.i(TAG, "Started presence observation for $mac")
                }.onFailure { err ->
                    Log.w(TAG, "startObservingDevicePresence($mac) failed", err)
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val macs = runCatching { cdm.associations }.getOrDefault(emptyList())
            macs.forEach { mac ->
                @Suppress("DEPRECATION")
                runCatching {
                    cdm.startObservingDevicePresence(mac)
                }
            }
        }

        refresh(appCtx)
    }

    fun requestAssociateHeadset(
        context: Context,
        deviceAddress: String?,
        onIntentSender: (IntentSender) -> Unit,
        onAssociatedImmediate: () -> Unit,
        onError: (String) -> Unit
    ) {
        val appCtx = context.applicationContext
        if (!isSupported(appCtx)) {
            onError("当前 Android 版本不支持伴侣设备绑定")
            return
        }
        val cdm = appCtx.getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) {
            onError("无法获取系统伴侣设备服务")
            return
        }

        val normalizedMac = deviceAddress?.trim()?.uppercase()?.takeIf { MAC_REGEX.matches(it) }
        val requestBuilder = AssociationRequest.Builder()
            .setSingleDevice(normalizedMac != null)
        if (normalizedMac != null) {
            requestBuilder.addDeviceFilter(
                BluetoothDeviceFilter.Builder()
                    .setAddress(normalizedMac)
                    .build()
            )
        } else {
            // Only show named Classic Bluetooth devices — never flood with anonymous BLE MAC spam
            requestBuilder.addDeviceFilter(
                BluetoothDeviceFilter.Builder()
                    .setNamePattern(Pattern.compile(".+"))
                    .build()
            )
        }
        val request = requestBuilder.build()

        val callback = object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                Log.i(TAG, "CDM onAssociationPending for $normalizedMac")
                mainHandler.post { onIntentSender(intentSender) }
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            @Deprecated("Deprecated in API 33")
            override fun onDeviceFound(chooserLauncher: IntentSender) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Log.i(TAG, "CDM onDeviceFound (legacy) for $normalizedMac")
                    mainHandler.post { onIntentSender(chooserLauncher) }
                }
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Log.i(TAG, "CDM onAssociationCreated id=${associationInfo.id} mac=${associationInfo.deviceMacAddress}")
                } else {
                    Log.i(TAG, "CDM onAssociationCreated")
                }
                ensureObservingAll(appCtx)
                mainHandler.post { onAssociatedImmediate() }
            }

            override fun onFailure(error: CharSequence?) {
                val msg = error?.toString()?.takeIf { it.isNotBlank() } ?: "未发现目标耳机，请确认耳机已连接或在附近"
                Log.w(TAG, "CDM associate failed: $msg")
                mainHandler.post { onError(msg) }
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.associate(request, ContextCompat.getMainExecutor(appCtx), callback)
            } else {
                @Suppress("DEPRECATION")
                cdm.associate(request, callback, mainHandler)
            }
        }.onFailure { err ->
            Log.e(TAG, "CDM associate threw", err)
            onError(err.localizedMessage ?: "发起系统绑定失败")
        }
    }

    private val MAC_REGEX = Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$")
}
