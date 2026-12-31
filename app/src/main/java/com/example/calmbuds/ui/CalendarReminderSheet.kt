package com.example.calmbuds.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.AlarmRepeatMode
import com.example.calmbuds.model.AlarmVibrationMode
import com.example.calmbuds.model.computeNextAlarmEpochMs
import com.example.calmbuds.model.formatCountdownLabel
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.GlassChip
import com.example.calmbuds.ui.components.GlassSlidingSegmentedControl
import com.example.calmbuds.ui.components.IosInsetDivider
import com.example.calmbuds.ui.components.RubberBandBottomSheet
import com.example.calmbuds.ui.theme.CalmColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class SaveReminderRequest(
    val title: String,
    val note: String,
    val eventTimeMs: Long,
    val remindBeforeMinutes: Int,
    val syncToCalendar: Boolean,
    val isAlarm: Boolean,
    val ringtoneUri: String?,
    val ringtoneTitle: String?,
    val repeatMode: AlarmRepeatMode = AlarmRepeatMode.ONCE,
    val customDaysMask: Int = 0,
    val targetSecond: Int = 0,
    val vibrationMode: AlarmVibrationMode = AlarmVibrationMode.DEFAULT,
    val snoozeEnabled: Boolean = true,
    val snoozeIntervalMin: Int = 5,
    val snoozeMaxCount: Int = 3
)

