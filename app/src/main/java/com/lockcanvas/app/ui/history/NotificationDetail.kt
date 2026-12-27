package com.lockcanvas.app.ui.history

import com.lockcanvas.app.ui.guide.*
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.quick.QuickNotifications
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.lockcanvas.app.notifications.*
import com.lockcanvas.app.quick.TodoRepository
import com.lockcanvas.app.quick.TodoOps
import kotlinx.coroutines.launch

@Composable
internal fun ConfirmRemoval(message: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("消去しますか？") },
        text = {
            Text("$message\n消去した記録は復元できません。元の通知は消しません。",
                Modifier.verticalScroll(rememberScrollState()))
        },
        dismissButton = { TextButton(onClick = cancel) { Text("キャンセル") } },
        confirmButton = { TextButton(onClick = confirm) { Text("消去して続ける") } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    )
}

internal fun remainingHold(expiresAt: Long, now: Long): String {
    val left = expiresAt - now
    return when {
        left <= 0 -> "期限切れ"
        left < 60_000L -> "残り1分未満"
        left < 3_600_000L -> "残り${left / 60_000}分"
        left < DAY -> "残り${left / 3_600_000}時間"
        else -> "残り${left / DAY}日"
    }
}

@Composable
internal fun HoldButton(store: CaptureStore, row: HistoryRow, now: Long, afterTodo: Boolean = false) {
    var confirm by remember(row.id, row.heldAt) { mutableStateOf(false) }
    val past = row.normalExpiry <= now
    val action = if (past) "期限切れの記録を消す" else "履歴に戻す"
    val label = when {
        !row.held -> "あとで（${(row.createdAt + 30 * DAY).stamp()}まで）"
        afterTodo -> "保留を終える（$action）"
        else -> "$action · ${remainingHold(row.expiresAt, now)}"
    }
    TextButton(
        onClick = {
            when {
                !row.held -> store.hold(row.id, row)
                row.normalExpiry <= maxOf(now, System.currentTimeMillis()) -> confirm = true
                else -> store.release(row.id, expected = row)
            }
        },
        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)
    ) { Text(label) }
    if (confirm) ConfirmRemoval("通常の保存期限を過ぎたため、保留を終えるとこの記録1件が消えます。ToDoには影響しません。",
        { confirm = false }) {
        store.release(row.id, true, row)
        confirm = false
    }
}

internal fun sameChannel(shown: String, live: String?, unchanged: Boolean) =
    shown.isNotBlank() && shown == live && unchanged

internal class ChannelChoice {
    var channel by mutableStateOf<String?>(null)
    var ready by mutableStateOf(false)
}

@Composable
private fun QuietShortcut(store: CaptureStore, row: HistoryRow, choice: ChannelChoice) {
    val activity = checkNotNull(LocalActivity.current)
    val scope = rememberCoroutineScope()

    var asking by remember(row.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var manual by remember(row.id) { mutableStateOf(false) }
    var check by remember { mutableStateOf(activity.pendingGuide() == HISTORY_SOUND) }
    // Keep the narrower choice stable even if removal races with a tap.
    LaunchedEffect(row.id) {
        if (choice.ready) return@LaunchedEffect
        choice.channel = store.channel(row.id, row)?.takeIf { it.isNotBlank() }
        choice.ready = true
    }
    fun launch(shown: String?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val revision = store.state.value.revision
                val current = if (shown != null) store.channel(row.id, row) else null
                if (!activity.hasWindowFocus() || activity.isFinishing) return@launch
                if (shown != null && !sameChannel(shown, current, revision == store.state.value.revision)) {
                    asking = true
                    return@launch
                }
                if (shown == null && store.detail(row.id)?.packageName != row.packageName) return@launch
                if (!activity.hasWindowFocus() || row.expiresAt <= System.currentTimeMillis()) return@launch
                val intent = if (shown == null) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    else Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, shown)
                runCatching {
                    activity.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, row.packageName))
                }.onSuccess {
                    activity.trackGuide(HISTORY_SOUND)
                    check = true
                }.onFailure {
                    if (shown != null) asking = true else manual = true
                }
            } finally {
                busy = false
            }
        }
    }
    Text("戻すときのために今の設定を確認してください。")
    if (choice.ready) TextButton(enabled = !busy, onClick = { launch(choice.channel) }) {
        Text(if (choice.channel == null) "このアプリの通知設定" else "この通知の種類を設定")
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        text = { Text("種類を確認できません。アプリ全体の設定を開きますか？") },
        dismissButton = { TextButton({ asking = false }) { Text("中止") } },
        confirmButton = { TextButton({ asking = false; launch(null) }) { Text("このアプリの通知設定") } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    )
    if (manual) Text("端末の設定から「通知」→「アプリの通知」→「${row.label}」を選んでください。")
    if (check) SoundCheck {
        if (activity.pendingGuide() == HISTORY_SOUND) activity.trackGuide(null)
        check = false
    }
}

