package com.example.calmbuds

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.calmbuds.audio.EqualizerManager
import com.example.calmbuds.bluetooth.CompanionPresenceManager
import com.example.calmbuds.bluetooth.OemAutoStartHelper
import com.example.calmbuds.data.HeadsetUsageTracker
import com.example.calmbuds.data.WeatherRepository
import com.example.calmbuds.service.DeviceOrbMediaStore
import com.example.calmbuds.service.HeadsetPopupListenerService
import com.example.calmbuds.service.PopupWallpaperStore
import com.example.calmbuds.service.SystemClockAlarmBridge
import com.example.calmbuds.service.TaskReminderScheduler
import com.example.calmbuds.ui.CalmBudsApp
import com.example.calmbuds.ui.components.DeviceOrbStyle
import com.example.calmbuds.ui.components.DeviceOrbStyleStore
import com.example.calmbuds.ui.theme.AppThemeMode
import com.example.calmbuds.ui.theme.ThemePreferenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val sessionVm: AuriSessionViewModel by viewModels()
    private lateinit var usageTracker: HeadsetUsageTracker
    private lateinit var equalizerManager: EqualizerManager
    private lateinit var weatherRepository: WeatherRepository
    private val hasOverlayPermissionState = mutableStateOf(false)
    private val isIgnoringBatteryOptState = mutableStateOf(false)
    private val canUseFullScreenIntentState = mutableStateOf(true)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val pairingManager get() = sessionVm.pairingManager
    private val findController get() = sessionVm.findController
    private val cleanerController get() = sessionVm.cleanerController
    private val hearingTestEngine get() = sessionVm.hearingTestEngine
    private val spatialAudioController get() = sessionVm.spatialAudioController
    private val calendarRepo get() = sessionVm.calendarRepo
    private val appUpdateManager get() = sessionVm.appUpdateManager

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
            ensurePopupListenerRunning()
        } else {
            usageTracker.refreshHeadset()
        }
    }

    private val scanPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.isNotEmpty() && results.values.all { it }) {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
            ensurePopupListenerRunning()
            ensureBluetoothOnThenScan()
        } else {
            pairingManager.startScan()
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (pairingManager.isBluetoothEnabled()) {
            usageTracker.refreshHeadset()
        }
        pairingManager.startScan()
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            findController.startLocationUpdates()
            weatherRepository.refreshIfStale(force = true)
        }
    }

    private val imageWallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    PopupWallpaperStore.saveImageFromUri(applicationContext, uri)
                }
                Toast.makeText(
                    this@MainActivity,
                    if (ok) "已设置图片弹窗壁纸" else "图片加载失败，请重试",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val videoWallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            Toast.makeText(this, "正在处理视频（自动截取前 8 秒）…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    PopupWallpaperStore.saveVideoFromUri(applicationContext, uri)
                }
                Toast.makeText(
                    this@MainActivity,
                    if (ok) "已设置动态视频壁纸（最长8秒静音循环）" else "视频裁剪失败，请换一个标准 MP4 视频",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val customOrbMediaPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            Toast.makeText(this, "正在导入自定义光效动画…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    DeviceOrbMediaStore.saveFromUri(applicationContext, uri)
                }
                if (ok) {
                    DeviceOrbStyleStore.select(applicationContext, DeviceOrbStyle.CUSTOM)
                }
                Toast.makeText(
                    this@MainActivity,
                    if (ok) "已设置自定义设备光效动画（静音循环）" else "导入失败，请选择常见 MP4 视频或图片",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        calendarRepo.refresh()
    }

    private val companionAssociateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        CompanionPresenceManager.ensureObservingAll(applicationContext)
        val count = CompanionPresenceManager.state.value.associatedAddresses.size
        if (count > 0) {
            Toast.makeText(this, "已开启系统级开盒唤醒（共绑定 $count 台耳机）", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val alarmRingtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val pickedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        val title = if (pickedUri != null) {
            runCatching { RingtoneManager.getRingtone(this, pickedUri)?.getTitle(this) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() } ?: "系统铃声"
        } else {
            "系统默认闹铃"
        }
        calendarRepo.setDefaultAlarmRingtone(pickedUri?.toString(), title)
        Toast.makeText(this, "已选择闹铃铃声：$title", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePreferenceStore.init(applicationContext)
        DeviceOrbStyleStore.init(applicationContext)
        DeviceOrbMediaStore.init(applicationContext)
        val initialDark = ThemePreferenceStore.isDarkNow(this)
        applySystemBarStyle(initialDark)
        super.onCreate(savedInstanceState)

        usageTracker = sessionVm.usageTracker
        usageTracker.start()
        CompanionPresenceManager.ensureObservingAll(applicationContext)
        TaskReminderScheduler.rescheduleAllPending(applicationContext)

        PopupWallpaperStore.init(applicationContext)
        equalizerManager = EqualizerManager.getInstance(applicationContext)
        weatherRepository = WeatherRepository.getInstance(applicationContext)
        weatherRepository.refreshIfStale()
        calendarRepo.refresh()
        appUpdateManager.checkForUpdates(silent = true)
        hasOverlayPermissionState.value = Settings.canDrawOverlays(this)
        isIgnoringBatteryOptState.value = checkIgnoringBatteryOptimizations()
        canUseFullScreenIntentState.value = checkCanUseFullScreenIntent()
        syncBondedToStats()

        val repo = usageTracker.repository

        setContent {
            val themeMode by ThemePreferenceStore.mode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            LaunchedEffect(useDark) {
                applySystemBarStyle(useDark)
            }

            val headset by usageTracker.headsetInfo.collectAsState()
            val ancState by usageTracker.ancState.collectAsState()
            val updateState by appUpdateManager.uiState.collectAsState()
            val weatherState by weatherRepository.state.collectAsState()
            val safeVolumeState by usageTracker.safeVolumeState.collectAsState()
            val wearReminderState by usageTracker.wearReminderState.collectAsState()
            val liveDb by usageTracker.liveEstimatedDb.collectAsState()
            val isAudioPlaying by usageTracker.isAudioPlaying.collectAsState()
            val pairing by pairingManager.state.collectAsState()
            val eqState by equalizerManager.uiState.collectAsState()
            val hearingTestState by hearingTestEngine.uiState.collectAsState()
            val spatialState by spatialAudioController.uiState.collectAsState()
            val findState by findController.uiState.collectAsState()
            val cleanerState by cleanerController.uiState.collectAsState()
            val connectPopupTrigger by usageTracker.connectPopupTrigger.collectAsState()
            val companionState by CompanionPresenceManager.state.collectAsState()
            val statsSnapshot by repo.statsSnapshot.collectAsState()
            val devicesSnapshot by repo.devicesSnapshot.collectAsState()
            val calendarState by calendarRepo.state.collectAsState()

            CalmBudsApp(
                themeMode = themeMode,
                onSelectThemeMode = { mode ->
                    ThemePreferenceStore.setMode(applicationContext, mode)
                },
                headset = headset,
                weather = weatherState,
                ancState = ancState,
                updateState = updateState,
                safeVolumeState = safeVolumeState,
                wearReminderState = wearReminderState,
                liveDb = liveDb,
                isAudioPlaying = isAudioPlaying,
                onRefreshWeather = {
                    if (!weatherRepository.hasLocationPermission()) {
                        requestLocationPermission()
                    } else {
                        weatherRepository.refreshIfStale(force = true)
                    }
                },
                onSelectAncMode = { mode -> usageTracker.ancController.setAncMode(mode) },
                onCheckUpdate = { appUpdateManager.checkForUpdates(silent = false) },
                onStartUpdateDownload = { appUpdateManager.startDownload(this) },
                onCancelUpdateDownload = { appUpdateManager.cancelDownload() },
                onInstallUpdate = { appUpdateManager.installDownloadedApk(this) },
                pairing = pairing,
                statsSnapshot = statsSnapshot,
                devicesSnapshot = devicesSnapshot,
                calendarState = calendarState,
                isAlarmBgReady = isIgnoringBatteryOptState.value && canUseFullScreenIntentState.value,
                onRequestCalendarPermission = ::requestCalendarPermissions,
                onRefreshCalendar = { calendarRepo.refresh() },
                onCreateTaskReminder = { req ->
                    requestNotificationPermissionIfNeeded()
                    val result = calendarRepo.addTaskReminder(
                        title = req.title,
                        note = req.note,
                        eventTimeMs = req.eventTimeMs,
                        remindBeforeMinutes = req.remindBeforeMinutes,
                        syncToSystemCalendar = req.syncToCalendar,
                        isAlarm = req.isAlarm,
                        ringtoneUri = req.ringtoneUri,
                        ringtoneTitle = req.ringtoneTitle,
                        repeatMode = req.repeatMode,
                        customDaysMask = req.customDaysMask,
                        targetSecond = req.targetSecond,
                        vibrationMode = req.vibrationMode,
                        snoozeEnabled = req.snoozeEnabled,
                        snoozeIntervalMin = req.snoozeIntervalMin,
                        snoozeMaxCount = req.snoozeMaxCount
                    )
                    val modeLabel = if (req.isAlarm) "闹铃" else "提醒"
                    val msg = when {
                        !result.saved -> "创建失败，请检查标题"
                        result.syncedToSystemClock ->
                            "已写入手机系统闹钟，关闭或退出软件也会准点响铃"
                        result.syncedCalendarEventId != null ->
                            "已同步写入系统日历「${result.syncedCalendarName ?: "日历"}」，退出软件也能准点收到通知"
                        req.syncToCalendar && !result.syncError.isNullOrBlank() ->
                            "已设置本地${modeLabel}（日历同步失败：${result.syncError}）"
                        else -> if (req.isAlarm) "已保存${req.repeatMode.label}闹钟" else "已保存日程提醒"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                },
                onPickAlarmRingtone = {
                    val curUriStr = calendarRepo.state.value.defaultAlarmRingtoneUri
                    val existingUri = curUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "选择闹铃提醒铃声")
                        if (existingUri != null) {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                        }
                    }
                    runCatching { alarmRingtonePickerLauncher.launch(picker) }.onFailure {
                        Toast.makeText(this, "当前系统不支持打开铃声选择器", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenAlarmBackgroundSetup = ::openAlarmBackgroundSetup,
                onOpenSystemAlarms = {
                    if (!SystemClockAlarmBridge.openSystemAlarms(this)) {
                        Toast.makeText(this, "未找到手机系统闹钟应用", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenSystemCalendarEvent = { eventId ->
                    val uri = android.content.ContentUris.withAppendedId(
                        android.provider.CalendarContract.Events.CONTENT_URI,
                        eventId
                    )
                    val intent = Intent(Intent.ACTION_VIEW, uri)
                    runCatching { startActivity(intent) }.onFailure {
                        Toast.makeText(this, "未找到可打开该日程的系统日历应用", Toast.LENGTH_SHORT).show()
                    }
                },
                onToggleTaskCompleted = { id, done -> calendarRepo.setTaskCompleted(id, done) },
                onToggleReminderEnabled = { id, enabled -> calendarRepo.setReminderEnabled(id, enabled) },
                onDeleteTaskReminder = { id -> calendarRepo.deleteTaskReminder(id) },
                onRemindSystemEvent = { ev ->
                    requestNotificationPermissionIfNeeded()
                    val created = calendarRepo.remindForSystemEvent(ev, 10)
                    val msg = if (created != null) {
                        "已为「${ev.title}」开启提前 10 分钟提醒（并同步至系统日历）"
                    } else {
                        "该日程已开始或已过期，无需再设提前提醒"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                },
                onPickCustomOrbMedia = {
                    runCatching { customOrbMediaPickerLauncher.launch(arrayOf("video/*", "image/*")) }
                },
                onDeleteDevices = { ids ->
                    repo.deleteDevices(ids)
                    Toast.makeText(this, "已删除 ${ids.size} 台设备及其记录", Toast.LENGTH_SHORT).show()
                },
                onSelectStatsPeriod = repo::setStatsPeriod,
                onSelectDevicesPeriod = repo::setDevicesPeriod,
                onRequestBluetoothPermission = ::requestBluetoothPermission,
                onRefreshHeadset = { usageTracker.refreshHeadset() },
                onScanHeadsets = ::onScanClicked,
                onStopScan = { pairingManager.stopScan() },
                onPairHeadset = { address -> pairingManager.pair(address) },
                onToggleShowAllDevices = { pairingManager.setShowAllDevices(it) },
                onOpenBluetoothSettings = ::openBluetoothSettings,
                eqState = eqState,
                onToggleEqEnabled = equalizerManager::setEnabled,
                onSelectEqPreset = equalizerManager::selectPreset,
                onEqBandGainChange = equalizerManager::setBandGain,
                onChannelBalanceChange = equalizerManager::setChannelBalance,
                onUpdateHearingProfile = equalizerManager::updateHearingProfile,
                hearingTestState = hearingTestState,
                onStartHearingTest = hearingTestEngine::startOrResumeTest,
                onPauseHearingTest = { hearingTestEngine.pauseAndReleaseAudio("已暂停提示音。") },
                onAdjustToneDb = hearingTestEngine::adjustLevelDb,
                onSetToneDb = hearingTestEngine::setLevelDb,
                onSelectHearingStep = hearingTestEngine::selectStep,
                onConfirmHearingThreshold = {
                    val done = hearingTestEngine.confirmCurrentThreshold()
                    if (done != null) {
                        val (leftT, rightT) = done
                        val cur = equalizerManager.uiState.value.hearingProfile
                        equalizerManager.updateHearingProfile(
                            cur.copy(
                                leftThresholdsDb = leftT,
                                rightThresholdsDb = rightT,
                                compensationEnabled = true,
                                isCalibrated = true
                            )
                        )
                        Toast.makeText(this, "专属听感优化已开启", Toast.LENGTH_SHORT).show()
                    }
                },
                onResetHearingTest = {
                    hearingTestEngine.resetTest()
                    val cur = equalizerManager.uiState.value.hearingProfile
                    equalizerManager.updateHearingProfile(
                        cur.copy(isCalibrated = false, compensationEnabled = false)
                    )
                },
                spatialState = spatialState,
                onSelectSpatialMode = spatialAudioController::selectMode,
                onRefreshSpatialSystem = spatialAudioController::refreshSystemSpatializerState,
                onOpenAccessibilitySettings = ::openAccessibilitySettings,
                findState = findState,
                onStartFindRadar = {
                    findController.startRadarAndLocation(headset.deviceAddress, headset.deviceName)
                },
                onStopFindRadar = {
                    findController.stopRadarAndLocation()
                    findController.stopRing()
                },
                onRequestLocationPermission = ::requestLocationPermission,
                onOpenExternalMap = ::openExternalMap,
                onSelectFindChannel = findController::setChannel,
                onToggleFindRing = findController::toggleRing,
                cleanerState = cleanerState,
                onSelectCleanerMode = cleanerController::selectMode,
                onSelectCleanerChannel = cleanerController::selectChannel,
                onToggleCleaner = cleanerController::toggle,
                onStopCleaner = cleanerController::stop,
                hasOverlayPermission = hasOverlayPermissionState.value,
                isIgnoringBatteryOpt = isIgnoringBatteryOptState.value,
                companionState = companionState,
                connectPopupTrigger = connectPopupTrigger,
                onRequestOverlayPermission = ::openOverlayPermissionSettings,
                onRequestIgnoreBatteryOpt = ::requestIgnoreBatteryOptimizations,
                onAssociateCompanion = ::requestAssociateCompanion,
                onOpenAppBackgroundSettings = ::openAppBackgroundSettings,
                onToggleConnectPopup = { enabled ->
                    repo.setConnectPopupEnabled(enabled)
                    if (enabled) {
                        requestNotificationPermissionIfNeeded()
                        ensurePopupListenerRunning()
                    } else {
                        stopPopupListener()
                    }
                },
                onPickPopupWallpaperImage = {
                    runCatching { imageWallpaperPickerLauncher.launch("image/*") }
                },
                onPickPopupWallpaperVideo = {
                    runCatching { videoWallpaperPickerLauncher.launch("video/*") }
                },
                onClearPopupWallpaper = {
                    PopupWallpaperStore.clear(applicationContext)
                },
                onPopupWallpaperDimChange = { dim ->
                    PopupWallpaperStore.setDimAlpha(applicationContext, dim)
                },
                onToggleWearReminder = { enabled ->
                    if (enabled) requestNotificationPermissionIfNeeded()
                    usageTracker.wearReminder.setEnabled(enabled)
                },
                onWearReminderSecondsChange = { seconds ->
                    usageTracker.wearReminder.setThresholdSeconds(seconds)
                },
                onResetWearReminder = {
                    usageTracker.wearReminder.resetSession()
                    Toast.makeText(this, "已重新计时", Toast.LENGTH_SHORT).show()
                },
                onLoadDeviceSessions = { id -> repo.getSessionsForDevice(id) },
                onRenameDevice = repo::renameDevice,
                onSelectDeviceIcon = repo::setDeviceIcon,
                onMergeDevices = repo::mergeDevice,
                onUnmergeDevice = repo::unmergeDevice,
                onDeleteDevice = repo::deleteDevice,
                onSelectSortMode = repo::setSortMode,
                onMoveDevice = repo::moveDeviceOrder,
                onToggleOnlyWhenPlaying = repo::setCountOnlyWhenPlaying,
                onToggleConnectSafeGuard = repo::setConnectSafeGuardEnabled,
                onConnectSafeVolumeChange = repo::setConnectSafeVolumePercent,
                onClearRealRecords = repo::clearRealRecords
            )
        }
    }

    private fun applySystemBarStyle(isDark: Boolean) {
        val style = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onStart() {
        super.onStart()
        if (::usageTracker.isInitialized) {
            usageTracker.repository.setUiForeground(true)
        }
    }

    override fun onResume() {
        super.onResume()
        hasOverlayPermissionState.value = Settings.canDrawOverlays(this)
        isIgnoringBatteryOptState.value = checkIgnoringBatteryOptimizations()
        canUseFullScreenIntentState.value = checkCanUseFullScreenIntent()
        CompanionPresenceManager.ensureObservingAll(applicationContext)
        calendarRepo.refresh()
        if (::usageTracker.isInitialized) {
            usageTracker.refreshHeadset()
            usageTracker.safeVolumeGuard.refreshStateOnly()
            ensurePopupListenerRunning()
        }
        if (::equalizerManager.isInitialized) {
            equalizerManager.refreshSystemAccessibilityFlags()
        }
        cleanerController.refreshMonoStatus()
        spatialAudioController.refreshSystemSpatializerState()
        if (::weatherRepository.isInitialized) {
            weatherRepository.refreshIfStale()
        }
        syncBondedToStats()
    }

    private fun checkIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)
    }

    private fun checkCanUseFullScreenIntent(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() == true
            }.getOrDefault(true)
        } else {
            true
        }
    }

    private fun openAlarmBackgroundSetup() {
        when {
            !checkIgnoringBatteryOptimizations() -> requestIgnoreBatteryOptimizations()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !checkCanUseFullScreenIntent() -> {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:$packageName")
                )
                runCatching { startActivity(intent) }.onFailure {
                    openAppBackgroundSettings()
                }
            }
            else -> openAppBackgroundSettings()
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(directIntent) }.onFailure {
            openAppBackgroundSettings()
        }
    }

    private fun openAppBackgroundSettings() {
        OemAutoStartHelper.openOemBackgroundSettings(this)
    }

    private fun requestAssociateCompanion() {
        val cur = usageTracker.headsetInfo.value
        val targetAddr = cur.deviceAddress.takeIf { cur.isConnected }
        CompanionPresenceManager.requestAssociateHeadset(
            context = this,
            deviceAddress = targetAddr,
            onIntentSender = { sender ->
                runCatching {
                    companionAssociateLauncher.launch(IntentSenderRequest.Builder(sender).build())
                }.onFailure {
                    Toast.makeText(this, "无法弹出系统授权框，请先在系统蓝牙中连接耳机", Toast.LENGTH_SHORT).show()
                }
            },
            onAssociatedImmediate = {
                Toast.makeText(this, "已开启系统级开盒唤醒，不打开软件也可弹窗", Toast.LENGTH_SHORT).show()
            },
            onError = { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun ensurePopupListenerRunning() {
        val wantPopup = usageTracker.repository.isConnectPopupEnabled() && Settings.canDrawOverlays(this)
        val wantSafeGuard = usageTracker.repository.isConnectSafeGuardEnabled()
        if (!wantPopup && !wantSafeGuard) return
        if (!usageTracker.headsetMonitor.hasConnectPermission()) return
        if (HeadsetPopupListenerService.isRunning.value) return
        val intent = Intent(this, HeadsetPopupListenerService::class.java).apply {
            action = HeadsetPopupListenerService.ACTION_START
        }
        runCatching { ContextCompat.startForegroundService(this, intent) }
    }

    private fun stopPopupListener() {
        if (!HeadsetPopupListenerService.isRunning.value) return
        val intent = Intent(this, HeadsetPopupListenerService::class.java).apply {
            action = HeadsetPopupListenerService.ACTION_STOP
        }
        runCatching { startService(intent) }
    }

    override fun onPause() {
        // Android 17 mandatory guard: stop hearing test immediately on background/lock
        hearingTestEngine.pauseAndReleaseAudio()
        super.onPause()
    }

    override fun onStop() {
        pairingManager.stopScan()
        if (::usageTracker.isInitialized) {
            usageTracker.repository.setUiForeground(false)
        }
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun requestCalendarPermissions() {
        calendarPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR
            )
        )
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestLocationPermission() {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun openExternalMap(lat: Double, lng: Double, label: String) {
        val encoded = Uri.encode(label)
        val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($encoded)")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        runCatching { startActivity(intent) }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun syncBondedToStats() {
        pairingManager.refreshBonded()
        usageTracker.syncBondedDevices(pairingManager.state.value.bondedAudio)
    }

    private fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !usageTracker.headsetMonitor.hasConnectPermission()
        ) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            usageTracker.onBluetoothPermissionGranted()
            syncBondedToStats()
        }
    }

    private fun onScanClicked() {
        if (!pairingManager.isBluetoothSupported()) {
            pairingManager.startScan()
            return
        }
        if (!pairingManager.hasScanPermissions()) {
            scanPermissionLauncher.launch(pairingManager.requiredScanPermissions())
            return
        }
        ensureBluetoothOnThenScan()
    }

    private fun ensureBluetoothOnThenScan() {
        if (pairingManager.isBluetoothEnabled()) {
            pairingManager.startScan()
        } else {
            try {
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: SecurityException) {
                pairingManager.startScan()
            } catch (_: ActivityNotFoundException) {
                openBluetoothSettings()
            }
        }
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
