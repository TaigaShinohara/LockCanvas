package com.lockcanvas.app

import com.lockcanvas.app.modes.*
import com.lockcanvas.app.notifications.*
import com.lockcanvas.app.ui.guide.*
import com.lockcanvas.app.ui.history.*
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.Weather
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class DailyUseTest {
    @Test fun modeBeforeSharedWallpaperBeforeUnexpectedGapBeforeContinuation() {
        val now = ZonedDateTime.parse("2026-12-27T12:00:00+09:00")
        val mode = ModeStatus(QuietSchedule(LocalTime.of(22, 0), LocalTime.of(7, 0)), null,
            Registration.ENABLED, ActivityState.ACTIVE, checked = now)
        val gap = HistoryGap(fromAt = 100L, reason = GapReason.ACCESS)
        val state = CaptureState(targets = mapOf("a" to true), gaps = listOf(gap))
        assertEquals(listOf(Attention.MODE, Attention.SHARED, Attention.CAPTURE, Attention.CONTINUE),
            attention(mode, true, state, true, true))
        assertEquals(listOf(Attention.CAPTURE, Attention.WALLPAPER),
            attention(mode.copy(activity = ActivityState.INACTIVE), false, state, true, false))
        for (reason in listOf(GapReason.MANUAL, GapReason.EMPTY)) {
            assertTrue(attention(null, true, state.copy(gaps = listOf(gap.copy(reason = reason))), false, false).isEmpty())
        }
        assertTrue(attention(null, false, state.copy(gaps = listOf(gap.copy(untilAt = 101))), false, false).isEmpty())
        assertFalse(mode.copy(registration = Registration.DISABLED).needsAttention())
        assertTrue(mode.copy(blocked = true).needsAttention())
    }

    @Test fun releaseStillHasPriorityWhenTheNextAlarmCannotBeArmed() {
        for (registration in Registration.entries) {
            for (confirmed in listOf(true, false)) for (due in listOf(true, false)) {
                val known = registration in setOf(Registration.ENABLED, Registration.PENDING, Registration.LEGACY)
                assertEquals(if (known) Request.STOP else Request.NONE,
                    decide(registration, ActivityState.ACTIVE, true, confirmed, due, false))
            }
        }
    }

    @Test fun simulatedBoundariesRespectLocalDaysAndNeverRestartAnOldWindow() {
        val random = kotlin.random.Random(1826)
        repeat(20_000) {
            val from = random.nextInt(1440)
            val length = random.nextInt(1, 1440)
            fun time(minute: Int) = LocalTime.ofSecondOfDay((minute % 1440) * 60L)
            val schedule = QuietSchedule(time(from), time(from + length))
            val minute = random.nextInt(1440)
            val now = ZonedDateTime.of(2026, 12, 27, minute / 60, minute % 60, 0, 0, java.time.ZoneId.of("Asia/Tokyo"))
            val inside = (minute + 1440 - from) % 1440 < length
            assertEquals(inside, schedule.includes(now.toLocalTime()))
            val next = schedule.nextChange(now)
            assertTrue(next > now && next <= now.plusDays(1))
            assertEquals(!inside, schedule.includes(next.toLocalTime()))
            val due = next.toInstant().toEpochMilli()
            assertEquals(!inside, schedule.startDue(next, due, null))
            assertFalse(schedule.startDue(next, due, schedule.windowDate(next).toString()))
            assertFalse(schedule.startDue(next.plusDays(1), due, null))
        }
    }

    @Test fun noCountdownToZeroDaysAndNoPublicHoldContent() {
        assertEquals("期限切れ", remainingHold(101, 101))
        assertEquals("残り1分未満", remainingHold(101, 100))
        assertEquals("残り23時間", remainingHold(DAY, 1))
        assertEquals("残り1日", remainingHold(DAY, 0))
        val state = CaptureState(access = true, counts = HistoryCounts(heldUntil = 200, held = 3))
        fun notice(surface: MarkSurface, now: Long = 100, data: CaptureState = state) =
            markNotice(surface, data, true, now)
        assertTrue(notice(MarkSurface.LOCK).startsWith("ロック中だけ"))
        assertTrue(notice(MarkSurface.LOCK, 200).startsWith("保留がない"))
        assertTrue(notice(MarkSurface.LOCK, data = state.copy(failed = true)).contains("保存"))
        assertTrue(notice(MarkSurface.LOCK, data = state.copy(access = false)).contains("アクセス"))
        assertTrue(markNotice(MarkSurface.LOCK, state, false, 100).contains("オフ"))
        for (surface in MarkSurface.entries - MarkSurface.LOCK) {
            assertFalse(notice(surface).startsWith("ロック中だけ"))
        }
    }

    @Test fun staleOrFutureWeatherIsUnknown() {
        val weather = Weather("clear", "25℃", 300)
        assertFalse(weather.valid(299))
        assertFalse(weather.showTime(300 + 30 * 60_000L - 1))
        assertTrue(weather.showTime(300 + 30 * 60_000L))
        assertTrue(weather.showTime(300 + 90 * 60_000L))
        assertFalse(weather.valid(301 + 90 * 60_000L))
    }
}
