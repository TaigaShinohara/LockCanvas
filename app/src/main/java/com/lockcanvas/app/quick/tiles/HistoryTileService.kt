package com.lockcanvas.app.quick.tiles

import android.content.Intent
import android.service.quicksettings.TileService
import com.lockcanvas.app.HistoryActivity

class HistoryTileService : TileService() {
    override fun onClick() {
        TileLauncher.launch(this, Intent(this, HistoryActivity::class.java))
    }
}
