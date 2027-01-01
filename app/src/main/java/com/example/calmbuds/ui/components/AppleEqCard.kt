package com.example.calmbuds.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.EQ_BAND_SPECS
import com.example.calmbuds.model.EqPreset
import com.example.calmbuds.model.EqUiState
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Apple iOS 26 style Equalizer & Sound Customization card:
 * - Clean header with iOS Blue squircle icon badge + authentic iOS Spring Green toggle.
 * - Capsule preset switcher + 5 tactile plump sliders with haptic zero detent.
 * - Apple Settings inset-grouped disclosure rows for Personalized Hearing & Global Spatial Audio.
 */
@Composable
fun AppleEqualizerCard(
    eqState: EqUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onOpenHearingTest: () -> Unit,
    onOpenSpatialAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = remember {
        listOf(
            EqPreset.DEFAULT,
            EqPreset.POP,
            EqPreset.ROCK,
            EqPreset.VOCAL,
            EqPreset.BASS_BOOST,
            EqPreset.GAME
        )
    }
    val presetLabels = remember { listOf("默认", "流行", "摇滚", "人声", "低音", "游戏") }
    val activeIdx = presets.indexOf(eqState.preset).coerceAtLeast(0)

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 32.dp) {
                        EqualizerBarsIcon(tint = CalmColors.AccentBlue, size = 17.dp)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "均衡器",
                            color = CalmColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp
                        )
                        Text(
                            text = if (!eqState.enabled) "已关闭" else "${eqState.preset.label} · 10段 20Hz–20kHz · 全局生效",
                            color = CalmColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                GlassToggleSwitch(
                    checked = eqState.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            // Frosted glass sliding preset bar
            GlassSlidingSegmentedControl(
                items = presetLabels,
                selectedIndex = activeIdx,
                onSelectIndex = { idx -> presets.getOrNull(idx)?.let(onSelectPreset) },
                height = 38.dp,
                fontSize = 11.5.sp
            )

            // 10 full-spectrum tactile sliders (32Hz – 20kHz)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EQ_BAND_SPECS.forEachIndexed { idx, spec ->
                    val gainDb = eqState.bandGainsDb.getOrElse(idx) { 0f }
                    AppleEqBandRow(
                        title = spec.title,
                        freqLabel = spec.freqLabel,
                        gainDb = gainDb,
                        enabled = eqState.enabled,
                        onGainChange = { newGain -> onBandGainChange(idx, newGain) }
                    )
                }
            }

            IosInsetDivider(indentStart = 0.dp)

            // Authentic iOS Settings Inset-Grouped Disclosure Rows
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val hearActive = eqState.hearingProfile.compensationEnabled && eqState.hearingProfile.isCalibrated
                IosInsetGroupedRow(
                    title = "个性听感与声道平衡",
                    subtitle = if (hearActive) "已开启专属优化 · ${eqState.hearingProfile.strengthPercent}%" else "左右耳独立听感测试与平衡",
                    badgeColor = CalmColors.AccentSoft,
                    badgeIcon = { WaveformIcon(tint = CalmColors.AccentBlue, size = 16.dp) },
                    onClick = onOpenHearingTest
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hearActive) {
                            Text(
                                text = "已开",
                                color = CalmColors.SafeGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        ChevronRightIcon(tint = CalmColors.TextMuted, size = 14.dp)
                    }
                }

                IosInsetDivider(indentStart = 42.dp)

                val spatialOn = eqState.spatialMode.name != "OFF"
                IosInsetGroupedRow(
                    title = "全局空间音效",
                    subtitle = if (spatialOn) "当前模式：${eqState.spatialMode.label}" else "影院氛围 / 音乐厅声场增强",
                    badgeColor = CalmColors.AccentSoft,
                    badgeIcon = { SpatialWavesIcon(tint = CalmColors.AccentBlue, size = 16.dp) },
                    onClick = onOpenSpatialAudio
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (spatialOn) eqState.spatialMode.label else "关闭",
                            color = if (spatialOn) CalmColors.AccentBlue else CalmColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        ChevronRightIcon(tint = CalmColors.TextMuted, size = 14.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleEqBandRow(
    title: String,
    freqLabel: String,
    gainDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit
) {
    val view = LocalView.current
    val palette = CalmColors.palette
    var isDragging by remember { mutableStateOf(false) }
    var lastDetentZero by remember { mutableStateOf(abs(gainDb) < 0.25f) }

    val normalized = ((gainDb + 10f) / 20f).coerceIn(0f, 1f)
    val animatedFrac by animateFloatAsState(
        targetValue = normalized,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.92f, stiffness = 1400f)
        } else {
            spring(dampingRatio = 0.64f, stiffness = 460f)
        },
        label = "eq_band_frac"
    )

    val formattedDb = when {
        abs(gainDb) < 0.05f -> "0"
        gainDb > 0f -> "+${"%.1f".format(gainDb)}"
        else -> "${"%.1f".format(gainDb)}"
    }

    fun updateFromRatio(rawRatio: Float) {
        if (!enabled) return
        val clamped = rawRatio.coerceIn(0f, 1f)
        var db = (clamped * 20f - 10f)
        db = (db * 2f).roundToInt() / 2f
        val isZero = abs(db) < 0.05f
        if (isZero && !lastDetentZero) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        lastDetentZero = isZero
        onGainChange(db)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (enabled) CalmColors.TextPrimary else CalmColors.TextMuted,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedDb,
                    color = if (abs(gainDb) > 0.1f && enabled) palette.accentBlue else CalmColors.TextMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = freqLabel,
                    color = CalmColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .pointerInput(enabled) {
                    detectTapGestures { offset ->
                        if (size.width > 0) updateFromRatio(offset.x / size.width.toFloat())
                    }
                }
                .pointerInput(enabled) {
                    detectHorizontalDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false }
                    ) { change, _ ->
                        change.consume()
                        if (size.width > 0) updateFromRatio(change.position.x / size.width.toFloat())
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val trackH = 10.dp.toPx()
            val trackTop = (h - trackH) / 2f
            val handleW = (if (isDragging) 5.5.dp else 4.2.dp).toPx()
            val handleH = (if (isDragging) 26.dp else 24.dp).toPx()
            val gap = 4.5.dp.toPx()

            val handleCenterX = (handleW / 2f) + animatedFrac * (w - handleW)
            val leftEnd = (handleCenterX - handleW / 2f - gap).coerceAtLeast(0f)
            val rightStart = (handleCenterX + handleW / 2f + gap).coerceAtMost(w)
            val trackRadius = CornerRadius(trackH / 2f)

            if (leftEnd > 2f) {
                val fillBrush = if (enabled) {
                    Brush.horizontalGradient(listOf(palette.accentBlue.copy(alpha = 0.85f), palette.accentBlue))
                } else {
                    Brush.horizontalGradient(listOf(palette.barTrack, palette.barTrack))
                }
                drawRoundRect(
                    brush = fillBrush,
                    topLeft = Offset(0f, trackTop),
                    size = Size(leftEnd, trackH),
                    cornerRadius = trackRadius
                )
            }

            val rightW = (w - rightStart).coerceAtLeast(0f)
            if (rightW > 2f) {
                drawRoundRect(
                    color = palette.barTrack,
                    topLeft = Offset(rightStart, trackTop),
                    size = Size(rightW, trackH),
                    cornerRadius = trackRadius
                )
                if (rightW > 14.dp.toPx()) {
                    drawCircle(
                        color = if (enabled) palette.accentBlue.copy(alpha = 0.85f) else palette.textMuted,
                        radius = 2.0.dp.toPx(),
                        center = Offset(w - trackH * 0.45f, h / 2f)
                    )
                }
            }

            drawRoundRect(
                color = if (enabled) palette.accentBlue else palette.textMuted,
                topLeft = Offset(handleCenterX - handleW / 2f, (h - handleH) / 2f),
                size = Size(handleW, handleH),
                cornerRadius = CornerRadius(handleW / 2f)
            )
        }
    }
}
