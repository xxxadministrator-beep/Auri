package com.example.calmbuds.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.calmbuds.model.AddReminderResult
import com.example.calmbuds.model.AlarmRepeatMode
import com.example.calmbuds.model.AlarmVibrationMode
import com.example.calmbuds.model.CalendarEventItem
import com.example.calmbuds.model.CalendarScheduleUiState
import com.example.calmbuds.model.UserTaskReminder
import com.example.calmbuds.model.computeNextAlarmEpochMs
import com.example.calmbuds.service.SystemClockAlarmBridge
import com.example.calmbuds.service.TaskReminderScheduler
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/**
 * Integrates with Android's system CalendarContract provider to read upcoming events (today + 7 days)
 * and reliably write user-created reminders into the best writable system calendar (automatically
 * creating a local "聆光日程" calendar if the ROM exposes no writable account), while persisting
 * local task reminders and arming AlarmManager exact alarms.
 */
class CalendarScheduleRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _state = MutableStateFlow(
        CalendarScheduleUiState(
            hasCalendarPermission = hasReadPermission() && hasWritePermission(),
            taskReminders = loadRemindersLocked(),
            defaultAlarmRingtoneUri = prefs.getString(KEY_DEFAULT_ALARM_URI, null),
            defaultAlarmRingtoneTitle = prefs.getString(KEY_DEFAULT_ALARM_TITLE, null)
                ?.takeIf { it.isNotBlank() } ?: "默认铃声"
        )
    )
    val state: StateFlow<CalendarScheduleUiState> = _state.asStateFlow()

    fun setDefaultAlarmRingtone(uri: String?, title: String) {
        val cleanTitle = title.ifBlank { "默认铃声" }
        prefs.edit().apply {
            if (uri.isNullOrBlank()) remove(KEY_DEFAULT_ALARM_URI) else putString(KEY_DEFAULT_ALARM_URI, uri)
            putString(KEY_DEFAULT_ALARM_TITLE, cleanTitle)
        }.apply()
        _state.update {
            it.copy(
                defaultAlarmRingtoneUri = uri?.takeIf { s -> s.isNotBlank() },
                defaultAlarmRingtoneTitle = cleanTitle
            )
        }
    }

    fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun hasWritePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun refresh() {
        val canRead = hasReadPermission()
        val canBoth = canRead && hasWritePermission()
        _state.update { it.copy(hasCalendarPermission = canBoth, isLoading = canRead) }
        scope.launch {
            val saved = synchronized(lock) { loadRemindersLocked() }
            val events = if (canRead) queryUpcomingSystemEvents() else emptyList()
            _state.update {
                it.copy(
                    hasCalendarPermission = canBoth,
                    isLoading = false,
                    upcomingEvents = events,
                    taskReminders = saved,
                    statusNote = when {
                        !canBoth -> "未完整授权系统日历（仍可使用本地提醒）"
                        events.isEmpty() -> "未来 7 天暂无系统日程"
                        else -> "已同步 ${events.size} 条系统日程"
                    }
                )
            }
        }
    }

    fun addTaskReminder(
        title: String,
        note: String,
        eventTimeMs: Long,
        remindBeforeMinutes: Int,
        syncToSystemCalendar: Boolean,
        isAlarm: Boolean = false,
        ringtoneUri: String? = null,
        ringtoneTitle: String? = null,
        repeatMode: AlarmRepeatMode = AlarmRepeatMode.ONCE,
        customDaysMask: Int = 0,
        targetSecond: Int = 0,
        vibrationMode: AlarmVibrationMode = AlarmVibrationMode.DEFAULT,
        snoozeEnabled: Boolean = true,
        snoozeIntervalMin: Int = 5,
        snoozeMaxCount: Int = 3
    ): AddReminderResult {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return AddReminderResult(saved = false, syncError = "标题为空")
        val safeBefore = remindBeforeMinutes.coerceIn(0, 180)
        val now = System.currentTimeMillis()
        val effectiveEventMs = if (eventTimeMs <= now + 1_000L) now + 60_000L else eventTimeMs
        val triggerAtMs = if (isAlarm && repeatMode == AlarmRepeatMode.FLASH_SALE) {
            effectiveEventMs
        } else {
            (effectiveEventMs - safeBefore * 60_000L).coerceAtLeast(now + 1_000L)
        }

        var syncedEventId: Long? = null
        var syncedCalName: String? = null
        var syncError: String? = null

        if (syncToSystemCalendar) {
            if (!hasWritePermission() || !hasReadPermission()) {
                syncError = "未授予日历读写权限"
            } else {
                val (eid, calName, err) = insertIntoSystemCalendar(
                    title = cleanTitle,
                    description = note.trim(),
                    eventStartMs = effectiveEventMs,
                    remindBeforeMinutes = safeBefore
                )
                syncedEventId = eid
                syncedCalName = calName
                syncError = err
            }
        }

        // Delegate standard alarms (non-second-precision) directly to Android's System Clock app
        // so they survive ColorOS o-stop(40) / swipe-away force-stop / Doze / reboot completely!
        var syncedToSystemClock = false
        if (isAlarm && (repeatMode != AlarmRepeatMode.FLASH_SALE || targetSecond == 0)) {
            val triggerZdt = Instant.ofEpochMilli(triggerAtMs).atZone(ZoneId.systemDefault())
            syncedToSystemClock = SystemClockAlarmBridge.writeSystemAlarm(
                context = appContext,
                hour = triggerZdt.hour,
                minute = triggerZdt.minute,
                message = cleanTitle,
                repeatMode = repeatMode,
                customDaysMask = customDaysMask and 0x7F,
                ringtoneUri = ringtoneUri,
                vibrate = vibrationMode != AlarmVibrationMode.OFF
            )
        }

        val id = System.currentTimeMillis()
        val item = UserTaskReminder(
            id = id,
            title = cleanTitle,
            note = note.trim(),
            triggerAtMs = triggerAtMs,
            eventTimeMs = effectiveEventMs,
            remindBeforeMinutes = safeBefore,
            isCompleted = false,
            syncedCalendarEventId = syncedEventId,
            createdAtMs = id,
            isAlarm = isAlarm,
            ringtoneUri = ringtoneUri?.takeIf { it.isNotBlank() },
            ringtoneTitle = ringtoneTitle?.takeIf { it.isNotBlank() },
            repeatMode = repeatMode,
            customDaysMask = customDaysMask and 0x7F,
            targetSecond = targetSecond.coerceIn(0, 59),
            vibrationMode = vibrationMode,
            snoozeEnabled = snoozeEnabled,
            snoozeIntervalMin = snoozeIntervalMin.coerceIn(1, 60),
            snoozeMaxCount = snoozeMaxCount.coerceIn(1, 20),
            snoozeUsedCount = 0,
            isEnabled = true,
            syncedToSystemClock = syncedToSystemClock
        )

        val updated = synchronized(lock) {
            val list = loadRemindersLocked().toMutableList()
            list.add(item)
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }

        // Only arm Auri's internal AlarmManager when System Clock isn't already hosting the alarm
        if (!syncedToSystemClock) {
            TaskReminderScheduler.schedule(appContext, item)
        }
        _state.update { it.copy(taskReminders = updated) }
        if (syncedEventId != null) {
            refresh()
        }
        return AddReminderResult(
            saved = true,
            syncedCalendarEventId = syncedEventId,
            syncedCalendarName = syncedCalName,
            syncError = syncError,
            syncedToSystemClock = syncedToSystemClock
        )
    }

    fun remindForSystemEvent(event: CalendarEventItem, remindBeforeMinutes: Int = 10): UserTaskReminder? {
        val now = System.currentTimeMillis()
        if (event.startMs <= now + 5_000L) return null
        val alreadyExists = synchronized(lock) {
            loadRemindersLocked().firstOrNull {
                !it.isCompleted && it.syncedCalendarEventId == event.id
            }
        }
        if (alreadyExists != null) return alreadyExists

        // Write a genuine CalendarContract.Reminders row into the system calendar event so
        // ColorOS Calendar itself fires the alert even when Auri is force-stopped!
        if (hasWritePermission() && hasReadPermission()) {
            ensureSystemCalendarReminderRow(event.id, remindBeforeMinutes)
        }

        val id = System.currentTimeMillis()
        val triggerAtMs = (event.startMs - remindBeforeMinutes * 60_000L)
            .coerceAtLeast(now + 5_000L)
        val item = UserTaskReminder(
            id = id,
            title = event.title,
            note = event.location?.takeIf { it.isNotBlank() }?.let { "地点：$it" }
                ?: "来自系统日历 · ${event.calendarName}",
            triggerAtMs = triggerAtMs,
            eventTimeMs = event.startMs,
            remindBeforeMinutes = remindBeforeMinutes,
            isCompleted = false,
            syncedCalendarEventId = event.id,
            createdAtMs = id
        )

        val updated = synchronized(lock) {
            val list = loadRemindersLocked().toMutableList()
            list.add(item)
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        TaskReminderScheduler.schedule(appContext, item)
        _state.update { it.copy(taskReminders = updated) }
        return item
    }

    @SuppressLint("MissingPermission")
    private fun ensureSystemCalendarReminderRow(eventId: Long, minutes: Int) {
        runCatching {
            val safeMin = minutes.coerceAtLeast(0)
            var exists = false
            appContext.contentResolver.query(
                CalendarContract.Reminders.CONTENT_URI,
                arrayOf(CalendarContract.Reminders._ID, CalendarContract.Reminders.MINUTES),
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(1) == safeMin) {
                        exists = true
                        break
                    }
                }
            }
            if (!exists) {
                val values = ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, safeMin)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                }
                appContext.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, values)
                val evValues = ContentValues().apply {
                    put(CalendarContract.Events.HAS_ALARM, 1)
                }
                appContext.contentResolver.update(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                    evValues,
                    null,
                    null
                )
                Log.i(TAG, "Added system calendar reminder row for eventId=$eventId minutes=$safeMin")
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed adding system calendar reminder row for eventId=$eventId", err)
        }
    }

    fun setTaskCompleted(id: Long, completed: Boolean) {
        val target: UserTaskReminder?
        val updated = synchronized(lock) {
            var matched: UserTaskReminder? = null
            val list = loadRemindersLocked().map { r ->
                if (r.id == id) {
                    val next = r.copy(isCompleted = completed, isEnabled = !completed, snoozeUsedCount = 0)
                    matched = next
                    next
                } else {
                    r
                }
            }
            target = matched
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        target?.let {
            if (completed) TaskReminderScheduler.cancel(appContext, id)
            else TaskReminderScheduler.schedule(appContext, it)
        }
        _state.update { it.copy(taskReminders = updated) }
    }

    fun setReminderEnabled(id: Long, enabled: Boolean) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var target: UserTaskReminder? = null
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().map { r ->
                if (r.id == id) {
                    val nextMs = if (enabled && r.triggerAtMs <= now + 1_000L) {
                        val zdt = Instant.ofEpochMilli(r.eventTimeMs).atZone(zone)
                        computeNextAlarmEpochMs(
                            hour = zdt.hour,
                            minute = zdt.minute,
                            second = if (r.repeatMode == AlarmRepeatMode.FLASH_SALE) r.targetSecond else 0,
                            repeatMode = r.repeatMode,
                            customDaysMask = r.customDaysMask,
                            nowMs = now
                        )
                    } else {
                        r.triggerAtMs
                    }
                    val next = r.copy(
                        isEnabled = enabled,
                        isCompleted = !enabled && !isRepeating(r),
                        triggerAtMs = nextMs,
                        eventTimeMs = if (enabled && r.isAlarm) nextMs else r.eventTimeMs,
                        snoozeUsedCount = if (enabled) 0 else r.snoozeUsedCount
                    )
                    target = next
                    next
                } else {
                    r
                }
            }
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        target?.let {
            if (enabled) TaskReminderScheduler.schedule(appContext, it)
            else TaskReminderScheduler.cancel(appContext, id)
        }
        _state.update { it.copy(taskReminders = updated) }
    }

    fun onAlarmDismissed(id: Long) {
        val target = synchronized(lock) { loadRemindersLocked().firstOrNull { it.id == id } } ?: return
        if (isRepeating(target)) {
            rescheduleNextIfRepeating(id)
        } else {
            val updated = synchronized(lock) {
                val list = loadRemindersLocked().map { r ->
                    if (r.id == id) r.copy(isCompleted = true, isEnabled = false, snoozeUsedCount = 0) else r
                }
                val sorted = sortReminders(list)
                saveRemindersLocked(sorted)
                sorted
            }
            TaskReminderScheduler.cancel(appContext, id)
            _state.update { it.copy(taskReminders = updated) }
        }
    }

    fun rescheduleNextIfRepeating(id: Long) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var nextItem: UserTaskReminder? = null
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().map { r ->
                if (r.id == id && isRepeating(r) && r.isEnabled) {
                    val zdt = Instant.ofEpochMilli(r.eventTimeMs).atZone(zone)
                    val nextMs = computeNextAlarmEpochMs(
                        hour = zdt.hour,
                        minute = zdt.minute,
                        second = 0,
                        repeatMode = r.repeatMode,
                        customDaysMask = r.customDaysMask,
                        nowMs = now + 60_000L
                    )
                    val next = r.copy(
                        triggerAtMs = nextMs,
                        eventTimeMs = nextMs,
                        isCompleted = false,
                        snoozeUsedCount = 0
                    )
                    nextItem = next
                    next
                } else {
                    r
                }
            }
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        nextItem?.let { TaskReminderScheduler.schedule(appContext, it) }
        _state.update { it.copy(taskReminders = updated) }
    }

    fun snoozeTaskReminder(id: Long, fallbackMinutes: Int = 5) {
        var snoozed: UserTaskReminder? = null
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().map { r ->
                if (r.id == id) {
                    val mins = r.snoozeIntervalMin.takeIf { it > 0 } ?: fallbackMinutes.coerceAtLeast(1)
                    val nextTrigger = System.currentTimeMillis() + mins * 60_000L
                    val next = r.copy(
                        triggerAtMs = nextTrigger,
                        isCompleted = false,
                        isEnabled = true,
                        snoozeUsedCount = r.snoozeUsedCount + 1
                    )
                    snoozed = next
                    next
                } else {
                    r
                }
            }
            val sorted = sortReminders(list)
            saveRemindersLocked(sorted)
            sorted
        }
        snoozed?.let { TaskReminderScheduler.schedule(appContext, it) }
        _state.update { it.copy(taskReminders = updated) }
    }

    private fun isRepeating(r: UserTaskReminder): Boolean =
        r.repeatMode == AlarmRepeatMode.WEEKDAYS ||
            (r.repeatMode == AlarmRepeatMode.CUSTOM_DAYS && (r.customDaysMask and 0x7F) != 0)

    fun deleteTaskReminder(id: Long) {
        TaskReminderScheduler.cancel(appContext, id)
        val updated = synchronized(lock) {
            val list = loadRemindersLocked().filterNot { it.id == id }
            saveRemindersLocked(list)
            list
        }
        _state.update { it.copy(taskReminders = updated) }
    }

    @SuppressLint("MissingPermission")
    private fun queryUpcomingSystemEvents(): List<CalendarEventItem> {
        if (!hasReadPermission()) return emptyList()
        val zone = ZoneId.systemDefault()
        val startOfTodayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val endRangeMs = startOfTodayMs + 7L * 86_400_000L

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startOfTodayMs)
        ContentUris.appendId(uriBuilder, endRangeMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.HAS_ALARM,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )

        val result = mutableListOf<CalendarEventItem>()
        runCatching {
            appContext.contentResolver.query(
                uriBuilder.build(),
                projection,
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val seen = HashSet<String>()
                while (cursor.moveToNext() && result.size < 30) {
                    val attendStatus = cursor.getInt(9)
                    if (attendStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val eventId = cursor.getLong(0)
                    val title = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val beginMs = cursor.getLong(2)
                    val endMs = cursor.getLong(3)
                    val dedupKey = "$eventId:$beginMs"
                    if (!seen.add(dedupKey)) continue

                    result.add(
                        CalendarEventItem(
                            id = eventId,
                            title = title,
                            startMs = beginMs,
                            endMs = maxOf(endMs, beginMs),
                            allDay = cursor.getInt(4) == 1,
                            location = cursor.getString(5)?.takeIf { it.isNotBlank() },
                            calendarName = cursor.getString(6)?.takeIf { it.isNotBlank() } ?: "系统日历",
                            colorArgb = cursor.getInt(7).takeIf { it != 0 } ?: 0xFF007AFF.toInt(),
                            hasReminder = cursor.getInt(8) == 1
                        )
                    )
                }
            }
        }
        return result
    }

    @SuppressLint("MissingPermission")
    private fun insertIntoSystemCalendar(
        title: String,
        description: String,
        eventStartMs: Long,
        remindBeforeMinutes: Int
    ): Triple<Long?, String?, String?> {
        val target = findOrCreateWritableCalendar()
            ?: return Triple(null, null, "未找到可写入的系统日历账户")
        val (calendarId, calendarName) = target

        return try {
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, description.ifBlank { "由 聆光 Auri 创建" })
                put(CalendarContract.Events.DTSTART, eventStartMs)
                put(CalendarContract.Events.DTEND, eventStartMs + 30L * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 1)
                put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_BUSY)
                put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
            }
            val eventUri = appContext.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            val eventId = eventUri?.lastPathSegment?.toLongOrNull()
            if (eventId == null) {
                Log.w(TAG, "Calendar insert returned null uri for calendarId=$calendarId ($calendarName)")
                return Triple(null, calendarName, "系统日历拒绝写入")
            }

            val remValues = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, remindBeforeMinutes.coerceAtLeast(0))
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            runCatching {
                appContext.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, remValues)
            }
            Log.i(TAG, "Inserted system calendar eventId=$eventId into calendar=$calendarId ($calendarName)")
            Triple(eventId, calendarName, null)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed inserting into system calendar $calendarId ($calendarName)", t)
            Triple(null, calendarName, t.localizedMessage ?: "写入系统日历失败")
        }
    }

    @SuppressLint("MissingPermission")
    private fun findOrCreateWritableCalendar(): Pair<Long, String>? {
        if (!hasReadPermission() || !hasWritePermission()) return null
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.VISIBLE
        )

        var bestId: Long? = null
        var bestName: String = "系统日历"
        var bestScore = Int.MIN_VALUE

        runCatching {
            appContext.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val dispName = c.getString(1).orEmpty()
                    val acctName = c.getString(2).orEmpty()
                    val acctType = c.getString(3).orEmpty()
                    val access = c.getInt(4)
                    val isPrimary = c.getInt(5) == 1
                    val visible = c.getInt(6) == 1

                    if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue

                    val combined = "$dispName $acctName $acctType".lowercase()
                    if (EXCLUDED_CALENDAR_KEYWORDS.any { it in combined }) continue

                    var score = 0
                    if (visible) score += 100
                    if (isPrimary) score += 50
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_OWNER) score += 40
                    if (PREFERRED_ACCOUNT_KEYWORDS.any { it in combined }) score += 30
                    if (acctType == CalendarContract.ACCOUNT_TYPE_LOCAL) score += 20

                    Log.i(TAG, "Candidate calendar id=$id name=$dispName acct=$acctName/$acctType access=$access visible=$visible primary=$isPrimary score=$score")
                    if (score > bestScore) {
                        bestScore = score
                        bestId = id
                        bestName = dispName.ifBlank { acctName.ifBlank { "系统日历" } }
                    }
                }
            }
        }

        if (bestId != null) return bestId!! to bestName

        // Fallback: create a dedicated local calendar so OEM ROMs without default writable accounts still sync!
        return runCatching {
            val localUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build()
            val values = ContentValues().apply {
                put(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
                put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(CalendarContract.Calendars.NAME, LOCAL_CALENDAR_NAME)
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, LOCAL_CALENDAR_NAME)
                put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF007AFF.toInt())
                put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
                put(CalendarContract.Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT_NAME)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            }
            val createdUri = appContext.contentResolver.insert(localUri, values)
            val createdId = createdUri?.lastPathSegment?.toLongOrNull() ?: return@runCatching null
            Log.i(TAG, "Created local calendar id=$createdId ($LOCAL_CALENDAR_NAME)")
            createdId to LOCAL_CALENDAR_NAME
        }.onFailure { err ->
            Log.e(TAG, "Failed creating local calendar", err)
        }.getOrNull()
    }

    private fun sortReminders(list: List<UserTaskReminder>): List<UserTaskReminder> {
        return list.sortedWith(
            compareBy<UserTaskReminder> { it.isCompleted }
                .thenBy { it.triggerAtMs }
        )
    }

    private fun loadRemindersLocked(): List<UserTaskReminder> {
        val raw = prefs.getString(KEY_REMINDERS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<UserTaskReminder>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val synced = if (o.isNull("syncedId")) null else o.optLong("syncedId")
                list.add(
                    UserTaskReminder(
                        id = o.getLong("id"),
                        title = o.getString("title"),
                        note = o.optString("note", ""),
                        triggerAtMs = o.getLong("triggerAtMs"),
                        eventTimeMs = o.optLong("eventTimeMs", o.getLong("triggerAtMs")),
                        remindBeforeMinutes = o.optInt("remindBeforeMinutes", 0),
                        isCompleted = o.optBoolean("isCompleted", false),
                        syncedCalendarEventId = synced,
                        createdAtMs = o.optLong("createdAtMs", o.getLong("id")),
                        isAlarm = o.optBoolean("isAlarm", false),
                        ringtoneUri = if (o.isNull("ringtoneUri")) null else o.optString("ringtoneUri").takeIf { it.isNotBlank() },
                        ringtoneTitle = if (o.isNull("ringtoneTitle")) null else o.optString("ringtoneTitle").takeIf { it.isNotBlank() },
                        repeatMode = runCatching { AlarmRepeatMode.valueOf(o.optString("repeatMode", AlarmRepeatMode.ONCE.name)) }
                            .getOrDefault(AlarmRepeatMode.ONCE),
                        customDaysMask = o.optInt("customDaysMask", 0),
                        targetSecond = o.optInt("targetSecond", 0).coerceIn(0, 59),
                        vibrationMode = runCatching { AlarmVibrationMode.valueOf(o.optString("vibrationMode", AlarmVibrationMode.DEFAULT.name)) }
                            .getOrDefault(AlarmVibrationMode.DEFAULT),
                        snoozeEnabled = o.optBoolean("snoozeEnabled", true),
                        snoozeIntervalMin = o.optInt("snoozeIntervalMin", 5).coerceIn(1, 60),
                        snoozeMaxCount = o.optInt("snoozeMaxCount", 3).coerceIn(1, 20),
                        snoozeUsedCount = o.optInt("snoozeUsedCount", 0).coerceAtLeast(0),
                        isEnabled = o.optBoolean("isEnabled", !o.optBoolean("isCompleted", false)),
                        syncedToSystemClock = o.optBoolean("syncedToSystemClock", false)
                    )
                )
            }
            sortReminders(list)
        }.getOrDefault(emptyList())
    }

    private fun saveRemindersLocked(list: List<UserTaskReminder>) {
        val arr = JSONArray()
        list.take(80).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("title", r.title)
                    put("note", r.note)
                    put("triggerAtMs", r.triggerAtMs)
                    put("eventTimeMs", r.eventTimeMs)
                    put("remindBeforeMinutes", r.remindBeforeMinutes)
                    put("isCompleted", r.isCompleted)
                    if (r.syncedCalendarEventId != null) put("syncedId", r.syncedCalendarEventId)
                    put("createdAtMs", r.createdAtMs)
                    put("isAlarm", r.isAlarm)
                    if (!r.ringtoneUri.isNullOrBlank()) put("ringtoneUri", r.ringtoneUri)
                    if (!r.ringtoneTitle.isNullOrBlank()) put("ringtoneTitle", r.ringtoneTitle)
                    put("repeatMode", r.repeatMode.name)
                    put("customDaysMask", r.customDaysMask)
                    put("targetSecond", r.targetSecond)
                    put("vibrationMode", r.vibrationMode.name)
                    put("snoozeEnabled", r.snoozeEnabled)
                    put("snoozeIntervalMin", r.snoozeIntervalMin)
                    put("snoozeMaxCount", r.snoozeMaxCount)
                    put("snoozeUsedCount", r.snoozeUsedCount)
                    put("isEnabled", r.isEnabled)
                    put("syncedToSystemClock", r.syncedToSystemClock)
                }
            )
        }
        prefs.edit().putString(KEY_REMINDERS_JSON, arr.toString()).apply()
    }

    companion object {
        private const val TAG = "AuriCalendar"
        private const val PREFS_NAME = "calmbuds_reminders"
        private const val KEY_REMINDERS_JSON = "task_reminders_json"
        private const val KEY_DEFAULT_ALARM_URI = "default_alarm_ringtone_uri"
        private const val KEY_DEFAULT_ALARM_TITLE = "default_alarm_ringtone_title"
        private const val LOCAL_ACCOUNT_NAME = "Auri"
        private const val LOCAL_CALENDAR_NAME = "聆光日程"

        private val EXCLUDED_CALENDAR_KEYWORDS = listOf(
            "birthday", "holiday", "contacts", "生日", "节假日", "黄历", "订阅"
        )
        private val PREFERRED_ACCOUNT_KEYWORDS = listOf(
            "local", "coloros", "oplus", "heytap", "miui", "xiaomi", "huawei",
            "honor", "vivo", "samsung", "google", "phone", "我的日历", "本地", "默认"
        )

        @Volatile
        private var instance: CalendarScheduleRepository? = null

        fun getInstance(context: Context): CalendarScheduleRepository {
            return instance ?: synchronized(this) {
                instance ?: CalendarScheduleRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
