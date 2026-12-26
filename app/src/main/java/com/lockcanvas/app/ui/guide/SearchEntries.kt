package com.lockcanvas.app.ui.guide

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lockcanvas.app.R
import com.lockcanvas.app.quick.tiles.HistoryTileService
import com.lockcanvas.app.widget.HistoryWidget

@Composable
internal fun SearchEntries(directions: String) {
    val activity = LocalActivity.current ?: return
    val widgets = remember(activity) { AppWidgetManager.getInstance(activity) }
    val provider = remember(activity) { ComponentName(activity, HistoryWidget::class.java) }
    var placed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        placed = runCatching { widgets.getAppWidgetIds(provider).isNotEmpty() }.getOrDefault(false)
    }
    Text("通知の中身や件数は表示しません。履歴を開くにはロック解除が必要です。")
    if (Build.VERSION.SDK_INT >= 33) {
        OutlinedButton(onClick = {
            runCatching {
                activity.getSystemService(StatusBarManager::class.java)!!.requestAddTileService(
                    ComponentName(activity, HistoryTileService::class.java), activity.getString(R.string.history_search),
                    Icon.createWithResource(activity, R.drawable.ic_tile_search), activity.mainExecutor,
                ) { result ->
                    message = when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "タイルを追加しました"
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "タイルは追加済みです"
                        else -> "追加されませんでした。クイック設定の編集からも選べます。"
                    }
                }
            }.onFailure { message = "クイック設定の編集から追加してください。" }
        }) { Text("タイルを追加") }
    }
    if (placed) Text("ウィジェットは配置済みです。不要なら長押しで削除できます。")
    else if (widgets.isRequestPinAppWidgetSupported) {
        OutlinedButton(onClick = {
            if (!runCatching { widgets.requestPinAppWidget(provider, null, null) }.getOrDefault(false)) {
                message = "ホームを長押ししてウィジェット一覧を開いてください。"
            }
        }) { Text("ホームにウィジェットを追加") }
    } else Text("ホームを長押しし、ウィジェット一覧で「通知を探す」を選びます。")
    if (message.isNotEmpty()) Text(message)
    var details by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { details = !details }) {
        Text(if (details) "手順を閉じる" else "追加・取り外しの手順")
    }
    if (details) {
        Text(directions)
        Text("ホームを長押しし、ウィジェット一覧で「通知を探す」を選びます。外すときはウィジェットを長押しします。ロック画面への配置は端末の一覧に候補がある場合だけ利用できます。")
    }
}
