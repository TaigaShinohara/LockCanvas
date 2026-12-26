package com.lockcanvas.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lockcanvas.app.model.PresetDesigns
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class WallpaperPreviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before
    fun openWallpaperTab() {
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("壁紙").performClick()
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙を新しく作る").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun fullScreenKeepsMockClockAndNotificationsWhenClosed() {
        val preset = PresetDesigns.defaultDesign()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(preset.name))
        ui.onNodeWithText(preset.name).performClick()
        ui.onNodeWithText("時計 大").performScrollTo().performClick()
        ui.onNodeWithText("多数").performScrollTo().performClick()
        val description = "大きい時計、架空の通知4件"
        val thumbnail = ui.onNodeWithContentDescription(description, substring = true)
            .fetchSemanticsNode().boundsInRoot.width
        ui.onNodeWithText("全画面").performClick()
        val full = ui.onNodeWithContentDescription(description, substring = true)
            .fetchSemanticsNode().boundsInRoot.width
        check(full > thumbnail)
        ui.onNodeWithText("拡大＋").performClick()
        ui.onNodeWithText("全体").performClick()
        ui.onNodeWithText("閉じる").performClick()
        ui.onNodeWithText("時計 大").assertIsSelected()
        ui.onNodeWithText("多数").assertIsSelected()
        ui.onNodeWithContentDescription("一覧に戻る").performClick()
    }

    @Test fun clockAndNotificationExamplesAreIndependentAndNeverApplied() {
        val preset = PresetDesigns.defaultDesign()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(preset.name))
        ui.onNodeWithText(preset.name).performClick()
        for ((clock, description) in listOf("時計 大" to "大きい", "時計 小" to "小さい")) {
            ui.onNodeWithText(clock).performScrollTo().performClick().assertIsSelected()
            for ((notifications, count) in listOf("多数" to 4, "通知なし" to 0, "1件" to 1)) {
                ui.onNodeWithText(notifications).performScrollTo().performClick().assertIsSelected()
                ui.onNodeWithContentDescription("${description}時計、架空の通知${count}件", substring = true)
                    .assertIsDisplayed()
            }
        }
        ui.onNodeWithText("ホーム").performScrollTo().performClick()
        ui.onNodeWithText("多数").assertDoesNotExist()
        ui.onNodeWithContentDescription("ホーム画面の例").assertIsDisplayed()
        ui.onNodeWithContentDescription("一覧に戻る").performClick()
    }

    // Capture the composed display after a frame has been presented. Compose's
    // captureToImage has a fixed PixelCopy deadline on a busy emulator.
    private fun saveScreen(file: File) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ui.waitForIdle()
        check(ui.activity.hasWindowFocus()) { "Editor lost focus before capturing ${file.name}" }
        repeat(3) {
            android.os.SystemClock.sleep(250)
            val bitmap = automation.takeScreenshot() ?: return@repeat
            try {
                check(ui.activity.hasWindowFocus())
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                return
            } finally {
                bitmap.recycle()
            }
        }
        error("No screenshot returned for ${file.name}")
    }

    @Test fun longCaptionAndEmojiUndoTogether() {
        ui.onNodeWithText("壁紙を新しく作る").performClick()
        val longText = "朝の光に包まれて🌸 今日も自分のペースで一歩ずつ歩いていこう。"
        for ((index, text) in listOf(longText, "星🌟と月🌙", "明日も晴れ☀️").withIndex()) {
            ui.onNodeWithText("文字").performClick()
            if (index > 0) ui.onNodeWithText("文字を追加").performClick()
            ui.onNode(hasSetTextAction()).performTextInput(text)
            ui.onNodeWithText("追加").performClick()
            ui.onNodeWithText("文字を編集").assertExists()
        }
        ui.onNodeWithContentDescription("元に戻す").performClick()
        ui.onNodeWithText("文字").performClick()
        ui.onNodeWithText("明日も晴れ", substring = true).assertDoesNotExist()
        ui.onNodeWithText("「星🌟と月🌙」を編集", substring = true).performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("星🌟と月🌙と雲☁️")
        ui.onNodeWithText("変更を反映").performClick()
        ui.onNodeWithContentDescription("元に戻す").performClick()
        ui.onNodeWithText("文字").performClick()
        ui.onNodeWithText("「朝の光", substring = true).performClick()
        ui.onNode(hasSetTextAction()).assertTextContains(longText)
        ui.onNodeWithText("キャンセル").performClick()
        ui.onNodeWithText("仕上がり").performClick()
        ui.onNodeWithText("ホーム").performClick().assertIsSelected()
        saveScreen(File(ui.activity.cacheDir, "long.png"))
        ui.onNodeWithText("上に寄せる").performClick().assertIsSelected()
        ui.onNodeWithText("ロック").performClick()
        ui.onNodeWithText("時計 大").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText("多数").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithContentDescription("大きい時計、架空の通知4件", substring = true).assertIsDisplayed()
        ui.onNodeWithText("広く使う").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText("ホーム").performClick()
        ui.onNodeWithText("上に寄せる").assertIsSelected()
        ui.onNodeWithText("背景のみ").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("元に戻す").performClick()
        ui.onNodeWithText("上に寄せる").assertIsSelected()
        ui.onNodeWithText("編集に戻る").performClick()
        ui.onNodeWithContentDescription("戻る").performClick()
        ui.onNodeWithText("下書きを残して戻る").performClick()
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙を新しく作る").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("壁紙を新しく作る").performClick()
        ui.onNodeWithText("保存して進む").assertExists()
        ui.onNodeWithText("破棄して進む").assertExists()
        ui.onNodeWithText("キャンセル").performClick()
        ui.onNodeWithText("壁紙を新しく作る").performClick()
        ui.onNodeWithText("続きに戻る").performClick()
        ui.onNodeWithText("文字").performClick()
        ui.onNodeWithText("「朝の光", substring = true).performClick()
        ui.onNode(hasSetTextAction()).assertTextContains(longText)
        ui.onNodeWithText("キャンセル").performClick()
        ui.onNodeWithContentDescription("戻る").performClick()
        // First Back closes the text tools, the next one exits the editor.
        ui.onNodeWithContentDescription("戻る").performClick()
        ui.onNodeWithText("破棄").performClick()
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙を選ぶ").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("壁紙を選ぶ").assertIsDisplayed()
    }

    @Test fun everyPresetOpensOnBothSurfaces() {
        val folder = File(ui.activity.cacheDir, "surface-previews").apply { mkdirs() }
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙を選ぶ").fetchSemanticsNodes().isNotEmpty() }
        for (preset in PresetDesigns.all()) {
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(preset.name))
            ui.onNodeWithText(preset.name).performClick()
            for (screen in listOf("ロック", "ホーム")) {
                ui.onNodeWithText(screen).performClick().assertIsSelected()
                ui.onNodeWithText(preset.name).assertIsDisplayed()
                saveScreen(File(folder, "${preset.id}-$screen.png"))
            }
            ui.onNodeWithContentDescription("一覧に戻る").performClick()
        }
    }
}
