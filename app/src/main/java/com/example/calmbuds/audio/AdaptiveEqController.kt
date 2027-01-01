package com.example.calmbuds.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.AutoEqProfile
import com.example.calmbuds.model.EQ_BAND_SPECS
import com.example.calmbuds.model.EqPreset
import com.example.calmbuds.model.EqUiState
import com.example.calmbuds.model.HearingProfile
import com.example.calmbuds.model.SpatialAudioMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Stereo 64-band DynamicsProcessing effect holder for a single audioSessionId.
 *
 * Android 16/17 AIDL Audio Effect HAL best-practice pipeline:
 * 1. TRUE 2-channel stereo (`channelCount = 2`) — never collapses stereo to mono!
 * 2. 64 logarithmic PreEQ bands fitted analytically via RBJ Audio EQ Cookbook.
 * 3. Independent Left (Channel 0) and Right (Channel 1) PreEQ + inputGain balance.
 * 4. Pure digital anti-clipping: `inputGain = -G_max` + built-in Limiter (`-0.5 dB` threshold).
 *    NEVER touches `AudioManager.setStreamVolume()`.
 */
class AdaptiveEqController(
    val audioSessionId: Int = 0
) {
    private var processor: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var engineMode: Mode = Mode.OFF

    private enum class Mode {
        OFF,
        DYNAMICS_PROCESSING,
        EQUALIZER,
        UNSUPPORTED
    }

    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            release()
            return
        }
        ensureInitialized()
        processor?.let { runCatching { it.enabled = true } }
        fallbackEq?.let { runCatching { it.enabled = true } }
    }

    fun applyFittedStereoCurve(
        curve: RbjPeqCurveFitter.FittedStereoCurve,
        channelBalance: Float,
        enabled: Boolean,
        extraAttenuationDb: Float = 0f
    ) {
        if (!enabled) {
            release()
            return
        }
        ensureInitialized()

        when (engineMode) {
            Mode.DYNAMICS_PROCESSING -> {
                val dp = processor ?: return
                val count = curve.cutoffFrequenciesHz.size

                val leftEq = DynamicsProcessing.Eq(true, true, count)
                val rightEq = DynamicsProcessing.Eq(true, true, count)
                for (i in 0 until count) {
                    val f = curve.cutoffFrequenciesHz[i]
                    leftEq.getBand(i).apply {
                        cutoffFrequency = f
                        gain = curve.leftGainsDb[i]
                        isEnabled = true
                    }
                    rightEq.getBand(i).apply {
                        cutoffFrequency = f
                        gain = curve.rightGainsDb[i]
                        isEnabled = true
                    }
                }

                // Pure digital anti-clipping (-G_max) + non-boosting balance attenuation + hard safety clamp
                val bal = channelBalance.coerceIn(-1f, 1f)
                val leftBalAtten = if (bal > 0f) -bal * 12f else 0f
                val rightBalAtten = if (bal < 0f) bal * 12f else 0f
                val safetyCut = extraAttenuationDb.coerceIn(-36f, 0f)
                val leftInGain = (curve.preAmpCutDb + leftBalAtten + safetyCut).coerceIn(-36f, 0f)
                val rightInGain = (curve.preAmpCutDb + rightBalAtten + safetyCut).coerceIn(-36f, 0f)

                val limiter = DynamicsProcessing.Limiter(
                    true,     // inUse
                    true,     // enabled
                    0,        // linkGroup (stereo-linked limiting preserves stereo imaging!)
                    1.5f,     // attackTime ms
                    60.0f,    // releaseTime ms
                    10.0f,    // ratio 10:1 brickwall-style protection
                    -0.5f,    // threshold -0.5 dB
                    0.0f      // postGain 0 dB
                )

                val ok = runCatching {
                    dp.setInputGainbyChannel(0, leftInGain)
                    dp.setInputGainbyChannel(1, rightInGain)
                    dp.setPreEqByChannelIndex(0, leftEq)
                    dp.setPreEqByChannelIndex(1, rightEq)
                    dp.setLimiterAllChannelsTo(limiter)
                    dp.enabled = true
                }.isSuccess

                if (!ok) {
                    tryFallbackEqualizer(curve)
                }
            }

            Mode.EQUALIZER -> applyFallbackEqualizer(curve)
            else -> Unit
        }
    }

    fun isUsingDynamicsProcessing(): Boolean = engineMode == Mode.DYNAMICS_PROCESSING
    fun isUnsupported(): Boolean = engineMode == Mode.UNSUPPORTED

    fun statusText(): String = when (engineMode) {
        Mode.DYNAMICS_PROCESSING -> "64 段 RBJ PEQ · Limiter -0.5dB"
        Mode.EQUALIZER -> "系统兼容 Equalizer"
        Mode.UNSUPPORTED -> "当前会话不支持音效"
        Mode.OFF -> "已关闭"
    }

    fun release() {
        runCatching {
            processor?.enabled = false
            processor?.release()
        }
        runCatching {
            fallbackEq?.enabled = false
            fallbackEq?.release()
        }
        processor = null
        fallbackEq = null
        engineMode = Mode.OFF
    }

    private fun ensureInitialized() {
        if (engineMode != Mode.OFF) return

        // CRITICAL: channelCount = 2 (stereo) so L/R never collapse to mono!
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,                                // Stereo: Channel 0 (L) + Channel 1 (R)
            true,                             // preEqInUse
            RbjPeqCurveFitter.BAND_COUNT,     // 64 high-density logarithmic bands
            false,                            // mbcInUse
            0,
            false,                            // postEqInUse
            0,
            true                              // limiterInUse (-0.5 dB anti-clipping)
        ).build()

        val dp = runCatching {
            DynamicsProcessing(0, audioSessionId, config).apply { enabled = true }
        }.getOrNull()

        if (dp != null) {
            processor = dp
            engineMode = Mode.DYNAMICS_PROCESSING
            return
        }

        val eq = runCatching {
            Equalizer(0, audioSessionId).apply { enabled = true }
        }.getOrNull()

        if (eq != null) {
            fallbackEq = eq
            engineMode = Mode.EQUALIZER
        } else {
            engineMode = Mode.UNSUPPORTED
        }
    }

    private fun tryFallbackEqualizer(curve: RbjPeqCurveFitter.FittedStereoCurve) {
        runCatching { processor?.release() }
        processor = null
        val eq = runCatching { Equalizer(0, audioSessionId).apply { enabled = true } }.getOrNull()
        if (eq != null) {
            fallbackEq = eq
            engineMode = Mode.EQUALIZER
            applyFallbackEqualizer(curve)
        } else {
            engineMode = Mode.UNSUPPORTED
        }
    }

    private fun applyFallbackEqualizer(curve: RbjPeqCurveFitter.FittedStereoCurve) {
        val eq = fallbackEq ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val count = eq.numberOfBands.toInt()
            for (b in 0 until count) {
                val freqHz = eq.getCenterFreq(b.toShort()) / 1000f
                val targetDb = nearestCurveGainDb(freqHz, curve)
                val targetMb = (targetDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), targetMb)
            }
            eq.enabled = true
        }
    }

    private fun nearestCurveGainDb(freqHz: Float, curve: RbjPeqCurveFitter.FittedStereoCurve): Float {
        var bestIdx = 0
        var bestDiff = Float.MAX_VALUE
        for (i in curve.cutoffFrequenciesHz.indices) {
            val diff = abs(curve.cutoffFrequenciesHz[i] - freqHz)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = i
            }
        }
        return (curve.leftGainsDb[bestIdx] + curve.rightGainsDb[bestIdx]) * 0.5f
    }
}

