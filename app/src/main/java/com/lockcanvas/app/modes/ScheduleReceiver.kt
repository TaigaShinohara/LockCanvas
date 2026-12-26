package com.lockcanvas.app.modes

import android.app.AlarmManager
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import androidx.annotation.RequiresApi
import com.lockcanvas.app.MainActivity
import com.lockcanvas.app.ui.guide.QuietSchedule
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

private const val CHECK = "com.lockcanvas.app.CHECK_QUIET_HOURS"

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 35) return
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED, CHECK -> Unit
            else -> return
        }
        runCatching { ScheduleRule(context).receive(intent) }
    }
}

internal data class ModeStatus(
    val saved: QuietSchedule?,
    val pending: QuietSchedule?,
    val registration: Registration,
    val activity: ActivityState = ActivityState.UNKNOWN,
    val id: String? = null,
    val rule: AutomaticZenRule? = null,
    val checked: ZonedDateTime = ZonedDateTime.now(),
    val failure: String? = null,
    val blocked: Boolean = false,
) {
    val verified get() = registration in setOf(Registration.ENABLED, Registration.DISABLED)
    @get:RequiresApi(35)
    val recoverable get() = registration in setOf(Registration.LEGACY, Registration.PENDING) &&
        matchingSchedule != null
    @get:RequiresApi(35)
    val matchingSchedule get() = listOfNotNull(saved, pending).firstOrNull {
        rule?.triggerDescription == it.description()
    }

    fun sameTarget(other: ModeStatus) = id == other.id && rule == other.rule &&
        registration == other.registration && saved == other.saved && pending == other.pending &&
        activity == other.activity && blocked == other.blocked
}

@RequiresApi(35)
internal class ScheduleRule(private val context: Context) {
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val alarms = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val prefs = context.getSharedPreferences("quiet_schedule", Context.MODE_PRIVATE)
    private val condition = Uri.Builder().scheme("condition").authority(context.packageName)
        .appendPath("quiet-hours").build()
    private val configuration = ComponentName(context, MainActivity::class.java)
    val granted get() = runCatching { manager.isNotificationPolicyAccessGranted }.getOrDefault(false)
    val saved get() = read("")
    private val pending get() = read("new_")

    private fun read(prefix: String): QuietSchedule? {
        val from = prefs.getInt(prefix + "start", -1)
        val to = prefs.getInt(prefix + "end", -1)
        if (from !in 0..1439 || to !in 0..1439 || from == to) return null
        return QuietSchedule(LocalTime.ofSecondOfDay(from * 60L), LocalTime.ofSecondOfDay(to * 60L))
    }

    private fun SharedPreferences.Editor.times(prefix: String, value: QuietSchedule) =
        putInt(prefix + "start", value.start.toSecondOfDay() / 60)
            .putInt(prefix + "end", value.end.toSecondOfDay() / 60)

    fun inspect(): ModeStatus {
        val status = ModeStatus(saved, pending, Registration.NO_ACCESS,
            failure = prefs.getString("failure", null), blocked = prefs.getBoolean("blocked", false))
        if (!granted) return status
        return runCatching {
            val candidates = manager.automaticZenRules.filterValues {
                it.conditionId == condition && it.configurationActivity == configuration
            }
            val target = candidates.entries.singleOrNull()
            val expected = prefs.getString("id", null)
            val rule = target?.value
            val registration = registration(status.saved != null, expected, prefs.contains("stage"),
                candidates.keys.toList(), rule?.isEnabled == true, rule?.triggerDescription == status.saved?.description())
            if (target == null || registration == Registration.OTHER_ID) return status.copy(registration = registration)
            val state = runCatching { manager.getAutomaticZenRuleState(target.key) }.getOrNull()
            status.copy(registration = registration, id = target.key, rule = target.value, activity = when (state) {
                Condition.STATE_TRUE -> ActivityState.ACTIVE
                Condition.STATE_FALSE -> ActivityState.INACTIVE
                else -> ActivityState.UNKNOWN
            })
        }.getOrElse { status.copy(registration = Registration.UNREADABLE) }
    }

