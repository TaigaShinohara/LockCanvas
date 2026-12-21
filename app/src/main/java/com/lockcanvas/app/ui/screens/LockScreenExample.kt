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

internal fun Modifier.surfaceExample(mode: WallpaperSurface, time: String): Modifier {
    if (mode == WallpaperSurface.ORIGINAL) return this
    return drawWithCache {
        val w = size.width
        val h = size.height
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.17f
            setShadowLayer(w * 0.02f, 0f, 1f, android.graphics.Color.DKGRAY)
        }
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt() }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70505A70 }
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
                canvas.drawText(time, w * .08f, h * .28f, paint)
                canvas.drawRoundRect(w * .06f, h * .39f, w * .94f, h * .57f, w * .06f, w * .06f, card)
                canvas.drawCircle(w * .15f, h * .475f, w * .042f, line)
                canvas.drawRoundRect(w * .24f, h * .435f, w * .56f, h * .46f, 8f, 8f, line)
                canvas.drawRoundRect(w * .24f, h * .49f, w * .81f, h * .515f, 8f, 8f, line)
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
