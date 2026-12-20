package com.lockcanvas.app.ui.screens

import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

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
internal fun ClockExampleToggle(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(enabled, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("スマホの時計・通知の例", style = MaterialTheme.typography.bodySmall)
        Switch(checked = enabled, onCheckedChange = null)
    }
}

// This sample is drawn only over the in-app preview. It is never part of the wallpaper.
internal fun Modifier.lockScreenExample(enabled: Boolean, time: String): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val w = size.width
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = w * 0.17f
            setShadowLayer(w * 0.02f, 0f, 1f, android.graphics.Color.DKGRAY)
        }
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt() }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70505A70 }
        onDrawWithContent {
            drawContent()
            val canvas = drawContext.canvas.nativeCanvas
            canvas.drawText(time, w * 0.08f, w * 0.29f, paint)
            canvas.drawRoundRect(w * .06f, w * .39f, w * .94f, w * .56f, w * .06f, w * .06f, card)
            canvas.drawCircle(w * .15f, w * .475f, w * .042f, line)
            canvas.drawRoundRect(w * .24f, w * .435f, w * .56f, w * .46f, 8f, 8f, line)
            canvas.drawRoundRect(w * .24f, w * .49f, w * .81f, w * .515f, 8f, 8f, line)
        }
    }
}
