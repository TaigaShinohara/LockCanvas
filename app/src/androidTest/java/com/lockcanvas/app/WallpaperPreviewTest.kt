package com.lockcanvas.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lockcanvas.app.model.PresetDesigns
import org.junit.Rule
import org.junit.Test
import java.io.File

class WallpaperPreviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun longCaptionAndEmojiUndoTogether() {
        ui.waitUntil(30_000) { ui.onAllNodesWithText("壁紙を新しく作る").fetchSemanticsNodes().isNotEmpty() }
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
        File(ui.activity.cacheDir, "long.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNodeWithText("上に寄せる").performClick().assertIsSelected()
        ui.onNodeWithText("ロック").performClick()
        ui.onNodeWithText("広く使う").performClick().assertIsSelected()
        ui.onNodeWithText("ホーム").performClick()
        ui.onNodeWithText("上に寄せる").assertIsSelected()
        ui.onNodeWithText("背景のみ").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("元に戻す").performClick()
        ui.onNodeWithText("上に寄せる").assertIsSelected()
        ui.onNodeWithText("編集に戻る").performClick()
        ui.onNodeWithContentDescription("戻る").performClick()
        ui.onNodeWithText("破棄").performClick()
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
                File(folder, "${preset.id}-$screen.png").outputStream().use {
                    check(ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            ui.onNodeWithContentDescription("一覧に戻る").performClick()
        }
    }
}
