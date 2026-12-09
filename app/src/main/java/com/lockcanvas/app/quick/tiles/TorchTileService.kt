package com.lockcanvas.app.quick.tiles

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lockcanvas.app.R
import com.lockcanvas.app.quick.TorchController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Flashlight on/off tile. Does not need unlock for the light itself. */
class TorchTileService : TileService() {
    private val scope = MainScope()
    private val listener: () -> Unit = { refresh() }

    override fun onStartListening() {
        TorchController.ensureRegistered(this)
        TorchController.addListener(listener)
        refresh()
    }

    override fun onStopListening() {
        TorchController.removeListener(listener)
    }

    override fun onClick() {
        scope.launch { TorchController.toggle(applicationContext) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_torch_label)
        tile.state = when {
            !TorchController.hasFlash(this) -> Tile.STATE_UNAVAILABLE
            TorchController.isOn -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
