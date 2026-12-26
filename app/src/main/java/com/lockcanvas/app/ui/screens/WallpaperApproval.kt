package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.data.WallpaperTargets

internal val WallpaperTargets.impact: String
    get() = when {
        !known -> "設定先を確認できません。端末で確認が必要です。"
        home && lock -> "ロック画面とホーム画面の両方が変わります。"
        home -> "先にホーム画面が変わります。次の設定をキャンセルしても、ホームには反映されます。"
        lock -> "ロック画面が変わります。"
        else -> "次の画面で設定先を選びます。端末によってはホーム画面も変わります。"
    }

internal const val EXTERNAL_WALLPAPER_HINT = "以前の壁紙に戻すには、端末の「壁紙とスタイル」で選び直してください。"

internal fun WallpaperTargets.previewStatus(selected: Boolean, pending: Boolean): String = when {
    !known -> impact
    selected && home && lock -> "ロックへの適用を確認・ホームにも反映"
    selected && lock -> "ロックへの適用を確認"
    selected && home -> "ホームに反映済み。ロックへの適用は確認できていません。"
    pending -> "ロックへの適用を確認できません。端末で設定先を確認してください。"
    else -> impact
}

@Composable
internal fun WallpaperConfirmation(
    targets: WallpaperTargets,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(when {
            targets.home -> "ホーム画面も変更しますか？"
            targets.lock -> "ロック画面を変更しますか？"
            else -> "Androidの壁紙設定を開きますか？"
        }) },
        text = {
            Text(
                targets.impact + when {
                    !targets.inUse -> EXTERNAL_WALLPAPER_HINT
                    !targets.lock -> "ロック画面は次の画面で設定します。"
                    else -> ""
                },
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = onContinue, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(when {
                    targets.home && !targets.lock -> "ホームを変更して進む"
                    targets.home -> "両方を変更"
                    targets.lock -> "ロック画面を変更"
                    else -> "設定先を選ぶ"
                })
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("キャンセル") } },
    )
}

@Composable
internal fun WallpaperEditorActions(
    stacked: Boolean,
    saveLabel: String,
    applyLabel: String,
    enabled: Boolean,
    onSave: () -> Unit,
    onApply: () -> Unit,
) {
    val save: @Composable (Modifier) -> Unit = { modifier ->
        TextButton(onClick = onSave, enabled = enabled, modifier = modifier.heightIn(min = 48.dp)) {
            Text(saveLabel, textAlign = TextAlign.Center)
        }
    }
    val apply: @Composable (Modifier) -> Unit = { modifier ->
        Button(onClick = onApply, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(applyLabel, textAlign = TextAlign.Center)
        }
    }
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
    if (stacked) {
        Column(modifier) {
            save(Modifier.fillMaxWidth())
            apply(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            save(Modifier)
            apply(Modifier.weight(1f))
        }
    }
}
