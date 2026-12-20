package com.lockcanvas.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.ui.screens.FeatureSwitch
import com.lockcanvas.app.ui.screens.SurfacePicker
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import org.junit.Rule
import org.junit.Test

class CanvasControlsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun featureRowIsOneNamedToggle() {
        ui.setContent {
            var enabled by remember { mutableStateOf(false) }
            LockCanvasTheme {
                FeatureSwitch("表示", enabled, "説明") { enabled = it }
            }
        }
        ui.onAllNodes(isToggleable()).assertCountEquals(1)
        ui.onNodeWithText("表示").assertIsOff().performClick().assertIsOn()
        ui.onNodeWithText("説明").performClick().assertIsOff()
    }

    @Test fun previewHasOneSelectedSurface() {
        ui.setContent {
            var mode by remember { mutableStateOf(WallpaperSurface.LOCK) }
            LockCanvasTheme {
                SurfacePicker(mode) { mode = it }
            }
        }
        ui.onNodeWithText("ロック").assertIsSelected()
        ui.onNodeWithText("ホーム").performClick().assertIsSelected()
        ui.onNodeWithText("元の配置").performClick().assertIsSelected()
        ui.onAllNodes(isSelected()).assertCountEquals(1)
    }
}
