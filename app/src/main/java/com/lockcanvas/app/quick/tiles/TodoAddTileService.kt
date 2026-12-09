package com.lockcanvas.app.quick.tiles

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lockcanvas.app.R
import com.lockcanvas.app.quick.QuickAddTodoActivity

/** Opens the quick "add ToDo" dialog. Asks to unlock first when the device is locked. */
class TodoAddTileService : TileService() {

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_todo_label)
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        TileLauncher.launch(this, Intent(this, QuickAddTodoActivity::class.java))
    }
}
