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
        val end = time.plusMinutes(if (LocalTime.now().second < 45) 1 else 2)
        rule.install(QuietSchedule(time.minusMinutes(2), end))
        try {
            val id = (manager.automaticZenRules.keys - before).single()
            ui.waitUntil(10_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE }
            ui.waitUntil(155_000) { manager.getAutomaticZenRuleState(id) == Condition.STATE_FALSE }
        } finally {
            rule.remove()
        }
        assertEquals(before, manager.automaticZenRules.keys)
    }
}
