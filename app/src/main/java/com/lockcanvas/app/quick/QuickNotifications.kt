package com.lockcanvas.app.quick

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.R
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Builds and posts the two lock-screen notifications:
 *  1. a persistent "quick actions" notification (flashlight / camera / payment app), held by a
 *     foreground service, and
 *  2. a ToDo notification listing a few open tasks with one check button each.
 * Both are opt-in via [OptionalFeature.QUICK_NOTIFICATION].
 */
object QuickNotifications {
    // v2 for both channels: a channel's importance cannot be raised by the app after creation.
    // v1 was IMPORTANCE_LOW, which Android auto-bundles into the collapsed "Silent" section and
    // hides from the lock screen unless "show silent notifications" is on (off by default).
    const val CHANNEL_QUICK = "quick_actions_v2"
    private const val CHANNEL_QUICK_V1 = "quick_actions"
    const val CHANNEL_TODO = "quick_todo_v2"
    private const val CHANNEL_TODO_V1 = "quick_todo"
    const val ID_MAIN = 4101
    const val ID_TODO = 4102

    const val ACTION_TORCH = "com.lockcanvas.app.action.QUICK_TORCH"
    const val ACTION_TODO_DONE = "com.lockcanvas.app.action.QUICK_TODO_DONE"
    const val EXTRA_TODO_ID = "todo_id"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun hasPostPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun isEnabled(context: Context): Boolean =
        OptionalFeature.QUICK_NOTIFICATION in FeatureSettings.getInstance(context).enabled.value &&
            hasPostPermission(context)

    /** Starts or stops everything according to the current opt-in state. Safe to call repeatedly. */
    @Synchronized
    fun sync(context: Context) {
        val app = context.applicationContext
        notificationManager(app)?.cancel(ID_TODO)
        val service = Intent(app, QuickNotificationService::class.java)
        if (isEnabled(app)) {
            try {
                ContextCompat.startForegroundService(app, service)
            } catch (_: IllegalStateException) {
                // Background start was refused by the OS; the next app launch will retry.
            } catch (_: SecurityException) {
            }
            scope.launch { postTodo(app, TodoRepository.getInstance(app).current()) }
        } else {
            app.stopService(service)
            notificationManager(app)?.cancel(ID_TODO)
        }
    }

