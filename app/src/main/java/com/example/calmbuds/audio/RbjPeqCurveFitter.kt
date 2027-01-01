package com.example.calmbuds.audio

import com.example.calmbuds.model.AutoEqProfile
import com.example.calmbuds.model.HEARING_TEST_FREQS_HZ
import com.example.calmbuds.model.HearingProfile
import com.example.calmbuds.model.SpatialAudioMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Analytical RBJ Audio EQ Cookbook parametric equalizer curve fitter.
 *
 * Computes the exact summed magnitude response H(e^{jw}) in dB across multiple biquad filter nodes
 * (User 10-band PEQ + AutoEQ target profile + Spatial EQ overlay), adds independent Left/Right
 * audiometric hearing compensation (capped at +9.0 dB), and resamples along a 64-band logarithmic
 * frequency axis (20 Hz .. 20 kHz) ready for DynamicsProcessing.Eq (Channels 0 & 1).
 */
object RbjPeqCurveFitter {

    const val BAND_COUNT = 64
    private const val MIN_FREQ_HZ = 20.0
    private const val MAX_FREQ_HZ = 20_000.0
    private const val SAMPLE_RATE_HZ = 48_000.0
    const val MAX_HEARING_COMP_DB = 9.0f

    enum class FilterType {
        LOW_SHELF,
        PEAKING,
        HIGH_SHELF
    }

    data class PeqNode(
        val type: FilterType,
        val freqHz: Double,
        val gainDb: Double,
        val q: Double
    )

    data class FittedStereoCurve(
        val cutoffFrequenciesHz: FloatArray,
        val leftGainsDb: FloatArray,
        val rightGainsDb: FloatArray,
        val preAmpCutDb: Float,       // <= 0f dB pure digital anti-clipping gain
        val preview32Db: List<Float>  // Combined mono-average preview for UI curve display
    )

    val logBandCutoffsHz: FloatArray = FloatArray(BAND_COUNT) { idx ->
        val frac = idx.toDouble() / (BAND_COUNT - 1).toDouble()
        (MIN_FREQ_HZ * (MAX_FREQ_HZ / MIN_FREQ_HZ).pow(frac)).toFloat()
    }

    fun fitStereoCurve(
        userBandsDb: FloatArray,
        autoEqProfile: AutoEqProfile,
        spatialMode: SpatialAudioMode,
        systemSpatialActive: Boolean,
        hearingProfile: HearingProfile,
        adaptiveSceneDeltaDb: FloatArray? = null
    ): FittedStereoCurve {
        val nodes = ArrayList<PeqNode>(24)

        // 1. User 10-band full-spectrum PEQ nodes (32Hz Low-Shelf, 64Hz..8kHz Peaking, 20kHz High-Shelf)
        val bandCentersHz = doubleArrayOf(36.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 14_500.0)
        for (idx in bandCentersHz.indices) {
            val gain = userBandsDb.getOrElse(idx) { 0f } + (adaptiveSceneDeltaDb?.getOrElse(idx) { 0f } ?: 0f)
            if (kotlin.math.abs(gain) > 0.05f) {
                val (type, q) = when (idx) {
                    0 -> FilterType.LOW_SHELF to 0.72
                    bandCentersHz.lastIndex -> FilterType.HIGH_SHELF to 0.74
                    else -> FilterType.PEAKING to 1.40
                }
                nodes.add(PeqNode(type, bandCentersHz[idx], gain.toDouble(), q))
            }
        }

        // 2. AutoEQ Target PEQ Nodes
        nodes.addAll(autoEqNodes(autoEqProfile))

        // 3. Spatial Audio Route-A Coordination Overlay
        nodes.addAll(spatialEqNodes(spatialMode, systemSpatialActive))

        // 4. Evaluate summed RBJ analytical magnitude response at all 64 logarithmic bands
        val baseGains = FloatArray(BAND_COUNT)
        for (i in 0 until BAND_COUNT) {
            val f = logBandCutoffsHz[i].toDouble()
            var sumDb = 0.0
            for (n in nodes) {
                sumDb += evalRbjMagnitudeDb(n, f)
            }
            baseGains[i] = sumDb.toFloat()
        }

        // 5. Add independent Left/Right audiometric hearing compensation in the dB domain (capped at +9 dB)
        val leftGains = FloatArray(BAND_COUNT)
        val rightGains = FloatArray(BAND_COUNT)
        val applyComp = hearingProfile.compensationEnabled && hearingProfile.isCalibrated && hearingProfile.strengthPercent > 0
        val strength = (hearingProfile.strengthPercent.coerceIn(0, 100) / 100f)

        var peakPositiveDb = 0f
        for (i in 0 until BAND_COUNT) {
            val f = logBandCutoffsHz[i].toDouble()
            val lComp = if (applyComp) {
                (interpolateHearingCompDb(hearingProfile.leftThresholdsDb, f) * strength).coerceIn(0f, MAX_HEARING_COMP_DB)
            } else 0f
            val rComp = if (applyComp) {
                (interpolateHearingCompDb(hearingProfile.rightThresholdsDb, f) * strength).coerceIn(0f, MAX_HEARING_COMP_DB)
            } else 0f

            val lTotal = (baseGains[i] + lComp).coerceIn(-15f, 15f)
            val rTotal = (baseGains[i] + rComp).coerceIn(-15f, 15f)
            leftGains[i] = lTotal
            rightGains[i] = rTotal
            peakPositiveDb = max(peakPositiveDb, max(lTotal, rTotal))
        }

        // Pure digital anti-clipping pre-amp cut: -G_max (leaves 0 dB peak before the -0.5 dB Limiter)
        val preAmpCutDb = -peakPositiveDb.coerceAtLeast(0f)

        // Downsample 64 bands -> 32 clean UI curve points
        val preview = List(32) { k ->
            val a = (leftGains[k * 2] + rightGains[k * 2]) * 0.5f
            val b = (leftGains[k * 2 + 1] + rightGains[k * 2 + 1]) * 0.5f
            (a + b) * 0.5f
        }

        return FittedStereoCurve(
            cutoffFrequenciesHz = logBandCutoffsHz,
            leftGainsDb = leftGains,
            rightGainsDb = rightGains,
            preAmpCutDb = preAmpCutDb,
            preview32Db = preview
        )
    }

