package com.realm.galaxyagent

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.util.Calendar
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class ScheduledTask(
    val id: Int,
    val command: String,
    val hour: Int,
    val minute: Int,
    val autoMobileData: Boolean,
    val repeatDaily: Boolean,
    val enabled: Boolean = true
) {
    fun formattedTime(): String = String.format(Locale.US, "%02d:%02d", hour, minute)
}

/** Persists and schedules Galaxy Agent tasks via AlarmManager (with optional auto mobile data). */
class TaskScheduler(private val context: Context) {

    companion object {
        private const val TAG = "GalaxyScheduler"
        private const val PREFS_NAME = LlmClient.PREFS_NAME
        private const val KEY_TASKS = "scheduled_tasks_json"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun listTasks(): List<ScheduledTask> {
        val raw = prefs.getString(KEY_TASKS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<ScheduledTask>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    ScheduledTask(
                        id = o.optInt("id"),
                        command = o.optString("command"),
                        hour = o.optInt("hour", 9),
                        minute = o.optInt("minute", 0),
                        autoMobileData = o.optBoolean("autoMobileData", true),
                        repeatDaily = o.optBoolean("repeatDaily", false),
                        enabled = o.optBoolean("enabled", true)
                    )
                )
            }
            out.sortedWith(compareBy({ it.hour }, { it.minute }))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse scheduled tasks", e)
            emptyList()
        }
    }

    fun addTask(
        command: String,
        hour: Int,
        minute: Int,
        autoMobileData: Boolean,
        repeatDaily: Boolean
    ): ScheduledTask {
        val tasks = listTasks().toMutableList()
        val id = ((System.currentTimeMillis() / 1000L) and 0x7FFFFFFF).toInt()
        val task = ScheduledTask(id, command.trim(), hour.coerceIn(0, 23), minute.coerceIn(0, 59), autoMobileData, repeatDaily, true)
        tasks.add(task)
        saveTasks(tasks)
        scheduleAlarm(task)
        return task
    }

    fun removeTask(id: Int) {
        val remaining = listTasks().filterNot { it.id == id }
        saveTasks(remaining)
        cancelAlarm(id)
    }

    fun rescheduleAll() {
        for (task in listTasks()) {
            if (task.enabled) scheduleAlarm(task)
        }
    }

    fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun scheduleAlarm(task: ScheduledTask) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, task.hour)
            set(Calendar.MINUTE, task.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 1000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val pi = buildPendingIntent(task)
        try {
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
            Log.i(TAG, "Scheduled task #${task.id} at ${task.formattedTime()} (autoData=${task.autoMobileData}): ${task.command}")
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            Log.w(TAG, "Fell back to inexact alarm for task #${task.id}", e)
        }
    }

    private fun cancelAlarm(id: Int) {
        val intent = Intent(context, ScheduledTaskReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }

    private fun buildPendingIntent(task: ScheduledTask): PendingIntent {
        val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
            action = ScheduledTaskReceiver.ACTION_FIRE_TASK
            putExtra("task_id", task.id)
            putExtra("command", task.command)
            putExtra("auto_data", task.autoMobileData)
            putExtra("repeat_daily", task.repeatDaily)
        }
        return PendingIntent.getBroadcast(
            context,
            task.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun saveTasks(tasks: List<ScheduledTask>) {
        val arr = JSONArray()
        for (t in tasks) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("command", t.command)
                    .put("hour", t.hour)
                    .put("minute", t.minute)
                    .put("autoMobileData", t.autoMobileData)
                    .put("repeatDaily", t.repeatDaily)
                    .put("enabled", t.enabled)
            )
        }
        prefs.edit().putString(KEY_TASKS, arr.toString()).apply()
    }
}