    fun ensureChannels(context: Context) {
        val nm = notificationManager(context) ?: return
        for (old in listOf(CHANNEL_QUICK_V1, CHANNEL_TODO_V1)) {
            try {
                nm.deleteNotificationChannel(old)
            } catch (_: SecurityException) {
                // Still in use by a foreground-service notification; removed on a later call.
            }
        }
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_QUICK,
                context.getString(R.string.quick_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.quick_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                // Shown on the lock screen like a normal notification, but never makes a sound or
                // vibrates (the service re-posts it when the torch or the weather changes).
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TODO,
                context.getString(R.string.todo_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.todo_channel_desc)
                // Listed with normal notifications, but never makes a sound or vibrates.
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
    }

    fun buildMain(context: Context): Notification {
        ensureChannels(context)
        val torchOn = TorchController.isOn
        val weatherText = weatherLine(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_QUICK)
            .setSmallIcon(R.drawable.ic_stat_quick)
            .setContentTitle(context.getString(R.string.quick_title))
            .setContentText(weatherText ?: context.getString(R.string.quick_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppPending(context))
        if (weatherText != null) {
            // Expanding the notification shows the weather next to the quick-action hint.
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$weatherText\n${context.getString(R.string.quick_text)}"),
            )
        }

        if (TorchController.hasFlash(context)) {
            builder.addAction(
                action(
                    context,
                    R.drawable.ic_tile_torch,
                    context.getString(if (torchOn) R.string.quick_torch_turn_off else R.string.quick_torch_turn_on),
                    broadcastPending(context, 10, Intent(context, QuickActionReceiver::class.java).setAction(ACTION_TORCH)),
                ),
            )
        }
        builder.addAction(
            action(
                context,
                R.drawable.ic_stat_quick,
                context.getString(R.string.quick_camera),
                PendingIntent.getActivity(
                    context,
                    11,
                    // Opens the camera app itself; unlock is requested by the OS for activities.
                    QuickApps.cameraIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            ),
        )
        QuickApps.paymentIntent(context)?.let { payIntent ->
            builder.addAction(
                action(
                    context,
                    R.drawable.ic_tile_pay,
                    context.getString(R.string.quick_pay),
                    PendingIntent.getActivity(
                        context, 12, payIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                ),
            )
        }
        return builder.build()
    }

    /** Cached weather as "Clear 18℃", or null when weather is off, has no permission, or is stale. */
    internal fun weatherLine(context: Context): String? {
        val features = FeatureSettings.getInstance(context).enabled.value
        if (!EnvironmentDataProvider.weatherEnabled(features)) return null
        val weather = EnvironmentDataProvider.readCachedWeather(context) ?: return null
        val label = when (weather.kind) {
            DynamicDataSnapshot.WEATHER_CLEAR -> R.string.weather_clear
            DynamicDataSnapshot.WEATHER_CLOUDY -> R.string.weather_cloudy
            DynamicDataSnapshot.WEATHER_RAIN -> R.string.weather_rain
            DynamicDataSnapshot.WEATHER_SNOW -> R.string.weather_snow
            else -> return null
        }
        return "${context.getString(label)} ${weather.tempText}".trim()
    }

    fun buildTodo(context: Context, model: TodoNotificationModel): Notification {
        ensureChannels(context)
        val title = context.getString(R.string.todo_notification_title, model.pendingCount)
        // The public version never contains task text or check buttons.
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_TODO)
            .setSmallIcon(R.drawable.ic_tile_todo)
            .setContentTitle(context.getString(R.string.todo_notification_public, model.pendingCount))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val list = PendingIntent.getActivity(
            context, 14, Intent(context, com.lockcanvas.app.TodoListActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Some devices show private notifications in full. Do not include private
        // strings or mutable actions in the original notification in this mode.
        if (!model.contentOnLockScreen) return NotificationCompat.Builder(context, CHANNEL_TODO)
            .setSmallIcon(R.drawable.ic_tile_todo)
            .setContentTitle(title)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(list)
            .build()

        val inbox = NotificationCompat.InboxStyle().setBigContentTitle(title)
        model.shown.forEach { inbox.addLine("☐ ${it.title}") }
        if (model.hiddenCount > 0) {
            inbox.addLine(context.getString(R.string.todo_notification_more, model.hiddenCount))
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_TODO)
            .setSmallIcon(R.drawable.ic_tile_todo)
            .setContentTitle(title)
            .setContentText(model.shown.first().title)
            .setStyle(inbox)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(list)
            .setVisibility(
                if (model.contentOnLockScreen) NotificationCompat.VISIBILITY_PUBLIC
                else NotificationCompat.VISIBILITY_PRIVATE,
            )
            .setPublicVersion(publicVersion)

        model.shown.forEach { item ->
            val intent = Intent(context, QuickActionReceiver::class.java)
                .setAction(ACTION_TODO_DONE)
                .setData(Uri.parse("lockcanvas://todo/done/${item.id}"))
                .putExtra(EXTRA_TODO_ID, item.id)
            builder.addAction(
                action(
                    context,
                    R.drawable.ic_tile_todo,
                    context.getString(R.string.todo_done_action, QuickNotificationModel.buttonLabel(item.title)),
                    broadcastPending(context, item.id.hashCode(), intent),
                ),
            )
        }
        return builder.build()
    }

    /** Re-posts the main notification, e.g. after the flashlight state changed. */
    fun notifyMain(context: Context) {
        if (!isEnabled(context)) return
        notificationManager(context)?.notify(ID_MAIN, buildMain(context))
    }

    /** Posts, updates or removes the ToDo notification for [todos]. */
    @Synchronized
    fun postTodo(context: Context, todos: List<TodoItem>) {
        val nm = notificationManager(context) ?: return
        if (!isEnabled(context)) {
            nm.cancel(ID_TODO)
            return
        }
        val onLock = OptionalFeature.QUICK_TODO_ON_LOCKSCREEN in FeatureSettings.getInstance(context).enabled.value
        val model = QuickNotificationModel.todo(todos, onLock)
        if (model == null) nm.cancel(ID_TODO) else nm.notify(ID_TODO, buildTodo(context, model))
    }

    private fun action(
        context: Context,
        icon: Int,
        title: String,
        pending: PendingIntent,
    ): NotificationCompat.Action =
        NotificationCompat.Action.Builder(icon, title, pending)
            // Broadcast actions (light, ToDo check) run without unlocking; activity actions always
            // make the OS ask for authentication regardless of this flag.
            .setAuthenticationRequired(false)
            .build()

    private fun broadcastPending(context: Context, requestCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openAppPending(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 13,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun notificationManager(context: Context): NotificationManager? =
        context.getSystemService(NotificationManager::class.java)
}
