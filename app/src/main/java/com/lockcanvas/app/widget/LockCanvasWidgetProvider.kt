package com.lockcanvas.app.widget

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.widget.RemoteViews
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.R
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Widget that can live on the Android 16 lock screen (widgetCategory=keyguard)
 * as well as the home screen. Shows a live clock (TextClock updates itself),
 * the battery level, and two real buttons: a flashlight toggle that works
 * without unlocking, and an "open app" button (which naturally asks for
 * unlock because it starts an activity).
 */
class LockCanvasWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateWidget(context, manager, it) }
        scheduleRefresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_TORCH) {
            toggleTorch(context)
            pushAllWidgets(context)
        }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(REFRESH_JOB_ID)
        nextEvent = null
    }

    companion object {
        private const val ACTION_TOGGLE_TORCH = "com.lockcanvas.app.action.TOGGLE_TORCH"
        private const val REFRESH_JOB_ID = 129
        private var torchEnabled = false
        private var torchCallback: CameraManager.TorchCallback? = null
        internal var nextEvent: EnvironmentDataProvider.NextEvent? = null

        private fun widgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, LockCanvasWidgetProvider::class.java),
            )

        internal fun refreshWidgets(context: Context, clearEvent: Boolean = false) {
            if (clearEvent) nextEvent = null
            pushAllWidgets(context)
            scheduleRefresh(context)
        }

        internal fun pushAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            widgetIds(context).forEach { updateWidget(context, manager, it) }
        }

        internal fun scheduleRefresh(context: Context, delayMs: Long = 0L) {
            val features = FeatureSettings.getInstance(context).enabled.value
            if (widgetIds(context).isEmpty() ||
                (OptionalFeature.WIDGET_CALENDAR !in features && OptionalFeature.WIDGET_WEATHER !in features)
            ) {
                context.getSystemService(JobScheduler::class.java)?.cancel(REFRESH_JOB_ID)
                return
            }

            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val job = JobInfo.Builder(REFRESH_JOB_ID, ComponentName(context, WidgetRefreshService::class.java))
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + 15_000L)
                .build()
            scheduler.schedule(job)
        }

        private fun toggleTorch(context: Context) {
            val manager = context.getSystemService(CameraManager::class.java) ?: return
            try {
                val id = manager.cameraIdList.firstOrNull {
                    manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return
                if (torchCallback == null) {
                    val appContext = context.applicationContext
                    val callback = object : CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                            if (cameraId == id && torchEnabled != enabled) {
                                torchEnabled = enabled
                                pushAllWidgets(appContext)
                            }
                        }

                        override fun onTorchModeUnavailable(cameraId: String) {
                            onTorchModeChanged(cameraId, false)
                        }
                    }
                    manager.registerTorchCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
                    torchCallback = callback
                }
                manager.setTorchMode(id, !torchEnabled)
                torchEnabled = !torchEnabled
            } catch (_: android.hardware.camera2.CameraAccessException) {
                // The camera can temporarily own the flash.
            } catch (_: SecurityException) {
                // Some devices restrict the torch while the app is in the background.
            } catch (_: IllegalArgumentException) {
                // Cameras can disappear while the widget is in use.
            }
        }

        fun batteryPercent(context: Context): Int {
            val intent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            )
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            return if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_lockcanvas)
            val pct = batteryPercent(context)
            views.setTextViewText(
                R.id.widget_battery,
                if (pct >= 0) context.getString(R.string.widget_battery, pct)
                else context.getString(R.string.widget_battery_unknown),
            )
            views.setTextViewText(
                R.id.widget_torch_button,
                context.getString(if (torchEnabled) R.string.widget_torch_on else R.string.widget_torch_off),
            )
            val features = FeatureSettings.getInstance(context).enabled.value
            val event = nextEvent?.takeIf {
                it.startsAt > System.currentTimeMillis() &&
                    OptionalFeature.WIDGET_CALENDAR in features &&
                    EnvironmentDataProvider.hasCalendarPermission(context)
            }
            val weather = if (OptionalFeature.WIDGET_WEATHER in features) {
                EnvironmentDataProvider.readCachedWeather(context)
            } else null
            views.setTextViewText(
                R.id.widget_event,
                event?.describe(OptionalFeature.CALENDAR_TITLES in features)
                    ?: context.getString(
                        if (OptionalFeature.WIDGET_CALENDAR in features) R.string.event_none
                        else R.string.event_disabled,
                    ),
            )
            val weatherLabel = when (weather?.kind) {
                DynamicDataSnapshot.WEATHER_CLEAR -> R.string.weather_clear
                DynamicDataSnapshot.WEATHER_CLOUDY -> R.string.weather_cloudy
                DynamicDataSnapshot.WEATHER_RAIN -> R.string.weather_rain
                DynamicDataSnapshot.WEATHER_SNOW -> R.string.weather_snow
                else -> R.string.weather_unavailable
            }
            views.setTextViewText(
                R.id.widget_weather,
                if (weather == null) context.getString(
                    if (OptionalFeature.WIDGET_WEATHER in features) R.string.weather_unavailable
                    else R.string.weather_disabled,
                ) else "${context.getString(weatherLabel)} ${weather.tempText}",
            )
            val torchIntent = Intent(context, LockCanvasWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_TORCH
            }
            val torchPending = PendingIntent.getBroadcast(
                context,
                0,
                torchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_torch_button, torchPending)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_open_button, openPending)

            val cameraPending = PendingIntent.getActivity(
                context,
                2,
                // Open the camera app itself; a capture request would discard the photo.
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_camera_button, cameraPending)

            val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, 300)
                putExtra(AlarmClock.EXTRA_MESSAGE, "LockCanvas")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            }
            val timerPending = PendingIntent.getActivity(
                context,
                3,
                timerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_timer_button, timerPending)

            manager.updateAppWidget(widgetId, views)
        }
    }
}


class WidgetRefreshService : JobService() {
    private var refresh: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val context = applicationContext
        val settings = FeatureSettings.getInstance(context)
        refresh = CoroutineScope(Dispatchers.Main).launch {
            val features = settings.enabled.value
            val event = if (OptionalFeature.WIDGET_CALENDAR in features) {
                EnvironmentDataProvider.nextEvent(context, OptionalFeature.CALENDAR_TITLES in features)
            } else null
            val current = settings.enabled.value
            LockCanvasWidgetProvider.nextEvent = event.takeIf {
                OptionalFeature.WIDGET_CALENDAR in current &&
                    (OptionalFeature.CALENDAR_TITLES in features) == (OptionalFeature.CALENDAR_TITLES in current)
            }
            LockCanvasWidgetProvider.pushAllWidgets(context)
            if (OptionalFeature.WIDGET_WEATHER in current) {
                EnvironmentDataProvider.refreshWeather(context)
                LockCanvasWidgetProvider.pushAllWidgets(context)
            }
            jobFinished(params, false)
            val now = System.currentTimeMillis()
            val nextUpdate = event?.let { (it.startsAt - now).coerceIn(1_000L, 30L * 60_000) }
                ?: 30L * 60_000
            LockCanvasWidgetProvider.scheduleRefresh(context, nextUpdate)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        refresh?.cancel()
        return true
    }
}
