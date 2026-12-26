package com.lockcanvas.app.ui.history

import com.lockcanvas.app.notifications.DAY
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
        val old = row.copy(createdAt = now - DAY * 2, textAllowed = true)
        val held = old.copy(id = 2, heldAt = now)
        val warning = changes(listOf(old, held), mapOf("sample" to false), 1, now)
        assertTrue(warning.contains("記録1件（うち「あとで」0件）"))
        assertTrue(warning.contains("1件（うち「あとで」1件）のタイトルと本文"))
        assertEquals("", changes(listOf(old, held), mapOf("sample" to true), 7, now))
    }
}
