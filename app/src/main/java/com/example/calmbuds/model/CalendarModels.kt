package com.example.calmbuds.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

enum class AlarmRepeatMode(val label: String) {
    ONCE("响一次"),
    WEEKDAYS("工作日"),
    FLASH_SALE("秒抢闹钟"),
    CUSTOM_DAYS("自定义")
}

enum class AlarmVibrationMode(val label: String) {
    DEFAULT("默认振动"),
    STRONG("强力脉冲"),
    HEARTBEAT("心跳节拍"),
    GENTLE("轻柔渐强"),
    OFF("关闭振动")
}

/**
 * Upcoming event read from Android's system CalendarContract provider.
 */
data class CalendarEventItem(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean,
    val location: String?,
    val calendarName: String,
    val colorArgb: Int,
    val hasReminder: Boolean
)

/**
 * User-created task reminder or alarm managed by Auri (optionally synced to the system calendar).
 *
 * [customDaysMask]: bit 0 = Monday .. bit 6 = Sunday (only used when [repeatMode] == CUSTOM_DAYS).
 */
data class UserTaskReminder(
    val id: Long,
    val title: String,
    val note: String,
    val triggerAtMs: Long,
    val eventTimeMs: Long,
    val remindBeforeMinutes: Int,
    val isCompleted: Boolean,
    val syncedCalendarEventId: Long?,
    val createdAtMs: Long,
    val isAlarm: Boolean = false,
    val ringtoneUri: String? = null,
    val ringtoneTitle: String? = null,
    val repeatMode: AlarmRepeatMode = AlarmRepeatMode.ONCE,
    val customDaysMask: Int = 0,
    val targetSecond: Int = 0,
    val vibrationMode: AlarmVibrationMode = AlarmVibrationMode.DEFAULT,
    val snoozeEnabled: Boolean = true,
    val snoozeIntervalMin: Int = 5,
    val snoozeMaxCount: Int = 3,
    val snoozeUsedCount: Int = 0,
    val isEnabled: Boolean = true,
    val syncedToSystemClock: Boolean = false
)

data class AddReminderResult(
    val saved: Boolean,
    val syncedCalendarEventId: Long? = null,
    val syncedCalendarName: String? = null,
    val syncError: String? = null,
    val syncedToSystemClock: Boolean = false
)

data class CalendarScheduleUiState(
    val hasCalendarPermission: Boolean = false,
    val isLoading: Boolean = false,
    val upcomingEvents: List<CalendarEventItem> = emptyList(),
    val taskReminders: List<UserTaskReminder> = emptyList(),
    val statusNote: String = "",
    val defaultAlarmRingtoneUri: String? = null,
    val defaultAlarmRingtoneTitle: String = "默认铃声"
)

fun formatCustomDaysLabel(mask: Int): String {
    if (mask and 0x7F == 0x7F) return "每天"
    if (mask and 0x7F == 0x1F) return "工作日"
    if (mask and 0x7F == 0x60) return "周末"
    val names = arrayOf("一", "二", "三", "四", "五", "六", "日")
    val picked = (0..6).filter { (mask and (1 shl it)) != 0 }.map { names[it] }
    return if (picked.isEmpty()) "响一次" else "周${picked.joinToString("、")}"
}

/**
 * Computes the next strictly-future epoch millis for an alarm at [hour]:[minute]:[second].
 * For [AlarmRepeatMode.WEEKDAYS], skips Saturday/Sunday.
 * For [AlarmRepeatMode.CUSTOM_DAYS], skips days not enabled in [customDaysMask] (if empty, behaves like ONCE).
 */
fun computeNextAlarmEpochMs(
    hour: Int,
    minute: Int,
    second: Int,
    repeatMode: AlarmRepeatMode,
    customDaysMask: Int,
    nowMs: Long = System.currentTimeMillis()
): Long {
    val zone = ZoneId.systemDefault()
    val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
    val safeH = hour.coerceIn(0, 23)
    val safeM = minute.coerceIn(0, 59)
    val safeS = if (repeatMode == AlarmRepeatMode.FLASH_SALE) second.coerceIn(0, 59) else 0

    fun candidateOn(date: LocalDate): ZonedDateTime =
        date.atTime(safeH, safeM, safeS).atZone(zone)

    val effectiveMask = when (repeatMode) {
        AlarmRepeatMode.WEEKDAYS -> 0x1F // Mon..Fri
        AlarmRepeatMode.CUSTOM_DAYS -> customDaysMask and 0x7F
        else -> 0
    }

    val minAllowedMs = if (repeatMode == AlarmRepeatMode.FLASH_SALE) nowMs + 1_000L else nowMs + 1_000L

    if (effectiveMask == 0) {
        var c = candidateOn(nowZdt.toLocalDate())
        if (c.toInstant().toEpochMilli() <= minAllowedMs) {
            c = candidateOn(nowZdt.toLocalDate().plusDays(1))
        }
        return c.toInstant().toEpochMilli()
    }

    for (offset in 0L..7L) {
        val date = nowZdt.toLocalDate().plusDays(offset)
        val dayBit = when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> 1 shl 0
            DayOfWeek.TUESDAY -> 1 shl 1
            DayOfWeek.WEDNESDAY -> 1 shl 2
            DayOfWeek.THURSDAY -> 1 shl 3
            DayOfWeek.FRIDAY -> 1 shl 4
            DayOfWeek.SATURDAY -> 1 shl 5
            DayOfWeek.SUNDAY -> 1 shl 6
            null -> 0
        }
        if ((effectiveMask and dayBit) == 0) continue
        val c = candidateOn(date)
        if (c.toInstant().toEpochMilli() > minAllowedMs) {
            return c.toInstant().toEpochMilli()
        }
    }
    return candidateOn(nowZdt.toLocalDate().plusDays(1)).toInstant().toEpochMilli()
}

fun formatCountdownLabel(targetMs: Long, nowMs: Long, includeSeconds: Boolean): String {
    val diffSec = ((targetMs - nowMs).coerceAtLeast(0L) + 999L) / 1000L
    val days = diffSec / 86_400L
    val hours = (diffSec % 86_400L) / 3_600L
    val mins = (diffSec % 3_600L) / 60L
    val secs = diffSec % 60L

    return buildString {
        append("距离下次响铃还有 ")
        when {
            days > 0L -> append("${days} 天 ${hours} 小时 ${mins} 分钟")
            includeSeconds && hours == 0L && mins == 0L -> append("${secs} 秒")
            includeSeconds && hours == 0L -> append("${mins} 分 ${secs} 秒")
            includeSeconds -> append("${hours} 小时 ${mins} 分 ${secs} 秒")
            hours == 0L && mins <= 0L -> append("不到 1 分钟")
            hours == 0L -> append("${mins} 分钟")
            else -> append("${hours} 小时 ${mins} 分钟")
        }
    }
}
