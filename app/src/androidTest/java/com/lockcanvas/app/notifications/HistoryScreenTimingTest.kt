package com.lockcanvas.app.notifications

import android.os.*
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lockcanvas.app.BuildConfig
import com.lockcanvas.app.HistoryActivity
import com.lockcanvas.app.ui.history.HistoryDrawTiming
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Warm, unlocked Activity. Measures input through displayed Compose semantics, including test overhead. */
class HistoryScreenTimingTest {
    @get:Rule val ui = createAndroidComposeRule<HistoryActivity>()

    @Test fun measureOnDisposableEmulator() {
        assumeTrue(BuildConfig.BUILD_TYPE == "uiTest" && ui.activity.packageName == "com.lockcanvas.app.uitest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val store = CaptureStore.get(ui.activity)
        ui.waitUntil(15_000) { store.state.value.revision > 0 }
        val fixture = "com.lockcanvas.fixture"
        check(!store.state.value.access && !store.state.value.recording)
        HistoryDatabase(ui.activity).useForTest { db ->
            val dao = db.history()
            val original = dao.sources()
            check(original.all { it.packageName.startsWith(fixture) } && dao.rows().isEmpty())
            try {
                for (size in listOf(1_000, 10_000)) {
                    val now = System.currentTimeMillis()
                    db.runInTransaction {
                        dao.clearSources()
                        dao.addSources(listOf(Source(fixture, true)))
                        repeat(size) { i ->
                            val at = now - size + i / 10
                            val row = HistoryRow(
                                packageName = fixture, label = "模擬配送",
                                postedAt = at, updatedAt = at, createdAt = at, normalExpiry = at + 7 * DAY,
                                title = "候補$i", textAllowed = true, active = false, reason = 2,
                                summary = i % 10 == 0, groupId = "g${i / 10}", matchId = "fixture$i",
                            )
                            dao.add(if (i % 4 == 0) row.holdAt(at) else row)
                        }
                    }
                    store.refresh()
                    ui.waitUntil(20_000) { store.state.value.counts.total == size }
                    val first = "候補${size - 1}"
                    val none = "この条件の記録はありません"
                    fun waitFor(label: String) {
                        ui.waitUntil(15_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
                        ui.onNodeWithText(label).assertIsDisplayed()
                    }
                    waitFor(first)
                    // At the test font scale at least two separate candidates must be readable.
                    ui.onNodeWithText("候補${size - 2}").assertIsDisplayed()
                    val frames = AtomicInteger()
                    val slow = AtomicInteger()
                    val dropped = AtomicInteger()
                    val observer = Window.OnFrameMetricsAvailableListener { _, metrics, missed ->
                        frames.incrementAndGet()
                        dropped.addAndGet(missed)
                        if (metrics.getMetric(FrameMetrics.TOTAL_DURATION) > 16_666_667L) slow.incrementAndGet()
                    }
                    val search = mutableListOf<Long>()
                    val initial = mutableListOf<Long>()
                    val inputToEmpty = mutableListOf<Long>()
                    val inputToRows = mutableListOf<Long>()
                    var peak = 0L
                    ui.runOnIdle { ui.activity.window.addOnFrameMetricsAvailableListener(observer, Handler(Looper.getMainLooper())) }
                    try {
                        repeat(30) {
                            fun time(query: String, label: String): Long {
                                var input = 0L
                                var drawn = 0L
                                ui.runOnIdle {
                                    HistoryDrawTiming.input = { input = SystemClock.elapsedRealtimeNanos() }
                                    HistoryDrawTiming.draw = { empty ->
                                        if (input != 0L && drawn == 0L && empty == (label == none)) {
                                            drawn = SystemClock.elapsedRealtimeNanos()
                                        }
                                    }
                                }
                                val start = SystemClock.elapsedRealtimeNanos()
                                ui.onNode(hasSetTextAction()).performTextReplacement(query)
                                // Wait for draw without traversing Semantics mid-layout. Repeated
                                // fetches on the test thread race SnapshotStateObserver under load.
                                ui.waitUntil(30_000) { ui.runOnUiThread { drawn >= input && input > 0 } }
                                ui.onNodeWithText(label).assertIsDisplayed()
                                val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
                                (if (label == none) inputToEmpty else inputToRows).add((drawn - input) / 1_000_000)
                                return elapsed
                            }
                            search.add(time("該当なし", none))
                            initial.add(time("", first))
                            peak = maxOf(peak, Debug.getPss())
                        }
                    } finally {
                        ui.runOnUiThread {
                            HistoryDrawTiming.input = null
                            HistoryDrawTiming.draw = null
                            ui.activity.window.removeOnFrameMetricsAvailableListener(observer)
                        }
                    }
                    fun stats(times: List<Long>) = times.sorted().let { "${(it[14]+it[15])/2}/${it[28]}/${it.last()}" }
                    Log.i("HistoryBench", "UI n=$size runs=30 first=${stats(initial)} search=${stats(search)} " +
                        "drawFirst=${stats(inputToRows)} drawSearch=${stats(inputToEmpty)} " +
                        "slow=$slow frames=$frames dropped=$dropped sampledPssKiB=$peak")
                    db.runInTransaction { dao.clear(fixture) }
                    store.refresh()
                    ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
                }
            } finally {
                db.runInTransaction {
                    dao.clear(fixture)
                    dao.clearSources()
                    dao.addSources(original)
                }
                store.refresh()
            }
        }
    }
}