    private fun verify(expected: ModeStatus) = inspect().also { check(it.sameTarget(expected)) }

    private fun commit(id: String, schedule: QuietSchedule) {
        val obsolete = prefs.getString("token", null)
        check(prefs.edit().times("", schedule).putString("id", id)
            .remove("new_start").remove("new_end").remove("stage").remove("token")
            .remove("retry").remove("window").commit())
        // A queued broadcast is also rejected by receive() if cancellation races delivery.
        obsolete?.let { runCatching { alarms.cancel(alarm(it)) } }
    }

    fun adopt(expected: ModeStatus) = synchronized(lock) {
        val current = verify(expected)
        check(current.recoverable)
        commit(requireNotNull(current.id), requireNotNull(current.matchingSchedule))
        reconcile(ZonedDateTime.now())
    }

    fun install(schedule: QuietSchedule, expected: ModeStatus = inspect()) = synchronized(lock) {
        val old = verify(expected)
        val create = old.registration == Registration.EMPTY
        check(schedule.valid && !old.blocked && (create || old.registration == Registration.ENABLED))
        val rule = if (create) AutomaticZenRule.Builder("LockCanvas", condition)
            .setConfigurationActivity(configuration)
            .setType(AutomaticZenRule.TYPE_SCHEDULE_TIME)
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setEnabled(true)
        else AutomaticZenRule.Builder(requireNotNull(old.rule))
        val planned = rule.setTriggerDescription(schedule.description()).build()
        // Keep the previous times intact until the OS has acknowledged and returned the edit.
        check(prefs.edit().times("new_", schedule).putString("stage", if (create) "add" else "edit").commit())
        try {
            val id = if (create) requireNotNull(manager.addAutomaticZenRule(planned))
            else requireNotNull(old.id).also { check(manager.updateAutomaticZenRule(it, planned)) }
            check(prefs.edit().putString("stage", "readback").putString("id", id).commit())
            val actual = inspect()
            val readback = requireNotNull(actual.rule)
            check(actual.registration == Registration.PENDING && actual.id == id &&
                readback.triggerDescription == schedule.description() && readback.isEnabled)
            if (!create) check(readback.name == planned.name && readback.type == planned.type &&
                readback.interruptionFilter == planned.interruptionFilter && readback.zenPolicy == planned.zenPolicy &&
                readback.deviceEffects == planned.deviceEffects &&
                readback.isManualInvocationAllowed == planned.isManualInvocationAllowed)
            commit(id, schedule)
        } catch (e: Exception) {
            // Never delete an uncertain new registration or overwrite a third-party edit.
            if (!create) runCatching {
                val found = inspect()
                if (found.registration == Registration.PENDING && found.id == old.id) {
                    if (found.rule == planned && found.activity == old.activity) {
                        verify(found)
                        check(manager.updateAutomaticZenRule(requireNotNull(old.id), requireNotNull(old.rule)))
                    }
                    if (inspect().let { it.rule == old.rule && it.id == old.id }) {
                        commit(requireNotNull(old.id), requireNotNull(old.saved))
                        reconcile(ZonedDateTime.now())
                    }
                }
            }
            throw e
        }
        reconcile(ZonedDateTime.now(), confirmed = true)
    }

    fun remove(expected: ModeStatus = inspect()) = synchronized(lock) {
        val current = verify(expected)
        check(current.verified)
        check(manager.removeAutomaticZenRule(requireNotNull(current.id)))
        check(inspect().registration == Registration.MISSING)
        val token = prefs.getString("token", null)
        check(prefs.edit().clear().putBoolean("blocked", current.blocked).commit())
        token?.let { alarms.cancel(alarm(it)) }
        alarms.cancel(alarm(null))
    }

