package com.pocketcore.assistant.receiver

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pocketcore.assistant.data.PocketCoreDatabase
import com.pocketcore.assistant.data.entity.ReminderEntity
import com.pocketcore.assistant.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.pocketcore.assistant.ACTION_TRIGGER_REMINDER"
        const val ACTION_TRIGGER_GROUP_ALARM = "com.pocketcore.assistant.ACTION_TRIGGER_GROUP_ALARM"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_TASK_DESCRIPTION = "extra_task_description"
        const val CHANNEL_ID = "scout_reminders"
        const val CHANNEL_NAME = "Scout Reminders"

        /**
         * Schedules an exact, Doze-exempt alarm using setAlarmClock so reminders
         * fire reliably at the exact time even when 100% offline.
         */
        fun scheduleReminderAlarm(context: Context, reminderId: Long, task: String, triggerMillis: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_TRIGGER_REMINDER
                putExtra(EXTRA_REMINDER_ID, reminderId)
                putExtra(EXTRA_TASK_DESCRIPTION, task)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                reminderId.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val showIntent = PendingIntent.getActivity(
                context,
                reminderId.toInt(),
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerMillis, showIntent)
                alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                } else {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                }
            } catch (e: Exception) {
                // Ignore on unexpected platform error
            }
        }

        fun computeNextAlarmTriggerMillis(hour: Int, minute: Int, repeatDays: String): Long {
            val zone = ZoneId.systemDefault()
            val now = LocalDateTime.now(zone)
            var candidate = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
            if (!candidate.isAfter(now)) {
                candidate = candidate.plusDays(1)
            }
            val daysSet = repeatDays.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
            if (daysSet.isNotEmpty()) {
                var guard = 0
                while (!daysSet.contains(candidate.dayOfWeek.value) && guard < 8) {
                    candidate = candidate.plusDays(1)
                    guard++
                }
            }
            return candidate.atZone(zone).toInstant().toEpochMilli()
        }

        fun scheduleGroupAlarm(
            context: Context,
            alarmId: Long,
            hour: Int,
            minute: Int,
            repeatDays: String,
            label: String
        ) {
            val triggerMillis = computeNextAlarmTriggerMillis(hour, minute, repeatDays)
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val requestCode = 100_000 + alarmId.toInt()
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_TRIGGER_GROUP_ALARM
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_TASK_DESCRIPTION, label.ifBlank { "Alarm" })
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val showIntent = PendingIntent.getActivity(
                context,
                requestCode,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMillis, showIntent), pendingIntent)
            } catch (e: Exception) {
                try {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                } catch (_: Exception) {}
            }
        }

        fun cancelGroupAlarm(context: Context, alarmId: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val requestCode = 100_000 + alarmId.toInt()
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_TRIGGER_GROUP_ALARM
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == ACTION_TRIGGER_GROUP_ALARM) {
            val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
            val label = intent.getStringExtra(EXTRA_TASK_DESCRIPTION) ?: "Alarm"
            val ringIntent = Intent(context, com.pocketcore.assistant.ui.AlarmRingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_TASK_DESCRIPTION, label)
            }
            try {
                context.startActivity(ringIntent)
            } catch (_: Exception) {}

            if (alarmId > 0) {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = PocketCoreDatabase.getInstance(context)
                        val alarm = db.alarmDao().getAlarmById(alarmId)
                        val group = alarm?.groupId?.let { db.alarmDao().getGroupById(it) }
                        val groupActive = group == null || group.isEnabled
                        if (alarm != null && groupActive && alarm.isEnabled) {
                            if (alarm.repeatDays.isNotBlank()) {
                                scheduleGroupAlarm(context, alarm.id, alarm.hour, alarm.minute, alarm.repeatDays, alarm.label)
                            } else {
                                db.alarmDao().updateAlarm(alarm.copy(isEnabled = false))
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        val reminderId = intent?.getLongExtra(EXTRA_REMINDER_ID, -1L) ?: -1L
        val task = intent?.getStringExtra(EXTRA_TASK_DESCRIPTION) ?: "Reminder alert"

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Offline reminders and alarms triggered by Scout"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Scout Reminder")
            .setContentText(task)
            .setStyle(NotificationCompat.BigTextStyle().bigText(task))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notifId = if (reminderId > 0) reminderId.toInt() else System.currentTimeMillis().toInt()
        notificationManager.notify(notifId, notification)

        // Reschedule if recurring or mark completed
        if (reminderId > 0) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = PocketCoreDatabase.getInstance(context)
                    val allReminders = db.reminderDao().getAllRemindersList()
                    val current = allReminders.firstOrNull { it.id == reminderId }
                    if (current != null) {
                        if (current.repeatInterval != "NONE") {
                            // Recurring reminder: compute next occurrence
                            val nextTrigger = computeNextTrigger(current.triggerTimeMillis, current.repeatInterval)
                            val updated = current.copy(triggerTimeMillis = nextTrigger)
                            db.reminderDao().updateReminder(updated)

                            // Reschedule with AlarmManager
                            scheduleReminderAlarm(context, updated.id, updated.displayDescription, nextTrigger)
                        } else {
                            // One-time reminder: passed its trigger time, automatically delete
                            db.reminderDao().deleteReminder(current)
                        }
                    }
                    // Purge any other expired one-time reminders as well
                    db.reminderDao().purgeExpiredReminders(System.currentTimeMillis() - 60_000L)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private fun computeNextTrigger(currentEpochMillis: Long, repeatInterval: String): Long {
        val zone = ZoneId.systemDefault()
        val currentDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(currentEpochMillis), zone)
        val now = LocalDateTime.now(zone)

        var nextDt = currentDt
        when (repeatInterval.uppercase()) {
            "DAILY" -> {
                while (!nextDt.isAfter(now)) {
                    nextDt = nextDt.plusDays(1)
                }
            }
            "WEEKDAYS" -> {
                do {
                    nextDt = nextDt.plusDays(1)
                } while (!nextDt.isAfter(now) || nextDt.dayOfWeek == DayOfWeek.SATURDAY || nextDt.dayOfWeek == DayOfWeek.SUNDAY)
            }
            "WEEKLY" -> {
                while (!nextDt.isAfter(now)) {
                    nextDt = nextDt.plusWeeks(1)
                }
            }
            "MONTHLY" -> {
                while (!nextDt.isAfter(now)) {
                    nextDt = nextDt.plusMonths(1)
                }
            }
            else -> {
                nextDt = nextDt.plusDays(1)
            }
        }

        return nextDt.atZone(zone).toInstant().toEpochMilli()
    }

    private fun scheduleAlarm(context: Context, reminderId: Long, task: String, triggerMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_TASK_DESCRIPTION, task)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            }
        } catch (e: Exception) {
            // Log/ignore on permission error
        }
    }
}
