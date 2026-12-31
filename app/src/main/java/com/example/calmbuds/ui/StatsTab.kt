package com.example.calmbuds.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calmbuds.model.AlarmRepeatMode
import com.example.calmbuds.model.CalendarEventItem
import com.example.calmbuds.model.CalendarScheduleUiState
import com.example.calmbuds.model.DailyVolumePoint
import com.example.calmbuds.model.DeviceUsageStat
import com.example.calmbuds.model.StatsPeriod
import com.example.calmbuds.model.StatsSnapshot
import com.example.calmbuds.model.UserTaskReminder
import com.example.calmbuds.model.formatCustomDaysLabel
import com.example.calmbuds.model.formatSharePercent
import com.example.calmbuds.ui.components.CalendarIcon
import com.example.calmbuds.ui.components.CardBadgeHeader
import com.example.calmbuds.ui.components.ClockIcon
import com.example.calmbuds.ui.components.DeviceArtwork
import com.example.calmbuds.ui.components.DurationHeadline
import com.example.calmbuds.ui.components.GlassButton
import com.example.calmbuds.ui.components.GlassButtonTone
import com.example.calmbuds.ui.components.GlassCard
import com.example.calmbuds.ui.components.HeadphoneMiniIcon
import com.example.calmbuds.ui.components.IosInsetDivider
import com.example.calmbuds.ui.components.IosSquircleBadge
import com.example.calmbuds.ui.components.IosTopCapsuleButton
import com.example.calmbuds.ui.components.PeriodSegmentedControl
import com.example.calmbuds.ui.components.SunIcon
import com.example.calmbuds.ui.components.WaveformIcon
import com.example.calmbuds.ui.theme.CalmColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun StatsTab(
    stats: StatsSnapshot,
    calendarState: CalendarScheduleUiState,
    isAlarmBgReady: Boolean,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onRefreshCalendar: () -> Unit,
    onOpenNewReminder: () -> Unit,
    onOpenNewAlarm: () -> Unit,
    onOpenAlarmBackgroundSetup: () -> Unit,
    onOpenSystemAlarms: () -> Unit,
    onOpenSystemCalendarEvent: (Long) -> Unit,
    onToggleTaskCompleted: (Long, Boolean) -> Unit,
    onToggleReminderEnabled: (Long, Boolean) -> Unit,
    onDeleteTaskReminder: (Long) -> Unit,
    onRemindSystemEvent: (CalendarEventItem) -> Unit,
    onDeviceClick: (DeviceUsageStat) -> Unit
) {
    val records = stats.personalRecords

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
        // Apple iOS Large Title header + clean "+ 新建提醒" capsule (Settings button removed)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "统计",
                    color = CalmColors.TextPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                IosTopCapsuleButton(
                    text = "+ 新建提醒",
                    onClick = onOpenNewReminder
                )
            }
        }

        // System Calendar Schedule & Task Reminders card
        item {
            CalendarScheduleCard(
                calendarState = calendarState,
                isAlarmBgReady = isAlarmBgReady,
                onRequestCalendarPermission = onRequestCalendarPermission,
                onRefreshCalendar = onRefreshCalendar,
                onOpenNewReminder = onOpenNewReminder,
                onOpenNewAlarm = onOpenNewAlarm,
                onOpenAlarmBackgroundSetup = onOpenAlarmBackgroundSetup,
                onOpenSystemAlarms = onOpenSystemAlarms,
                onOpenSystemCalendarEvent = onOpenSystemCalendarEvent,
                onToggleTaskCompleted = onToggleTaskCompleted,
                onToggleReminderEnabled = onToggleReminderEnabled,
                onDeleteTaskReminder = onDeleteTaskReminder,
                onRemindSystemEvent = onRemindSystemEvent
            )
        }

        // Weekly Wearing Duration Smooth Bezier Line Chart (exact match to user's reference image!)
        item {
            WeeklyWearDurationLineCard(
                weeklyDailySeconds = stats.weeklyDailySeconds,
                todayDowIdx = stats.todayDayOfWeekIndex,
                onViewWeekDetails = { onSelectPeriod(StatsPeriod.WEEK) }
            )
        }

        // Apple Health style section heading
        item {
            Text(
                text = "个人纪录",
                color = CalmColors.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }

        // 2x2 Personal Records Grid with ONE unified accent icon palette
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                    SunIcon(CalmColors.AccentBlue, size = 13.dp)
                                }
                                Text("单日佩戴最长", color = CalmColors.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            DurationHeadline(
                                seconds = records.longestDaySec,
                                numberSize = 27.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestDayLabel,
                                color = CalmColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                    ClockIcon(CalmColors.AccentBlue, size = 13.dp)
                                }
                                Text("单次佩戴最长", color = CalmColors.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            DurationHeadline(
                                seconds = records.longestSessionSec,
                                numberSize = 27.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestSessionRange,
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                    CalendarIcon(CalmColors.AccentBlue, size = 13.dp)
                                }
                                Text("连续记录最长", color = CalmColors.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${records.longestStreakDays}",
                                    color = CalmColors.TextPrimary,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = " 天",
                                    color = CalmColors.TextSecondary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(bottom = 3.dp)
                                )
                            }
                            Text(
                                text = records.longestStreakRange,
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }

                    GlassCard(modifier = Modifier.weight(1f).height(142.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(15.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                IosSquircleBadge(backgroundColor = CalmColors.AccentSoft, size = 24.dp) {
                                    CalendarIcon(CalmColors.AccentBlue, size = 13.dp)
                                }
                                Text("单月佩戴最长", color = CalmColors.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            DurationHeadline(
                                seconds = records.longestMonthSec,
                                numberSize = 26.sp,
                                unitSize = 13.sp
                            )
                            Text(
                                text = records.longestMonthLabel,
                                color = CalmColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Most used device card (matches Image 2)
        item {
            val mostUsed = records.mostUsedDevice
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = mostUsed?.let { d -> { onDeviceClick(d) } }
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CardBadgeHeader("戴的最久的耳机", icon = { HeadphoneMiniIcon(CalmColors.AccentBlue) })
                    if (mostUsed != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            DeviceArtwork(type = mostUsed.device.iconType, size = 60.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = mostUsed.device.displayName,
                                    color = CalmColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                DurationHeadline(
                                    seconds = mostUsed.totalSec,
                                    numberSize = 30.sp,
                                    unitSize = 14.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "暂无佩戴记录，连接耳机后将自动开始累计时长。",
                            color = CalmColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // Period segmented control + date range
        item {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PeriodSegmentedControl(
                    selected = stats.period,
                    onSelect = onSelectPeriod
                )
                Text(
                    text = stats.dateRangeLabel,
                    color = CalmColors.TextPrimary.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Total duration card
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CardBadgeHeader("累计佩戴时长", icon = { ClockIcon(CalmColors.AccentBlue) })
                    DurationHeadline(
                        seconds = stats.periodTotalSec,
                        numberSize = 38.sp,
                        unitSize = 16.sp
                    )
                    Text(
                        text = if (stats.period == StatsPeriod.ALL) "已记录历史总佩戴时长" else "当前「${stats.period.label}」累计佩戴时长",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 2-column mini sparkline & active-day tick cards (top of Image 1)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassCard(modifier = Modifier.weight(1f).height(152.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(15.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("日均佩戴时长", color = CalmColors.TextSecondary, fontSize = 12.sp)
                            DurationHeadline(
                                seconds = stats.dailyAvgSec,
                                numberSize = 24.sp,
                                unitSize = 12.sp
                            )
                            Text(
                                text = "基于 ${stats.recordedDaysCount} 个有记录日",
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        MiniSparklineBars(values = stats.dailySparkline)
                    }
                }

                GlassCard(modifier = Modifier.weight(1f).height(152.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(15.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("有记录天数", color = CalmColors.TextSecondary, fontSize = 12.sp)
                            Text(
                                text = "${stats.recordedDaysCount}",
                                color = CalmColors.TextPrimary,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "截至今天 ${stats.spanDaysCount} 天",
                                color = CalmColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        ActiveDayTickStrip(ticks = stats.activeDayTicks)
                    }
                }
            }
        }

        // Device usage ranking card (matches Image 1)
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CardBadgeHeader("耳机使用情况", icon = { HeadphoneMiniIcon(CalmColors.AccentBlue) })
                    if (stats.deviceRanking.isEmpty()) {
                        Text("暂无设备记录", color = CalmColors.TextSecondary, fontSize = 13.sp)
                    } else {
                        stats.deviceRanking.forEachIndexed { idx, item ->
                            DeviceUsageRankRow(
                                rank = idx + 1,
                                stat = item,
                                onClick = { onDeviceClick(item) }
                            )
                            if (idx < stats.deviceRanking.lastIndex) {
                                IosInsetDivider(indentStart = 62.dp)
                            }
                        }
                    }
                }
            }
        }

        // Interactive volume trend card (bottom of Image 1)
        item {
            VolumeTrendCard(
                points = stats.volumeTrend,
                overallAvgDb = stats.avgVolumeDb,
                safeThreshold = stats.safeDbThreshold
            )
        }

        item {
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun DeviceUsageRankRow(
    rank: Int,
    stat: DeviceUsageStat,
    onClick: () -> Unit
) {
    val fraction = (stat.sharePercent / 100f).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onClick() })
            }
            .padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "$rank",
                color = CalmColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.width(14.dp),
                textAlign = TextAlign.Center
            )
            DeviceArtwork(type = stat.device.iconType, size = 38.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stat.device.displayName,
                    color = CalmColors.TextPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    DurationHeadline(
                        seconds = stat.totalSec,
                        numberSize = 22.sp,
                        unitSize = 11.sp
                    )
                    Text(
                        text = formatSharePercent(stat.sharePercent),
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        // Slim rounded progress bar aligned under text
        Box(
            modifier = Modifier
                .padding(start = 62.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(CalmColors.BarTrack)
        ) {
            val barFraction = if (stat.totalSec > 0L) fraction.coerceAtLeast(0.02f) else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth(barFraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CalmColors.BarFill)
            )
        }
    }
}

@Composable
private fun MiniSparklineBars(values: List<Long>) {
    val maxVal = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val barFill = CalmColors.BarFill
    val barTrack = CalmColors.BarTrack
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        if (values.isEmpty()) return@Canvas
        val gap = 1.6.dp.toPx()
        val barW = ((size.width - gap * (values.size - 1)) / values.size).coerceAtLeast(1.2f)
        values.forEachIndexed { idx, v ->
            val ratio = if (v > 0L) (v.toFloat() / maxVal).coerceIn(0.12f, 1f) else 0.08f
            val h = size.height * ratio
            drawRoundRect(
                color = if (v > 0L) barFill.copy(alpha = 0.85f) else barTrack,
                topLeft = Offset(idx * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun ActiveDayTickStrip(ticks: List<Boolean>) {
    val barFill = CalmColors.BarFill
    val barTrack = CalmColors.BarTrack
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
    ) {
        if (ticks.isEmpty()) return@Canvas
        val gap = 1.5.dp.toPx()
        val barW = ((size.width - gap * (ticks.size - 1)) / ticks.size).coerceAtLeast(1.2f)
        ticks.forEachIndexed { idx, active ->
            drawRoundRect(
                color = if (active) barFill.copy(alpha = 0.88f) else barTrack,
                topLeft = Offset(idx * (barW + gap), if (active) 0f else size.height * 0.45f),
                size = Size(barW, if (active) size.height else size.height * 0.55f),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun VolumeTrendCard(
    points: List<DailyVolumePoint>,
    overallAvgDb: Float,
    safeThreshold: Int
) {
    var selectedIdx by remember(points) { mutableStateOf<Int?>(null) }
    val activePoint = selectedIdx?.let { points.getOrNull(it) }
    val displayDb = activePoint?.avgDb ?: overallAvgDb
    val isHigh = displayDb >= safeThreshold

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardBadgeHeader(
                title = "音量趋势",
                icon = { WaveformIcon(CalmColors.AccentBlue) },
                trailing = {
                    activePoint?.let {
                        Text(it.label, color = CalmColors.AccentBlue, fontSize = 12.sp)
                    }
                }
            )
            Text(
                text = if (activePoint != null) "${activePoint.label} 平均音量" else "平均音量",
                color = CalmColors.TextSecondary,
                fontSize = 12.sp
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (displayDb > 0f) "${displayDb.roundToInt()}" else "--",
                    color = if (isHigh && displayDb > 0f) CalmColors.WarnAmber else CalmColors.TextPrimary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = " dB(A)",
                    color = CalmColors.TextSecondary,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }

            if (points.isNotEmpty()) {
                val warnAmber = CalmColors.WarnAmber
                val accentBar = CalmColors.AccentBlue
                val selectedBar = CalmColors.TextPrimary
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .pointerInput(points) {
                            detectTapGestures { offset ->
                                val idx = ((offset.x / size.width) * points.size).toInt()
                                    .coerceIn(0, points.lastIndex)
                                selectedIdx = idx
                            }
                        }
                        .pointerInput(points) {
                            detectHorizontalDragGestures(
                                onDragEnd = { selectedIdx = null },
                                onDragCancel = { selectedIdx = null }
                            ) { change, _ ->
                                change.consume()
                                val idx = ((change.position.x / size.width) * points.size).toInt()
                                    .coerceIn(0, points.lastIndex)
                                selectedIdx = idx
                            }
                        }
                ) {
                    val minDb = 40f
                    val maxDb = 96f
                    // Threshold dashed-style guide line
                    val threshRatio = ((safeThreshold - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
                    val threshY = size.height * (1f - threshRatio)
                    drawLine(
                        color = warnAmber.copy(alpha = 0.45f),
                        start = Offset(0f, threshY),
                        end = Offset(size.width, threshY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val gap = 4.dp.toPx()
                    val barW = ((size.width - gap * (points.size - 1)) / points.size).coerceAtLeast(3f)
                    points.forEachIndexed { idx, p ->
                        val ratio = ((p.avgDb - minDb) / (maxDb - minDb)).coerceIn(0.08f, 1f)
                        val bh = size.height * ratio
                        val isSelected = idx == selectedIdx
                        val barColor = when {
                            isSelected -> selectedBar
                            p.avgDb >= safeThreshold -> warnAmber.copy(alpha = 0.85f)
                            else -> accentBar.copy(alpha = if (selectedIdx == null) 0.78f else 0.40f)
                        }
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(idx * (barW + gap), size.height - bh),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(barW / 2f)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("连接耳机播放音频后，这里将绘制每日平均音量趋势", color = CalmColors.TextMuted, fontSize = 12.sp)
                }
            }

            Text(
                text = "按住图表并滑动查看平均音量",
                color = CalmColors.TextMuted,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * "本周佩戴时长" smooth cubic Bezier curve card faithfully recreating the user's reference design:
 * - Header: "本周佩戴时长" (left) + "查看详情 →" (right, expands 7-day breakdown & switches to Week)
 * - Left vertical blue accent pill + "佩戴时长" + bold "X.X小时" for the selected day
 * - Left Y-axis: top max hours, rotated "佩戴时长", bottom "0小时"
 * - Smooth Bezier curve split into vivid blue (up to selected day) + pale blue (after selected day)
 * - Crisp vertical hairline + white-ringed blue dot + floating bold day label ("周一".."周日")
 * - Bottom X-axis: "周一" · "day" · "周日"
 */
@Composable
private fun WeeklyWearDurationLineCard(
    weeklyDailySeconds: List<Long>,
    todayDowIdx: Int,
    onViewWeekDetails: () -> Unit
) {
    val dayNames = remember { listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日") }
    val hours = remember(weeklyDailySeconds) {
        (0..6).map { idx -> (weeklyDailySeconds.getOrElse(idx) { 0L } / 3600f) }
    }
    val defaultDay = remember(hours, todayDowIdx) {
        hours.indexOfLast { it > 0.01f }.takeIf { it >= 0 } ?: todayDowIdx.coerceIn(0, 6)
    }
    var selectedIdx by remember(defaultDay) { mutableIntStateOf(defaultDay) }
    var showDetailList by remember { mutableStateOf(false) }

    val safeSel = selectedIdx.coerceIn(0, 6)
    val selectedHours = hours[safeSel]
    val rawMax = hours.maxOrNull() ?: 0f
    // Auto ceiling slightly above weekly peak (minimum 1.0小时 so 0-data weeks still scale cleanly)
    val ceilingHours = if (rawMax <= 0.1f) {
        2.0f
    } else {
        ((rawMax * 1.15f * 10f).toInt() / 10f).coerceAtLeast(rawMax + 0.2f).coerceAtLeast(1.0f)
    }

    val lineBlue = CalmColors.AccentBlue
    val lineFutureBlue = lineBlue.copy(alpha = 0.36f)
    val gridColor = CalmColors.Divider
    val hairlineColor = CalmColors.TextSecondary.copy(alpha = 0.65f)
    val haloColor = CalmColors.CardSurface
    val labelTextColor = CalmColors.TextPrimary

    val labelPaint = remember(labelTextColor) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = labelTextColor.toArgb()
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header Row: 本周佩戴时长 | 查看详情 →
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "本周佩戴时长",
                    color = CalmColors.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (showDetailList) "收起详情" else "查看详情 →",
                    color = CalmColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            showDetailList = !showDetailList
                            onViewWeekDetails()
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            // Left blue vertical pill + 佩戴时长 + X.X小时
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(lineBlue)
                )
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "佩戴时长",
                        color = CalmColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${"%.1f".format(selectedHours)}小时",
                        color = CalmColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // Chart body: Left Y-axis + Smooth Dual-Tone Cubic Bezier Curve
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Y-axis column: Top ceiling | rotated "佩戴时长" | Bottom "0小时"
                Column(
                    modifier = Modifier
                        .width(44.dp)
                        .fillMaxHeight()
                        .padding(top = 26.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "${"%.1f".format(ceilingHours)}小时",
                        color = CalmColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = "佩戴时长",
                            color = CalmColors.TextMuted,
                            fontSize = 10.sp,
                            modifier = Modifier.rotate(-90f),
                            maxLines = 1
                        )
                    }
                    Text(
                        text = "0小时",
                        color = CalmColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Interactive Bezier Curve Canvas
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(hours) {
                            detectTapGestures { offset ->
                                val padX = 12.dp.toPx()
                                val plotW = (size.width - padX * 2).coerceAtLeast(1f)
                                val idx = (((offset.x - padX) / plotW) * 6f).roundToInt().coerceIn(0, 6)
                                selectedIdx = idx
                            }
                        }
                        .pointerInput(hours) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val padX = 12.dp.toPx()
                                val plotW = (size.width - padX * 2).coerceAtLeast(1f)
                                val idx = (((change.position.x - padX) / plotW) * 6f).roundToInt().coerceIn(0, 6)
                                selectedIdx = idx
                            }
                        }
                ) {
                    val topPad = 34.dp.toPx()
                    val bottomPad = 10.dp.toPx()
                    val padX = 12.dp.toPx()
                    val plotW = (size.width - padX * 2).coerceAtLeast(1f)
                    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                    val baseY = topPad + plotH

                    // Faint horizontal grid lines
                    for (r in 0..3) {
                        val gy = topPad + plotH * (r / 3f)
                        drawLine(
                            color = gridColor.copy(alpha = 0.55f),
                            start = Offset(padX, gy),
                            end = Offset(padX + plotW, gy),
                            strokeWidth = 0.7.dp.toPx()
                        )
                    }

                    // Compute 7 data point coordinates
                    val pts = (0..6).map { i ->
                        val x = padX + plotW * (i / 6f)
                        val norm = (hours[i] / ceilingHours).coerceIn(0f, 1f)
                        val y = baseY - plotH * norm
                        Offset(x, y)
                    }

                    // Build smooth Catmull-Rom -> Cubic Bezier curve clamped within [topPad, baseY]
                    val curvePath = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        for (i in 0 until 6) {
                            val p0 = pts[(i - 1).coerceAtLeast(0)]
                            val p1 = pts[i]
                            val p2 = pts[i + 1]
                            val p3 = pts[(i + 2).coerceAtMost(6)]
                            val c1x = p1.x + (p2.x - p0.x) / 6f
                            val c1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(topPad, baseY)
                            val c2x = p2.x - (p3.x - p1.x) / 6f
                            val c2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(topPad, baseY)
                            cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
                        }
                    }

                    val selPt = pts[safeSel]

                    // Vertical indicator hairline running from above the point to the bottom axis
                    val lineTopY = (selPt.y - 16.dp.toPx()).coerceAtLeast(22.dp.toPx())
                    drawLine(
                        color = hairlineColor,
                        start = Offset(selPt.x, lineTopY),
                        end = Offset(selPt.x, baseY),
                        strokeWidth = 1.15.dp.toPx()
                    )

                    // Left portion of curve (<= selected day): vivid blue
                    clipRect(left = 0f, top = 0f, right = selPt.x, bottom = size.height) {
                        drawPath(
                            path = curvePath,
                            color = lineBlue,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    // Right portion of curve (> selected day): soft pale translucent blue
                    clipRect(left = selPt.x, top = 0f, right = size.width, bottom = size.height) {
                        drawPath(
                            path = curvePath,
                            color = lineFutureBlue,
                            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // White-ringed solid blue dot on selected day
                    drawCircle(color = haloColor, radius = 6.2.dp.toPx(), center = selPt)
                    drawCircle(color = lineBlue, radius = 4.2.dp.toPx(), center = selPt)

                    // Bold floating weekday label ("周六") cleanly above the indicator line
                    drawIntoCanvas { canvas ->
                        labelPaint.textSize = 13.5.sp.toPx()
                        val clampedLabelX = selPt.x.coerceIn(padX + 16.dp.toPx(), size.width - padX - 16.dp.toPx())
                        val labelY = (lineTopY - 6.dp.toPx()).coerceAtLeast(14.dp.toPx())
                        canvas.nativeCanvas.drawText(dayNames[safeSel], clampedLabelX, labelY, labelPaint)
                    }
                }
            }

            // Bottom X-axis labels: 周一 · day · 周日
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 54.dp, end = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("周一", color = CalmColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                Text("day", color = CalmColors.TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                Text("周日", color = CalmColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
            }

            // Expandable 7-day breakdown when user taps "查看详情 →"
            if (showDetailList) {
                IosInsetDivider(indentStart = 0.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dayNames.forEachIndexed { idx, name ->
                        val h = hours[idx]
                        val isSel = idx == safeSel
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) CalmColors.AccentSoft else Color.Transparent)
                                .clickable { selectedIdx = idx }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (idx == todayDowIdx) "$name（今天）" else name,
                                color = if (isSel) CalmColors.AccentBlue else CalmColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(
                                text = if (h > 0.01f) "${"%.1f".format(h)} 小时" else "未佩戴",
                                color = if (h > 0.01f) CalmColors.TextPrimary else CalmColors.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarScheduleCard(
    calendarState: CalendarScheduleUiState,
    isAlarmBgReady: Boolean,
    onRequestCalendarPermission: () -> Unit,
    onRefreshCalendar: () -> Unit,
    onOpenNewReminder: () -> Unit,
    onOpenNewAlarm: () -> Unit,
    onOpenAlarmBackgroundSetup: () -> Unit,
    onOpenSystemAlarms: () -> Unit,
    onOpenSystemCalendarEvent: (Long) -> Unit,
    onToggleTaskCompleted: (Long, Boolean) -> Unit,
    onToggleReminderEnabled: (Long, Boolean) -> Unit,
    onDeleteTaskReminder: (Long) -> Unit,
    onRemindSystemEvent: (CalendarEventItem) -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val todayLabel = remember(today) {
        val dow = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[(today.dayOfWeek.value - 1).coerceIn(0, 6)]
        "${today.monthValue}月${today.dayOfMonth}日 $dow"
    }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val secTimeFmt = remember { DateTimeFormatter.ofPattern("HH:mm:ss") }
    val dayFmt = remember { DateTimeFormatter.ofPattern("M/d HH:mm") }

    fun formatScheduleTime(epochMs: Long, allDay: Boolean = false, showSeconds: Boolean = false): String {
        val zdt = Instant.ofEpochMilli(epochMs).atZone(zone)
        val d = zdt.toLocalDate()
        val tf = if (showSeconds) secTimeFmt else timeFmt
        return when {
            allDay && d == today -> "今天 全天"
            allDay && d == today.plusDays(1) -> "明天 全天"
            allDay -> "${d.monthValue}/${d.dayOfMonth} 全天"
            d == today -> "今天 ${zdt.format(tf)}"
            d == today.plusDays(1) -> "明天 ${zdt.format(tf)}"
            else -> if (showSeconds) "${d.monthValue}/${d.dayOfMonth} ${zdt.format(tf)}" else zdt.format(dayFmt)
        }
    }

    val activeReminders = calendarState.taskReminders.filter { !it.isCompleted }.take(6)
    val completedReminders = calendarState.taskReminders.filter { it.isCompleted }.take(2)
    val armedEventIds = remember(calendarState.taskReminders) {
        calendarState.taskReminders.filter { !it.isCompleted }.mapNotNull { it.syncedCalendarEventId }.toSet()
    }
    val upcomingEvents = calendarState.upcomingEvents.take(4)

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CardBadgeHeader(
                title = "日程与提醒 · $todayLabel",
                icon = { CalendarIcon(CalmColors.AccentBlue) },
                trailing = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "+ 闹钟",
                            color = CalmColors.AccentBlue,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CalmColors.AccentSoft)
                                .clickable(onClick = onOpenNewAlarm)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                        if (calendarState.hasCalendarPermission) {
                            Text(
                                text = if (calendarState.isLoading) "同步中…" else "刷新",
                                color = CalmColors.AccentBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onRefreshCalendar)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            )

            // One-tap background alarm readiness banner for ColorOS / OEM battery & lockscreen restrictions
            if (!isAlarmBgReady) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CalmColors.WarnAmber.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "开启电池无限制后，软件内秒抢闹钟与后台弹窗更稳定。",
                        color = CalmColors.TextPrimary,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "去开启",
                        onClick = onOpenAlarmBackgroundSetup,
                        tone = GlassButtonTone.NEUTRAL,
                        compact = true
                    )
                }
            }

            // Calendar permission prompt banner (still lets user add local reminders!)
            if (!calendarState.hasCalendarPermission) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CalmColors.AccentSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "接入手机系统日历，自动查看未来 7 天日程并同步提醒。",
                        color = CalmColors.TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "授权日历",
                        onClick = onRequestCalendarPermission,
                        tone = GlassButtonTone.ACCENT,
                        compact = true
                    )
                }
            }

            // Upcoming System Calendar Events
            if (upcomingEvents.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "系统日历日程",
                        color = CalmColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    upcomingEvents.forEach { ev ->
                        val now = System.currentTimeMillis()
                        val ongoing = !ev.allDay && now in ev.startMs..ev.endMs
                        val alreadyArmed = ev.id in armedEventIds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(ev.colorArgb))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.title,
                                    color = CalmColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildString {
                                    append(if (ongoing) "进行中" else formatScheduleTime(ev.startMs, ev.allDay))
                                    ev.location?.let { append(" · $it") }
                                }
                                Text(
                                    text = meta,
                                    color = if (ongoing) CalmColors.SafeGreen else CalmColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (alreadyArmed) "已设提醒" else "提醒我",
                                color = if (alreadyArmed) CalmColors.SafeGreen else CalmColors.AccentBlue,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (alreadyArmed) CalmColors.SafeGreen.copy(alpha = 0.14f)
                                        else CalmColors.AccentSoft
                                    )
                                    .clickable(enabled = !alreadyArmed) { onRemindSystemEvent(ev) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Active & recently completed user reminders
            if (activeReminders.isNotEmpty() || completedReminders.isNotEmpty()) {
                if (upcomingEvents.isNotEmpty()) {
                    IosInsetDivider(indentStart = 0.dp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "我的待办提醒",
                        color = CalmColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    (activeReminders + completedReminders).forEach { rem ->
                        TaskReminderRow(
                            reminder = rem,
                            timeLabel = formatScheduleTime(
                                rem.eventTimeMs,
                                showSeconds = rem.repeatMode == AlarmRepeatMode.FLASH_SALE
                            ),
                            onToggle = { onToggleTaskCompleted(rem.id, !rem.isCompleted) },
                            onToggleEnabled = { next -> onToggleReminderEnabled(rem.id, next) },
                            onOpenSystemAlarms = if (rem.syncedToSystemClock) onOpenSystemAlarms else null,
                            onOpenCalendar = rem.syncedCalendarEventId?.let { eid ->
                                { onOpenSystemCalendarEvent(eid) }
                            },
                            onDelete = { onDeleteTaskReminder(rem.id) }
                        )
                    }
                }
            } else if (upcomingEvents.isEmpty() && calendarState.hasCalendarPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "近期暂无日程，随时点右侧添加待办提醒。",
                        color = CalmColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "+ 添加",
                        color = CalmColors.AccentBlue,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenNewReminder)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskReminderRow(
    reminder: UserTaskReminder,
    timeLabel: String,
    onToggle: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenSystemAlarms: (() -> Unit)?,
    onOpenCalendar: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val isRepeating = reminder.repeatMode == AlarmRepeatMode.WEEKDAYS ||
        (reminder.repeatMode == AlarmRepeatMode.CUSTOM_DAYS && (reminder.customDaysMask and 0x7F) != 0)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (reminder.isCompleted) CalmColors.SafeGreen else Color.Transparent)
                .border(
                    width = 1.6.dp,
                    color = if (reminder.isCompleted) CalmColors.SafeGreen else CalmColors.AccentBlue,
                    shape = CircleShape
                )
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            if (reminder.isCompleted) {
                Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = reminder.title,
                color = if (reminder.isCompleted || !reminder.isEnabled) CalmColors.TextMuted else CalmColors.TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sub = buildString {
                    append(timeLabel)
                    if (reminder.remindBeforeMinutes > 0) append(" · 提前${reminder.remindBeforeMinutes}分")
                }
                Text(
                    text = sub,
                    color = CalmColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (reminder.isAlarm) {
                    val badge = when (reminder.repeatMode) {
                        AlarmRepeatMode.FLASH_SALE -> "秒抢"
                        AlarmRepeatMode.WEEKDAYS -> "工作日"
                        AlarmRepeatMode.CUSTOM_DAYS -> formatCustomDaysLabel(reminder.customDaysMask)
                        AlarmRepeatMode.ONCE -> "闹铃"
                    }
                    Text(
                        text = badge,
                        color = CalmColors.WarnAmber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CalmColors.WarnAmber.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (onOpenSystemAlarms != null) {
                    Text(
                        text = "系统闹钟·查看",
                        color = CalmColors.SafeGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenSystemAlarms)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                }
                if (onOpenCalendar != null) {
                    Text(
                        text = "已同步日历·查看",
                        color = CalmColors.AccentBlue,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenCalendar)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                }
            }
        }
        if (isRepeating || reminder.isAlarm) {
            Text(
                text = if (reminder.isEnabled && !reminder.isCompleted) "开" else "关",
                color = if (reminder.isEnabled && !reminder.isCompleted) CalmColors.SafeGreen else CalmColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (reminder.isEnabled && !reminder.isCompleted) CalmColors.SafeGreen.copy(alpha = 0.14f)
                        else CalmColors.PillBg
                    )
                    .clickable { onToggleEnabled(!(reminder.isEnabled && !reminder.isCompleted)) }
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            )
        }
        Text(
            text = "删除",
            color = CalmColors.TextMuted,
            fontSize = 11.5.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDelete)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}