    private fun alarm(token: String?): PendingIntent {
        val intent = Intent(context, ScheduleReceiver::class.java).setAction(CHECK)
        if (token != null) intent.data = Uri.fromParts("quiet", token, null)
        return PendingIntent.getBroadcast(context, 68, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun arm(at: ZonedDateTime, retry: Int): Boolean = runCatching {
        val previous = prefs.getString("token", null)
        val token = UUID.randomUUID().toString()
        val due = at.toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm(token))
        check(prefs.edit().putString("token", token).putLong("due", due).putInt("retry", retry).commit())
        previous?.let { runCatching { alarms.cancel(alarm(it)) } }
    }.isSuccess

    fun receive(intent: Intent) = synchronized(lock) {
        val token = intent.data?.schemeSpecificPart
        if (intent.action == CHECK && token != null && token != prefs.getString("token", null)) return@synchronized
        // A v0.4.1 callback lacks a generation. It may check a legacy end, never start.
        if (intent.action == CHECK && token == null && prefs.contains("id")) return@synchronized
        val now = ZonedDateTime.now()
        runCatching {
            val retry = if (token == null) 0 else prefs.getInt("retry", 0)
            val due = if (token != null && retry == 0) prefs.getLong("due", -1) else -1
            reconcile(now, due = due, retry = retry)
        }.onFailure { record(now, "確認に失敗しました") }
        Unit
    }

    // Called only from an explicit, confirmed UI action. Passive reads use inspect().
    fun refresh(now: ZonedDateTime = ZonedDateTime.now(), expected: ModeStatus = inspect()) = synchronized(lock) {
        check(!expected.blocked && verify(expected).registration == Registration.ENABLED)
        reconcile(now, confirmed = true)
    }

    // Repair interrupted ownership transitions on return, without activating
    // anything or consuming the two retries already scheduled for a release.
    fun recoverOnReturn() = synchronized(lock) {
        val current = inspect()
        if (current.activity == ActivityState.ACTIVE && !current.blocked &&
            (current.recoverable || (current.verified &&
                (!prefs.contains("token") || prefs.getLong("due", -1) < System.currentTimeMillis()))) &&
            prefs.getInt("retry", 0) == 0) {
            runCatching { reconcile(ZonedDateTime.now()) }
                .onFailure { record(ZonedDateTime.now(), "終了の予約を確認できません") }
        }
    }

    private fun record(now: ZonedDateTime, failure: String?): Boolean {
        prefs.edit().putLong("checked", now.toInstant().toEpochMilli()).putString("failure", failure).apply()
        return failure == null
    }

    private fun reconcile(now: ZonedDateTime, confirmed: Boolean = false, due: Long = -1, retry: Int = 0): Boolean {
        val status = inspect()
        if (status.saved == null && status.pending == null) return false
        prefs.edit().putString("observed", status.activity.name).apply()
        val schedule = status.matchingSchedule
        if (schedule == null || (!status.verified && !status.recoverable)) return record(now, "登録を確認できません")
        if (status.registration == Registration.DISABLED || status.rule?.isEnabled != true)
            return record(now, "端末で停止中です")
        val inside = schedule.includes(now.toLocalTime())
        val startDue = !status.blocked && schedule.startDue(now, due, prefs.getString("window", null))
        val armed = arm(schedule.nextChange(now), 0)
        val request = decide(status.registration, status.activity, inside, confirmed, startDue, armed)
        if (inside) prefs.edit().putString("window", schedule.windowDate(now).toString()).apply()
        if (request != Request.NONE) {
            val state = if (request == Request.START) Condition.STATE_TRUE else Condition.STATE_FALSE
            val success = runCatching {
                verify(status)
                manager.setAutomaticZenRuleState(requireNotNull(status.id), Condition(condition, schedule.description(), state))
            }.isSuccess
            if (request == Request.STOP && (!success || inspect().activity != ActivityState.INACTIVE)) {
                val queued = retry < 2 && arm(now.plusMinutes(1), retry + 1)
                if (!queued) prefs.edit().putBoolean("blocked", true).apply()
                return record(now, if (queued) "解除を再確認します" else "解除を確認できません。端末で停止してください")
            }
            if (!success) return record(now, "開始を確認できません")
        }
        return record(now, when {
            !armed -> "次の切替を予約できません。端末で確認してください"
            status.activity == ActivityState.UNKNOWN && request == Request.NONE -> "作動状態が不明です"
            else -> null
        })
    }

    private companion object { val lock = Any() }
}
