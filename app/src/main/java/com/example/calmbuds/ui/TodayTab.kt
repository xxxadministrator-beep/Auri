package com.example.calmbuds.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.audio.SafeVolumeGuard
import com.example.calmbuds.audio.SafeVolumeGuardState
import com.example.calmbuds.bluetooth.CompanionPresenceState
import com.example.calmbuds.bluetooth.OemAutoStartHelper
import com.example.calmbuds.bluetooth.OppoHeyMelodySpp
import com.example.calmbuds.data.WeatherUiState
import com.example.calmbuds.model.AncMode
import com.example.calmbuds.model.AncUiState
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.model.EqPreset
import com.example.calmbuds.model.EqUiState
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.guessDeviceIconType
import com.example.calmbuds.service.AppUpdateUiState
import com.example.calmbuds.service.UpdateStatus
import com.example.calmbuds.service.WearDurationReminder
import com.example.calmbuds.service.WearReminderState
import com.example.calmbuds.ui.components.AppleEqualizerCard
import com.example.calmbuds.ui.components.CardBadgeHeader
import com.example.calmbuds.ui.components.ClockIcon
import com.example.calmbuds.ui.components.DeviceArtwork
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassChip
import com.example.calmbuds.ui.components.GlassCircleButton
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.GlassToggleSwitch
import com.example.calmbuds.ui.components.HeadphoneMiniIcon
import com.example.calmbuds.ui.components.IosInsetDivider
import com.example.calmbuds.ui.components.IosInsetGroupedRow
import com.example.calmbuds.ui.components.IosSquircleBadge
import com.example.calmbuds.ui.components.SettingsGearIcon
import com.example.calmbuds.ui.components.ShieldCheckIcon
import com.example.calmbuds.ui.components.SunIcon
import com.example.calmbuds.ui.components.TopLeftWeatherHeader
import com.example.calmbuds.ui.components.WaveformIcon
import com.example.calmbuds.ui.theme.CalmColors
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun TodayTab(
    stats: StatsSnapshot,
    headset: HeadsetInfo,
    weather: WeatherUiState,
    ancState: AncUiState,
    updateState: AppUpdateUiState,
    safeVolumeState: SafeVolumeGuardState,
    wearReminderState: WearReminderState,
    hasOverlayPermission: Boolean,
    isIgnoringBatteryOpt: Boolean,
    companionState: CompanionPresenceState,
    liveDb: Float,
    isAudioPlaying: Boolean,
    onRefreshWeather: () -> Unit,
    onSelectAncMode: (AncMode) -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onAssociateCompanion: () -> Unit,
    onOpenAppBackgroundSettings: () -> Unit,
    onRefreshHeadset: () -> Unit,
    onOpenPairing: () -> Unit,
    onOpenFindEarbuds: () -> Unit,
    onOpenAcousticCleaner: () -> Unit,
    onToggleConnectSafeGuard: (Boolean) -> Unit,
    onConnectSafeVolumeChange: (Int) -> Unit,
    onToggleWearReminder: (Boolean) -> Unit,
    onWearReminderSecondsChange: (Long) -> Unit,
    onResetWearReminder: () -> Unit,
    eqState: EqUiState,
    onToggleEqEnabled: (Boolean) -> Unit,
    onSelectEqPreset: (EqPreset) -> Unit,
    onEqBandGainChange: (Int, Float) -> Unit,
    onOpenHearingTest: () -> Unit,
    onOpenSpatialAudio: () -> Unit
) {
    val activeIcon: DeviceIconType = stats.allDevices
        .firstOrNull { it.id == headset.deviceAddress }
        ?.iconType
        ?: guessDeviceIconType(headset.deviceName.orEmpty())

    var batteryTipDismissed by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 12.dp,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top bar: Live Today Weather on top-left + sleek Settings button on top-right
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TopLeftWeatherHeader(
                    weather = weather,
                    onRefresh = onRefreshWeather
                )
                GlassCircleButton(onClick = onOpenSettings, size = 40.dp) {
                    SettingsGearIcon(tint = CalmColors.palette.circleBtnIcon, size = 19.dp)
                }
            }
        }

        // Sleek in-app update banner when a newer version is available or downloaded
        if (updateState.status == UpdateStatus.AVAILABLE ||
            updateState.status == UpdateStatus.DOWNLOADING ||
            updateState.status == UpdateStatus.READY_TO_INSTALL
        ) {
            item {
                val bannerText = when (updateState.status) {
                    UpdateStatus.DOWNLOADING -> "正在下载新版本 v${updateState.latestVersion} · ${(updateState.progress * 100).toInt()}%"
                    UpdateStatus.READY_TO_INSTALL -> "新版本 v${updateState.latestVersion} 已下载 · 点此覆盖安装"
                    else -> "发现新版本 v${updateState.latestVersion} · 点此软件内更新"
                }
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    onClick = onOpenUpdateSheet
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = bannerText,
                            color = CalmColors.AccentBlue,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "更新 ›",
                            color = CalmColors.AccentBlue,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Auto-hiding universal background-popup readiness card (covers ALL Android brands!)
        val needsCompanionBind = companionState.isSupported && !companionState.observingActive && headset.hasPermission
        val needsAnyBackgroundSetup = !hasOverlayPermission || (!isIgnoringBatteryOpt && !batteryTipDismissed) || (needsCompanionBind && !batteryTipDismissed)
        if (stats.connectPopupEnabled && needsAnyBackgroundSetup) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!hasOverlayPermission) {
                            Text(
                                text = "开启软件外桌面弹窗",
                                color = CalmColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "请授予「显示在其他应用上层」权限，连上蓝牙即可无需打开软件自动弹窗。",
                                color = CalmColors.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            GlassButton(
                                text = "去开启悬浮窗权限",
                                onClick = onRequestOverlayPermission,
                                tone = GlassButtonTone.ACCENT,
                                compact = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "确保不进软件 100% 弹窗",
                                    color = CalmColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "暂不",
                                    color = CalmColors.TextMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { batteryTipDismissed = true }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = OemAutoStartHelper.getBrandGuidance(),
                                color = CalmColors.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            if (needsCompanionBind) {
                                GlassButton(
                                    text = if (headset.isConnected) "一键绑定当前耳机系统唤醒（推荐）" else "绑定系统级开盒唤醒（杀后台必弹）",
                                    onClick = onAssociateCompanion,
                                    tone = GlassButtonTone.ACCENT,
                                    compact = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!isIgnoringBatteryOpt) {
                                    GlassButton(
                                        text = "允许后台无限制",
                                        onClick = onRequestIgnoreBatteryOpt,
                                        tone = GlassButtonTone.NEUTRAL,
                                        compact = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                GlassButton(
                                    text = "自启动 / 后台弹出",
                                    onClick = onOpenAppBackgroundSettings,
                                    tone = GlassButtonTone.NEUTRAL,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Apple AirPods Settings style Hero Headset Card (concentric 26.dp outer radius)
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp)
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
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 28.dp) {
                                HeadphoneMiniIcon(tint = CalmColors.AccentBlue, size = 15.dp)
                            }
                            Text(
                                text = "我的耳机",
                                color = CalmColors.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val (statusText, statusColor) = when {
                            !headset.hasPermission -> "未授权" to CalmColors.WarnAmber
                            !headset.isBluetoothEnabled -> "蓝牙关闭" to CalmColors.TextMuted
                            headset.isConnected -> "已连接" to CalmColors.SafeGreen
                            else -> "未连接" to CalmColors.TextSecondary
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(statusColor.copy(alpha = 0.13f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                                Text(statusText, color = statusColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (headset.hasPermission) {
                                Text(
                                    text = "刷新",
                                    color = CalmColors.AccentBlue,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = onRefreshHeadset)
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (!headset.hasPermission) {
                        Text("授予蓝牙连接权限以显示耳机状态与电量", color = CalmColors.TextSecondary, fontSize = 13.sp)
                        GlassButton(
                            text = "授权蓝牙权限",
                            onClick = onRequestBluetoothPermission,
                            tone = GlassButtonTone.ACCENT,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        if (headset.isConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                DeviceArtwork(type = activeIcon, size = 56.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = headset.deviceName ?: "蓝牙耳机",
                                        color = CalmColors.TextPrimary,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = when {
                                            headset.isSplitBatteryIndependent -> "左右耳独立电量"
                                            headset.batteryPercent != null -> "耳机电量"
                                            else -> "已连接"
                                        },
                                        color = CalmColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            SplitBatteryRow(headset = headset)

                            if (headset.caseBatteryPercent == null &&
                                OppoHeyMelodySpp.isOppoFamilyDevice(headset.deviceName)
                            ) {
                                Text(
                                    text = "打开充电盒盖并点右上角「刷新」可读取充电盒电量（关盖后盒体休眠不上报）",
                                    color = CalmColors.TextMuted,
                                    fontSize = 11.sp
                                )
                            }

                            // 华为已知协议读到的固件版本与佩戴状态（有数据才显示）
                            val huaweiInfo = listOfNotNull(
                                headset.firmwareVersion?.let { "固件 $it" },
                                when {
                                    headset.leftInEar == true && headset.rightInEar == true -> "双耳佩戴中"
                                    headset.leftInEar == true -> "左耳佩戴中"
                                    headset.rightInEar == true -> "右耳佩戴中"
                                    headset.leftInEar == false && headset.rightInEar == false -> "未佩戴"
                                    else -> null
                                }
                            ).joinToString(" · ")
                            if (huaweiInfo.isNotEmpty()) {
                                Text(
                                    text = huaweiInfo,
                                    color = CalmColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            // Hardware ANC / Transparency / Off switch — ONLY shown for ANC-capable headsets
                            if (ancState.isSupported) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "降噪与通透",
                                            color = CalmColors.TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (ancState.isSwitching) "切换中…" else ancState.protocolName,
                                            color = if (ancState.isSwitching) CalmColors.AccentBlue else CalmColors.TextMuted,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    val ancModes = AncMode.entries
                                    GlassSlidingSegmentedControl(
                                        items = ancModes.map { it.label },
                                        selectedIndex = ancModes.indexOf(ancState.currentMode).coerceAtLeast(0),
                                        onSelectIndex = { idx ->
                                            ancModes.getOrNull(idx)?.let(onSelectAncMode)
                                        },
                                        height = 38.dp,
                                        fontSize = 12.5.sp
                                    )
                                    if (ancState.statusNote.isNotBlank()) {
                                        Text(
                                            text = ancState.statusNote,
                                            color = CalmColors.TextMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = if (headset.isBluetoothEnabled) "打开耳机盒或连接蓝牙即可显示电量" else "请先开启手机蓝牙",
                                color = CalmColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassButton(
                                text = "查找耳机",
                                onClick = onOpenFindEarbuds,
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "耳机清理",
                                onClick = onOpenAcousticCleaner,
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            GlassButton(
                                text = "配对耳机",
                                onClick = onOpenPairing,
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Apple Health style 2-column summary cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(modifier = Modifier.weight(1f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                SunIcon(tint = CalmColors.AccentBlue, size = 13.dp)
                            }
                            Text(
                                text = "今日佩戴",
                                color = CalmColors.TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        DurationHeadline(
                            seconds = stats.todayTotalSec,
                            numberSize = 26.sp,
                            unitSize = 13.sp
                        )
                        Text(
                            text = if (stats.activeSessionStartMs != null) "● 正在累计" else "今日累计时长",
                            color = if (stats.activeSessionStartMs != null) CalmColors.SafeGreen else CalmColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                GlassCard(modifier = Modifier.weight(1f)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        val displayDb = if (stats.todayAvgVolumeDb > 0f) stats.todayAvgVolumeDb else liveDb
                        val isHigh = displayDb >= stats.safeDbThreshold
                        val metricColor = if (isHigh) CalmColors.WarnAmber else CalmColors.SafeGreen
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                WaveformIcon(tint = CalmColors.AccentBlue, size = 13.dp)
                            }
                            Text(
                                text = "今日音量",
                                color = CalmColors.TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = if (displayDb > 0f) "${displayDb.toInt()}" else "--",
                                color = if (isHigh) CalmColors.WarnAmber else CalmColors.TextPrimary,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                            )
                            Text(
                                text = " dB",
                                color = CalmColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                        Text(
                            text = when {
                                displayDb <= 0f -> "连接后自动统计"
                                isHigh -> "● 音量偏高"
                                else -> "● 听力安全范围"
                            },
                            color = if (displayDb <= 0f) CalmColors.TextSecondary else metricColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Unified Hearing Protection card: Safe Volume Ceiling + Prolonged Wear Reminder
        item {
            HearingCareCard(
                safeVolumeState = safeVolumeState,
                wearState = wearReminderState,
                onToggleSafeVolume = onToggleConnectSafeGuard,
                onChangeSafeVolume = onConnectSafeVolumeChange,
                onToggleWearReminder = onToggleWearReminder,
                onChangeWearSeconds = onWearReminderSecondsChange,
                onResetWearReminder = onResetWearReminder
            )
        }

        // Clean Equalizer + Personalized Sound & Spatial Audio entries
        item {
            AppleEqualizerCard(
                eqState = eqState,
                onToggleEnabled = onToggleEqEnabled,
                onSelectPreset = onSelectEqPreset,
                onBandGainChange = onEqBandGainChange,
                onOpenHearingTest = onOpenHearingTest,
                onOpenSpatialAudio = onOpenSpatialAudio
            )
        }

        // Interactive 24-hour wearing chart (1h..6h Y-axis, tap/drag any slot for green highlight!)
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CardBadgeHeader(
                        title = "今日佩戴时段",
                        icon = { ClockIcon(tint = CalmColors.AccentBlue) }
                    )
                    HourlyDistributionChart(minutes = stats.todayHourlyMinutes)
                }
            }
        }

        item {
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HearingCareCard(
    safeVolumeState: SafeVolumeGuardState,
    wearState: WearReminderState,
    onToggleSafeVolume: (Boolean) -> Unit,
    onChangeSafeVolume: (Int) -> Unit,
    onToggleWearReminder: (Boolean) -> Unit,
    onChangeWearSeconds: (Long) -> Unit,
    onResetWearReminder: () -> Unit
) {
    var showCustomInput by remember { mutableStateOf(false) }
    var customUnitIdx by remember { mutableIntStateOf(1) } // 0=秒, 1=分钟, 2=小时
    var customInputText by remember(wearState.thresholdSec, customUnitIdx) {
        val initVal = when (customUnitIdx) {
            0 -> wearState.thresholdSec.toString()
            2 -> (wearState.thresholdSec / 3600f).let { h ->
                if (h == h.roundToInt().toFloat()) h.roundToInt().toString() else "%.1f".format(h)
            }
            else -> (wearState.thresholdSec / 60L).coerceAtLeast(1L).toString()
        }
        mutableStateOf(initVal)
    }
    val is30m = wearState.thresholdSec == 30L * 60L
    val is60m = wearState.thresholdSec == 60L * 60L
    val isCustomActive = showCustomInput || (!is30m && !is60m)

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Apple Settings Inset-Grouped Row: Safe Volume Hard Cap
            IosInsetGroupedRow(
                title = "安全音量上限",
                subtitle = if (safeVolumeState.enabled) {
                    if (safeVolumeState.isBluetoothRouted) {
                        "已限制 ≤ ${safeVolumeState.capPercent}% · 当前 ${safeVolumeState.currentVolumePercent}%"
                    } else {
                        "蓝牙连接瞬间自动压低至 ≤ ${safeVolumeState.capPercent}%"
                    }
                } else {
                    "开启后防止耳机连接提示音或误触炸耳"
                },
                badgeColor = CalmColors.AccentSoft,
                badgeIcon = { ShieldCheckIcon(tint = CalmColors.AccentBlue, size = 16.dp) }
            ) {
                GlassToggleSwitch(
                    checked = safeVolumeState.enabled,
                    onCheckedChange = onToggleSafeVolume
                )
            }

            if (safeVolumeState.enabled) {
                Slider(
                    value = safeVolumeState.capPercent.toFloat(),
                    onValueChange = {
                        onChangeSafeVolume(
                            it.roundToInt().coerceIn(
                                SafeVolumeGuard.MIN_CAP_PERCENT,
                                SafeVolumeGuard.MAX_CAP_PERCENT
                            )
                        )
                    },
                    valueRange = SafeVolumeGuard.MIN_CAP_PERCENT.toFloat()..SafeVolumeGuard.MAX_CAP_PERCENT.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = CalmColors.AccentBlue,
                        activeTrackColor = CalmColors.AccentBlue,
                        inactiveTrackColor = CalmColors.BarTrack
                    )
                )
            }

            IosInsetDivider(indentStart = 42.dp)

            // 2. Apple Settings Inset-Grouped Row: Prolonged Wearing Reminder
            IosInsetGroupedRow(
                title = "久戴护耳提醒",
                subtitle = if (wearState.enabled) {
                    if (wearState.isConnected) {
                        "本次已佩戴 ${formatWearElapsed(wearState.continuousWearSec)} / ${WearDurationReminder.formatDurationHuman(wearState.thresholdSec)}"
                    } else {
                        "连续佩戴满 ${WearDurationReminder.formatDurationHuman(wearState.thresholdSec)} 提醒休息"
                    }
                } else {
                    "自定义时长定时提醒摘下耳机休息"
                },
                badgeColor = CalmColors.AccentSoft,
                badgeIcon = { ClockIcon(tint = CalmColors.AccentBlue, size = 16.dp) }
            ) {
                GlassToggleSwitch(
                    checked = wearState.enabled,
                    onCheckedChange = onToggleWearReminder
                )
            }

            if (wearState.enabled) {
                if (wearState.isConnected && wearState.continuousWearSec > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "重新计时",
                            color = CalmColors.AccentBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onResetWearReminder)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }

                if (wearState.isConnected) {
                    LinearProgressIndicator(
                        progress = { wearState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = if (wearState.isOverLimit) CalmColors.WarnAmber else CalmColors.SafeGreen,
                        trackColor = CalmColors.BarTrack
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(
                        label = "30分钟",
                        selected = !showCustomInput && is30m,
                        onClick = {
                            showCustomInput = false
                            onChangeWearSeconds(30L * 60L)
                        }
                    )
                    GlassChip(
                        label = "60分钟",
                        selected = !showCustomInput && is60m,
                        onClick = {
                            showCustomInput = false
                            onChangeWearSeconds(60L * 60L)
                        }
                    )
                    GlassChip(
                        label = if (!showCustomInput && !is30m && !is60m) {
                            "自定义 (${WearDurationReminder.formatDurationHuman(wearState.thresholdSec)})"
                        } else {
                            "自定义"
                        },
                        selected = isCustomActive,
                        onClick = { showCustomInput = !showCustomInput }
                    )
                }

                if (showCustomInput) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassSlidingSegmentedControl(
                            items = listOf("秒", "分钟", "小时"),
                            selectedIndex = customUnitIdx,
                            onSelectIndex = { customUnitIdx = it },
                            height = 36.dp,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val unitLabel = when (customUnitIdx) {
                                0 -> "秒"
                                2 -> "小时"
                                else -> "分钟"
                            }
                            OutlinedTextField(
                                value = customInputText,
                                onValueChange = { txt ->
                                    val filtered = if (customUnitIdx == 2) {
                                        txt.filter { it.isDigit() || it == '.' }.take(5)
                                    } else {
                                        txt.filter { it.isDigit() }.take(5)
                                    }
                                    customInputText = filtered
                                },
                                label = { Text("输入提醒时长（$unitLabel）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (customUnitIdx == 2) KeyboardType.Decimal else KeyboardType.Number
                                ),
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CalmColors.AccentBlue,
                                    unfocusedBorderColor = CalmColors.CardBorderTop,
                                    focusedTextColor = CalmColors.TextPrimary,
                                    unfocusedTextColor = CalmColors.TextPrimary
                                )
                            )
                            GlassButton(
                                text = "确定",
                                onClick = {
                                    val secs = when (customUnitIdx) {
                                        0 -> customInputText.toLongOrNull()
                                        2 -> customInputText.toDoubleOrNull()?.let { (it * 3600.0).roundToLong() }
                                        else -> customInputText.toLongOrNull()?.let { it * 60L }
                                    }
                                    if (secs != null && secs > 0L) {
                                        onChangeWearSeconds(
                                            secs.coerceIn(
                                                WearDurationReminder.MIN_SECONDS,
                                                WearDurationReminder.MAX_SECONDS
                                            )
                                        )
                                        showCustomInput = false
                                    }
                                },
                                tone = GlassButtonTone.NEUTRAL,
                                compact = true
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatWearElapsed(seconds: Long): String {
    if (seconds < 60L) return "${seconds} 秒"
    val hours = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    return if (hours > 0L) "${hours} 小时 ${mins} 分钟" else "${mins} 分钟"
}

@Composable
internal fun SplitBatteryRow(headset: HeadsetInfo) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BatteryPod(
            badge = "L",
            label = if (headset.leftCharging == true) "左耳 ⚡" else "左耳",
            percent = headset.displayLeftBattery,
            modifier = Modifier.weight(1f)
        )
        BatteryPod(
            badge = "R",
            label = if (headset.rightCharging == true) "右耳 ⚡" else "右耳",
            percent = headset.displayRightBattery,
            modifier = Modifier.weight(1f)
        )
        BatteryPod(
            badge = "盒",
            label = if (headset.caseCharging == true) "充电盒 ⚡" else "充电盒",
            percent = headset.caseBatteryPercent,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BatteryPod(
    badge: String,
    label: String,
    percent: Int?,
    modifier: Modifier = Modifier
) {
    val trackCol = CalmColors.BarTrack
    val ringColor = when {
        percent == null -> trackCol
        percent <= 20 -> CalmColors.WarnAmber
        else -> CalmColors.SafeGreen
    }
    val podBg = if (CalmColors.isDark) Color(0xFF1D222E) else Color(0xFFF2F2F7)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(podBg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 3.8.dp.toPx()
                    val inset = strokeW / 2f
                    val arcSize = Size(size.width - strokeW, size.height - strokeW)
                    drawArc(
                        color = trackCol,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    if (percent != null) {
                        val sweep = (percent.coerceIn(0, 100) / 100f) * 360f
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                }
                Text(
                    text = badge,
                    color = CalmColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = percent?.let { "$it%" } ?: "--",
                color = if (percent == null) CalmColors.TextMuted else CalmColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = label,
                color = CalmColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun HourlyDistributionChart(minutes: List<Int>) {
    val maxMinutes = 6f * 60f // 6-hour ceiling (360 min), step = 1 hour
    val yTicks = listOf(6, 5, 4, 3, 2, 1) // 6h down to 1h — no 0h label
    val isDark = CalmColors.isDark
    val gridColor = CalmColors.Divider
    val labelColor = CalmColors.TextMuted
    val barGray = if (isDark) Color(0xFF424856) else Color(0xFFBDC0C7)
    val greenTop = Color(0xFF28CC56)
    val greenBot = Color(0xFF7BE89A)
    val lineColor = CalmColors.AccentBlue
    val ringHaloColor = CalmColors.CardSurface

    // Precompute cumulative daily wearing minutes for the line chart above the bars
    val lastActiveIdx = minutes.indexOfLast { it > 0 }
    val cumulative = remember(minutes) {
        var acc = 0
        minutes.map { m ->
            acc += m.coerceAtLeast(0)
            acc
        }
    }

    val defaultIdx: Int? = remember(minutes) {
        minutes.indexOfLast { it > 0 }.takeIf { it >= 0 }
    }
    var selectedHour by remember(defaultIdx) { mutableStateOf(defaultIdx) }

    val safeSelected: Int? = selectedHour?.takeIf { idx ->
        idx in minutes.indices && minutes[idx] > 0
    }
    val selectedMin = safeSelected?.let { minutes.getOrElse(it) { 0 } } ?: 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (safeSelected != null) {
                "%02d:00 - %02d:00".format(safeSelected, safeSelected + 1)
            } else {
                "今日暂未佩戴"
            },
            color = if (safeSelected != null) CalmColors.TextPrimary else CalmColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (safeSelected != null && selectedMin > 0) {
            Text(
                text = "${selectedMin} 分钟",
                color = greenTop,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(174.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Left Y-axis labels: 6h..1h (NO 0h)
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .fillMaxHeight()
            ) {
                yTicks.forEachIndexed { i, hr ->
                    val topFrac = i / 6f
                    Text(
                        text = "${hr}h",
                        color = labelColor,
                        fontSize = 10.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = (158f * topFrac).dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Combo Bar + Line Chart: unworn hours (0 min) CANNOT be tapped or selected!
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(minutes) {
                        val count = minutes.size.coerceAtLeast(1)
                        detectTapGestures { offset ->
                            val idx = ((offset.x / size.width.coerceAtLeast(1)) * count).toInt().coerceIn(0, count - 1)
                            if (minutes.getOrElse(idx) { 0 } > 0) {
                                selectedHour = idx
                            }
                        }
                    }
                    .pointerInput(minutes) {
                        val count = minutes.size.coerceAtLeast(1)
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val idx = ((change.position.x / size.width.coerceAtLeast(1)) * count).toInt().coerceIn(0, count - 1)
                            if (minutes.getOrElse(idx) { 0 } > 0) {
                                selectedHour = idx
                            }
                        }
                    }
            ) {
                val topPad = 8.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val baseY = topPad + plotH

                // Horizontal 1-hour guide lines
                for (i in 0..6) {
                    val y = topPad + (plotH * i / 6f)
                    drawLine(
                        color = if (i == 6) gridColor else gridColor.copy(alpha = 0.72f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = if (i == 6) 1.dp.toPx() else 0.75.dp.toPx()
                    )
                }

                val count = minutes.size.coerceAtLeast(1)
                val gap = 3.2.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3.dp.toPx())
                val cornerR = CornerRadius(barW * 0.42f, barW * 0.42f)

                var selectedCenterX = 0f
                var selectedTopY = baseY
                val barTopYs = FloatArray(count) { baseY }

                // 1. Hourly Bar Chart
                minutes.forEachIndexed { idx, value ->
                    val left = idx * (barW + gap)
                    val cx = left + barW / 2f
                    val isSel = safeSelected != null && idx == safeSelected && value > 0
                    val ratio = (value.toFloat() / maxMinutes).coerceIn(0f, 1f)

                    if (isSel) {
                        val barH = (plotH * ratio).coerceAtLeast(14.dp.toPx())
                        val barTop = baseY - barH
                        barTopYs[idx] = barTop
                        selectedCenterX = cx
                        selectedTopY = barTop

                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0.0f to greenTop,
                                1.0f to greenBot,
                                startY = barTop,
                                endY = baseY
                            ),
                            topLeft = Offset(left, barTop),
                            size = Size(barW, barH),
                            cornerRadius = cornerR
                        )
                    } else if (value > 0) {
                        val barH = (plotH * ratio).coerceAtLeast(10.dp.toPx())
                        val barTop = baseY - barH
                        barTopYs[idx] = barTop
                        drawRoundRect(
                            color = barGray,
                            topLeft = Offset(left, barTop),
                            size = Size(barW, barH),
                            cornerRadius = cornerR
                        )
                    } else {
                        val stubH = 3.dp.toPx()
                        barTopYs[idx] = baseY - stubH
                        drawRoundRect(
                            color = barGray.copy(alpha = 0.35f),
                            topLeft = Offset(left, baseY - stubH),
                            size = Size(barW, stubH),
                            cornerRadius = cornerR
                        )
                    }
                }

                // 2. Cumulative Line Chart cleanly ABOVE the hourly bars across 1h..6h
                if (lastActiveIdx >= 0) {
                    val linePath = Path()
                    val areaPath = Path()
                    val lineLiftPx = 12.dp.toPx()
                    val pointCoords = ArrayList<Pair<Int, Offset>>(lastActiveIdx + 1)
                    var firstX = 0f
                    var lastX = 0f
                    for (idx in 0..lastActiveIdx) {
                        val cx = idx * (barW + gap) + barW / 2f
                        val cumRatio = (cumulative[idx].toFloat() / maxMinutes).coerceIn(0f, 1f)
                        val rawCy = baseY - plotH * cumRatio
                        val cy = if (cumulative[idx] > 0) {
                            minOf(rawCy, barTopYs[idx] - lineLiftPx).coerceAtLeast(topPad)
                        } else {
                            baseY - 4.dp.toPx()
                        }
                        pointCoords.add(idx to Offset(cx, cy))
                        if (idx == 0) {
                            firstX = cx
                            linePath.moveTo(cx, cy)
                            areaPath.moveTo(cx, baseY)
                            areaPath.lineTo(cx, cy)
                        } else {
                            linePath.lineTo(cx, cy)
                            areaPath.lineTo(cx, cy)
                        }
                        lastX = cx
                    }
                    areaPath.lineTo(lastX, baseY)
                    areaPath.lineTo(firstX, baseY)
                    areaPath.close()

                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            0.0f to lineColor.copy(alpha = 0.14f),
                            1.0f to Color.Transparent,
                            startY = topPad,
                            endY = baseY
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )

                    // Crisp data nodes along active hours + highlighted node on selected hour
                    pointCoords.forEach { (idx, pt) ->
                        if (safeSelected != null && idx == safeSelected) {
                            drawCircle(color = ringHaloColor, radius = 4.8.dp.toPx(), center = pt)
                            drawCircle(color = lineColor, radius = 3.0.dp.toPx(), center = pt)
                        } else if (minutes[idx] > 0) {
                            drawCircle(color = ringHaloColor, radius = 3.2.dp.toPx(), center = pt)
                            drawCircle(color = lineColor, radius = 1.9.dp.toPx(), center = pt)
                        }
                    }
                }

                // 3. White-haloed green marker dot at top cap of selected WORN bar ONLY
                if (safeSelected != null) {
                    drawCircle(
                        color = ringHaloColor,
                        radius = 5.4.dp.toPx(),
                        center = Offset(selectedCenterX, selectedTopY)
                    )
                    drawCircle(
                        color = greenTop,
                        radius = 3.2.dp.toPx(),
                        center = Offset(selectedCenterX, selectedTopY)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("0时", "6时", "12时", "18时", "24时").forEach { label ->
                Text(label, color = labelColor, fontSize = 10.sp)
            }
        }
    }
}

@Composable
internal fun DarkToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = CalmColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        GlassToggleSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
