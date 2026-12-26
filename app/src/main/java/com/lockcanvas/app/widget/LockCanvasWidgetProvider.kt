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
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import java.util.Date
import android.provider.AlarmClock
import android.widget.RemoteViews
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.R
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.quick.QuickApps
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

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle,
    ) {
        updateWidget(context, manager, appWidgetId)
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
        calendar = null
    }

    companion object {
        private const val ACTION_TOGGLE_TORCH = "com.lockcanvas.app.action.TOGGLE_TORCH"
        private const val REFRESH_JOB_ID = 129
        private var torchEnabled = false
        private var torchCallback: CameraManager.TorchCallback? = null
        internal var calendar: EnvironmentDataProvider.CalendarResult? = null

        private fun widgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, LockCanvasWidgetProvider::class.java),
            )

        internal fun refreshWidgets(context: Context, clearEvent: Boolean = false) {
            if (clearEvent) calendar = null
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

        internal fun content(
            context: Context, features: Set<OptionalFeature>, width: Int, height: Int,
            calendarAllowed: Boolean, events: EnvironmentDataProvider.CalendarResult?,
            locationAllowed: Boolean, weather: EnvironmentDataProvider.Weather?, now: Long,
        ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_lockcanvas).apply {
            val pct = batteryPercent(context)
            setTextViewText(R.id.widget_battery, if (pct >= 0) context.getString(R.string.widget_battery, pct)
                else context.getString(R.string.widget_battery_unknown))
            val light = context.getString(if (torchEnabled) R.string.widget_torch_on else R.string.widget_torch_off)
            setTextViewText(R.id.widget_torch_button, light)
            for (icon in listOf(R.id.widget_torch_icon, R.id.widget_torch_narrow)) {
                setContentDescription(icon, light)
                setImageViewResource(icon, if (torchEnabled) R.drawable.ic_widget_lit else R.drawable.ic_tile_torch)
            }

            val showCalendar = OptionalFeature.WIDGET_CALENDAR in features
            val showWeather = OptionalFeature.WIDGET_WEATHER in features
            val count = listOf(showCalendar, showWeather).count { it }
            val font = context.resources.configuration.fontScale
            val compact = height < 252 + count * 24 || width < 256 || font > 1.3f
            val narrow = width < 204
            val padding = ((if (narrow) 2 else 6) * context.resources.displayMetrics.density).toInt()
            setViewPadding(R.id.widget_root, padding, padding, padding, padding)
            val tight = compact && (height < 220 || font > 1.3f || narrow)
            fun show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
            show(R.id.widget_compact, compact && !narrow)
            show(R.id.widget_narrow_top, narrow)
            show(R.id.widget_narrow_bottom, narrow)
            show(R.id.widget_top, !compact)
            show(R.id.widget_bottom, !compact)
            show(R.id.widget_date, !tight || (count == 0 && !narrow))
            show(R.id.widget_battery, !tight || (count < 2 && !narrow))
            setTextViewTextSize(R.id.widget_time, TypedValue.COMPLEX_UNIT_DIP,
                (if (narrow) 30f else if (tight) 38f else 48f) - 5 * count)
            fun line(id: Int, text: String?) {
                // Hosts reapply RemoteViews. Clear the old value even for a GONE view.
                setTextViewText(id, text.orEmpty())
                show(id, text != null)
                setTextViewTextSize(id, if (tight) TypedValue.COMPLEX_UNIT_DIP else TypedValue.COMPLEX_UNIT_SP,
                    if (tight && !narrow) 14f else 13f)
            }
            val event = events?.event
            line(R.id.widget_event, when {
                !showCalendar -> null
                !calendarAllowed -> context.getString(R.string.widget_calendar_permission)
                events == null || events.failed -> context.getString(R.string.widget_event_failed)
                event == null || event.startsAt <= now -> context.getString(R.string.event_none)
                else -> event.describe(OptionalFeature.CALENDAR_TITLES in features)
            })
            line(R.id.widget_weather, when {
                !showWeather -> null
                !locationAllowed -> context.getString(R.string.widget_location_permission)
                weather == null || !weather.valid(now) -> context.getString(R.string.weather_unavailable)
                else -> {
                    val label = when (weather.kind) {
                        DynamicDataSnapshot.WEATHER_CLEAR -> R.string.weather_clear
                        DynamicDataSnapshot.WEATHER_CLOUDY -> R.string.weather_cloudy
                        DynamicDataSnapshot.WEATHER_RAIN -> R.string.weather_rain
                        DynamicDataSnapshot.WEATHER_SNOW -> R.string.weather_snow
                        else -> R.string.weather_unavailable
                    }
                    val stamp = if (weather.showTime(now)) {
                        val time = android.text.format.DateFormat.getTimeFormat(context).format(Date(weather.fetchedAt))
                        " · " + context.getString(R.string.widget_updated, time)
                    } else ""
                    context.getString(label) + " " + weather.tempText + stamp
                }
            })
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val options = manager.getAppWidgetOptions(widgetId)
            val features = FeatureSettings.getInstance(context).enabled.value
            val hasCalendar = EnvironmentDataProvider.hasCalendarPermission(context)
            if (!hasCalendar || OptionalFeature.WIDGET_CALENDAR !in features) calendar = null
            val views = content(
                context, features,
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 208),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180),
                hasCalendar, calendar, EnvironmentDataProvider.hasLocationPermission(context),
                if (OptionalFeature.WIDGET_WEATHER in features) EnvironmentDataProvider.readCachedWeather(context) else null,
                System.currentTimeMillis(),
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
            views.setOnClickPendingIntent(R.id.widget_torch_icon, torchPending)
            views.setOnClickPendingIntent(R.id.widget_torch_narrow, torchPending)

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
            views.setOnClickPendingIntent(R.id.widget_open_icon, openPending)
            views.setOnClickPendingIntent(R.id.widget_open_narrow, openPending)

            val cameraPending = PendingIntent.getActivity(
                context,
                2,
                // Open the camera app itself (the one chosen in settings, if any).
                QuickApps.cameraIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_camera_button, cameraPending)
            views.setOnClickPendingIntent(R.id.widget_camera_icon, cameraPending)
            views.setOnClickPendingIntent(R.id.widget_camera_narrow, cameraPending)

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
            views.setOnClickPendingIntent(R.id.widget_timer_icon, timerPending)
            views.setOnClickPendingIntent(R.id.widget_timer_narrow, timerPending)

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
            val result = if (OptionalFeature.WIDGET_CALENDAR in features) {
                EnvironmentDataProvider.calendar(context, OptionalFeature.CALENDAR_TITLES in features)
            } else null
            val current = settings.enabled.value
            LockCanvasWidgetProvider.calendar = result.takeIf {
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
            val nextUpdate = result?.event?.let { (it.startsAt - now).coerceIn(1_000L, 30L * 60_000) }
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
