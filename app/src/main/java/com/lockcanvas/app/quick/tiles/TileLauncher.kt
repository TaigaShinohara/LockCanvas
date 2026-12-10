package com.lockcanvas.app.quick.tiles

import android.annotation.SuppressLint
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
                startLegacy(service, flagged)
            }
        }
        if (service.isLocked && service.isSecure) service.unlockAndRun { start() } else start()
    }

    /**
     * Android 13 and older only have the Intent overload; the PendingIntent one is API 34. The
     * caller only reaches this below API 34, where the Intent overload still works, so lint's
     * targetSdk-based warning does not apply here.
     */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startLegacy(service: TileService, intent: Intent) {
        service.startActivityAndCollapse(intent)
    }
}
