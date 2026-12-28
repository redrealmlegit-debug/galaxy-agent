package com.realm.galaxyagent

import android.content.Intent
import android.service.quicksettings.TileService

class AgentTileService : TileService() {

    override fun onClick() {
        super.onClick()
        // Launch MainActivity from the Quick Settings tile.
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }
}
