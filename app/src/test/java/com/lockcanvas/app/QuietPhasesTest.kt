package com.lockcanvas.app

import android.app.WallpaperManager
import com.lockcanvas.app.notifications.*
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
