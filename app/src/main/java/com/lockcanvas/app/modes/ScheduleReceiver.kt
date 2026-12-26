package com.lockcanvas.app.modes

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import androidx.annotation.RequiresApi
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.ui.guide.QuietSchedule
import java.time.LocalTime
import java.time.ZonedDateTime

private const val CHECK = "com.lockcanvas.app.CHECK_QUIET_HOURS"

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED, CHECK -> Unit
            else -> return
        }
        if (Build.VERSION.SDK_INT >= 35) runCatching { ScheduleRule(context).refresh() }
    }
}

@RequiresApi(35)
internal class ScheduleRule(private val context: Context) {
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val alarms = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val prefs = context.getSharedPreferences("quiet_schedule", Context.MODE_PRIVATE)
    private val condition = Uri.Builder().scheme("condition").authority(context.packageName)
        .appendPath("quiet-hours").build()
    private val configuration = ComponentName(context, MainActivity::class.java)
    private fun alarm() = PendingIntent.getBroadcast(context, 68, Intent(context, ScheduleReceiver::class.java).setAction(CHECK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    val granted get() = manager.isNotificationPolicyAccessGranted
    val saved: QuietSchedule? get() {
        val from = prefs.getInt("start", -1)
        val to = prefs.getInt("end", -1)
        if (from !in 0..1439 || to !in 0..1439 || from == to) return null
        return QuietSchedule(LocalTime.ofSecondOfDay(from * 60L), LocalTime.ofSecondOfDay(to * 60L))
    }

    // Both the package-specific condition and configuration activity must match.
    private fun own() = manager.automaticZenRules.entries.singleOrNull {
        it.value.conditionId == condition && it.value.configurationActivity == configuration
    }

    fun enabled(): Boolean {
        val found = own()
        if (found == null && granted) {
            alarms.cancel(alarm())
            prefs.edit().clear().apply()
        }
        return found?.value?.isEnabled == true
    }

    fun install(schedule: QuietSchedule) {
        check(granted && schedule.valid && saved == null && own() == null)
        val rule = AutomaticZenRule.Builder("LockCanvas", condition)
            .setConfigurationActivity(configuration)
            .setType(AutomaticZenRule.TYPE_SCHEDULE_TIME)
            .setTriggerDescription(schedule.description())
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setEnabled(true).build()
        val id = requireNotNull(manager.addAutomaticZenRule(rule))
        try {
            check(prefs.edit().putInt("start", schedule.start.toSecondOfDay() / 60)
                .putInt("end", schedule.end.toSecondOfDay() / 60).commit())
            check(own()?.key == id)
            refresh()
        } catch (e: Exception) {
            manager.removeAutomaticZenRule(id)
            prefs.edit().clear().apply()
            throw e
        }
    }

    fun remove() {
        check(granted)
        own()?.let { check(manager.removeAutomaticZenRule(it.key)) }
        alarms.cancel(alarm())
        prefs.edit().clear().apply()
    }

    fun refresh(now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val schedule = saved ?: return false
        if (!granted) return false
        val rule = own()
        if (rule == null) {
            alarms.cancel(alarm())
            prefs.edit().clear().apply()
            return false
        }
        // Schedule the next check before requesting an interruption change.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.nextChange(now).toInstant().toEpochMilli(), alarm())
        if (!rule.value.isEnabled) return false
        val state = if (schedule.includes(now.toLocalTime())) Condition.STATE_TRUE else Condition.STATE_FALSE
        manager.setAutomaticZenRuleState(rule.key, Condition(condition, schedule.description(), state))
        return true
    }
}
