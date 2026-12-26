package com.lockcanvas.app.quick

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the quick-actions notification alive (Android 14+ requires the
 * declared foregroundServiceType, here specialUse). It does no background work of its own; it only
 * refreshes the notification when the flashlight state changes.
 */
class QuickNotificationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var weatherJob: Job? = null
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
        } else if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        } else 0
        try {
            // Must be called promptly after startForegroundService, even if we stop right away.
            // The merged manifest declares specialUse and PROPERTY_SPECIAL_USE_FGS_SUBTYPE
            // in the main source set. Lint checks the recording overlay in isolation.
            @Suppress("ForegroundServiceType")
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
        startWeatherRefresh()
        return START_STICKY
    }

    /** Refreshes the cached weather (it has its own 30 min throttle) and re-posts the notification. */
    private fun startWeatherRefresh() {
        if (weatherJob?.isActive == true) return
        weatherJob = scope.launch {
            while (isActive) {
                if (EnvironmentDataProvider.weatherEnabled(
                        com.lockcanvas.app.data.FeatureSettings.getInstance(this@QuickNotificationService).enabled.value,
                    )
                ) {
                    EnvironmentDataProvider.refreshWeather(this@QuickNotificationService)
                }
                QuickNotifications.notifyMain(this@QuickNotificationService)
                delay(WEATHER_POLL_MS)
            }
        }
    }

    override fun onDestroy() {
        TorchController.removeListener(torchListener)
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val WEATHER_POLL_MS = 30L * 60_000
    }
}
