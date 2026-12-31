package com.example.calmbuds.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.calmbuds.audio.AcousticCleanMode
import com.example.calmbuds.audio.AcousticCleanerUiState
import com.example.calmbuds.audio.HearingTestUiState
import com.example.calmbuds.audio.SafeVolumeGuardState
import com.example.calmbuds.audio.SpatialAudioUiState
import com.example.calmbuds.audio.TestEar
import com.example.calmbuds.bluetooth.CompanionPresenceState
import com.example.calmbuds.data.WeatherUiState
import com.example.calmbuds.model.AncMode
import com.example.calmbuds.model.AncUiState
import com.example.calmbuds.model.CalendarEventItem
import com.example.calmbuds.model.CalendarScheduleUiState
import com.example.calmbuds.model.DeviceIconType
import com.example.calmbuds.model.DeviceSortMode
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.EqPreset
import com.example.calmbuds.model.EqUiState
import com.example.calmbuds.model.FindEarbudsChannel
import com.example.calmbuds.model.FindEarbudsUiState
import com.example.calmbuds.model.HeadsetInfo
import com.example.calmbuds.model.HearingProfile
import com.example.calmbuds.model.ListeningSession
import com.example.calmbuds.model.MainTab
import com.example.calmbuds.model.PairingUiState
import com.example.calmbuds.model.SpatialAudioMode
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.service.AppUpdateUiState
import com.example.calmbuds.service.WearReminderState
import com.example.calmbuds.ui.components.BlueprintBackground
import com.example.calmbuds.ui.components.FloatingBottomNavBar
import com.example.calmbuds.ui.components.LocalFrostedBackdrop
import com.example.calmbuds.ui.components.ProvideLiquidLight
import com.example.calmbuds.ui.components.frostedBackdropSource
import com.example.calmbuds.ui.components.rememberFrostedBackdropState
import com.example.calmbuds.ui.theme.AppThemeMode
import com.example.calmbuds.ui.theme.CalmBudsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CalmBudsApp(
    themeMode: AppThemeMode,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    headset: HeadsetInfo,
    weather: WeatherUiState,
    ancState: AncUiState,
    updateState: AppUpdateUiState,
    safeVolumeState: SafeVolumeGuardState,
    wearReminderState: WearReminderState,
    liveDb: Float,
    isAudioPlaying: Boolean,
    onRefreshWeather: () -> Unit,
    onSelectAncMode: (AncMode) -> Unit,
    onCheckUpdate: () -> Unit,
    onStartUpdateDownload: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    pairing: PairingUiState,
    statsSnapshot: StatsSnapshot,
    devicesSnapshot: StatsSnapshot,
    calendarState: CalendarScheduleUiState,
    isAlarmBgReady: Boolean,
    onRequestCalendarPermission: () -> Unit,
    onRefreshCalendar: () -> Unit,
    onCreateTaskReminder: (SaveReminderRequest) -> Unit,
    onPickAlarmRingtone: () -> Unit,
    onOpenAlarmBackgroundSetup: () -> Unit,
    onOpenSystemAlarms: () -> Unit,
    onOpenSystemCalendarEvent: (Long) -> Unit,
    onToggleTaskCompleted: (Long, Boolean) -> Unit,
    onToggleReminderEnabled: (Long, Boolean) -> Unit,
    onDeleteTaskReminder: (Long) -> Unit,
    onRemindSystemEvent: (CalendarEventItem) -> Unit,
    onPickCustomOrbMedia: () -> Unit,
    onDeleteDevices: (Set<String>) -> Unit,
    onSelectStatsPeriod: (StatsPeriod) -> Unit,
    onSelectDevicesPeriod: (StatsPeriod) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRefreshHeadset: () -> Unit,
    onScanHeadsets: () -> Unit,
    onStopScan: () -> Unit,
    onPairHeadset: (String) -> Unit,
    onToggleShowAllDevices: (Boolean) -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    eqState: EqUiState,
    onToggleEqEnabled: (Boolean) -> Unit,
    onSelectEqPreset: (EqPreset) -> Unit,
    onEqBandGainChange: (Int, Float) -> Unit,
    onChannelBalanceChange: (Float) -> Unit,
    onUpdateHearingProfile: (HearingProfile) -> Unit,
    hearingTestState: HearingTestUiState,
    onStartHearingTest: () -> Unit,
    onPauseHearingTest: () -> Unit,
    onAdjustToneDb: (Float) -> Unit,
    onSetToneDb: (Float) -> Unit,
    onSelectHearingStep: (TestEar, Int) -> Unit,
    onConfirmHearingThreshold: () -> Unit,
    onResetHearingTest: () -> Unit,
    spatialState: SpatialAudioUiState,
    onSelectSpatialMode: (SpatialAudioMode) -> Unit,
    onRefreshSpatialSystem: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    findState: FindEarbudsUiState,
    onStartFindRadar: () -> Unit,
    onStopFindRadar: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenExternalMap: (Double, Double, String) -> Unit,
    onSelectFindChannel: (FindEarbudsChannel) -> Unit,
    onToggleFindRing: () -> Unit,
    cleanerState: AcousticCleanerUiState,
    onSelectCleanerMode: (AcousticCleanMode) -> Unit,
    onSelectCleanerChannel: (FindEarbudsChannel) -> Unit,
    onToggleCleaner: () -> Unit,
    onStopCleaner: () -> Unit,
    hasOverlayPermission: Boolean,
    isIgnoringBatteryOpt: Boolean,
    companionState: CompanionPresenceState,
    connectPopupTrigger: Long,
    onRequestOverlayPermission: () -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onAssociateCompanion: () -> Unit,
    onOpenAppBackgroundSettings: () -> Unit,
    onToggleConnectPopup: (Boolean) -> Unit,
    onPickPopupWallpaperImage: () -> Unit,
    onPickPopupWallpaperVideo: () -> Unit,
    onClearPopupWallpaper: () -> Unit,
    onPopupWallpaperDimChange: (Float) -> Unit,
    onToggleWearReminder: (Boolean) -> Unit,
    onWearReminderSecondsChange: (Long) -> Unit,
    onResetWearReminder: () -> Unit,
    onLoadDeviceSessions: (String) -> List<ListeningSession>,
    onRenameDevice: (String, String) -> Unit,
    onSelectDeviceIcon: (String, DeviceIconType) -> Unit,
    onMergeDevices: (String, String) -> Unit,
    onUnmergeDevice: (String) -> Unit,
    onDeleteDevice: (String) -> Unit,
    onSelectSortMode: (DeviceSortMode) -> Unit,
    onMoveDevice: (String, Boolean) -> Unit,
    onToggleOnlyWhenPlaying: (Boolean) -> Unit,
    onToggleConnectSafeGuard: (Boolean) -> Unit,
    onConnectSafeVolumeChange: (Int) -> Unit,
    onClearRealRecords: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(MainTab.TODAY) }
    var detailDeviceId by remember { mutableStateOf<String?>(null) }
    var manageDeviceId by remember { mutableStateOf<String?>(null) }
    var showSortMerge by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showPairing by remember { mutableStateOf(false) }
    var showFindEarbuds by remember { mutableStateOf(false) }
    var showAcousticCleaner by remember { mutableStateOf(false) }
    var showHearingTest by remember { mutableStateOf(false) }
    var showSpatialAudio by remember { mutableStateOf(false) }
    var showConnectPopup by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }
    var newReminderMode by remember { mutableStateOf<String?>(null) } // "schedule" | "alarm" | null
    val initialConnectTrigger = remember { connectPopupTrigger }

    LaunchedEffect(connectPopupTrigger) {
        // Only show in-app fallback popup for NEW connections occurring while inside the app —
        // never replay a popup when entering the app after the headset is already connected!
        if (connectPopupTrigger > initialConnectTrigger && !hasOverlayPermission) {
            showConnectPopup = true
        }
    }

    val activeSnapshot = if (selectedTab == MainTab.DEVICES) devicesSnapshot else statsSnapshot
    val detailStat: DeviceUsageStat? = detailDeviceId?.let { id ->
        activeSnapshot.devicesSorted.firstOrNull { it.device.id == id }
            ?: statsSnapshot.deviceRanking.firstOrNull { it.device.id == id }
    }
    val manageStat: DeviceUsageStat? = manageDeviceId?.let { id ->
        activeSnapshot.devicesSorted.firstOrNull { it.device.id == id }
            ?: statsSnapshot.deviceRanking.firstOrNull { it.device.id == id }
    }

    CalmBudsTheme(themeMode = themeMode) {
        ProvideLiquidLight {
            val frostedBackdrop = rememberFrostedBackdropState()
            CompositionLocalProvider(LocalFrostedBackdrop provides frostedBackdrop) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Backdrop source: everything scrolling behind the floating frosted glass dock
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .frostedBackdropSource(frostedBackdrop)
                    ) {
                        BlueprintBackground(
                            showGrid = selectedTab != MainTab.DEVICES,
                            showTopGlow = true
                        ) {
                            when (selectedTab) {
                                MainTab.TODAY -> TodayTab(
                                    stats = statsSnapshot,
                                    headset = headset,
                                    weather = weather,
                                    ancState = ancState,
                                    updateState = updateState,
                                    safeVolumeState = safeVolumeState,
                                    wearReminderState = wearReminderState,
                                    hasOverlayPermission = hasOverlayPermission,
                                    isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                                    companionState = companionState,
                                    liveDb = liveDb,
                                    isAudioPlaying = isAudioPlaying,
                                    onRefreshWeather = onRefreshWeather,
                                    onSelectAncMode = onSelectAncMode,
                                    onOpenUpdateSheet = { showUpdateSheet = true },
                                    onOpenSettings = { showSettings = true },
                                    onRequestBluetoothPermission = onRequestBluetoothPermission,
                                    onRequestOverlayPermission = onRequestOverlayPermission,
                                    onRequestIgnoreBatteryOpt = onRequestIgnoreBatteryOpt,
                                    onAssociateCompanion = onAssociateCompanion,
                                    onOpenAppBackgroundSettings = onOpenAppBackgroundSettings,
                                    onRefreshHeadset = onRefreshHeadset,
                                    onOpenPairing = { showPairing = true },
                                    onOpenFindEarbuds = { showFindEarbuds = true },
                                    onOpenAcousticCleaner = { showAcousticCleaner = true },
                                    onToggleConnectSafeGuard = onToggleConnectSafeGuard,
                                    onConnectSafeVolumeChange = onConnectSafeVolumeChange,
                                    onToggleWearReminder = onToggleWearReminder,
                                    onWearReminderSecondsChange = onWearReminderSecondsChange,
                                    onResetWearReminder = onResetWearReminder,
                                    eqState = eqState,
                                    onToggleEqEnabled = onToggleEqEnabled,
                                    onSelectEqPreset = onSelectEqPreset,
                                    onEqBandGainChange = onEqBandGainChange,
                                    onOpenHearingTest = { showHearingTest = true },
                                    onOpenSpatialAudio = { showSpatialAudio = true }
                                )

                                MainTab.STATS -> StatsTab(
                                    stats = statsSnapshot,
                                    calendarState = calendarState,
                                    isAlarmBgReady = isAlarmBgReady,
                                    onSelectPeriod = onSelectStatsPeriod,
                                    onRequestCalendarPermission = onRequestCalendarPermission,
                                    onRefreshCalendar = onRefreshCalendar,
                                    onOpenNewReminder = { newReminderMode = "schedule" },
                                    onOpenNewAlarm = { newReminderMode = "alarm" },
                                    onOpenAlarmBackgroundSetup = onOpenAlarmBackgroundSetup,
                                    onOpenSystemAlarms = onOpenSystemAlarms,
                                    onOpenSystemCalendarEvent = onOpenSystemCalendarEvent,
                                    onToggleTaskCompleted = onToggleTaskCompleted,
                                    onToggleReminderEnabled = onToggleReminderEnabled,
                                    onDeleteTaskReminder = onDeleteTaskReminder,
                                    onRemindSystemEvent = onRemindSystemEvent,
                                    onDeviceClick = { stat -> detailDeviceId = stat.device.id }
                                )

                                MainTab.DEVICES -> DevicesTab(
                                    stats = devicesSnapshot,
                                    headset = headset,
                                    onSelectPeriod = onSelectDevicesPeriod,
                                    onOpenSortAndMerge = { showSortMerge = true },
                                    onDeviceClick = { stat -> detailDeviceId = stat.device.id },
                                    onDeviceLongClick = { stat -> manageDeviceId = stat.device.id },
                                    onAddDeviceClick = { showPairing = true },
                                    onPickCustomOrbMedia = onPickCustomOrbMedia
                                )
                            }
                        }
                    }

                    // Sibling real-time GPU blurred frosted glass bottom capsule dock
                    FloatingBottomNavBar(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp)
                    )
                }

                // Modals
                detailStat?.let { stat ->
                    var sessions by remember(stat.device.id) {
                        mutableStateOf<List<ListeningSession>>(emptyList())
                    }
                    LaunchedEffect(stat.device.id, statsSnapshot.periodTotalSec) {
                        sessions = withContext(Dispatchers.IO) {
                            onLoadDeviceSessions(stat.device.id)
                        }
                    }
                    DeviceDetailSheet(
                        stat = stat,
                        headset = headset,
                        ancState = ancState,
                        sessions = sessions,
                        onSelectAncMode = onSelectAncMode,
                        onManageClick = {
                            detailDeviceId = null
                            manageDeviceId = stat.device.id
                        },
                        onDismiss = { detailDeviceId = null }
                    )
                }

                manageStat?.let { stat ->
                    DeviceManageSheet(
                        stat = stat,
                        allRootDevices = devicesSnapshot.devicesSorted.map { it.device },
                        onRename = { newName -> onRenameDevice(stat.device.id, newName) },
                        onSelectIcon = { icon -> onSelectDeviceIcon(stat.device.id, icon) },
                        onMergeInto = { targetId -> onMergeDevices(stat.device.id, targetId) },
                        onUnmergeChild = onUnmergeDevice,
                        onDelete = { onDeleteDevice(stat.device.id) },
                        onDismiss = { manageDeviceId = null }
                    )
                }

                if (showSortMerge) {
                    SortAndMergeSheet(
                        stats = devicesSnapshot,
                        connectedDeviceAddress = headset.deviceAddress.takeIf { headset.isConnected },
                        onSelectSortMode = onSelectSortMode,
                        onMoveDevice = onMoveDevice,
                        onMergeDevices = onMergeDevices,
                        onUnmergeDevice = onUnmergeDevice,
                        onDeleteDevices = onDeleteDevices,
                        onDismiss = { showSortMerge = false }
                    )
                }

                if (showSettings) {
                    StatsSettingsSheet(
                        stats = statsSnapshot,
                        themeMode = themeMode,
                        updateState = updateState,
                        hasOverlayPermission = hasOverlayPermission,
                        isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                        companionState = companionState,
                        onSelectThemeMode = onSelectThemeMode,
                        onCheckUpdate = {
                            onCheckUpdate()
                            showUpdateSheet = true
                        },
                        onOpenUpdateSheet = {
                            showSettings = false
                            showUpdateSheet = true
                        },
                        onRequestOverlayPermission = onRequestOverlayPermission,
                        onRequestIgnoreBatteryOpt = onRequestIgnoreBatteryOpt,
                        onAssociateCompanion = onAssociateCompanion,
                        onOpenAppBackgroundSettings = onOpenAppBackgroundSettings,
                        onToggleConnectPopup = onToggleConnectPopup,
                        onPickPopupWallpaperImage = onPickPopupWallpaperImage,
                        onPickPopupWallpaperVideo = onPickPopupWallpaperVideo,
                        onClearPopupWallpaper = onClearPopupWallpaper,
                        onPopupWallpaperDimChange = onPopupWallpaperDimChange,
                        onToggleOnlyWhenPlaying = onToggleOnlyWhenPlaying,
                        onClearRealRecords = onClearRealRecords,
                        onDismiss = { showSettings = false }
                    )
                }

                if (showFindEarbuds) {
                    FindEarbudsSheet(
                        headset = headset,
                        findState = findState,
                        onStartRadar = onStartFindRadar,
                        onStopRadar = onStopFindRadar,
                        onRequestLocationPermission = onRequestLocationPermission,
                        onOpenExternalMap = onOpenExternalMap,
                        onSelectChannel = onSelectFindChannel,
                        onToggleRing = onToggleFindRing,
                        onDismiss = { showFindEarbuds = false }
                    )
                }

                if (showAcousticCleaner) {
                    AcousticCleanerSheet(
                        headset = headset,
                        cleanerState = cleanerState,
                        onSelectMode = onSelectCleanerMode,
                        onSelectChannel = onSelectCleanerChannel,
                        onToggleClean = onToggleCleaner,
                        onStopClean = onStopCleaner,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onDismiss = { showAcousticCleaner = false }
                    )
                }

                if (showHearingTest) {
                    HearingTestSheet(
                        eqState = eqState,
                        testState = hearingTestState,
                        onStartOrResumeTest = onStartHearingTest,
                        onPauseTest = onPauseHearingTest,
                        onAdjustToneDb = onAdjustToneDb,
                        onSetToneDb = onSetToneDb,
                        onSelectStep = onSelectHearingStep,
                        onConfirmThreshold = onConfirmHearingThreshold,
                        onResetTest = onResetHearingTest,
                        onUpdateHearingProfile = onUpdateHearingProfile,
                        onChannelBalanceChange = onChannelBalanceChange,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onDismiss = { showHearingTest = false }
                    )
                }

                if (showSpatialAudio) {
                    SpatialAudioSheet(
                        spatialState = spatialState,
                        onSelectMode = onSelectSpatialMode,
                        onRefreshSystemStatus = onRefreshSpatialSystem,
                        onDismiss = { showSpatialAudio = false }
                    )
                }

                if (showConnectPopup) {
                    HeadsetConnectPopupDialog(
                        headset = headset,
                        onFindEarbuds = { showFindEarbuds = true },
                        onDismiss = { showConnectPopup = false }
                    )
                }

                newReminderMode?.let { mode ->
                    CalendarReminderSheet(
                        initialIsAlarmMode = mode == "alarm",
                        hasCalendarPermission = calendarState.hasCalendarPermission,
                        defaultAlarmRingtoneUri = calendarState.defaultAlarmRingtoneUri,
                        defaultAlarmRingtoneTitle = calendarState.defaultAlarmRingtoneTitle,
                        onPickAlarmRingtone = onPickAlarmRingtone,
                        onRequestCalendarPermission = onRequestCalendarPermission,
                        onSave = onCreateTaskReminder,
                        onDismiss = { newReminderMode = null }
                    )
                }

                if (showUpdateSheet) {
                    AppUpdateSheet(
                        state = updateState,
                        onCheckUpdate = onCheckUpdate,
                        onStartDownload = onStartUpdateDownload,
                        onCancelDownload = onCancelUpdateDownload,
                        onInstallNow = onInstallUpdate,
                        onDismiss = { showUpdateSheet = false }
                    )
                }

                if (showPairing) {
                    PairingBottomSheet(
                        pairing = pairing,
                        connectedAddress = headset.deviceAddress.takeIf { headset.isConnected },
                        onScan = onScanHeadsets,
                        onStopScan = onStopScan,
                        onPair = onPairHeadset,
                        onToggleShowAll = onToggleShowAllDevices,
                        onOpenBluetoothSettings = onOpenBluetoothSettings,
                        onDismiss = { showPairing = false }
                    )
                }
            }
        }
    }
}
