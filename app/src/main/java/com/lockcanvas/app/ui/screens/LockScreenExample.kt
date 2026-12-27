package com.lockcanvas.app.ui.screens

import com.lockcanvas.app.engine.LockCondition
import com.lockcanvas.app.engine.LockExampleDrawing
import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.CanvasDesign

@Composable
internal fun SurfacePicker(mode: WallpaperSurface, onChange: (WallpaperSurface) -> Unit) {
    val targets = listOf(WallpaperSurface.LOCK, WallpaperSurface.HOME, WallpaperSurface.ORIGINAL)
    WallpaperChoices(listOf("ロック", "ホーム", "元の配置"), targets.indexOf(mode)) { onChange(targets[it]) }
}

@Composable
private fun WallpaperChoices(labels: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp, vertical = 4.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Surface(
                selected = selected,
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                shape = MaterialTheme.shapes.small,
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.secondary) else null,
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

internal class LockExample(
    val notifications: MutableState<Int>,
    val large: MutableState<Boolean>,
    /** Follows the font size the person chose in Android. */
    val noticeText: Float,
) {
    val condition get() = LockCondition(large.value, when (notifications.value) {
        0 -> 0
        1 -> 1
        else -> 4
    })
}

@Composable
internal fun rememberLockExample() = LockExample(
    rememberSaveable { mutableStateOf(1) },
    rememberSaveable { mutableStateOf(false) },
    noticeText(LocalDensity.current, portraitViewport()),
)

internal fun noticeText(density: Density, viewport: PortraitViewport) =
    with(density) { 14.sp.toPx() } / viewport.width

@Composable
internal fun LockExamplePicker(example: LockExample) {
    WallpaperChoices(listOf("通知なし", "1件", "多数"), example.notifications.value) {
        example.notifications.value = it
    }
    WallpaperChoices(listOf("時計 小", "時計 大"), if (example.large.value) 1 else 0) {
        example.large.value = it == 1
    }
    Text(
        "架空の通知です。時計・通知・指紋認証・曲名検索の位置は目安です。",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

internal fun Modifier.surfaceExample(mode: WallpaperSurface, time: String, example: LockExample): Modifier {
    if (mode == WallpaperSurface.ORIGINAL) return this
    val condition = example.condition
    val count = condition.count
    val large = condition.large
    val label = if (mode == WallpaperSurface.HOME) "ホーム画面の例" else {
        "$time、${if (large) "大きい" else "小さい"}時計、架空の通知${count}件"
    }
    return semantics { contentDescription = label }.drawWithCache {
        val w = size.width
        val h = size.height
        val illustration = if (mode == WallpaperSurface.HOME) null else LockExampleDrawing(
            w, h, time, condition, noticeText = example.noticeText,
        )
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt() }
        onDrawWithContent {
            drawContent()
            val canvas = drawContext.canvas.nativeCanvas
            if (mode == WallpaperSurface.HOME) {
                for (row in 0..1) for (col in 0..3) {
                    canvas.drawCircle(w * (.13f + .245f * col), h * (.61f + .145f * row), .054f * w, card)
                }
                canvas.drawRoundRect(.08f*w, .835f*h, .92f*w, .91f*h, w*.08f, w*.08f, card)
                canvas.drawRoundRect(.08f*w, .08f*h, .36f*w, .11f*h, 8f, 8f, card)
            } else {
                illustration?.draw(canvas)
            }
        }
    }
}

@Composable
internal fun PlacementPicker(
    mode: WallpaperSurface,
    design: CanvasDesign,
    update: ((CanvasDesign) -> CanvasDesign) -> Unit,
) {
    val home = mode == WallpaperSurface.HOME
    val labels = listOf("標準", if (home) "上に寄せる" else "広く使う", "背景のみ")
    val selected = when {
        mode.backgroundOnly(design) -> 2
        mode.adjusted(design) != mode -> 1
        else -> 0
    }
    WallpaperChoices(labels, selected) { index ->
        if (selected != index) update { current ->
            if (home) current.copy(hideOnHomeScreen = index == 2, raiseHomeContent = index == 1)
            else current.copy(hideOnLockScreen = index == 2, roomyLockContent = index == 1)
        }
    }
}
