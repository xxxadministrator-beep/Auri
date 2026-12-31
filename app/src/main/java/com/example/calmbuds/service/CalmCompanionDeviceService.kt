package com.example.calmbuds.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.calmbuds.audio.HeadsetLocationStore
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.data.HeadsetUsageTracker

/**
 * System-bound CompanionDeviceService (API 31-37).
 * Android System Server binds this service directly whenever an associated Bluetooth headset
 * connects — even if CalmBuds was closed or swiped away from Recent Tasks (ColorOS o-kill)!
 */
@RequiresApi(Build.VERSION_CODES.S)
class CalmCompanionDeviceService : CompanionDeviceService() {

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        super.onDevicePresenceEvent(event)
        Log.i(TAG, "onDevicePresenceEvent: event=${event.event} assocId=${event.associationId}")
        val assoc = findAssociationById(event.associationId)
        val mac = assoc?.deviceMacAddress?.toString()
        val displayName = assoc?.displayName?.toString()

        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED,
            DevicePresenceEvent.EVENT_BLE_APPEARED -> {
                handleHeadsetAppeared(mac, displayName, "CDM_EVENT_${event.event}")
            }
            DevicePresenceEvent.EVENT_BT_DISCONNECTED,
            DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> {
                handleHeadsetDisappeared(mac)
            }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in API 36")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        val mac = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            associationInfo.deviceMacAddress?.toString()
        } else {
            null
        }
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            associationInfo.displayName?.toString()
        } else {
            null
        }
        handleHeadsetAppeared(mac, name, "CDM_APPEARED_INFO")
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in API 33")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            handleHeadsetAppeared(address, null, "CDM_APPEARED_LEGACY")
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in API 36")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        val mac = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            associationInfo.deviceMacAddress?.toString()
        } else {
            null
        }
        handleHeadsetDisappeared(mac)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    @Deprecated("Deprecated in API 33")
    override fun onDeviceDisappeared(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            handleHeadsetDisappeared(address)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleHeadsetAppeared(address: String?, fallbackName: String?, source: String) {
        val appCtx = applicationContext
        Log.i(TAG, "Headset appeared via $source: addr=$address name=$fallbackName")

        // 1. Immediately engage staggered ear-safe volume guard (catches A2DP & AVRCP sync!)
        SafeVolumeGuard.enforceOnConnect(appCtx, source)

        // 2. Wake tracker & revive lightweight listener service (CDM carries FGS start exemption)
        HeadsetUsageTracker.getInstance(appCtx).start()
        HeadsetLocationStore.captureSnapshotNow(appCtx, address ?: fallbackName ?: "default_headset")

        val prefs = appCtx.getSharedPreferences("calmbuds_prefs", Context.MODE_PRIVATE)
        val popupEnabled = prefs.getBoolean("connect_popup_enabled", true)

        if (popupEnabled) {
            val device = resolveBluetoothDevice(address)
            val realName = runCatching { device?.name }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: fallbackName?.takeIf { it.isNotBlank() }
                ?: "蓝牙耳机"
            val (metaL, metaR, metaC) = device?.let { readSplitMetadata(it) } ?: Triple(-1, -1, -1)
            val fallbackBat = device?.let { readBatterySafe(it) } ?: -1
            val leftBat = if (metaL in 0..100) metaL else fallbackBat
            val rightBat = if (metaR in 0..100) metaR else fallbackBat

            HeadsetPopupWindowManager.show(
                context = appCtx,
                deviceName = realName,
                leftBattery = leftBat,
                rightBattery = rightBat,
                caseBattery = metaC,
                deviceAddress = address
            )

            // Revive foreground listener so real-time volume guard & live battery stay active
            if (!HeadsetPopupListenerService.isRunning.value) {
                val svcIntent = Intent(appCtx, HeadsetPopupListenerService::class.java).apply {
                    action = HeadsetPopupListenerService.ACTION_START
                }
                runCatching { ContextCompat.startForegroundService(appCtx, svcIntent) }
            }
        }
    }

    private fun handleHeadsetDisappeared(address: String?) {
        val appCtx = applicationContext
        Log.i(TAG, "Headset disappeared via CDM: addr=$address")
        HeadsetPopupWindowManager.onHeadsetDisconnected(address, appCtx)
        HeadsetLocationStore.captureSnapshotNow(appCtx, address ?: "default_headset")
    }

    private fun findAssociationById(assocId: Int): AssociationInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val cdm = getSystemService(CompanionDeviceManager::class.java) ?: return null
        return runCatching { cdm.myAssociations.firstOrNull { it.id == assocId } }.getOrNull()
    }

    private fun resolveBluetoothDevice(address: String?): BluetoothDevice? {
        if (address.isNullOrBlank()) return null
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return runCatching { adapter.getRemoteDevice(address.uppercase()) }.getOrNull()
    }

    private fun readBatterySafe(device: BluetoothDevice): Int {
        return try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            ((method.invoke(device) as? Int) ?: -1).takeIf { it in 0..100 } ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun readSplitMetadata(device: BluetoothDevice): Triple<Int, Int, Int> {
        return try {
            val method = device.javaClass.getMethod("getMetadata", Int::class.javaPrimitiveType)
            fun fetch(key: Int): Int {
                val bytes = method.invoke(device, key) as? ByteArray ?: return -1
                return String(bytes, Charsets.UTF_8).trim().toIntOrNull()?.takeIf { it in 0..100 } ?: -1
            }
            Triple(fetch(10), fetch(11), fetch(12))
        } catch (_: Throwable) {
            Triple(-1, -1, -1)
        }
    }

    companion object {
        private const val TAG = "CalmPopup"
    }
}
