package com.lockcanvas.app.ui.history

import com.lockcanvas.app.notifications.DAY
import com.lockcanvas.app.notifications.HistoryCounts
import com.lockcanvas.app.notifications.HistoryGap
import com.lockcanvas.app.notifications.GapReason
import com.lockcanvas.app.notifications.HistoryRow
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class HistoryFilterTest {
    private val date = LocalDate.of(2026, 12, 26)
    private val midnight = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val now = midnight + 1_000
    private val row = HistoryRow(
        id = 1, packageName = "sample", label = "模擬配送",
        postedAt = midnight, updatedAt = midnight, createdAt = midnight,
        normalExpiry = midnight + DAY * 7,
    )

    @Test fun onlyEmptyUnheldSummariesAreCompact() {
        val summary = row.copy(summary = true, textAllowed = true)
        assertFalse(row.compactSummary())
        assertTrue(summary.compactSummary())
        assertTrue(summary.copy(textAllowed = false).compactSummary())
        assertFalse(summary.copy(title = "配送").compactSummary())
        assertFalse(summary.copy(body = "配送中").compactSummary())
        assertFalse(summary.copy(heldAt = now).compactSummary())
    }

    @Test fun todayStartsAtLocalMidnightAndRemovalRequiresObservation() {
        val yesterday = row.copy(id = 2, updatedAt = midnight - 1)
        val removed = row.copy(id = 3, active = false, reason = 2)
        val uncertain = row.copy(id = 4, active = false, unknown = true)
        val absent = row.copy(id = 5, active = false)
        val rows = listOf(row, yesterday, removed, uncertain, absent)
        assertEquals(rows - yesterday, HistoryFilter(day = date).scope(rows, now, 1))
        assertEquals(listOf(removed), HistoryFilter(removed = true).scope(rows, now, 7))
        assertEquals(listOf(yesterday), HistoryFilter(day = date.minusDays(1)).scope(rows, now, 7))
    }

    @Test fun laterIncludesOlderRecordsUntilExactExpiry() {
        val old = row.copy(updatedAt = now - DAY * 8, createdAt = now - DAY * 8, heldAt = now - DAY * 7)
        val rows = listOf(row, old)
        assertEquals(listOf(row), HistoryFilter().scope(rows, now, 7))
        assertEquals(listOf(old), HistoryFilter(later = true).scope(rows, now, 1))
        assertTrue(HistoryFilter(later = true).scope(rows, old.expiresAt, 7).isEmpty())
    }

    @Test fun searchRespectsPermissionAndIncludesHeldTextButNotIdentifiers() {
        val edited = row.copy(body = "配達完了", heldAt = now, heldTitle = "配達予定")
        assertTrue(HistoryFilter(query = "配送").matches(edited))
        assertFalse(HistoryFilter(query = "sample").matches(edited))
        for (word in listOf("完了", "予定")) {
            assertFalse(HistoryFilter(query = word).matches(edited))
            assertTrue(HistoryFilter(query = word).matches(edited.copy(textAllowed = true)))
        }
    }

    @Test fun shorterRetentionAndTextRevocationHaveSeparateCounts() {
        val counts = mapOf(
            "sample" to HistoryCounts(total = 2, held = 1, text = 2, shortens = 1, shortensText = 1, heldText = 1),
            "other" to HistoryCounts(total = 32, summaries = 3, held = 2),
        )
        val warning = changes(counts, mapOf("sample" to false), 1)
        assertTrue(warning.contains("対象解除で全32件（個別29、まとめ3。うち保留2）"))
        assertTrue(warning.contains("期間短縮で全1件（個別1、まとめ0。うち保留0）"))
        assertTrue(warning.contains("残る1件（うち保留1）のタイトルと本文"))
        assertEquals("", changes(counts, mapOf("sample" to true, "other" to true), 7))
    }

    @Test fun oldWordsOnlyAppearWhileHeldWithPermission() {
        val edited = row.copy(textAllowed = true, body = "完了", heldAt = now, heldTitle = "配達予定 A+b")
        assertEquals("保留時の本文に一致", edited.matchSource("a+B"))
        assertEquals("配達予定 A+b", edited.excerpt("予定"))
        assertNull(edited.copy(heldAt = null).matchSource("予定"))
        assertNull(edited.copy(textAllowed = false).matchSource("予定"))
        assertFalse(edited.copy(textAllowed = false).excerpt("予定").contains("予定"))
    }

    @Test fun separateUncertainAndSenderRemovalAndAllowIndependentHeldFilter() {
        val sender = row.copy(id = 2, active = false, reason = 8, heldAt = now)
        val absent = row.copy(id = 3, active = false)
        val unknown = row.copy(id = 4, unknown = true)
        val rows = listOf(row, sender, absent, unknown)
        val removed = HistoryFilter(removed = true)
        assertEquals(listOf(sender), removed.copy(later = true).scope(rows, now, 1))
        assertEquals(listOf(absent, unknown), removed.copy(uncertain = true).scope(rows, now, 1))
    }

    @Test fun gapBoundariesUseLocalDatesAndDoNotInferClockDiscontinuities() {
        val stopped = HistoryGap(fromAt = midnight - 1, untilAt = midnight, reason = GapReason.MANUAL)
        val today = HistoryFilter(day = date)
        assertFalse(today.intersects(stopped, now, 7))
        assertTrue(today.intersects(stopped.copy(untilAt = midnight + 1), now, 7))
        assertTrue(today.intersects(stopped.copy(reason = GapReason.CLOCK), now, 7))
        assertTrue(stopped.description().contains("手動停止"))
        assertTrue(stopped.copy(reason = GapReason.ACCESS).description().contains("抜けの可能性"))
    }
}
