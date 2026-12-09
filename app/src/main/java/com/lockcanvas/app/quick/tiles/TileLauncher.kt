package com.lockcanvas.app.quick.tiles

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService

internal object TileLauncher {
    /**
     * Starts an activity from a tile and collapses the shade. When the device is locked and secure,
     * the OS asks for authentication first via [TileService.unlockAndRun].
     */
    fun launch(service: TileService, intent: Intent) {
        val start = {
            val flagged = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(
                    service, 0, flagged,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                service.startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                service.startActivityAndCollapse(flagged)
            }
        }
        if (service.isLocked && service.isSecure) service.unlockAndRun { start() } else start()
    }
}