/**
 * Multi-layer global Equalizer + Hearing Compensation + Channel Balance + Spatial EQ orchestrator:
 * - Listens to ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION / CLOSE to dynamically bind real player sessions.
 * - Retains sessionId = 0 strictly as an optional user-toggleable compatibility fallback.
 * - Uses 64-band RBJ curve fitting, independent L/R channels, -G_max digital headroom & -0.5 dB Limiter.
 * - Can temporarily bypass itself during single-ear acoustic cleaning / find-earbuds / hearing tests so
 *   zero cross-channel processing interferes with pure single-ear playback.
 */
class EqualizerManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val sessionControllers = ConcurrentHashMap<Int, AdaptiveEqController>()
    private val sessionPackages = ConcurrentHashMap<Int, String>()
    private val sessionOpenedAtMs = ConcurrentHashMap<Int, Long>()
    private var globalFallbackController: AdaptiveEqController? = null

    private val applyScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var debouncedApplyJob: Job? = null
    private val bypassLock = Any()
    private val bypassReasons = mutableSetOf<String>()
    @Volatile
    private var safetyAttenuationDb: Float = 0f
    private var sessionReceiverRegistered = false

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<EqUiState> = _uiState.asStateFlow()

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR)
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME).orEmpty()
            if (sessionId <= 0 || pkg == appContext.packageName) return

            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    sessionPackages[sessionId] = pkg
                    sessionOpenedAtMs[sessionId] = System.currentTimeMillis()
                    val ctrl = sessionControllers.computeIfAbsent(sessionId) { AdaptiveEqController(it) }
                    applyScope.launch { applyCurrentToController(ctrl) }
                    refreshSessionStatus()
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    sessionPackages.remove(sessionId)
                    sessionOpenedAtMs.remove(sessionId)
                    sessionControllers.remove(sessionId)?.release()
                    refreshSessionStatus()
                }
            }
        }
    }

    init {
        registerSessionListener()
        refreshSystemAccessibilityFlags()
        scheduleApply(immediate = true)
    }

    private fun registerSessionListener() {
        if (sessionReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                sessionReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            sessionReceiverRegistered = true
        }
    }

    /**
     * Reference-counted temporary bypass while single-ear tools (Acoustic Cleaner,
     * Find Earbuds, Hearing Test) are actively running so overlapping transitions never
     * accidentally re-enable cross-channel processing early.
     */
    fun setTemporarilyBypassed(reason: String, bypassed: Boolean) {
        val changed = synchronized(bypassLock) {
            if (bypassed) bypassReasons.add(reason) else bypassReasons.remove(reason)
        }
        if (changed) scheduleApply(immediate = true)
    }

    /**
     * Immediate digital safety attenuation (up to -36 dB) driven by SafeVolumeGuard whenever
     * hardware volume briefly climbs past the user's ceiling before setStreamVolume snaps it back.
     */
    fun setSafetyAttenuationDb(attenuationDb: Float) {
        val clamped = attenuationDb.coerceIn(-36f, 0f)
        if (abs(safetyAttenuationDb - clamped) < 0.1f) return
        safetyAttenuationDb = clamped
        scheduleApply(immediate = true)
    }

    private fun isTemporarilyBypassed(): Boolean = synchronized(bypassLock) {
        bypassReasons.isNotEmpty()
    }

    fun refreshSystemAccessibilityFlags() {
        val cr = appContext.contentResolver
        val mono = runCatching { Settings.System.getInt(cr, "master_mono", 0) == 1 }.getOrDefault(false)
        val balance = runCatching { Settings.System.getFloat(cr, "master_balance", 0f) }.getOrDefault(0f)
        _uiState.update {
            it.copy(systemMonoEnabled = mono, systemBalanceOffset = balance)
        }
    }

    fun selectPreset(preset: EqPreset) {
        if (preset == EqPreset.CUSTOM) return
        val gains = preset.gainsDb.toList()
        _uiState.update { it.copy(preset = preset, bandGainsDb = gains) }
        saveState()
        scheduleApply(immediate = true)
    }

    fun selectAutoEqProfile(profile: AutoEqProfile) {
        _uiState.update { it.copy(autoEqProfile = profile) }
        saveState()
        scheduleApply(immediate = true)
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0 until EQ_BAND_SPECS.size) return
        val clamped = gainDb.coerceIn(-10f, 10f)
        val updated = _uiState.value.bandGainsDb.toMutableList()
        while (updated.size < EQ_BAND_SPECS.size) updated.add(0f)
        updated[bandIndex] = clamped
        _uiState.update { it.copy(preset = EqPreset.CUSTOM, bandGainsDb = updated) }
        saveState()
        scheduleApply(immediate = false)
    }

    fun setChannelBalance(balance: Float) {
        val clamped = balance.coerceIn(-1f, 1f)
        val snapped = if (abs(clamped) < 0.04f) 0f else clamped
        _uiState.update { it.copy(channelBalance = snapped) }
        saveState()
        scheduleApply(immediate = false)
    }

    fun setGlobalFallbackEnabled(enabled: Boolean) {
        _uiState.update { it.copy(globalFallbackEnabled = enabled) }
        saveState()
        scheduleApply(immediate = true)
    }

    fun setEnabled(enabled: Boolean) {
        _uiState.update { it.copy(enabled = enabled) }
        saveState()
        scheduleApply(immediate = true)
    }

    fun updateHearingProfile(profile: HearingProfile) {
        _uiState.update { it.copy(hearingProfile = profile) }
        saveState()
        scheduleApply(immediate = true)
    }

    fun setSpatialMode(mode: SpatialAudioMode, systemSpatialActive: Boolean) {
        _uiState.update {
            it.copy(spatialMode = mode, systemSpatialActive = systemSpatialActive)
        }
        saveState()
        scheduleApply(immediate = true)
    }

    fun updateSystemSpatialActive(active: Boolean) {
        if (_uiState.value.systemSpatialActive == active) return
        _uiState.update { it.copy(systemSpatialActive = active) }
        scheduleApply(immediate = true)
    }

    private fun scheduleApply(immediate: Boolean) {
        debouncedApplyJob?.cancel()
        debouncedApplyJob = applyScope.launch {
            if (!immediate) delay(35L)
            applyAll()
        }
    }

    private fun isEffectivelyFlat(state: EqUiState): Boolean {
        val hasManualEq = state.enabled && (
            state.bandGainsDb.any { abs(it) >= 0.05f } || state.autoEqProfile != AutoEqProfile.NONE
            )
        val hasHearing = state.hearingProfile.compensationEnabled &&
            state.hearingProfile.isCalibrated &&
            state.hearingProfile.strengthPercent > 0
        val hasBalance = abs(state.channelBalance) >= 0.04f
        val hasSpatial = state.spatialMode != SpatialAudioMode.OFF
        val hasSafetyCut = safetyAttenuationDb < -0.1f
        return !hasManualEq && !hasHearing && !hasBalance && !hasSpatial && !hasSafetyCut
    }

    private fun shouldEngineRun(state: EqUiState): Boolean {
        if (isTemporarilyBypassed()) return false
        return !isEffectivelyFlat(state)
    }

    private fun pruneDeadSessionsIfNeeded() {
        val am = appContext.getSystemService(android.media.AudioManager::class.java)
        val isPlaying = runCatching { am?.isMusicActive == true }.getOrDefault(false)
        val now = System.currentTimeMillis()
        val toRemove = ArrayList<Int>()
        sessionControllers.forEach { (id, ctrl) ->
            val openedAt = sessionOpenedAtMs[id] ?: now
            val staleIdle = !isPlaying && (now - openedAt) > 30L * 60L * 1000L
            if (ctrl.isUnsupported() || staleIdle) {
                toRemove.add(id)
            }
        }
        toRemove.forEach { id ->
            sessionPackages.remove(id)
            sessionOpenedAtMs.remove(id)
            sessionControllers.remove(id)?.release()
        }
    }

    private fun buildCurrentCurve(state: EqUiState): RbjPeqCurveFitter.FittedStereoCurve {
        val manualBands = if (state.enabled) {
            FloatArray(EQ_BAND_SPECS.size) { idx -> state.bandGainsDb.getOrElse(idx) { 0f } }
        } else {
            FloatArray(EQ_BAND_SPECS.size) { 0f }
        }
        val autoEq = if (state.enabled) state.autoEqProfile else AutoEqProfile.NONE
        return RbjPeqCurveFitter.fitStereoCurve(
            userBandsDb = manualBands,
            autoEqProfile = autoEq,
            spatialMode = state.spatialMode,
            systemSpatialActive = state.systemSpatialActive,
            hearingProfile = state.hearingProfile
        )
    }

    private fun applyCurrentToController(ctrl: AdaptiveEqController) {
        val state = _uiState.value
        val active = shouldEngineRun(state)
        val curve = buildCurrentCurve(state)
        ctrl.applyFittedStereoCurve(curve, state.channelBalance, active, safetyAttenuationDb)
    }

    private fun applyAll() {
        pruneDeadSessionsIfNeeded()
        val state = _uiState.value
        val active = shouldEngineRun(state)
        val curve = buildCurrentCurve(state)
        val safetyCut = safetyAttenuationDb

        // Apply to every dynamically bound third-party player session
        sessionControllers.values.forEach { ctrl ->
            ctrl.applyFittedStereoCurve(curve, state.channelBalance, active, safetyCut)
        }

        // Apply or release optional session 0 global compatibility fallback
        val useGlobal = active && state.globalFallbackEnabled && sessionControllers.isEmpty()
        if (useGlobal) {
            val g = globalFallbackController ?: AdaptiveEqController(0).also { globalFallbackController = it }
            g.applyFittedStereoCurve(curve, state.channelBalance, true, safetyCut)
        } else {
            globalFallbackController?.release()
            globalFallbackController = null
        }

        val sampleStatus = sessionControllers.values.firstOrNull()?.statusText()
            ?: globalFallbackController?.statusText()
            ?: when {
                isTemporarilyBypassed() -> "单耳测试中暂停"
                isEffectivelyFlat(state) -> "直通待机（平直零增益）"
                else -> "已关闭"
            }

        _uiState.update {
            it.copy(
                preAmpCutDb = curve.preAmpCutDb,
                fittedCurvePreviewDb = curve.preview32Db,
                engineStatus = sampleStatus
            )
        }
        refreshSessionStatus()
    }

    private fun refreshSessionStatus() {
        val count = sessionControllers.size
        val label = when {
            count > 0 -> {
                val firstId = sessionControllers.keys.firstOrNull()
                val pkg = firstId?.let { sessionPackages[it] }.orEmpty().substringAfterLast('.')
                if (pkg.isNotBlank()) "已绑定会话 #$firstId ($pkg)" else "已绑定 $count 个播放器会话"
            }
            _uiState.value.globalFallbackEnabled -> "全局混音兜底 (Session 0)"
            else -> "等待播放器启动会话…"
        }
        _uiState.update {
            it.copy(activeSessionCount = count, activeSessionLabel = label)
        }
    }

    private fun loadInitialState(): EqUiState {
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val presetName = prefs.getString(KEY_PRESET, EqPreset.DEFAULT.name)
        val preset = runCatching { EqPreset.valueOf(presetName ?: "") }.getOrDefault(EqPreset.DEFAULT)
        val autoEqName = prefs.getString(KEY_AUTO_EQ, AutoEqProfile.NONE.name)
        val autoEq = runCatching { AutoEqProfile.valueOf(autoEqName ?: "") }.getOrDefault(AutoEqProfile.NONE)
        val spatialName = prefs.getString(KEY_SPATIAL, SpatialAudioMode.OFF.name)
        val spatial = runCatching { SpatialAudioMode.valueOf(spatialName ?: "") }.getOrDefault(SpatialAudioMode.OFF)
        val isSchema10 = prefs.getBoolean(KEY_BAND_SCHEMA_10, false)
        val gains = if (isSchema10) {
            List(EQ_BAND_SPECS.size) { idx ->
                prefs.getFloat("${KEY_BAND_PREFIX}$idx", preset.gainsDb.getOrElse(idx) { 0f })
            }
        } else if (preset != EqPreset.CUSTOM) {
            preset.gainsDb.toList()
        } else {
            // Smooth migration from legacy 5-band (60, 250, 1k, 4k, 12k) to 10-band (32..20k)
            val o0 = prefs.getFloat("${KEY_BAND_PREFIX}0", 0f)
            val o1 = prefs.getFloat("${KEY_BAND_PREFIX}1", 0f)
            val o2 = prefs.getFloat("${KEY_BAND_PREFIX}2", 0f)
            val o3 = prefs.getFloat("${KEY_BAND_PREFIX}3", 0f)
            val o4 = prefs.getFloat("${KEY_BAND_PREFIX}4", 0f)
            listOf(
                o0,
                o0,
                (o0 + o1) * 0.5f,
                o1,
                (o1 + o2) * 0.5f,
                o2,
                (o2 + o3) * 0.5f,
                o3,
                (o3 + o4) * 0.5f,
                o4
            )
        }
        val balance = prefs.getFloat(KEY_BALANCE, 0f).coerceIn(-1f, 1f)
        val globalFallback = prefs.getBoolean(KEY_GLOBAL_FALLBACK, true)

        val leftT = List(6) { i -> prefs.getFloat("hear_l_$i", 0f) }
        val rightT = List(6) { i -> prefs.getFloat("hear_r_$i", 0f) }
        val hearing = HearingProfile(
            leftThresholdsDb = leftT,
            rightThresholdsDb = rightT,
            compensationEnabled = prefs.getBoolean("hear_enabled", false),
            strengthPercent = prefs.getInt("hear_strength", 60).coerceIn(0, 100),
            isCalibrated = prefs.getBoolean("hear_calibrated", false)
        )

        return EqUiState(
            enabled = enabled,
            preset = preset,
            autoEqProfile = autoEq,
            bandGainsDb = gains,
            channelBalance = balance,
            globalFallbackEnabled = globalFallback,
            hearingProfile = hearing,
            spatialMode = spatial
        )
    }

    private fun saveState() {
        val s = _uiState.value
        prefs.edit().apply {
            putBoolean(KEY_ENABLED, s.enabled)
            putString(KEY_PRESET, s.preset.name)
            putString(KEY_AUTO_EQ, s.autoEqProfile.name)
            putString(KEY_SPATIAL, s.spatialMode.name)
            putFloat(KEY_BALANCE, s.channelBalance)
            putBoolean(KEY_GLOBAL_FALLBACK, s.globalFallbackEnabled)
            putBoolean(KEY_BAND_SCHEMA_10, true)
            s.bandGainsDb.forEachIndexed { idx, v -> putFloat("${KEY_BAND_PREFIX}$idx", v) }
            putBoolean("hear_enabled", s.hearingProfile.compensationEnabled)
            putInt("hear_strength", s.hearingProfile.strengthPercent)
            putBoolean("hear_calibrated", s.hearingProfile.isCalibrated)
            s.hearingProfile.leftThresholdsDb.forEachIndexed { idx, v -> putFloat("hear_l_$idx", v) }
            s.hearingProfile.rightThresholdsDb.forEachIndexed { idx, v -> putFloat("hear_r_$idx", v) }
            apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "calmbuds_eq_prefs"
        private const val KEY_ENABLED = "eq_enabled"
        private const val KEY_PRESET = "eq_preset"
        private const val KEY_AUTO_EQ = "eq_auto_profile"
        private const val KEY_SPATIAL = "eq_spatial_mode"
        private const val KEY_BALANCE = "eq_channel_balance"
        private const val KEY_GLOBAL_FALLBACK = "eq_global_fallback"
        private const val KEY_BAND_PREFIX = "eq_band_"
        private const val KEY_BAND_SCHEMA_10 = "eq_band_schema_10"

        @Volatile
        private var instance: EqualizerManager? = null

        fun getInstance(context: Context): EqualizerManager {
            return instance ?: synchronized(this) {
                instance ?: EqualizerManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