/**
 * Unified iOS-inspired creation sheet supporting both:
 * 1. 新建闹钟 — faithful screenshot layout (取消 / 完成 pills, countdown subtitle, snapping wheel
 *    picker, 响一次 / 工作日 / 秒抢闹钟 / 自定义 pills, grouped 闹钟名称 / 铃声 / 振动 / 稍后提醒 card)
 * 2. 日程提醒 — 1-minute wheel picker, quick presets, 准点 / 提前10分 / 提前30分 / 自定义 lead notice,
 *    optional system calendar sync and alarm ringtone escalation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarReminderSheet(
    initialIsAlarmMode: Boolean = false,
    hasCalendarPermission: Boolean,
    defaultAlarmRingtoneUri: String?,
    defaultAlarmRingtoneTitle: String,
    onPickAlarmRingtone: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onSave: (SaveReminderRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val initTime = remember { LocalTime.now().plusMinutes(if (initialIsAlarmMode) 1 else 30) }

    var sheetModeIndex by remember { mutableIntStateOf(if (initialIsAlarmMode) 1 else 0) } // 0=日程提醒, 1=新建闹钟
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var hour by remember { mutableIntStateOf(initTime.hour) }
    var minute by remember { mutableIntStateOf(initTime.minute) }
    var second by remember { mutableIntStateOf(0) }
    var showEmptyError by remember { mutableStateOf(false) }

    // Schedule-mode specific state
    var dayOffset by remember { mutableIntStateOf(0) } // 0=今天, 1=明天, 2=后天
    var remindBeforeMin by remember { mutableIntStateOf(0) } // 0=准点, 10, 30, or custom
    var isCustomAdvance by remember { mutableStateOf(false) }
    var customAdvanceMin by remember { mutableIntStateOf(20) }
    var scheduleAsAlarm by remember { mutableStateOf(false) }
    var syncToCalendar by remember(hasCalendarPermission) { mutableStateOf(hasCalendarPermission) }

    // Alarm-mode specific state (matching screenshot exactly)
    var repeatMode by remember { mutableStateOf(AlarmRepeatMode.ONCE) }
    var customDaysMask by remember { mutableIntStateOf(0x1F) } // Default Mon-Fri when user opens 自定义
    var vibrationMode by remember { mutableStateOf(AlarmVibrationMode.DEFAULT) }
    var showVibrationPicker by remember { mutableStateOf(false) }
    var snoozeEnabled by remember { mutableStateOf(true) }
    var snoozeIntervalMin by remember { mutableIntStateOf(5) }
    var snoozeMaxCount by remember { mutableIntStateOf(3) }
    var showSnoozePicker by remember { mutableStateOf(false) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sheetModeIndex, repeatMode) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(if (sheetModeIndex == 1 && repeatMode == AlarmRepeatMode.FLASH_SALE) 500L else 10_000L)
        }
    }

    val isAlarmMode = sheetModeIndex == 1
    val nextAlarmMs = remember(hour, minute, second, repeatMode, customDaysMask, nowMs / 1000L) {
        computeNextAlarmEpochMs(
            hour = hour,
            minute = minute,
            second = second,
            repeatMode = repeatMode,
            customDaysMask = customDaysMask,
            nowMs = nowMs
        )
    }
    val alarmCountdownText = remember(nextAlarmMs, nowMs / 1000L, repeatMode) {
        formatCountdownLabel(
            targetMs = nextAlarmMs,
            nowMs = nowMs,
            includeSeconds = repeatMode == AlarmRepeatMode.FLASH_SALE
        )
    }

    val previewDate = remember(dayOffset) { LocalDate.now(zone).plusDays(dayOffset.toLong()) }
    val scheduleRawEpochMs = remember(previewDate, hour, minute) {
        previewDate.atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }
    val effectiveScheduleMs = if (dayOffset == 0 && scheduleRawEpochMs <= nowMs + 15_000L) {
        scheduleRawEpochMs + 86_400_000L
    } else {
        scheduleRawEpochMs
    }
    val autoRolledTomorrow = effectiveScheduleMs != scheduleRawEpochMs
    val effectiveLeadMin = if (isCustomAdvance) customAdvanceMin.coerceIn(1, 180) else remindBeforeMin
    val scheduleDiffMin = ((effectiveScheduleMs - effectiveLeadMin * 60_000L - nowMs) / 60_000L).coerceAtLeast(0L)
    val scheduleCountdownHint = when {
        autoRolledTomorrow -> "今天该时间已过，将自动设为明天"
        scheduleDiffMin < 1L -> "保存后将很快提醒"
        scheduleDiffMin < 60L -> "将在 ${scheduleDiffMin} 分钟后提醒"
        else -> "将在 ${scheduleDiffMin / 60} 小时 ${scheduleDiffMin % 60} 分后提醒"
    }
    val scheduleDateLabel = remember(previewDate, dayOffset, autoRolledTomorrow) {
        when {
            autoRolledTomorrow -> "明天"
            dayOffset == 0 -> "今天"
            dayOffset == 1 -> "明天"
            dayOffset == 2 -> "后天"
            else -> previewDate.format(DateTimeFormatter.ofPattern("M月d日"))
        }
    }

    fun applyQuickPreset(targetMillis: Long) {
        val zdt = Instant.ofEpochMilli(targetMillis).atZone(zone)
        val today = LocalDate.now(zone)
        dayOffset = ChronoUnit.DAYS.between(today, zdt.toLocalDate()).toInt().coerceIn(0, 2)
        hour = zdt.hour
        minute = zdt.minute
    }

    fun submit() {
        if (isAlarmMode) {
            val cleanTitle = title.trim().ifBlank {
                if (repeatMode == AlarmRepeatMode.FLASH_SALE) "秒抢闹钟" else "闹钟"
            }
            onSave(
                SaveReminderRequest(
                    title = cleanTitle,
                    note = "",
                    eventTimeMs = nextAlarmMs,
                    remindBeforeMinutes = 0,
                    syncToCalendar = false,
                    isAlarm = true,
                    ringtoneUri = defaultAlarmRingtoneUri,
                    ringtoneTitle = defaultAlarmRingtoneTitle,
                    repeatMode = repeatMode,
                    customDaysMask = if (repeatMode == AlarmRepeatMode.CUSTOM_DAYS) customDaysMask else 0,
                    targetSecond = if (repeatMode == AlarmRepeatMode.FLASH_SALE) second else 0,
                    vibrationMode = vibrationMode,
                    snoozeEnabled = snoozeEnabled,
                    snoozeIntervalMin = snoozeIntervalMin,
                    snoozeMaxCount = snoozeMaxCount
                )
            )
            onDismiss()
        } else {
            if (title.isBlank()) {
                showEmptyError = true
                return
            }
            onSave(
                SaveReminderRequest(
                    title = title.trim(),
                    note = note.trim(),
                    eventTimeMs = effectiveScheduleMs,
                    remindBeforeMinutes = effectiveLeadMin,
                    syncToCalendar = syncToCalendar,
                    isAlarm = scheduleAsAlarm,
                    ringtoneUri = if (scheduleAsAlarm) defaultAlarmRingtoneUri else null,
                    ringtoneTitle = if (scheduleAsAlarm) defaultAlarmRingtoneTitle else null,
                    repeatMode = AlarmRepeatMode.ONCE,
                    vibrationMode = vibrationMode,
                    snoozeEnabled = snoozeEnabled,
                    snoozeIntervalMin = snoozeIntervalMin,
                    snoozeMaxCount = snoozeMaxCount
                )
            )
            onDismiss()
        }
    }

    RubberBandBottomSheet(
        onDismiss = onDismiss,
        initialFraction = 0.88f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Exact screenshot-style top bar: frosted 取消 pill | Centered Title | frosted 完成 pill
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(50))
                        .background(CalmColors.PillBg)
                        .border(0.75.dp, CalmColors.PillBorder, RoundedCornerShape(50))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = "取消",
                        color = CalmColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    text = if (isAlarmMode) "新建闹钟" else "新建日程",
                    color = CalmColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(RoundedCornerShape(50))
                        .background(CalmColors.PillBg)
                        .border(0.75.dp, CalmColors.PillBorder, RoundedCornerShape(50))
                        .clickable(onClick = ::submit)
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = "完成",
                        color = CalmColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Sleek 2-segment switch between 日程提醒 and 新建闹钟
            GlassSlidingSegmentedControl(
                items = listOf("日程提醒", "新建闹钟"),
                selectedIndex = sheetModeIndex,
                onSelectIndex = {
                    sheetModeIndex = it
                    showEmptyError = false
                },
                height = 38.dp,
                fontSize = 13.sp
            )

            if (isAlarmMode) {
                // Live countdown subtitle matching screenshot
                Text(
                    text = alarmCountdownText,
                    color = CalmColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                // Snapping Wheel Picker Card (HH : mm [: ss for 秒抢闹钟])
                WheelTimePickerCard(
                    hour = hour,
                    minute = minute,
                    second = second,
                    showSeconds = repeatMode == AlarmRepeatMode.FLASH_SALE,
                    onHourChange = { hour = it },
                    onMinuteChange = { minute = it },
                    onSecondChange = { second = it }
                )

                // 4 Repeat/Mode Pills: 响一次 | 工作日 | 秒抢闹钟 | 自定义
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    AlarmRepeatMode.entries.forEach { mode ->
                        val active = mode == repeatMode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) CalmColors.AccentBlue else CalmColors.PillBg)
                                .clickable { repeatMode = mode }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                color = if (active) Color.White else CalmColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }

                // Custom weekday selector when 自定义 is active
                if (repeatMode == AlarmRepeatMode.CUSTOM_DAYS) {
                    val dayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        dayLabels.forEachIndexed { idx, label ->
                            val bit = 1 shl idx
                            val selected = (customDaysMask and bit) != 0
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) CalmColors.AccentBlue else CalmColors.PillBg)
                                    .clickable {
                                        val toggled = customDaysMask xor bit
                                        if (toggled != 0) customDaysMask = toggled
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.White else CalmColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (repeatMode == AlarmRepeatMode.FLASH_SALE && second > 0) {
                    Text(
                        text = "秒抢模式精确到秒，建议在多任务界面锁定聆光避免被系统清理。",
                        color = CalmColors.AccentBlue,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "已自动托管至手机系统闹钟，退出或清理后台也会准点响铃。",
                        color = CalmColors.SafeGreen,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Grouped Card matching screenshot exactly: 闹钟名称 / 铃声 / 振动 / 稍后提醒
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // 闹钟名称 (clean borderless input)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                        ) {
                            if (title.isEmpty()) {
                                Text(
                                    text = "闹钟名称",
                                    color = CalmColors.TextMuted,
                                    fontSize = 15.5.sp
                                )
                            }
                            BasicTextField(
                                value = title,
                                onValueChange = { title = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = CalmColors.TextPrimary,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(CalmColors.AccentBlue),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        IosInsetDivider(indentStart = 18.dp)

                        // 铃声 (opens system ringtone picker directly — NO 试听 button!)
                        AlarmSettingsRow(
                            title = "铃声",
                            subtitle = defaultAlarmRingtoneTitle,
                            onClick = onPickAlarmRingtone
                        )

                        IosInsetDivider(indentStart = 18.dp)

                        // 振动 (expands 5 vibration patterns)
                        AlarmSettingsRow(
                            title = "振动",
                            subtitle = vibrationMode.label,
                            onClick = { showVibrationPicker = !showVibrationPicker }
                        )
                        if (showVibrationPicker) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AlarmVibrationMode.entries.forEach { vm ->
                                    GlassChip(
                                        label = vm.label,
                                        selected = vibrationMode == vm,
                                        onClick = { vibrationMode = vm }
                                    )
                                }
                            }
                        }

                        IosInsetDivider(indentStart = 18.dp)

                        // 稍后提醒 (interval + max repeat count)
                        AlarmSettingsRow(
                            title = "稍后提醒",
                            subtitle = if (snoozeEnabled) {
                                "响铃间隔 ${snoozeIntervalMin} 分钟，响铃次数 ${snoozeMaxCount} 次"
                            } else {
                                "已关闭"
                            },
                            onClick = { showSnoozePicker = !showSnoozePicker }
                        )
                        if (showSnoozePicker) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DarkToggleRow(
                                    label = "允许稍后提醒",
                                    checked = snoozeEnabled,
                                    onCheckedChange = { snoozeEnabled = it }
                                )
                                if (snoozeEnabled) {
                                    Text("响铃间隔", color = CalmColors.TextSecondary, fontSize = 11.5.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(3, 5, 10, 15).forEach { mins ->
                                            GlassChip(
                                                label = "${mins}分钟",
                                                selected = snoozeIntervalMin == mins,
                                                onClick = { snoozeIntervalMin = mins },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    Text("响铃次数", color = CalmColors.TextSecondary, fontSize = 11.5.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(1, 3, 5, 10).forEach { cnt ->
                                            GlassChip(
                                                label = "${cnt}次",
                                                selected = snoozeMaxCount == cnt,
                                                onClick = { snoozeMaxCount = cnt },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Schedule Reminder Mode
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        if (showEmptyError && it.isNotBlank()) showEmptyError = false
                    },
                    label = { Text("要提醒你做什么？") },
                    placeholder = { Text("例如：15:00 开会 / 摘耳机休息 / 拿快递") },
                    singleLine = true,
                    isError = showEmptyError,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CalmColors.AccentBlue,
                        unfocusedBorderColor = CalmColors.CardBorderTop,
                        focusedTextColor = CalmColors.TextPrimary,
                        unfocusedTextColor = CalmColors.TextPrimary,
                        focusedLabelColor = CalmColors.AccentBlue,
                        unfocusedLabelColor = CalmColors.TextSecondary
                    )
                )
                if (showEmptyError) {
                    Text(
                        text = "请输入提醒事项标题",
                        color = CalmColors.DangerRed,
                        fontSize = 11.5.sp
                    )
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    placeholder = { Text("地点、会议号或简短说明") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CalmColors.AccentBlue,
                        unfocusedBorderColor = CalmColors.CardBorderTop,
                        focusedTextColor = CalmColors.TextPrimary,
                        unfocusedTextColor = CalmColors.TextPrimary,
                        focusedLabelColor = CalmColors.AccentBlue,
                        unfocusedLabelColor = CalmColors.TextSecondary
                    )
                )

                // Quick time presets (15m / 30m / 1h only)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("快捷时间", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassChip(label = "15分钟后", selected = false, onClick = {
                            applyQuickPreset(System.currentTimeMillis() + 15L * 60_000L)
                        })
                        GlassChip(label = "30分钟后", selected = false, onClick = {
                            applyQuickPreset(System.currentTimeMillis() + 30L * 60_000L)
                        })
                        GlassChip(label = "1小时后", selected = false, onClick = {
                            applyQuickPreset(System.currentTimeMillis() + 60L * 60_000L)
                        })
                    }
                }

                // Date + 1-minute scrollable wheel picker
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("提醒时间", color = CalmColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = scheduleCountdownHint,
                                color = if (autoRolledTomorrow) CalmColors.WarnAmber else CalmColors.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            text = "$scheduleDateLabel ${"%02d:%02d".format(hour, minute)}",
                            color = CalmColors.AccentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    GlassSlidingSegmentedControl(
                        items = listOf("今天", "明天", "后天"),
                        selectedIndex = dayOffset,
                        onSelectIndex = { dayOffset = it },
                        height = 36.dp,
                        fontSize = 12.5.sp
                    )

                    WheelTimePickerCard(
                        hour = hour,
                        minute = minute,
                        second = 0,
                        showSeconds = false,
                        onHourChange = { hour = it },
                        onMinuteChange = { minute = it },
                        onSecondChange = {}
                    )
                }

                // Advance notice: strictly 准点 | 提前10分 | 提前30分 | 自定义
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("提前提醒", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassChip(
                            label = "准点",
                            selected = !isCustomAdvance && remindBeforeMin == 0,
                            onClick = { isCustomAdvance = false; remindBeforeMin = 0 },
                            modifier = Modifier.weight(1f)
                        )
                        GlassChip(
                            label = "提前10分",
                            selected = !isCustomAdvance && remindBeforeMin == 10,
                            onClick = { isCustomAdvance = false; remindBeforeMin = 10 },
                            modifier = Modifier.weight(1f)
                        )
                        GlassChip(
                            label = "提前30分",
                            selected = !isCustomAdvance && remindBeforeMin == 30,
                            onClick = { isCustomAdvance = false; remindBeforeMin = 30 },
                            modifier = Modifier.weight(1f)
                        )
                        GlassChip(
                            label = "自定义",
                            selected = isCustomAdvance,
                            onClick = { isCustomAdvance = true },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (isCustomAdvance) {
                        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                StepCirclePill("−5") {
                                    customAdvanceMin = (customAdvanceMin - 5).coerceIn(1, 180)
                                }
                                StepCirclePill("−1") {
                                    customAdvanceMin = (customAdvanceMin - 1).coerceIn(1, 180)
                                }
                                Text(
                                    text = "$customAdvanceMin 分钟",
                                    color = CalmColors.TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                StepCirclePill("+1") {
                                    customAdvanceMin = (customAdvanceMin + 1).coerceIn(1, 180)
                                }
                                StepCirclePill("+5") {
                                    customAdvanceMin = (customAdvanceMin + 5).coerceIn(1, 180)
                                }
                            }
                        }
                    }
                }

                // Delivery mode: 普通通知 vs 闹铃提醒 (NO 试听!)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("提醒方式", color = CalmColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    GlassSlidingSegmentedControl(
                        items = listOf("普通通知", "闹铃提醒"),
                        selectedIndex = if (scheduleAsAlarm) 1 else 0,
                        onSelectIndex = { scheduleAsAlarm = it == 1 },
                        height = 38.dp,
                        fontSize = 12.5.sp
                    )
                    if (scheduleAsAlarm) {
                        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            AlarmSettingsRow(
                                title = "铃声",
                                subtitle = defaultAlarmRingtoneTitle,
                                onClick = onPickAlarmRingtone
                            )
                        }
                    }
                }

                // Optional sync to Android System Calendar
                GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DarkToggleRow(
                            label = "同步写入手机系统日历",
                            checked = syncToCalendar && hasCalendarPermission,
                            onCheckedChange = { want ->
                                if (want && !hasCalendarPermission) {
                                    onRequestCalendarPermission()
                                } else {
                                    syncToCalendar = want
                                }
                            }
                        )
                        Text(
                            text = if (hasCalendarPermission) {
                                "同步至系统日历后，即使退出或清理软件后台也能准点收到系统通知。"
                            } else {
                                "授权日历权限后，新建提醒将自动同步至手机自带日历，后台清理也能准点提醒。"
                            },
                            color = CalmColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmSettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = CalmColors.TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = CalmColors.TextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "›",
            color = CalmColors.TextMuted,
            fontSize = 22.sp,
            fontWeight = FontWeight.Light,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
}

@Composable
private fun StepCirclePill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CalmColors.AccentSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = CalmColors.AccentBlue,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun WheelTimePickerCard(
    hour: Int,
    minute: Int,
    second: Int,
    showSeconds: Boolean,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    onSecondChange: (Int) -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        alphaTop = 0.94f,
        alphaBottom = 0.98f
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
            contentAlignment = Alignment.Center
        ) {
            // Subtle center selection guide lines matching screenshot
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(50.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(CalmColors.Divider)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(CalmColors.Divider)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                WheelNumberPicker(
                    count = 24,
                    selectedValue = hour,
                    onValueChange = onHourChange,
                    modifier = Modifier.width(if (showSeconds) 80.dp else 98.dp)
                )
                Spacer(modifier = Modifier.width(if (showSeconds) 6.dp else 18.dp))
                WheelNumberPicker(
                    count = 60,
                    selectedValue = minute,
                    onValueChange = onMinuteChange,
                    modifier = Modifier.width(if (showSeconds) 80.dp else 98.dp)
                )
                if (showSeconds) {
                    Spacer(modifier = Modifier.width(6.dp))
                    WheelNumberPicker(
                        count = 60,
                        selectedValue = second,
                        onValueChange = onSecondChange,
                        modifier = Modifier.width(80.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WheelNumberPicker(
    count: Int,
    selectedValue: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemHeight = 50.dp
    // Repeat range many times so scrolling wraps smoothly like iOS / ColorOS clock wheels
    val virtualCount = count * 100
    val baseOffset = (virtualCount / 2) - ((virtualCount / 2) % count)
    val initialIndex = baseOffset + selectedValue.coerceIn(0, count - 1)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex +
                if (listState.firstVisibleItemScrollOffset > 40) 1 else 0
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centeredIndex }
            .distinctUntilChanged()
            .collect { idx ->
                val v = ((idx % count) + count) % count
                onValueChange(v)
            }
    }

    // Sync programmatically when quick presets change selectedValue externally
    LaunchedEffect(selectedValue) {
        val currentMod = ((centeredIndex % count) + count) % count
        if (currentMod != selectedValue && !listState.isScrollInProgress) {
            val delta = selectedValue - currentMod
            val target = (centeredIndex + delta).coerceIn(0, virtualCount - 1)
            scope.launch { listState.scrollToItem(target) }
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(virtualCount) { index ->
            val value = index % count
            val isSelected = index == centeredIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "%02d".format(value),
                    color = if (isSelected) CalmColors.TextPrimary else CalmColors.TextMuted,
                    fontSize = if (isSelected) 27.sp else 20.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.alpha(if (isSelected) 1f else 0.56f),
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}
