package com.example.calmbuds

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import com.example.calmbuds.audio.AcousticCleanerController
import com.example.calmbuds.audio.FindEarbudsController
import com.example.calmbuds.audio.HearingTestEngine
import com.example.calmbuds.audio.SpatialAudioController
import com.example.calmbuds.bluetooth.HeadsetPairingManager
import com.example.calmbuds.data.CalendarScheduleRepository
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.service.AppUpdateManager

/**
 * Retains active audio tools, Bluetooth pairing manager, and calendar repository across
 * configuration changes (screen rotation, dark/light toggle, foldable unfold) so ongoing
 * finding chimes, acoustic cleaning, or hearing tests are never interrupted mid-session.
 */
class AuriSessionViewModel(application: Application) : AndroidViewModel(application) {

    private val appCtx = application.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    val usageTracker: HeadsetUsageTracker = HeadsetUsageTracker.getInstance(appCtx)

    val findController = FindEarbudsController(appCtx)
    val cleanerController = AcousticCleanerController(appCtx)
    val hearingTestEngine = HearingTestEngine(appCtx)
    val spatialAudioController = SpatialAudioController(appCtx)
    val calendarRepo: CalendarScheduleRepository = CalendarScheduleRepository.getInstance(appCtx)
    val appUpdateManager = AppUpdateManager(appCtx)

    val pairingManager: HeadsetPairingManager = HeadsetPairingManager(appCtx) {
        usageTracker.refreshHeadset()
        syncBondedToStats()
        mainHandler.postDelayed({ usageTracker.refreshHeadset() }, 2500L)
        mainHandler.postDelayed({ usageTracker.refreshHeadset() }, 6000L)
    }

    fun syncBondedToStats() {
        pairingManager.refreshBonded()
        usageTracker.syncBondedDevices(pairingManager.state.value.bondedAudio)
    }

    override fun onCleared() {
        mainHandler.removeCallbacksAndMessages(null)
        findController.release()
        cleanerController.release()
        hearingTestEngine.release()
        spatialAudioController.release()
        pairingManager.release()
        appUpdateManager.release()
        super.onCleared()
    }
}
