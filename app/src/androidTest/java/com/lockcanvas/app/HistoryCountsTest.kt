package com.lockcanvas.app

import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.lockcanvas.app.notifications.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Only for a disposable emulator with the three isolated fixture apps installed. */
class HistoryCountsTest {
    @get:Rule val ui = createAndroidComposeRule<HistoryActivity>()

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    @Test fun reconcileEveryFixtureKey() {
        assumeTrue(BuildConfig.BUILD_TYPE == "uiTest" && ui.activity.packageName == "com.lockcanvas.app.uitest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val store = CaptureStore.get(ui.activity)
        val delivery = "com.lockcanvas.fixture"
        val apps = listOf(delivery, "$delivery.chat", "$delivery.shop")
        val requests = apps.flatMap { pkg -> (601..610).map { pkg to it } }
        fun send(pair: Pair<String, Int>, kind: String) {
            val (pkg, id) = pair
            val output = shell("am broadcast --include-stopped-packages -n $pkg/$delivery.Sender " +
                "--es kind $kind --ei id $id --ez quiet true")
            check("Broadcast completed" in output)
        }
        fun listed() = shell("cmd notification list").lineSequence().map { it.trim() }
            .filter { it.split('|').getOrNull(1) in apps }.toList()
        ui.waitUntil(20_000) { store.state.value.connected }
        val initial = store.state.value
        check(!initial.recording && initial.counts.total == 0 && initial.targets.keys.all { it in apps })
        check(listed().isEmpty())
        try {
            store.start(apps.associateWith { false }, initial.days)
            ui.waitUntil(10_000) { store.state.value.recording }
            val preview = store.state.value.revision
            requests.forEach { send(it, "delivery") }
            // Returning from a broadcast does not mean Android has posted the notification yet.
            ui.waitUntil(15_000) {
                listed().map { it.split('|').let { parts -> parts[1] to parts[2].toInt() } }
                    .containsAll(requests)
            }
            // System-generated summaries can be posted later than all their children.
            var keys = listed()
            val initialSize = keys.size
            var stableFrom = android.os.SystemClock.elapsedRealtime()
            ui.waitUntil(15_000) {
                android.os.SystemClock.sleep(150)
                val current = listed()
                val now = android.os.SystemClock.elapsedRealtime()
                if (current.toSet() != keys.toSet() || store.state.value.counts.total != current.size) {
                    stableFrom = now
                    keys = current
                }
                now - stableFrom >= 2_000
            }
            val byId = keys.associateBy { it.split('|').let { parts -> parts[1] to parts[2].toInt() } }
            assertTrue("Missing fixture IDs: ${requests - byId.keys}", byId.keys.containsAll(requests))
            ui.waitUntil(20_000) { store.state.value.counts.total >= keys.size }
            val changed = delivery to 607
            val before = store.state.value.rows.first { it.packageName == delivery && !it.summary }.updatedAt
            send(changed, "update")
            ui.waitUntil(10_000) { store.state.value.rows.any { it.packageName == delivery && !it.summary && it.updatedAt > before } }
            send(changed, "remove")
            ui.waitUntil(15_000) { store.state.value.rows.any { it.reason != null } }
            store.deleteAll(preview)
            ui.waitUntil(10_000) { store.state.value.stale }
            val active = listed().toSet()
            val state = store.state.value
            HistoryDatabase(ui.activity).useForTest { db ->
                val dao = db.history()
                val salt = requireNotNull(dao.consent()).salt
                val rows = dao.rows()
                val visible = state.rows.map { it.id }.toSet()
                assertEquals(keys.size, rows.size)
                assertEquals(rows.size, state.counts.total)
                for ((pair, key) in byId) {
                    val row = rows.single { it.matchId == fingerprint(salt, key) }
                    assertEquals(pair !in requests, row.summary)
                    assertEquals(key in active, row.active)
                    assertEquals(pair == changed, row.reason != null)
                    if (pair == changed) assertTrue(row.updatedAt > row.postedAt)
                    val hidden = row.summary && rows.any { !it.summary && it.groupId != null && it.groupId == row.groupId }
                    assertEquals(!hidden, row.id in visible)
                    assertFalse(row.textAllowed)
                }
                Log.i("HistoryCounts", "requests=30 firstSample=$initialSize before=${keys.size} active=${active.size} " +
                    "rows=${rows.size} summaries=${state.counts.summaries} visible=${visible.size} updated=1 ended=1")
            }
        } finally {
            store.stop()
            ui.waitUntil(10_000) { !store.state.value.recording }
            requests.forEach { send(it, "remove") }
            if (store.state.value.counts.total != 0) {
                store.deleteAll()
                ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
            }
            store.configure(initial.targets, initial.days)
            ui.waitUntil(10_000) { store.state.value.targets == initial.targets }
        }
    }
}
