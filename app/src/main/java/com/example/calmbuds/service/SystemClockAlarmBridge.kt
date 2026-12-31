package com.example.calmbuds.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.util.Log
import com.example.calmbuds.model.AlarmRepeatMode
import java.util.Calendar

/**
 * Delegates user alarms directly into Android's built-in System Clock app (e.g. ColorOS Clock,
 * MIUI Clock, Pixel Clock) via standard AlarmClock.ACTION_SET_ALARM with EXTRA_SKIP_UI = true.
 *
 * Why this is essential on ColorOS / MIUI / OriginOS:
 * Swiping a third-party app out of Recents triggers force-stop (`o-stop(40)`), which causes the
 * Android kernel to cancel every AlarmManager alarm owned by that app. Alarms hosted inside the
 * system Clock app are completely immune to app swipe-away, process death, Doze, and reboot.
 */
object SystemClockAlarmBridge {

    private const val TAG = "AuriSystemAlarm"

    fun canDelegateToSystemClock(context: Context): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        return runCatching {
            context.packageManager.resolveActivity(intent, 0) != null
        }.getOrDefault(false)
    }

    fun writeSystemAlarm(
        context: Context,
        hour: Int,
        minute: Int,
        message: String,
        repeatMode: AlarmRepeatMode,
        customDaysMask: Int,
        ringtoneUri: String?,
        vibrate: Boolean
    ): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, message.ifBlank { "聆光闹钟" })
            putExtra(AlarmClock.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)

            val days = mapRepeatDays(repeatMode, customDaysMask)
            if (days.isNotEmpty()) {
                putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
            }

            if (!ringtoneUri.isNullOrBlank()) {
                runCatching { Uri.parse(ringtoneUri) }.getOrNull()?.let {
                    putExtra(AlarmClock.EXTRA_RINGTONE, it.toString())
                }
            }

            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return runCatching {
            context.startActivity(intent)
            Log.i(
                TAG,
                "Delegated system alarm %02d:%02d mode=%s mask=%d msg=%s".format(
                    hour,
                    minute,
                    repeatMode.name,
                    customDaysMask,
                    message
                )
            )
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed delegating alarm to system clock", err)
        }.getOrDefault(false)
    }

    fun openSystemAlarms(context: Context): Boolean {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.w(TAG, "Failed opening system alarms UI", err)
        }.getOrDefault(false)
    }

    fun tryDismissSystemAlarm(
        context: Context,
        hour: Int,
        minute: Int,
        message: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
            putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            if (message.isNotBlank()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, message)
            }
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun mapRepeatDays(repeatMode: AlarmRepeatMode, customDaysMask: Int): List<Int> {
        return when (repeatMode) {
            AlarmRepeatMode.WEEKDAYS -> listOf(
                Calendar.MONDAY,
                Calendar.TUESDAY,
                Calendar.WEDNESDAY,
                Calendar.THURSDAY,
                Calendar.FRIDAY
            )
            AlarmRepeatMode.CUSTOM_DAYS -> {
                val calDays = arrayOf(
                    Calendar.MONDAY,
                    Calendar.TUESDAY,
                    Calendar.WEDNESDAY,
                    Calendar.THURSDAY,
                    Calendar.FRIDAY,
                    Calendar.SATURDAY,
                    Calendar.SUNDAY
                )
                (0..6).filter { (customDaysMask and (1 shl it)) != 0 }.map { calDays[it] }
            }
            else -> emptyList()
        }
    }
}
