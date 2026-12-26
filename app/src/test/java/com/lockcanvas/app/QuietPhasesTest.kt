package com.lockcanvas.app

import android.app.WallpaperManager
import com.lockcanvas.app.notifications.*
import com.lockcanvas.app.modes.*
import com.lockcanvas.app.ui.guide.QuietSchedule
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class QuietPhasesTest {
    private val night = QuietSchedule(LocalTime.of(22, 0), LocalTime.of(7, 0))

    @Test fun overnightIncludesOnlyStart() {
        assertTrue(night.overnight)
        assertTrue(night.includes(night.start))
        assertTrue(night.includes(LocalTime.MIDNIGHT))
        assertFalse(night.includes(night.end))
        assertFalse(night.includes(LocalTime.NOON))
    }

    @Test fun previewDistinguishesNextStartFromCurrentWindow() {
        assertTrue(night.preview(night.start).startsWith("この設定なら、今"))
        assertTrue(night.preview(night.end).contains("今日22:00"))
        assertTrue(QuietSchedule(night.end, night.start).preview(night.start).contains("明日07:00"))
        assertTrue(QuietSchedule(night.end, night.end).preview(LocalTime.NOON).contains("異なる時刻"))
    }

    @Test fun daytimeAndInvalid() {
        val day = QuietSchedule(night.end, night.start)
        assertTrue(day.includes(LocalTime.NOON))
        assertFalse(day.includes(day.end))
        assertFalse(QuietSchedule(day.start, day.start).valid)
    }

    @Test fun nextTransitionUsesLocalDate() {
        val today = ZonedDateTime.parse("2026-12-31T22:00:00+09:00[Asia/Tokyo]")
        assertEquals(today.plusHours(9), night.nextChange(today))
        assertEquals(today, night.nextChange(today.minusMinutes(1)))
    }

    @Test fun oldPreferencesCannotBeMistakenForEmptyOrAnOwnedReplacement() {
        fun inspect(id: String?, vararg candidates: String, pending: Boolean = false) =
            registration(true, id, pending, candidates.toList(), enabled = true, matches = true)
        assertEquals(Registration.MISSING, inspect(null))
        assertEquals(Registration.MULTIPLE, inspect(null, "a", "b"))
        assertEquals(Registration.LEGACY, inspect(null, "a"))
        assertEquals(Registration.OTHER_ID, inspect("old", "new"))
        assertEquals(Registration.PENDING, inspect("old", "old", pending = true))
        assertEquals(Registration.CHANGED, registration(true, "a", false, listOf("a"), true, false))
        assertEquals(Registration.DISABLED, registration(true, "a", false, listOf("a"), false, true))
        assertEquals(Registration.EMPTY, registration(false, null, false, emptyList(), false, false))
    }

    @Test fun migrationAndAmbiguityNeverStartAndReleaseDoesNotDependOnBooking() {
        for (registration in Registration.entries) {
            val expected = registration in setOf(Registration.LEGACY, Registration.ENABLED, Registration.PENDING)
            assertEquals(if (expected) Request.STOP else Request.NONE,
                decide(registration, ActivityState.ACTIVE, false, false, false, false))
            assertEquals(Request.NONE, decide(registration, ActivityState.INACTIVE, true, true, true, false))
            if (registration != Registration.ENABLED)
                assertEquals(Request.NONE, decide(registration, ActivityState.INACTIVE, true, true, true, true))
        }
    }

    @Test fun manualStopRebootOrUncertainStateNeedsConfirmation() {
        fun select(state: ActivityState, confirmed: Boolean, due: Boolean) =
            decide(Registration.ENABLED, state, true, confirmed, due, true)
        assertEquals(Request.NONE, select(ActivityState.INACTIVE, false, false))
        assertEquals(Request.NONE, select(ActivityState.UNKNOWN, false, true))
        assertEquals(Request.NONE, select(ActivityState.ACTIVE, true, true))
        assertEquals(Request.START, select(ActivityState.INACTIVE, true, false))
        assertEquals(Request.START, select(ActivityState.INACTIVE, false, true))
    }

    @Test fun delayedStartMustBelongToCurrentWindowAndCannotReplay() {
        val start = ZonedDateTime.parse("2026-12-31T22:00:00+09:00[Asia/Tokyo]")
        val due = start.toInstant().toEpochMilli()
        assertTrue(night.startDue(start.plusHours(6), due, null))
        assertFalse(night.startDue(start.plusHours(6), due, "2026-12-31"))
        assertFalse(night.startDue(start.plusHours(9), due, null))
        assertFalse(night.startDue(start.plusDays(1), due, null))
        assertFalse(night.startDue(start.minusMinutes(1), due, null))
    }

    @Test fun gapUsesFirstValidInstantAndOverlapDoesNotStartTwice() {
        val spring = ZonedDateTime.parse("2026-03-08T01:59:00-05:00[America/New_York]")
        val gap = QuietSchedule(LocalTime.of(2, 30), night.end)
        assertEquals(spring.plusMinutes(1), gap.nextChange(spring))
        assertTrue(gap.startDue(spring.plusMinutes(1), spring.plusMinutes(1).toInstant().toEpochMilli(), null))
        val autumn = ZonedDateTime.parse("2026-11-01T01:30:00-04:00[America/New_York]")
        val overlap = QuietSchedule(LocalTime.of(1, 30), night.end)
        assertEquals(night.end, overlap.nextChange(autumn).toLocalTime())
        assertFalse(overlap.startDue(autumn.plusHours(1), autumn.plusHours(1).toInstant().toEpochMilli(), null))
    }

    @Test fun lockOnlyNoPreviewAndStrictExpiry() {
        val lock = WallpaperManager.FLAG_LOCK
        assertTrue(LaterMark.visible(lock, true, false, 2, 1))
        assertFalse(LaterMark.visible(lock, true, false, 2, 2))
        assertFalse(LaterMark.visible(lock, false, false, 2, 1))
        assertFalse(LaterMark.visible(lock, true, true, 2, 1))
        for (flags in listOf(0, WallpaperManager.FLAG_SYSTEM, lock or WallpaperManager.FLAG_SYSTEM)) {
            assertFalse(LaterMark.visible(flags, true, false, 2, 1))
        }
    }

    @Test fun permissionFailureOrNoHoldHidesMark() {
        val row = HistoryRow(packageName = "a", label = "A", postedAt = 1, updatedAt = 1, createdAt = 1, normalExpiry = DAY)
        val state = CaptureState(access = true, rows = listOf(row.holdAt(2)))
        assertEquals(1 + 30 * DAY, LaterMark.deadline(state))
        assertEquals(0L, LaterMark.deadline(state.copy(access = false)))
        assertEquals(0L, LaterMark.deadline(state.copy(failed = true)))
        assertEquals(0L, LaterMark.deadline(state.copy(rows = listOf(row))))
    }
}
