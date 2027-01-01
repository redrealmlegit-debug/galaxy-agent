package com.realm.galaxyagent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Automation entrypoint for Samsung Modes & Routines, Tasker, MacroDroid, or ADB.
 * Action: com.realm.galaxyagent.ACTION_RUN_TASK
 * Extras: command (String), auto_data (Boolean), game_mode (Boolean)
 */
class TriggerReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GalaxyTriggerReceiver"
        const val ACTION_RUN_TASK = "com.realm.galaxyagent.ACTION_RUN_TASK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_TASK) return
        val startGame = intent.getBooleanExtra("game_mode", false)
        val command = intent.getStringExtra("command")?.trim().orEmpty()
        val autoData = intent.getBooleanExtra("auto_data", false)
        Log.i(TAG, "External trigger: game=$startGame autoData=$autoData cmd='$command'")

        if (startGame) {
            OverlayService.startGameMode(context, command)
        } else if (command.isNotEmpty()) {
            OverlayService.runTaskFromExternal(context, command, autoData)
        }
    }
}
