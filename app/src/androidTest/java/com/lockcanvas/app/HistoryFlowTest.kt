package com.lockcanvas.app

import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.lockcanvas.app.notifications.CaptureStore
import com.lockcanvas.app.quick.TodoRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Dedicated emulator only. Install the delivery fixture with notifications allowed,
 * then grant listener access to the isolated uiTest package before running this test. */
class HistoryFlowTest {
    @get:Rule val ui = createAndroidComposeRule<HistoryActivity>()
    private val fixture = "com.lockcanvas.fixture"
    private val store get() = CaptureStore.get(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun send(kind: String, id: Int) {
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation
        val fd = shell.executeShellCommand(
            "am broadcast --include-stopped-packages -n $fixture/com.lockcanvas.fixture.Sender " +
                "--es kind $kind --ei id $id --ez quiet true"
        )
        ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use {
            check(it.readText().contains("Broadcast completed"))
        }
    }

    private fun show(text: String, partial: Boolean = false): SemanticsNodeInteraction {
        val matcher = hasText(text, substring = partial)
        ui.waitUntil(15_000) {
            try {
                ui.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
                true
            } catch (_: AssertionError) { false }
        }
        return ui.onNode(matcher)
    }

    private fun detail(text: String): SemanticsNodeInteraction {
        ui.waitUntil(10_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithText(text).performScrollTo()
    }

    @Test fun findRemovedDeliveryByItsHeldTitleThenDeleteIt() {
        assumeTrue(BuildConfig.BUILD_TYPE == "uiTest" && ui.activity.packageName == "com.lockcanvas.app.uitest")
        assumeTrue(Build.HARDWARE in setOf("ranchu", "goldfish") || Build.MODEL.contains("sdk_gphone"))
        ui.waitUntil(15_000) { fixture in store.state.value.candidates }
        assumeTrue("Enable listener access on the isolated emulator", store.state.value.access)
        ui.waitUntil(20_000) { store.state.value.connected }
        val initial = store.state.value
        check(!initial.recording && initial.counts.total == 0 && initial.targets.keys.all { it == fixture }) {
            "Use an isolated test instance without existing records or unrelated targets"
        }
        ui.runOnIdle {
            assertTrue(ui.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        // Android 15 masked the six-digit sample as sensitive content.
        // This scenario needs an ordinary delivery notification with a readable title.
        val id = 824
        try {
            ui.onNodeWithText("記録の設定").performClick()
            ui.onNodeWithText("今はしない").assertIsDisplayed().performClick()
            assertTrue(!store.state.value.recording)
            ui.onNodeWithText("記録の設定").performClick()
            ui.onNodeWithText("保存する情報と消し方").performClick()
            show("説明を閉じる").performClick()
            show("同意して記録対象の選択へ").performClick()
            if (fixture !in initial.targets) show("模擬配送").performClick()
            if (initial.targets[fixture] != true) show("タイトルと本文も保存").performClick()
            assertTrue(store.state.value.rows.isEmpty())
            ui.onNodeWithText("記録を始める").assertIsEnabled().performClick()
            ui.waitUntil(10_000) { store.state.value.recording }
            assertEquals(mapOf(fixture to true), store.state.value.targets)

            store.stop()
            ui.waitUntil(10_000) { !store.state.value.recording }
            send("delivery", 729)
            store.start(mapOf(fixture to true), initial.days)
            ui.waitUntil(10_000) { store.state.value.recording && store.state.value.sessionAt != null }
            send("delivery", 730)
            ui.waitUntil(10_000) { store.state.value.counts.total == 1 }
            val resumed = store.state.value
            assertTrue(resumed.gaps.any {
                it.reason == com.lockcanvas.app.notifications.GapReason.MANUAL && it.untilAt == resumed.sessionAt
            })
            send("remove", 729)
            send("remove", 730)
            ui.waitUntil(10_000) { store.state.value.rows.singleOrNull()?.reason != null }
            store.deleteAll()
            ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
            send("delivery", id)
            ui.waitUntil(10_000) { store.state.value.rows.singleOrNull()?.title == "本日配達予定" }
            assertEquals("quiet-delivery", runBlocking { store.channel(store.state.value.rows.single().id) })
            show("あとで（", partial = true).performClick()
            ui.waitUntil(10_000) { store.state.value.rows.singleOrNull()?.heldTitle == "本日配達予定" }
            send("update", id)
            ui.waitUntil(10_000) { store.state.value.rows.singleOrNull()?.title == "配達完了" }
            show("配達完了").performClick()
            detail("この通知の種類を設定").assertIsDisplayed()
            send("remove", id)
            ui.waitUntil(10_000) { store.state.value.rows.singleOrNull()?.reason != null }

            assertEquals(null, runBlocking { store.channel(store.state.value.rows.single().id) })
            detail("この通知の種類を設定").performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText("中止").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("中止").performClick()
            ui.onNodeWithContentDescription("戻る").performClick()
            show("あとで").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("該当なし")
            show("この条件の記録はありません").assertIsDisplayed()
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasSetTextAction())
            ui.onNode(hasSetTextAction()).performTextReplacement("予定")
            show("保留時の本文に一致").performClick()
            detail("このアプリの通知設定").assertIsDisplayed()
            detail("本日配達予定").assertIsDisplayed()
            ui.onNodeWithText("配達完了").performScrollTo().assertIsDisplayed()
            val todos = TodoRepository.getInstance(ui.activity)
            val before = runBlocking { todos.current() }
            ui.onNodeWithText("ToDoを手入力").performScrollTo().performClick()
            ui.onNode(hasSetTextAction()).assertTextContains("").performTextInput("荷物を受け取る")
            ui.onNodeWithText("ToDoに追加").performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText("ToDoに追加しました", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val created = runBlocking { todos.current() }.single { it !in before }
            assertEquals("荷物を受け取る", created.title)
            assertTrue(store.state.value.rows.single().held)
            runBlocking { todos.remove(created.id) }
            ui.onNodeWithText("この記録を消去").performScrollTo().performClick()
            ui.onNodeWithText("キャンセル").performClick()
            assertTrue(store.state.value.rows.single().held)
            ui.onNodeWithText("この記録を消去").performScrollTo().performClick()
            ui.onNodeWithText("消去して続ける").performClick()
            ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
            show("端末の通知履歴を開く").assertIsDisplayed()
        } finally {
            send("remove", id)
            send("remove", 729)
            send("remove", 730)
            store.stop()
            ui.waitUntil(10_000) { !store.state.value.recording }
            // The isolated store was empty before this test. A system-redacted
            // notification may not contain the fixture body.
            if (store.state.value.counts.total != 0) {
                store.deleteApp(fixture)
                ui.waitUntil(10_000) { store.state.value.counts.total == 0 }
            }
            store.configure(initial.targets, initial.days)
            ui.waitUntil(10_000) { store.state.value.targets == initial.targets }
        }
    }
}
