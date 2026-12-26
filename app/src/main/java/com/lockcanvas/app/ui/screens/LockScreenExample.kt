package com.lockcanvas.app.ui.screens

import com.lockcanvas.app.engine.PixelLockLayout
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
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.CanvasDesign

internal fun wallpaperHint(homeActive: Boolean, lockActive: Boolean) = when {
    homeActive && lockActive -> "切り替えるとホーム画面の壁紙も変わります"
    homeActive -> "ホーム画面の壁紙も変わります。設定先は次の画面で確認できます"
    lockActive -> "ロック画面の壁紙を切り替えます"
    else -> "次の画面で設定先を選びます。端末によってはロック画面とホーム画面が一緒に変わります"
}

@Composable
internal fun FirstWallpaperConfirmation(onCancel: () -> Unit, onContinue: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Androidの壁紙設定を開きますか？") },
        text = {
            Text("次の画面で設定先を選びます。端末によってはホーム画面も変わります。以前の壁紙に戻すには、端末の設定で壁紙を選び直してください。")
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onContinue) { Text("設定先を選ぶ") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onCancel) { Text("キャンセル") } },
    )
}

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

internal class LockExample(val notifications: MutableState<Int>, val large: MutableState<Boolean>)

@Composable
internal fun rememberLockExample() = LockExample(
    rememberSaveable { mutableStateOf(1) },
    rememberSaveable { mutableStateOf(false) },
)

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
    val count = when (example.notifications.value) {
        0 -> 0
        1 -> 1
        else -> 4
    }
    val large = example.large.value
    val label = if (mode == WallpaperSurface.HOME) "ホーム画面の例" else {
        "$time、${if (large) "大きい" else "小さい"}時計、架空の通知${count}件"
    }
    return semantics { contentDescription = label }.drawWithCache {
        val w = size.width
        val h = size.height
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * (if (large) .30f else .17f)
            setShadowLayer(w * 0.02f, 0f, 1f, android.graphics.Color.DKGRAY)
        }
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt() }
        val notificationText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF202124.toInt()
            textSize = w * .041f
        }
        val samples = listOf("配達　お届け予定です", "予定　散歩の時間です", "天気　午後は晴れ", "メモ　買い物リスト")
        val song = Paint(paint).apply {
            textSize = w * .038f
            textAlign = Paint.Align.CENTER
        }
        val sensor = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA202124.toInt() }
        val ridge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = w * .005f
        }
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
                if (PixelLockLayout.enabled) {
                    val x = w / 2f
                    val y = h * PixelLockLayout.fingerprintY
                    val radius = w * PixelLockLayout.fingerprintRadius
                    canvas.drawCircle(x, y, radius, sensor)
                    for (i in 1..4) {
                        val r = radius * .125f * i
                        canvas.drawArc(x - r, y - r, x + r, y + r, 155f, 250f, false, ridge)
                    }
                    canvas.drawLine(x, y, x + radius * .15f, y + radius * .42f, ridge)
                    val baseline = h * PixelLockLayout.songY - (song.ascent() + song.descent()) / 2f
                    canvas.drawText("♫  再生中の曲を確認", x, baseline, song)
                }
                val clockWidth = paint.measureText(time)
                if (clockWidth > .86f * w) paint.textSize *= .86f * w / clockWidth
                val left = if (large) (w - paint.measureText(time)) / 2 else w * .08f
                canvas.drawText(time, left, h * (if (large) .345f else .28f), paint)
                repeat(count) { index ->
                    val top = h * (.39f + .081f * index)
                    canvas.drawRoundRect(.06f*w, top, .94f*w, top + .073f*h, .045f*w, .045f*w, card)
                    val baseline = top + .0365f*h - (notificationText.ascent() + notificationText.descent()) / 2f
                    canvas.drawText(samples[index], .12f*w, baseline, notificationText)
                }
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
