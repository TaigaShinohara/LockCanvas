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

@Composable
internal fun HoldButton(store: CaptureStore, row: HistoryRow, now: Long) {
    var confirm by remember { mutableStateOf(false) }
    TextButton(
        onClick = {
            when {
                !row.held -> store.hold(row.id, row)
                row.normalExpiry <= maxOf(now, System.currentTimeMillis()) -> confirm = true
                else -> store.release(row.id, expected = row)
            }
        },
        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)
    ) {
        val until = (row.createdAt + 30 * DAY).stamp()
        Text(if (row.held) "確認を終える（あとで · $until まで）" else "あとで（$until まで）")
    }
    if (confirm) ConfirmRemoval("通常の期限を過ぎています。「確認を終える」と、この「あとで」1件を消去します。",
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
internal fun NotificationDetail(store: CaptureStore, row: HistoryRow, now: Long, query: String, channelChoice: ChannelChoice) {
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
        Text(row.packageName, style = MaterialTheme.typography.bodyMedium)
        Text("投稿　${row.postedAt.stamp()}\n更新　${row.updatedAt.stamp()}\n通知欄　${row.status()}\n保存期限　${row.expiresAt.stamp()}")
        if (query.isNotBlank()) row.matchSource(query)?.let { Text(it) }
        if (row.held) {
            ManualTodo()
            SavedText("残したとき · ${row.heldAt?.stamp()}", row.textAllowed, row.heldTitle, row.heldBody, row.heldTruncated)
        }
        SavedText("最新", row.textAllowed, row.title, row.body, row.truncated)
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
private fun SavedText(heading: String, allowed: Boolean, title: String?, body: String?, truncated: Boolean) {
    Text(heading, style = MaterialTheme.typography.titleMedium)
    when {
        !allowed -> Text("タイトルと本文は保存していません。")
        title.isNullOrBlank() && body.isNullOrBlank() -> Text("タイトルと本文を取得できませんでした。")
        else -> {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            body?.let { Text(it) }
            if (truncated) Text("長いため一部のみ保存しました。")
        }
    }
}

/** Never pass a notification, row ID or initial text to the ToDo editor. */
@Composable
private fun ManualTodo() {
    val activity = checkNotNull(LocalActivity.current)
    var editing by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(false) }
    if (added) Text("ToDoに追加しました。「あとで」にも残っています。")
    else OutlinedButton(onClick = { editing = true }) { Text("ToDoを手入力") }
    if (!editing) return
    var title by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) editing = false },
        title = { Text("ToDoを手入力") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("通知内容はコピーしません。入力した内容は別に保存され、ToDoの通知設定に従って表示されます。")
                OutlinedTextField(title, { title = it.take(TodoOps.MAX_TITLE_LENGTH) },
                    singleLine = true, enabled = !busy, label = { Text("すること") })
                if (error) Text("追加できませんでした。件数や空き容量を確認してください。")
            }
        },
        dismissButton = { TextButton(onClick = { editing = false }, enabled = !busy) { Text("キャンセル") } },
        confirmButton = {
            TextButton(enabled = !busy && TodoOps.normalizeTitle(title).isNotEmpty(), onClick = {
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
