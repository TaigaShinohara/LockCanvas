package com.lockcanvas.app

import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.service.notification.Condition
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lockcanvas.app.modes.ScheduleRule
import com.lockcanvas.app.modes.Registration
import com.lockcanvas.app.ui.guide.QuietSchedule
import com.lockcanvas.app.widget.HistoryWidget
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class PhaseTrialsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun staticWidgetOpensProtectedHistory() {
        val activity = ui.activity
        val widget = HistoryWidget()
        val providers = AppWidgetManager.getInstance(activity).installedProviders
        assertTrue(providers.any { it.provider == ComponentName(activity, HistoryWidget::class.java) })
        ui.runOnIdle {
            val view = widget.views(activity).apply(activity, null)
            assertEquals(activity.getString(R.string.history_search), view.contentDescription.toString())
            assertTrue(view.performClick())
        }
        ui.waitUntil(15_000) { ui.onAllNodesWithText("記録の設定").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        // Empty stores offer the system history. Existing stores show the retention filter.
        ui.onAllNodes(hasText("今探す", substring = true) or hasText("あとで")).onFirst().assertExists()
    }

    @Test fun isolatedRuleFollowsBoundariesAndRemovesOnlyItself() {
        assumeTrue(Build.VERSION.SDK_INT >= 35)
        assumeTrue(BuildConfig.BUILD_TYPE == "uiTest" && ui.activity.packageName == "com.lockcanvas.app.uitest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val context = ui.activity
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        val rule = ScheduleRule(context)
        assumeTrue(rule.granted)
        check(rule.saved == null)
        val original = manager.automaticZenRules.keys.toSet()
        val schedule = QuietSchedule(LocalTime.of(22, 0), LocalTime.of(7, 0))
        val day = ZonedDateTime.now().withSecond(0).withNano(0)
        rule.install(schedule)
        try {
            val id = (manager.automaticZenRules.keys - original).single()
            rule.refresh(day.withHour(22).withMinute(0))
            ui.waitUntil(10_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE }
            rule.refresh(day.plusDays(1).withHour(7).withMinute(0))
            ui.waitUntil(10_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_FALSE }
            // Reproduce an old installation without a saved rule ID in this isolated package only.
            val prefs = context.getSharedPreferences("quiet_schedule", android.content.Context.MODE_PRIVATE)
            check(prefs.edit().remove("id").commit())
            val legacy = rule.inspect()
            assertEquals(Registration.LEGACY, legacy.registration)
            assertEquals(schedule, legacy.saved)
            assertTrue(runCatching { rule.install(schedule, legacy) }.isFailure)
            rule.adopt(legacy)
            val beforeEdit = rule.inspect()
            assertEquals(Registration.ENABLED, beforeEdit.registration)
            assertEquals(id, beforeEdit.id)
            val replacement = QuietSchedule(schedule.end, schedule.start)
            rule.install(replacement, beforeEdit)
            assertEquals(replacement, rule.saved)
            assertEquals(id, rule.inspect().id)
            assertTrue(runCatching { rule.remove(beforeEdit) }.isFailure)
            assertEquals(original + id, manager.automaticZenRules.keys)
        } finally {
            rule.remove()
        }
        assertEquals(original, manager.automaticZenRules.keys)
        assertNull(rule.saved)
    }

    @Test fun activeLegacyRuleSurvivesAnUpdateAndManualStopStaysStopped() {
        assumeTrue(Build.VERSION.SDK_INT >= 35 && BuildConfig.BUILD_TYPE == "uiTest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val context = ui.activity
        val rule = ScheduleRule(context)
        assumeTrue(rule.granted)
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        check(rule.saved == null && manager.automaticZenRules.isEmpty())
        val prefs = context.getSharedPreferences("quiet_schedule", android.content.Context.MODE_PRIVATE)
        val time = LocalTime.now().withSecond(0).withNano(0)
        rule.install(QuietSchedule(time.minusMinutes(10), time.plusMinutes(30)))
        val id = requireNotNull(rule.inspect().id)
        try {
            ui.waitUntil(15_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE }
            val old = prefs.getString("token", null)
            check(prefs.edit().remove("id").commit())
            rule.receive(android.content.Intent(android.content.Intent.ACTION_MY_PACKAGE_REPLACED))
            assertEquals(Registration.LEGACY, rule.inspect().registration)
            assertNotEquals(old, prefs.getString("token", null))
            assertEquals(Condition.STATE_TRUE, manager.getAutomaticZenRuleState(id))
            rule.adopt(rule.inspect())
            val condition = requireNotNull(rule.inspect().rule).conditionId
            manager.setAutomaticZenRuleState(id, Condition(condition, "停止", Condition.STATE_FALSE))
            ui.waitUntil(15_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_FALSE }
            rule.receive(android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
            rule.receive(android.content.Intent(android.content.Intent.ACTION_TIME_CHANGED))
            rule.receive(android.content.Intent(android.content.Intent.ACTION_TIMEZONE_CHANGED))
            val scheduled = prefs.getString("token", null)
            rule.receive(android.content.Intent("com.lockcanvas.app.CHECK_QUIET_HOURS")
                .setData(android.net.Uri.fromParts("quiet", requireNotNull(old), null)))
            rule.recoverOnReturn()
            assertEquals(scheduled, prefs.getString("token", null))
            assertEquals(Condition.STATE_FALSE, manager.getAutomaticZenRuleState(id))
        } finally {
            if (rule.inspect().recoverable) rule.adopt(rule.inspect())
            rule.remove()
        }
    }

    /** Explicit, isolated run only. Waits for a real AlarmManager callback. */
    @Test fun liveAlarmEndsPriorityWindow() {
        assumeTrue(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("liveAlarm") == "yes")
        assumeTrue(Build.VERSION.SDK_INT >= 35 && BuildConfig.BUILD_TYPE == "uiTest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val context = ui.activity
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        val rule = ScheduleRule(context)
        check(rule.granted && rule.saved == null)
        val before = manager.automaticZenRules.keys.toSet()
        val time = LocalTime.now().withSecond(0).withNano(0)
        val boundary = ZonedDateTime.now().withSecond(0).withNano(0)
            .plusMinutes(if (LocalTime.now().second < 45) 1 else 2)
        val end = boundary.toLocalTime()
        rule.install(QuietSchedule(time.minusMinutes(2), end))
        try {
            val id = (manager.automaticZenRules.keys - before).single()
            ui.waitUntil(10_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE }
            ui.waitUntil(155_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_FALSE }
            val delay = System.currentTimeMillis() - boundary.toInstant().toEpochMilli()
            android.util.Log.i("QuietTrial", "endObservedDelayMs=$delay")
            assertTrue(delay >= 0)
        } finally {
            rule.remove()
        }
        assertEquals(before, manager.automaticZenRules.keys)
    }
}
