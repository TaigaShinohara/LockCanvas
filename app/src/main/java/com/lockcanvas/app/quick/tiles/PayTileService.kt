package com.lockcanvas.app.quick.tiles

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.R
import com.lockcanvas.app.quick.QuickActionSettings
import com.lockcanvas.app.quick.QuickApps

/** Launches the payment app chosen in settings. Opens LockCanvas settings when none is chosen. */
class PayTileService : TileService() {

    override fun onStartListening() {
        val tile = qsTile ?: return
        val configured = QuickActionSettings.paymentPackage(this) != null
        tile.label = getString(if (configured) R.string.tile_pay_label else R.string.tile_pay_unset_label)
        // Stay tappable when unset so the tile can open the settings.
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        val intent = QuickApps.paymentIntent(this) ?: Intent(this, MainActivity::class.java)
        TileLauncher.launch(this, intent)
    }
}
