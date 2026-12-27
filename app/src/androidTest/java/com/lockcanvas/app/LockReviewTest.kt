package com.lockcanvas.app

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.EditorReducer
import com.lockcanvas.app.ui.EditorUiState
import com.lockcanvas.app.ui.screens.LockReviewEntry
import com.lockcanvas.app.ui.screens.rememberLockExample
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import java.io.File
import org.junit.Rule
import org.junit.Test

class LockReviewTest {
    @get:Rule val ui = createComposeRule()

    private fun editor(original: CanvasDesign) = mutableStateOf(EditorUiState(original)).also { state ->
        ui.setContent {
            LockCanvasTheme {
                val context = LocalContext.current
                val renderer = remember { CanvasSceneRenderer(context) }
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Column(Modifier.width(320.dp)) {
                        LockReviewEntry(
                            state.value.design, DynamicDataSnapshot.sample(), false,
                            rememberLockExample(), renderer, true,
                            update = { history, edit -> state.value = EditorReducer.updateDesign(state.value, history, edit) },
                            manual = {},
                        )
                    }
                }
            }
        }
    }

    private fun choose(label: String, partial: Boolean = false): SemanticsNodeInteraction {
        // A changed scene is checked off the UI thread. Seeing the button
        // does not imply that all six comparisons have finished.
        if (label == "この案を採用") {
            ui.waitUntil(15_000) {
                ui.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().size == 1
            }
        }
        val node = ui.onNodeWithText(label, substring = partial)
        // Measuring the image and changing the sample can reflow the warnings
        // between a scroll and the next frame. Check the final visible target.
        ui.waitUntil(10_000) {
            node.performScrollTo().isDisplayed()
        }
        return node.assertIsDisplayed().performClick()
    }

    @Test fun compareAllExamplesAndDiscardOrAdoptOnce() {
        val original = CanvasDesign("test", "午前", elements = listOf(
            TextElement("one", text = "{time}"), TextElement("two", text = "長い予定".repeat(12)),
        ))
        val state = editor(original)
        ui.onNodeWithText("読みやすさを確認").performClick()
        for (clock in listOf("時計 小", "時計 大")) {
            choose(clock).assertIsSelected()
            for (count in listOf("通知なし", "1件", "多数")) choose(count).assertIsSelected()
        }
        choose("文字に影")
        choose("全画面で確認")
        ui.onNodeWithText("閉じる").performClick()
        choose("変更せず閉じる")
        ui.runOnIdle { check(state.value.design == original && !state.value.canUndo) }
        ui.onNodeWithText("読みやすさを確認").performClick()
        choose("文字に影")
        choose("この案を採用")
        ui.runOnIdle {
            check(state.value.undoStack.size == 1)
            check(state.value.design.elements.filterIsInstance<TextElement>().all { it.contrastShadow })
            check(EditorReducer.undo(state.value).design == original)
        }
    }

    @Test fun choosePhotoSubjectWithoutPinchingAndUndoOnce() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("lock-review-", ".png", context.cacheDir)
        try {
            val image = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
            image.eraseColor(Color.BLUE)
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
            val photo = ImageElement("background", uriString = Uri.fromFile(file).toString(),
                widthFraction = 1f, heightFraction = 1f, cornerRadiusDp = 0f)
            val original = CanvasDesign("test", "風景", elements = listOf(photo))
            val state = editor(original)
            ui.onNodeWithText("写真の主役を指定").performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText("中央に枠を置く").fetchSemanticsNodes().isNotEmpty() }
            choose("中央に枠を置く")
            choose("右へ")
            choose("枠を小さく")
            ui.waitUntil(10_000) {
                ui.onAllNodesWithText("移動と拡大", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            choose("移動と拡大", partial = true)
            ui.runOnIdle { check(!state.value.canUndo) }
            choose("この案を採用")
            ui.runOnIdle {
                val adjusted = state.value.design.elements.single() as ImageElement
                check(adjusted.cropZoom > 1f && adjusted.uriString == photo.uriString)
                check(state.value.undoStack.size == 1)
                check(EditorReducer.undo(state.value).design == original)
            }
        } finally {
            file.delete()
        }
    }
}
