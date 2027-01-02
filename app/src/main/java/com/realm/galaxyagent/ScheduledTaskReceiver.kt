package com.realm.galaxyagent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Fires scheduled tasks via OverlayService and restores alarms after device reboot. */
class ScheduledTaskReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GalaxyTaskReceiver"
        const val ACTION_FIRE_TASK = "com.realm.galaxyagent.ACTION_FIRE_SCHEDULED_TASK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.i(TAG, "Rescheduling Galaxy Agent tasks after boot")
            TaskScheduler(context).rescheduleAll()
            return
        }

        val id = intent.getIntExtra("task_id", -1)
        val command = intent.getStringExtra("command")?.trim().orEmpty()
        val autoData = intent.getBooleanExtra("auto_data", false)
        val repeatDaily = intent.getBooleanExtra("repeat_daily", false)
        if (command.isEmpty()) return

        Log.i(TAG, "Firing scheduled task #$id (autoData=$autoData, daily=$repeatDaily): $command")
        val scheduler = TaskScheduler(context)
        if (repeatDaily) {
            scheduler.listTasks().firstOrNull { it.id == id }?.let { scheduler.scheduleAlarm(it) }
        } else if (id != -1) {
            // Remove BEFORE firing so any slow execution or process restart never re-fires a one-shot task!
            scheduler.removeTask(id)
        }
        OverlayService.runTaskFromExternal(context, command, autoData)
    }
}