    /**
     * Exact RBJ Audio EQ Cookbook digital biquad magnitude response |H(e^{j*w})| in dB.
     */
    private fun evalRbjMagnitudeDb(node: PeqNode, evalFreqHz: Double): Double {
        if (kotlin.math.abs(node.gainDb) < 1e-4) return 0.0
        val aAmp = 10.0.pow(node.gainDb / 40.0)
        val w0 = 2.0 * PI * node.freqHz / SAMPLE_RATE_HZ
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * node.q.coerceAtLeast(0.25))

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double

        when (node.type) {
            FilterType.PEAKING -> {
                b0 = 1.0 + alpha * aAmp
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * aAmp
                a0 = 1.0 + alpha / aAmp
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / aAmp
            }
            FilterType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * alpha
                b0 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * aAmp * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0)
                b2 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0)
                a2 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha
            }
            FilterType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * alpha
                b0 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * aAmp * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0)
                b2 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0)
                a2 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha
            }
        }

        // Evaluate |H(e^{jw})|^2 = |b0 + b1*e^{-jw} + b2*e^{-2jw}|^2 / |a0 + a1*e^{-jw} + a2*e^{-2jw}|^2
        val w = 2.0 * PI * evalFreqHz / SAMPLE_RATE_HZ
        val cw1 = cos(w)
        val sw1 = -sin(w)
        val cw2 = cos(2.0 * w)
        val sw2 = -sin(2.0 * w)

        val numRe = b0 + b1 * cw1 + b2 * cw2
        val numIm = b1 * sw1 + b2 * sw2
        val denRe = a0 + a1 * cw1 + a2 * cw2
        val denIm = a1 * sw1 + a2 * sw2

        val numSq = numRe * numRe + numIm * numIm
        val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        return 10.0 * log10((numSq / denSq).coerceAtLeast(1e-12))
    }

    /**
     * Smooth log-frequency interpolation of measured ear hearing threshold deltas.
     * Baseline is the ear's best (lowest) threshold, capped strictly at +9.0 dB max boost!
     */
    private fun interpolateHearingCompDb(thresholdsDb: List<Float>, freqHz: Double): Float {
        if (thresholdsDb.size != HEARING_TEST_FREQS_HZ.size) return 0f
        val minT = thresholdsDb.minOrNull() ?: 0f
        // Convert threshold elevation above best frequency into gentle half-gain audiometric boost
        val boosts = thresholdsDb.map { t -> ((t - minT) * 0.55f).coerceIn(0f, MAX_HEARING_COMP_DB) }

        val logF = ln(freqHz.coerceIn(20.0, 20000.0))
        val firstF = HEARING_TEST_FREQS_HZ.first().toDouble()
        val lastF = HEARING_TEST_FREQS_HZ.last().toDouble()
        if (freqHz <= firstF) return boosts.first() * 0.75f
        if (freqHz >= lastF) return boosts.last() * 0.75f

        for (i in 0 until HEARING_TEST_FREQS_HZ.lastIndex) {
            val f0 = HEARING_TEST_FREQS_HZ[i].toDouble()
            val f1 = HEARING_TEST_FREQS_HZ[i + 1].toDouble()
            if (freqHz in f0..f1) {
                val t = ((logF - ln(f0)) / (ln(f1) - ln(f0))).toFloat().coerceIn(0f, 1f)
                return boosts[i] * (1f - t) + boosts[i + 1] * t
            }
        }
        return 0f
    }

    private fun autoEqNodes(profile: AutoEqProfile): List<PeqNode> = when (profile) {
        AutoEqProfile.NONE -> emptyList()
        AutoEqProfile.HARMAN_2019 -> listOf(
            PeqNode(FilterType.LOW_SHELF, 95.0, 3.2, 0.71),
            PeqNode(FilterType.PEAKING, 220.0, -1.4, 1.2),
            PeqNode(FilterType.PEAKING, 3100.0, 2.2, 1.4),
            PeqNode(FilterType.PEAKING, 6500.0, -1.2, 2.2),
            PeqNode(FilterType.HIGH_SHELF, 11500.0, 1.4, 0.75)
        )
        AutoEqProfile.STUDIO_FLAT -> listOf(
            PeqNode(FilterType.PEAKING, 140.0, -1.8, 0.9),
            PeqNode(FilterType.PEAKING, 2800.0, 1.5, 1.5),
            PeqNode(FilterType.HIGH_SHELF, 10000.0, 1.2, 0.75)
        )
        AutoEqProfile.WARM_VOCAL -> listOf(
            PeqNode(FilterType.LOW_SHELF, 110.0, 1.8, 0.75),
            PeqNode(FilterType.PEAKING, 1200.0, 2.4, 1.1),
            PeqNode(FilterType.PEAKING, 2600.0, 1.8, 1.5),
            PeqNode(FilterType.PEAKING, 6800.0, -2.2, 2.4)
        )
        AutoEqProfile.DEEP_BASS -> listOf(
            PeqNode(FilterType.LOW_SHELF, 80.0, 4.8, 0.72),
            PeqNode(FilterType.PEAKING, 260.0, -1.8, 1.3),
            PeqNode(FilterType.PEAKING, 4500.0, 1.2, 1.4)
        )
    }

    private fun spatialEqNodes(mode: SpatialAudioMode, systemSpatialActive: Boolean): List<PeqNode> {
        if (mode == SpatialAudioMode.OFF) return emptyList()
        // Route A Smart Avoidance: if Android System Spatializer is ON, emit ultra-light tonal tint only!
        if (systemSpatialActive) {
            return when (mode) {
                SpatialAudioMode.MUSIC -> listOf(
                    PeqNode(FilterType.HIGH_SHELF, 12000.0, 1.0, 0.8)
                )
                SpatialAudioMode.CINEMA -> listOf(
                    PeqNode(FilterType.LOW_SHELF, 85.0, 1.2, 0.8),
                    PeqNode(FilterType.PEAKING, 2200.0, 1.0, 1.4)
                )
                SpatialAudioMode.OFF -> emptyList()
            }
        }
        // Fallback psychoacoustic stage curves when headset doesn't support system Spatializer
        return when (mode) {
            SpatialAudioMode.MUSIC -> listOf(
                PeqNode(FilterType.LOW_SHELF, 110.0, 1.4, 0.75),
                PeqNode(FilterType.PEAKING, 550.0, -1.0, 1.3),
                PeqNode(FilterType.PEAKING, 8500.0, 2.0, 1.6),
                PeqNode(FilterType.HIGH_SHELF, 13500.0, 2.4, 0.72)
            )
            SpatialAudioMode.CINEMA -> listOf(
                PeqNode(FilterType.LOW_SHELF, 80.0, 3.2, 0.75),
                PeqNode(FilterType.PEAKING, 360.0, -1.2, 1.2),
                PeqNode(FilterType.PEAKING, 2200.0, 2.6, 1.35),
                PeqNode(FilterType.PEAKING, 5200.0, -1.0, 2.0),
                PeqNode(FilterType.HIGH_SHELF, 11500.0, 1.6, 0.75)
            )
            SpatialAudioMode.OFF -> emptyList()
        }
    }
}
