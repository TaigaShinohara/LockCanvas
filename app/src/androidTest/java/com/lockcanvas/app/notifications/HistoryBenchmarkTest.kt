package com.lockcanvas.app.notifications

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.lockcanvas.app.ui.history.HistoryFilter
import org.junit.Assert.assertEquals
import org.junit.Test

/** DAO comparison only. No live notifications, UI frames or personal history. */
class HistoryBenchmarkTest {
    @Test fun compareReadPaths() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val repeats = InstrumentationRegistry.getArguments().getString("historyRepeats")
            ?.toIntOrNull()?.coerceIn(1, 100) ?: 30
        val now = 40 * DAY
        val sizes = if (InstrumentationRegistry.getArguments().getString("stress") == "yes")
            listOf(100, 5_000, 30_000, 50_000) else listOf(1_000, 10_000)
        for (size in sizes) HistoryDatabase(app, null).useForTest { db ->
            val dao = db.history()
            db.runInTransaction {
                repeat(size) { i ->
                    val at = now - 100_000 + i / 10
                    val allowed = i % 7 != 0
                    val row = HistoryRow(
                        packageName = "fixture${i % 3}", label = "模擬${i % 3}",
                        postedAt = at, updatedAt = at, createdAt = at, normalExpiry = at + 7 * DAY,
                        title = if (allowed) "配達 $i" else null, body = if (allowed) "ABC_%!" else null,
                        textAllowed = allowed, summary = i % 10 == 0, active = false, reason = 2,
                        matchId = "key$i", groupId = "g${i / 10}",
                    )
                    val id = dao.add(row)
                    if (i % 4 == 0) dao.update(row.copy(id = id).holdAt(at).copy(title = null))
                }
            }
            fun baseline(): List<HistoryRow> {
                val all = dao.rows().filter { it.expiresAt > now }
                val groups = all.filterNot { it.summary }.mapNotNull { it.groupId }.toSet()
                return all.filterNot { it.summary && !it.held && it.groupId in groups }
            }
            fun pages(query: String = "") = sequence {
                var cursor: HistoryRow? = null
                do {
                    val batch = dao.page(now, cursor, 128, query)
                    yieldAll(batch)
                    cursor = batch.lastOrNull()
                } while (batch.size == 128)
            }
            val all = baseline()
            assertEquals(size, dao.counts(now).values.sumOf { it.total })
            assertEquals(all.map { it.id }, pages().map { it.id }.toList())
            for (term in listOf("配達", "abc", "_%!", "模擬1", "該当なし", "配達 19", "模擬0", "ABC_%!", "配達%")) {
                val filter = HistoryFilter(query = term)
                val expected = all.filter { r -> r.label.contains(term, true) || r.textAllowed &&
                    listOfNotNull(r.title, r.body, r.heldTitle, r.heldBody).any { it.contains(term, true) } }
                assertEquals(expected.map { it.id }, pages(term).filter(filter::matches).map { it.id }.toList())
            }
            val missing = HistoryFilter(query = "該当なし")
            fun measure(name: String, block: () -> List<HistoryRow>) {
                var peak = 0L
                val samples = List(repeats) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    val result = block()
                    val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
                    peak = maxOf(peak, Debug.getPss())
                    assertEquals(if (name.endsWith("Search")) 0 else 50, result.size)
                    elapsed
                }.sorted()
                Log.i("HistoryBench", "n=$size runs=$repeats $name ms median=${samples[repeats / 2]} " +
                    "p95=${samples[(95 * repeats - 1) / 100]} max=${samples.last()} sampledPssKiB=$peak")
            }
            measure("legacyFirst") { baseline().take(50) }
            measure("pagedFirst") { dao.page(now) }
            measure("legacySearch") { baseline().filter(missing::matches).take(50) }
            measure("pagedSearch") { pages(missing.query).filter(missing::matches).take(50).toList() }
        }
    }
}
