package com.lockcanvas.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.ui.guide.GuideScreen
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import org.junit.Rule
import org.junit.Test

class GuideMatrixTest {
    @get:Rule val ui = createComposeRule()

    @Test fun interruptionHasSeparateSingleLineActionAtLargeScales() {
        var scale by mutableStateOf(1.3f)
        var clicks = 0
        ui.setContent {
            val density = LocalDensity.current.density
            LockCanvasTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                    Box(Modifier.width(240.dp)) {
                        com.lockcanvas.app.ui.guide.RecordingInterruption("記録の中断") { clicks++ }
                    }
                }
            }
        }
        for (size in listOf(1.3f, 2f)) {
            ui.runOnIdle { scale = size }
            for (label in listOf("記録の中断", "再開方法を見る")) {
                val results = mutableListOf<TextLayoutResult>()
                ui.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                check(results.single().lineCount == 1 && results.single().getLineEnd(0) == label.length)
            }
            ui.onNodeWithText("再開方法を見る").performClick()
        }
        ui.runOnIdle { check(clicks == 2) }
    }

    @Test fun reachableAtAllSizesAndBothThemes() {
        val snapshot = DynamicDataSnapshot("18:00", "12月27日", 18, 60, false, "")
        val widths = listOf(320, 411)
        val scales = listOf(1f, 1.3f, 2f)
        var variant by mutableIntStateOf(0)
        var opened = 0
        ui.setContent {
            key(variant) {
                val density = LocalDensity.current.density
                val scale = scales[variant % 3]
                val width = widths[(variant / 3) % 2]
                LockCanvasTheme(darkTheme = variant >= 6) {
                    CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                        Box(Modifier.width(width.dp)) {
                            GuideScreen(false, false, false, snapshot, { opened++ }, {}, {}, {}, {})
                        }
                    }
                }
            }
        }
        fun inspect(text: String): SemanticsNodeInteraction {
            val target = ui.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            val results = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            // Android can round text metrics to a fractional pixel. Check the
            // final character, every line and actual measured edges.
            check(results.isNotEmpty()) { "No text measurement for $text" }
            results.forEach { layout ->
                val last = layout.lineCount - 1
                check(last >= 0 && layout.getLineEnd(last) == text.length &&
                    layout.getLineBottom(last) <= layout.size.height + 1 &&
                    (0..last).all { !layout.isLineEllipsized(it) &&
                        layout.getLineLeft(it) >= -1 && layout.getLineRight(it) <= layout.size.width + 1 }) {
                    "clipped $text in $variant: ${layout.size} bottom=${layout.getLineBottom(last)}"
                }
            }
            return target
        }
        for (index in 0 until 12) {
            ui.runOnIdle { variant = index }
            inspect("消した通知を探す").performClick()
            inspect("写真を飾る")
            inspect("時計や通知を見やすくする")
            inspect("よく使う操作を置く").performClick()
            inspect("通知を探す").performClick()
            inspect("通知を開く").performClick()
            inspect("別のアプリから").performClick()
            inspect("ほかの方法")
            ui.onNodeWithContentDescription("戻る").performClick()
            inspect("すぐメモ")
            ui.onNodeWithContentDescription("戻る").performClick()
            inspect("音や振動を減らす").performClick()
            inspect("記録の傾向から見直す")
            inspect("時間帯で切り替える").performClick()
            inspect("時間帯を試す").performClick()
            ui.onNodeWithText("プレビュー・未適用", substring = true).performScrollTo().assertIsDisplayed()
            ui.onNodeWithContentDescription("戻る").performClick()
            inspect("時間帯で切り替える")
        }
        ui.runOnIdle { check(opened == 24) }
    }
}
