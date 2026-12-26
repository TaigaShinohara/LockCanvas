package com.lockcanvas.app.notifications

import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lockcanvas.app.BuildConfig
import com.lockcanvas.app.ui.history.HistoryScreen
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Only use the disposable, permission-free uiTest instance and synthetic metadata. */
class HistoryTrendsFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun show(label: String, part: Boolean = false): SemanticsNodeInteraction {
        val matcher = hasText(label, substring = part)
        ui.waitUntil(10_000) {
            try {
                ui.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
                true
            } catch (_: AssertionError) { false }
        }
        return ui.onNode(matcher).assertIsDisplayed()
    }

    @Test fun fromAggregateToObservedRemovalThenBackAndDirectlyToAnOldHold() {
        assumeTrue(BuildConfig.BUILD_TYPE == "uiTest" && ui.activity.packageName == "com.lockcanvas.app.uitest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        val store = CaptureStore.get(ui.activity)
        val prior = store.state.value.revision
        store.refresh()
        ui.waitUntil(15_000) { store.state.value.revision > prior }
        val pkg = "com.lockcanvas.fixture"
        val state = store.state.value
        assumeTrue(!state.access && !state.recording && !state.failed)
        HistoryDatabase(ui.activity).useForTest { db ->
            val dao = db.history()
            val initial = dao.sources()
            check(initial.all { it.packageName.startsWith(pkg) } && dao.rows().isEmpty())
            try {
                val now = System.currentTimeMillis()
                fun sample(at: Long) = HistoryRow(
                    packageName = pkg, label = "模擬配送", postedAt = at, updatedAt = at,
                    createdAt = at, normalExpiry = at + DAY, active = false, reason = 8,
                )
                db.runInTransaction {
                    dao.clearSources()
                    dao.addSources(listOf(Source(pkg, false)))
                    dao.add(sample(now))
                    dao.add(sample(now).copy(summary = true))
                    dao.add(sample(now - 8 * DAY).holdAt(now - 8 * DAY))
                }
                ui.setContent { MaterialTheme { HistoryScreen(onBack = {}, openTrends = true) } }
                ui.waitUntil(15_000) { store.state.value.counts.total == 3 }
                ui.runOnIdle { assertTrue(ui.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) }
                show("端末の通知設定を開く")
                show("　1件", true).performClick()
                show("このアプリの記録を見る（1件）").performClick()
                show("初回記録日", true)
                show("本文は保存していません").performClick()
                ui.waitUntil(10_000) { ui.onAllNodesWithText("通知の詳細").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithContentDescription("戻る").performClick()
                ui.onNodeWithContentDescription("戻る").performClick()
                show("このアプリの記録を見る（1件）").performClick()
                show("あとでを見る").performClick()
                show("本文は保存していません").performClick()
                ui.waitUntil(10_000) { ui.onAllNodesWithText("ToDoを手入力").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText("ToDoを手入力").performScrollTo().performClick()
                ui.onNode(hasSetTextAction()).performTextInput("手入力のまま")
                repeat(8) { index ->
                    val oldVersion = store.state.value.contents
                    dao.add(sample(now - 600 - index))
                    store.refresh()
                    ui.waitUntil(10_000) {
                        val current = store.state.value
                        current.contents > oldVersion && current.counts.total == 4 + index
                    }
                    ui.onNodeWithText("通知の詳細").assertExists()
                    ui.onNode(hasSetTextAction()).assertTextContains("手入力のまま")
                }
                ui.onNodeWithText("キャンセル").performClick()
                ui.onNodeWithText("期限切れの記録を消す", substring = true).performScrollTo().performClick()
                ui.onNodeWithText("キャンセル").performClick()
                check(store.state.value.counts.held == 1)
                ui.onNodeWithText("期限切れの記録を消す", substring = true).performScrollTo().performClick()
                ui.onNodeWithText("消去して続ける").performClick()
                ui.waitUntil(10_000) { store.state.value.counts.held == 0 }
            } finally {
                db.runInTransaction {
                    dao.clear(pkg)
                    dao.clearSources()
                    dao.addSources(initial)
                }
                store.refresh()
                ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
            }
        }
    }
}
