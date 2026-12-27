@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lockcanvas.app.ui.guide

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*

internal const val HISTORY_SOUND = "HistorySound"

internal fun Context.pendingGuide() = getSharedPreferences("navigation", Context.MODE_PRIVATE)
    .getString("pending", null)

internal fun Context.trackGuide(purpose: String?) {
    getSharedPreferences("navigation", Context.MODE_PRIVATE).edit().putString("pending", purpose).apply()
}

@Composable
internal fun SoundCheck(
    prompt: String = "次に同じ種類の通知が来たとき、音と振動を確認してください。",
    advice: String = "広告と配達が同じ種類なら、アプリ内の配信設定で分けられるか確認しましょう。",
    finish: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    var later by remember { mutableStateOf(false) }
    if (later) {
        Text("「整える」から確認を再開できます。")
        return
    }
    Column {
        Text(prompt)
        if (more) Text(advice)
        FlowRow {
            TextButton(onClick = finish) { Text("確認できた") }
            TextButton(onClick = { more = true }) { Text("まだ気になる") }

            TextButton(onClick = { later = true }) { Text("あとで確認") }
            TextButton(onClick = finish) { Text("確認を取り消す") }
        }
    }
}
