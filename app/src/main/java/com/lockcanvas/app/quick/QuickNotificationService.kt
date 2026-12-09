package com.lockcanvas.app.quick

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat

/**
 * Foreground service that keeps the quick-actions notification alive (Android 14+ requires the
 * declared foregroundServiceType, here specialUse). It does no background work of its own; it only
 * refreshes the notification when the flashlight state changes.
 */
class QuickNotificationService : Service() {

    private val torchListener: () -> Unit = { QuickNotifications.notifyMain(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        QuickNotifications.ensureChannels(this)
        TorchController.addListener(torchListener)
        TorchController.ensureRegistered(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        }
        try {
            // Must be called promptly after startForegroundService, even if we stop right away.
            ServiceCompat.startForeground(this, QuickNotifications.ID_MAIN, QuickNotifications.buildMain(this), type)
        } catch (_: RuntimeException) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!QuickNotifications.isEnabled(this)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        TorchController.removeListener(torchListener)
        super.onDestroy()
    }
}
