package com.example.calmbuds.model

/**
 * Source of the displayed Bluetooth headset battery reading.
 */
enum class BatterySource(val label: String) {
    GATT("GATT 0x180F"),
    BLE_ADV("BLE 广播独立解析"),
    HFP_VENDOR("HFP 厂商协议"),
    HUAWEI_SPP("华为已知协议 SPP"),
    OPPO_SPP("OPPO / 欢律协议 SPP"),
    SYSTEM_BROADCAST("系统广播"),
    REFLECTION("系统接口"),
    UNAVAILABLE("未上报")
}

/**
 * Hardware Active Noise Cancellation / Transparency mode for supported headsets.
 */
enum class AncMode(val label: String) {
    ANC("降噪"),
    OFF("关闭"),
    TRANSPARENCY("通透")
}

data class AncUiState(
    val isSupported: Boolean = false,
    val protocolName: String = "",
    val currentMode: AncMode = AncMode.OFF,
    val isSwitching: Boolean = false,
    val statusNote: String = ""
)

/**
 * Real Bluetooth headset connection & battery snapshot (including L/R/Case split support).
 */
data class HeadsetInfo(
    val hasPermission: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val profiles: List<String> = emptyList(),
    val audioRoute: String? = null,
    val batteryPercent: Int? = null,
    val leftBatteryPercent: Int? = null,
    val rightBatteryPercent: Int? = null,
    val caseBatteryPercent: Int? = null,
    val leftCharging: Boolean? = null,
    val rightCharging: Boolean? = null,
    val caseCharging: Boolean? = null,
    val isSplitBatteryIndependent: Boolean = false,
    val batterySource: BatterySource = BatterySource.UNAVAILABLE,
    val firmwareVersion: String? = null,
    val leftInEar: Boolean? = null,
    val rightInEar: Boolean? = null,
    val lastUpdatedMillis: Long = 0L,
    val statusNote: String = "未检测"
) {
    val displayLeftBattery: Int? get() = leftBatteryPercent ?: batteryPercent
    val displayRightBattery: Int? get() = rightBatteryPercent ?: batteryPercent
}

/**
 * 10-band full-spectrum Equalizer presets (32Hz – 20kHz).
 */
enum class EqPreset(val label: String, val gainsDb: List<Float>) {
    DEFAULT("默认", List(10) { 0f }),
    POP("流行", listOf(1.5f, 2.5f, 2.0f, 1.0f, 0f, 0.5f, 1.5f, 2.5f, 3.0f, 2.0f)),
    ROCK("摇滚", listOf(3.5f, 4.5f, 2.5f, 0.5f, -1.0f, -0.5f, 1.5f, 3.0f, 4.0f, 3.0f)),
    VOCAL("人声", listOf(-2.0f, -1.5f, -0.5f, 0.5f, 2.0f, 3.5f, 3.5f, 2.5f, 1.0f, 0.5f)),
    BASS_BOOST("低音增强", listOf(6.5f, 6.0f, 4.5f, 2.0f, 0.5f, 0f, 0f, 0.5f, 0.5f, 0.5f)),
    GAME("游戏", listOf(-2.5f, -1.5f, -1.0f, -1.5f, 0.5f, 1.5f, 3.5f, 4.5f, 3.0f, 2.0f)),
    CUSTOM("自定义", List(10) { 0f })
}

data class EqBandSpec(
    val title: String,
    val freqLabel: String,
    val freqHz: Float
)

val EQ_BAND_SPECS = listOf(
    EqBandSpec("极低音", "32Hz", 32f),
    EqBandSpec("低音", "64Hz", 64f),
    EqBandSpec("中低音", "125Hz", 125f),
    EqBandSpec("暖度", "250Hz", 250f),
    EqBandSpec("中频", "500Hz", 500f),
    EqBandSpec("中音", "1kHz", 1000f),
    EqBandSpec("人声", "2kHz", 2000f),
    EqBandSpec("临场", "4kHz", 4000f),
    EqBandSpec("高频", "8kHz", 8000f),
    EqBandSpec("极高频", "20kHz", 20000f)
)

