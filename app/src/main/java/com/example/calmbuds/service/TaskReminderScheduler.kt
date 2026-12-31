package com.example.calmbuds.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.calmbuds.MainActivity
import com.example.calmbuds.data.CalendarScheduleRepository
import com.example.calmbuds.model.UserTaskReminder

/**
 * Schedules and cancels exact AlarmManager triggers for both schedules and alarms.
 *
 * Critical ColorOS / OEM background fix:
 * - For alarm reminders (`isAlarm == true`), AlarmManager fires `PendingIntent.getForegroundService`
 *   targeting [TaskAlarmService] DIRECTLY so the system grants a foreground alarm launch even when
 *   the app is closed or the screen is off.
 * - For standard notifications, uses `FLAG_RECEIVER_FOREGROUND` on the high-priority broadcast.
 */
object TaskReminderScheduler {

    private const val TAG = "AuriTaskReminder"

    fun schedule(context: Context, reminder: UserTaskReminder) {
        val appCtx = context.applicationContext
        if (reminder.isCompleted || !reminder.isEnabled || reminder.syncedToSystemClock) {
            cancel(appCtx, reminder.id)
            return
        }
        val now = System.currentTimeMillis()
        if (reminder.triggerAtMs <= now + 500L) return

        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val operationPi = if (reminder.isAlarm) {
            buildAlarmServicePendingIntent(appCtx, reminder)
        } else {
            buildBroadcastPendingIntent(appCtx, reminder)
        }
        val showPi = PendingIntent.getActivity(
            appCtx,
            requestCodeFor(reminder.id) + 10000,
            Intent(appCtx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)

        var method = "inexact"
        val ok = if (canExact) {
            runCatching {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(reminder.triggerAtMs, showPi), operationPi)
                method = "setAlarmClock"
                true
            }.recoverCatching {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, operationPi)
                method = "setExactAndAllowWhileIdle"
                true
            }.recoverCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, operationPi)
                method = "setAndAllowWhileIdle"
                true
            }.getOrDefault(false)
        } else {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMs, operationPi)
                method = "setAndAllowWhileIdle"
                true
            }.getOrDefault(false)
        }

        Log.i(
            TAG,
            "Scheduled id=${reminder.id} isAlarm=${reminder.isAlarm} at=${reminder.triggerAtMs} via=$method ok=$ok"
        )
    }

    fun cancel(context: Context, reminderId: Long) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        val reqCode = requestCodeFor(reminderId)

        // Cancel broadcast PendingIntent (if any)
        val rxIntent = Intent(appCtx, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER_REMINDER
        }
        PendingIntent.getBroadcast(
            appCtx,
            reqCode,
            rxIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let { pi ->
            runCatching { am.cancel(pi) }
            pi.cancel()
        }

        // Cancel foreground-service PendingIntent (if any)
        val svcIntent = Intent(appCtx, TaskAlarmService::class.java).apply {
            action = TaskAlarmService.ACTION_ALARM_TRIGGER
        }
        PendingIntent.getForegroundService(
            appCtx,
            reqCode,
            svcIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let { pi ->
            runCatching { am.cancel(pi) }
            pi.cancel()
        }
    }

    fun rescheduleAllPending(context: Context) {
        val appCtx = context.applicationContext
        val repo = CalendarScheduleRepository.getInstance(appCtx)
        val now = System.currentTimeMillis()
        repo.state.value.taskReminders.forEach { r ->
            if (!r.isCompleted && r.isEnabled) {
                if (r.triggerAtMs > now + 500L) {
                    schedule(appCtx, r)
                } else {
                    repo.rescheduleNextIfRepeating(r.id)
                }
            }
        }
    }

    private fun buildAlarmServicePendingIntent(
        context: Context,
        reminder: UserTaskReminder
    ): PendingIntent {
        val intent = Intent(context, TaskAlarmService::class.java).apply {
            action = TaskAlarmService.ACTION_ALARM_TRIGGER
            putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(TaskReminderReceiver.EXTRA_TITLE, reminder.title)
            putExtra(TaskReminderReceiver.EXTRA_NOTE, reminder.note)
            putExtra(TaskReminderReceiver.EXTRA_IS_ALARM, true)
            if (!reminder.ringtoneUri.isNullOrBlank()) {
                putExtra(TaskReminderReceiver.EXTRA_RINGTONE_URI, reminder.ringtoneUri)
            }
        }
        return PendingIntent.getForegroundService(
            context,
            requestCodeFor(reminder.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildBroadcastPendingIntent(
        context: Context,
        reminder: UserTaskReminder
    ): PendingIntent {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER_REMINDER
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra(TaskReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(TaskReminderReceiver.EXTRA_TITLE, reminder.title)
            putExtra(TaskReminderReceiver.EXTRA_NOTE, reminder.note)
            putExtra(TaskReminderReceiver.EXTRA_IS_ALARM, false)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminder.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun requestCodeFor(reminderId: Long): Int =
        ((reminderId xor (reminderId ushr 32)).toInt() and 0x0FFFFFFF) + 30000
}
