package com.lockcanvas.app.notifications

import android.os.CancellationSignal
import android.os.OperationCanceledException
import com.lockcanvas.app.ui.history.HistoryFilter
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryTrendsTest {
    private val zone = ZoneId.of("Asia/Tokyo")
    private val today = LocalDate.of(2026, 12, 27)
    private val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val now = midnight + DAY / 2
    private fun row(at: Long, pkg: String = "delivery", days: Int = 7) = HistoryRow(
        packageName = pkg, label = "模擬配送", postedAt = at, createdAt = at, updatedAt = at,
        normalExpiry = at + days * DAY, matchId = "$pkg-$at", active = false,
    )

    @Test fun initialDayDiffersFromUpdateAndEveryCountOpensExactlyTheSameIndividuals() {
        HistoryDatabase(RuntimeEnvironment.getApplication(), null).use { db ->
            val dao = db.history()
            val yesterday = row(midnight - 1).copy(active = true)
            val original = dao.add(yesterday)
            val update = Change(yesterday.matchId, yesterday.packageName, now)
            dao.update(requireNotNull(update.apply(dao.row(original), yesterday.label, now, 7)))
            dao.update(requireNotNull(update.copy(reason = 8).apply(dao.row(original), yesterday.label, now, 7)))
            val repost = dao.add(requireNotNull(update.apply(null, yesterday.label, now, 7)))
            val edge = dao.add(row(midnight + DAY / 4).copy(reason = 8))
            val overnight = dao.add(row(midnight))
            dao.add(row(now - 2 * DAY, days = 1).holdAt(now - 2 * DAY))
            dao.add(row(midnight).copy(summary = true))
            dao.add(row(midnight).copy(summary = true).holdAt(midnight))
            dao.add(row(now + 1))
            dao.add(row(midnight, "other"))
            dao.add(row(midnight - 6 * DAY, "chat"))
            dao.add(row(midnight - 6 * DAY - 1, "chat"))
            val window = TrendPeriod.TODAY.window(today, zone)
            val senders = dao.trends(window, now)
            assertEquals(listOf("delivery", "other"), senders.map { it.packageName })
            assertEquals(listOf(1, 1, 1, 0), senders.first().counts.values.toList())
            val scope = HistoryFilter(app = "delivery", trend = TrendSelection(window))
            assertEquals(listOf(repost, edge, overnight), dao.page(now, criteria = scope.criteria(now, 7)).map { it.id })
            assertEquals(1, dao.trends(TrendPeriod.YESTERDAY.window(today, zone), now).single().total)
            assertEquals(6, dao.trends(TrendPeriod.WEEK.window(today, zone), now).sumOf { it.total })
            for (period in TrendPeriod.entries) {
                val selected = period.window(today, zone)
                dao.trends(selected, now).forEach { sender ->
                    sender.counts.forEach { (band, count) ->
                        val filter = HistoryFilter(app = sender.packageName, trend = TrendSelection(selected, band))
                        val rows = dao.page(now, criteria = filter.criteria(now, 7))
                        assertEquals(count, rows.size)
                        assertEquals(filter.scope(dao.rows(), now, 7), rows)
                        assertTrue(rows.none { it.textAllowed || it.summary })
                    }
                }
            }
        }
    }

    @Test fun oneDayRetentionAndThirtyDayHoldUseDistinctInclusiveDeadlines() {
        HistoryDatabase(RuntimeEnvironment.getApplication(), null).use { db ->
            val dao = db.history()
            val held = row(now - DAY, days = 1).holdAt(now - DAY)
            dao.add(held)
            val window = TrendPeriod.WEEK.window(today, zone)
            assertEquals(now, dao.counts(now - 1).values.single().nextHeldNormalExpiry)
            assertEquals(1, dao.trends(window, now - 1).single().total)
            assertTrue(dao.trends(window, now).isEmpty())
            assertNull(dao.counts(now).values.single().nextHeldNormalExpiry)
            for (day in listOf(8, 29, 30)) {
                val at = held.createdAt + day * DAY
                val filter = HistoryFilter(app = held.packageName, query = "配", trend = TrendSelection(window))
                val later = filter.switchLater()
                assertNull(later.trend)
                assertEquals("配", later.query)
                assertEquals(held.packageName, later.app)
                assertEquals(if (day == 30) 0 else 1, dao.page(at, query = later.query,
                    criteria = later.criteria(at, 1)).size)
            }
        }
    }

    @Test fun localClockBoundariesStayContiguousDuringSpringAndAutumnTransitions() {
        val ny = ZoneId.of("America/New_York")
        for ((date, hours) in listOf(LocalDate.of(2026, 3, 8) to 23, LocalDate.of(2026, 11, 1) to 25)) {
            val window = TrendPeriod.TODAY.window(date, ny)
            assertEquals(hours * 3_600_000L, window.span.end - window.span.start)
            val bands = window.bands.values.flatten()
            assertEquals(window.span.start, bands.first().start)
            assertEquals(window.span.end, bands.last().end)
            bands.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
            val gap = HistoryGap(fromAt = bands.first().start, untilAt = bands.first().end)
            assertTrue(HistoryFilter(trend = TrendSelection(window, TimeBand.NIGHT)).intersects(gap, now, 7))
            assertFalse(HistoryFilter(trend = TrendSelection(window, TimeBand.MORNING)).intersects(gap, now, 7))
        }
    }

    @Test fun boundSearchRespectsDatesHeldAndUncertainWithoutMixingSenders() {
        HistoryDatabase(RuntimeEnvironment.getApplication(), null).use { db ->
            val dao = db.history()
            val held = row(midnight).copy(textAllowed = true, body = "確定_100%").holdAt(midnight).copy(body = "新着")
            val id = dao.add(held)
            dao.add(held.copy(packageName = "chat"))
            dao.add(held.copy(reason = 8))
            dao.add(held.copy(updatedAt = midnight - 1))
            dao.add(row(midnight))
            for (query in listOf(" 確定_100% ", "100%", "模擬", "新着", "_")) {
                val filter = HistoryFilter(later = true, query = query, removed = true, uncertain = true, app = "delivery")
                val criteria = filter.criteria(now, 7).copy(updated = TimeSpan(midnight, now))
                assertEquals(listOf(id), dao.page(now, query = query, criteria = criteria).filter(filter::matches).map { it.id })
            }
            val canceled = CancellationSignal().apply { cancel() }
            assertThrows(OperationCanceledException::class.java) { dao.page(now, signal = canceled) }
            assertEquals(5, dao.counts(now).values.sumOf { it.total })
        }
    }
}
