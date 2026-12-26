package com.lockcanvas.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.data.WallpaperTargets
import com.lockcanvas.app.ui.screens.WallpaperConfirmation
import com.lockcanvas.app.ui.screens.WallpaperEditorActions
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import org.junit.Rule
import org.junit.Test

class WallpaperApprovalTest {
    @get:Rule val ui = createComposeRule()

    @Test fun copyAndCancelCannotChangeTheHomeScreenAtDoubleFontSize() {
        var saved = 0
        var applied = 0
        ui.setContent {
            var confirm by remember { mutableStateOf(false) }
            LockCanvasTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Column(Modifier.width(320.dp)) {
                        WallpaperEditorActions(true, "コピーを保存", "保存して壁紙に設定", true,
                            onSave = { saved++ }, onApply = { confirm = true })
                    }
                    if (confirm) WallpaperConfirmation(WallpaperTargets(home = true),
                        onCancel = { confirm = false }, onContinue = { applied++; confirm = false })
                }
            }
        }
        ui.onNodeWithText("コピーを保存").assertIsDisplayed().performClick()
        ui.onNodeWithText("保存して壁紙に設定").assertIsDisplayed().performClick()
        ui.onNodeWithText("先にホーム画面が変わります", substring = true).assertExists()
        ui.onNodeWithText("キャンセル").performClick()
        ui.runOnIdle { check(saved == 1 && applied == 0) }
        ui.onNodeWithText("保存して壁紙に設定").performClick()
        ui.onNodeWithText("ホームを変更して進む").performClick()
        ui.runOnIdle { check(saved == 1 && applied == 1) }
    }
}