/**
 * AutoEQ / Target response curves computed analytically via RBJ biquads and resampled to 64 bands.
 */
enum class AutoEqProfile(val label: String, val subtitle: String) {
    NONE("关闭 AutoEQ", "纯手动 10 段 PEQ (20Hz–20kHz)"),
    HARMAN_2019("哈曼 2019", "流行参考曲线 · 饱满低频与自然高频"),
    STUDIO_FLAT("参考监听", "平直还原 · 细节通透"),
    WARM_VOCAL("温暖人声", "柔化齿音 · 突出人声厚度"),
    DEEP_BASS("深潜低频", "增强下潜 · 不浑浊中频")
}

/**
 * Static Spatial Audio mode (Route A global coordination + Route B in-app binaural renderer).
 */
enum class SpatialAudioMode(val label: String) {
    OFF("关闭"),
    MUSIC("音乐厅"),
    CINEMA("影院模式")
}

val HEARING_TEST_FREQS_HZ = listOf(250, 500, 1000, 2000, 4000, 8000)

data class HearingProfile(
    val leftThresholdsDb: List<Float> = List(6) { 0f },   // Relative hearing threshold offset 0..30 dB
    val rightThresholdsDb: List<Float> = List(6) { 0f },
    val compensationEnabled: Boolean = false,
    val strengthPercent: Int = 60,                        // 0..100% compensation intensity
    val isCalibrated: Boolean = false
)

data class EqUiState(
    val enabled: Boolean = true,
    val preset: EqPreset = EqPreset.DEFAULT,
    val autoEqProfile: AutoEqProfile = AutoEqProfile.NONE,
    val bandGainsDb: List<Float> = List(EQ_BAND_SPECS.size) { 0f }, // Range -10f..+10f dB
    val channelBalance: Float = 0f,                             // -1.0 (Full Left) .. 0.0 (Center) .. +1.0 (Full Right)
    val globalFallbackEnabled: Boolean = true,                  // Session 0 compatibility fallback toggle
    val activeSessionCount: Int = 0,
    val activeSessionLabel: String = "全局混音兜底 (Session 0)",
    val preAmpCutDb: Float = 0f,                                // Pure digital anti-clipping headroom
    val hearingProfile: HearingProfile = HearingProfile(),
    val spatialMode: SpatialAudioMode = SpatialAudioMode.OFF,
    val systemSpatialActive: Boolean = false,
    val systemMonoEnabled: Boolean = false,
    val systemBalanceOffset: Float = 0f,
    val fittedCurvePreviewDb: List<Float> = List(32) { 0f },    // Live 32-pt RBJ fitted curve for UI display
    val engineStatus: String = "就绪"
)

/**
 * Find My Earbuds playback channel selector.
 */
enum class FindEarbudsChannel(val label: String) {
    LEFT("仅左耳响"),
    RIGHT("仅右耳响"),
    BOTH("双耳同时响")
}

data class FindEarbudsUiState(
    val isRinging: Boolean = false,
    val ringRampProgress: Float = 0f,
    val channel: FindEarbudsChannel = FindEarbudsChannel.BOTH,
    val rssiDbm: Int? = null,
    val heatLevel: Float = 0f, // 0f (cold/far) .. 1f (hot/very close)
    val estimatedMeters: Float? = null,
    val signalTrend: String = "",
    val rssiSource: String = "",
    val distanceLabel: String = "等待测距",
    val isScanningRadar: Boolean = false,
    val isBluetoothAudioReady: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val addressLabel: String = "暂未获取位置",
    val locationTimeLabel: String = "",
    val statusNote: String = "仅通过蓝牙耳机播放渐进式高频铃声（10 秒内由小到大），不会通过手机外放，防止误触震伤耳朵。"
)