@Composable
internal fun NotificationDetail(store: CaptureStore, row: HistoryRow, now: Long, query: String, channelChoice: ChannelChoice, todo: ManualTodoState) {
    val scope = rememberCoroutineScope()
    val activity = checkNotNull(LocalActivity.current)
    var confirm by remember { mutableStateOf(false) }
    var deleteRevision by remember { mutableLongStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var expired by remember(row.updatedAt) { mutableStateOf(false) }
    val launch = remember(row.packageName) { activity.packageManager.getLaunchIntentForPackage(row.packageName) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(row.label, style = MaterialTheme.typography.headlineSmall)
        if (row.summary) Text("まとめ通知です。個別の通知と重複しないよう、記録の傾向には含めません。")
        Text(row.packageName, style = MaterialTheme.typography.bodyMedium)
        Text("初回記録　${row.createdAt.stamp()}\n投稿　${row.postedAt.stamp()}\n更新　${row.updatedAt.stamp()}\n通知欄　${row.status()}\n保存期限　${row.expiresAt.stamp()}")
        if (query.isNotBlank()) row.matchSource(query)?.let { Text(it) }
        if (row.held) {
            Text("通常の保存期限　${row.normalExpiry.stamp()}", style = MaterialTheme.typography.bodySmall)
            ManualTodo(store, row, now, todo)
            SavedText("残したとき · ${row.heldAt?.stamp()}", row.textAllowed, row.heldTitle, row.heldBody, row.heldTruncated, row.summary)
        }
        SavedText("最新", row.textAllowed, row.title, row.body, row.truncated, row.summary)
        HoldButton(store, row, now)
        if (row.canOpen && !expired) {
            Button(onClick = {
                scope.launch {
                    if (!store.open(row.id, activity, row)) {
                        expired = true
                        message = "元の通知はもう開けません。"
                    }
                }
            }) { Text("元の通知を開く") }
        } else if (launch != null) {
            OutlinedButton(onClick = {
                runCatching { activity.startActivity(launch) }.onFailure { message = "アプリを開けませんでした。" }
            }) { Text("アプリを開く") }
        }
        message?.let { Text(it) }
        HorizontalDivider()
        Text("音や振動を減らす", style = MaterialTheme.typography.titleMedium)
        Text("サイレントにすると同じ種類の通知すべてに影響します。通知をオフにすると履歴にも残らないことがあります。広告と配達が同じ種類なら、アプリ内で送信元ごとの設定を確認してください。")
        QuietShortcut(store, row, channelChoice)
        HorizontalDivider()
        TextButton(onClick = { deleteRevision = store.state.value.revision; confirm = true }) { Text("この記録を消去", color = MaterialTheme.colorScheme.error) }
    }
    if (confirm) ConfirmRemoval("この記録1件" + if (row.held) "（あとでを含む）" else "", { confirm = false }) {
        store.delete(row.id, deleteRevision)
        confirm = false
    }
}

@Composable
private fun SavedText(heading: String, allowed: Boolean, title: String?, body: String?, truncated: Boolean, summary: Boolean) {
    Text(heading, style = MaterialTheme.typography.titleMedium)
    when {
        summary && title.isNullOrBlank() && body.isNullOrBlank() -> Text("まとめ通知に保存された本文はありません。")
        !allowed -> Text("タイトルと本文は保存していません。")
        title.isNullOrBlank() && body.isNullOrBlank() -> Text("タイトルと本文を取得できませんでした。")
        else -> {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            body?.let { Text(it) }
            if (truncated) Text("長いため一部のみ保存しました。")
        }
    }
}

/** Memory only. Dropped with the selected record or authenticated session. */
internal class ManualTodoState {
    var editing by mutableStateOf(false)
    var added by mutableStateOf(false)
    var decided by mutableStateOf(false)
}

@Composable
private fun ManualTodo(store: CaptureStore, row: HistoryRow, now: Long, todo: ManualTodoState) = with(todo) {
    if (added) {
        Text("ToDoに追加しました。「あとで」にも残っています。")
        if (!decided) {
            Button(onClick = { decided = true }) { Text("保留も残す") }
            HoldButton(store, row, now, afterTodo = true)
        }
    } else OutlinedButton(onClick = { editing = true }) { Text("ToDoを手入力") }
}

/** Never pass a notification, row ID or initial text to the ToDo editor. */
@Composable
internal fun ManualTodoDialog(todo: ManualTodoState) = with(todo) {
    val activity = checkNotNull(LocalActivity.current)
    val enabled by FeatureSettings.getInstance(activity).enabled.collectAsStateWithLifecycle()
    val disclosure = when {
        OptionalFeature.QUICK_NOTIFICATION !in enabled || !QuickNotifications.hasPostPermission(activity) ->
            "現在、ToDoの通知はオフです。"
        OptionalFeature.QUICK_TODO_ON_LOCKSCREEN in enabled ->
            "現在、ロック画面の通知にToDoの内容を表示する設定です。"
        else -> "現在、通知には件数だけが表示されます。"
    }
    var title by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) editing = false },
        title = { Text("ToDoを手入力") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("通知内容はコピーしません。この端末のLockCanvasのToDoに別に保存します。$disclosure")
                OutlinedTextField(title, { title = it.take(TodoOps.MAX_TITLE_LENGTH) },
                    singleLine = true, enabled = !busy, label = { Text("すること") })
                if (error) Text("追加できませんでした。件数や空き容量を確認してください。")
            }
        },
        dismissButton = { TextButton(onClick = { editing = false }, enabled = !busy) { Text("キャンセル") } },
        confirmButton = {
            TextButton(enabled = !busy && TodoOps.normalizeTitle(title).isNotEmpty(), onClick = {
                if (busy) return@TextButton
                busy = true
                scope.launch {
                    added = try { TodoRepository.getInstance(activity).add(title) }
                        catch (_: java.io.IOException) { false }
                    error = !added
                    editing = !added
                    busy = false
                }
            }) { Text("ToDoに追加") }
        }
    )
}
