package com.lockcanvas.app.ui.history

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.notifications.*

private fun List<HistoryRow>.countLabel() = "${size}件（うち「あとで」${count { it.held }}件）"

internal fun changes(
    rows: List<HistoryRow>, targets: Map<String, Boolean>, days: Int, now: Long,
): String {
    val removed = rows.filter { it.configure(targets, days, now) == null }
    val cleared = rows.filter { it.textAllowed && targets[it.packageName] == false && it.configure(targets, days, now) != null }
    return listOfNotNull(
        if (removed.isNotEmpty()) "対象解除・期限変更で記録${removed.countLabel()}を消去します。" else null,
        if (cleared.isNotEmpty()) "${cleared.countLabel()}のタイトルと本文を消去します。" else null,
    ).joinToString("\n")
}

@Composable
private fun AccessSettings() {
    val activity = checkNotNull(LocalActivity.current)
    var failed by remember { mutableStateOf(false) }
    OutlinedButton(onClick = {
        failed = runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.isFailure
    }) { Text("通知へのアクセス設定を開く") }
    if (failed) Text("直接開けません。端末の設定で「通知へのアクセス」を検索してください。")
}

@Composable
private fun Check(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(12.dp))
        Text(label)
    }
}

@Composable
internal fun RecordingSettings(
    store: CaptureStore, state: CaptureState, rows: List<HistoryRow>, now: Long, agreed: Boolean,
    agree: () -> Unit, cancel: () -> Unit, done: () -> Unit,
) {
    var selected by remember(state.targets, agreed) { mutableStateOf(state.targets) }
    var days by remember(state.days, agreed) { mutableIntStateOf(state.days) }
    var confirm by remember(rows, selected, days) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var query by remember(agreed) { mutableStateOf("") }
    val editing = state.recording || agreed && state.access || state.targets.isNotEmpty() && !agreed
    val candidates = remember(state.candidates, state.targets, agreed, state.recording, query) {
        state.candidates.filterKeys { state.recording || agreed || it in state.targets }
            .toList().filter { (pkg, label) -> label.contains(query, true) || pkg.contains(query, true) }
            .sortedBy { it.second }
    }
    val starting = agreed && !state.recording
    fun save() {
        val commit = {
            if (starting) store.start(selected, days) else store.configure(selected, days)
            done()
        }
        val warning = changes(rows, selected, days, maxOf(now, System.currentTimeMillis()))
        if (warning.isEmpty()) commit() else confirm = warning to commit
    }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(agreed, state.recording) { scroll.scrollToItem(0) }
    LazyColumn(state = scroll, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(state.status(), style = MaterialTheme.typography.titleMedium)
            if (state.failed || agreed && !state.connected) {
                TextButton(onClick = { store.refresh() }) { Text("アクセスと接続を再確認") }
            }
        }
        if (state.recording) item {
            Text("停止後も記録は期限まで残ります。端末の通知アクセスは別途解除できます。")
            OutlinedButton(onClick = { store.stop() }) { Text("記録を停止") }
        }
        if (!state.recording && !agreed) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                var details by remember { mutableStateOf(false) }
                Text("消した通知をあとから探せます", style = MaterialTheme.typography.titleMedium)
                Text("通知アクセスを許可すると、対象外のアプリの通知も届きます。記録は選んだアプリだけ。本文の保存は初期設定でオフです。")
                Text("この端末に1日または7日間保存。「あとで」は最長30日です。", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = agree, modifier = Modifier.fillMaxWidth()) { Text("同意して記録対象の選択へ") }
                OutlinedButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) { Text("今はしない") }
                TextButton(onClick = { details = !details }) {
                    Text(if (details) "説明を閉じる" else "保存する情報と消し方")
                }
                if (details) {
                    Text("許可後は送信元名を候補に使います。「記録を始める」を押すまで記録しません。開始後はアプリ名・ID、時刻、掲載状態、終了理由、照合用IDを保存します。")
                    Text("タイトルと本文はアプリごとにオンにした後の新着分のみ。認証コードなどを含む場合があります。画像は保存しません。")
                    Text("停止や権限解除で新しい記録が止まります。保存済みの記録はここで消去できます。「あとで」も最初の記録から30日で消えます。")
                }
            }
        }
        if (agreed && !state.access) item {
            Text("端末の設定で LockCanvas の通知アクセスを許可してから、ここに戻ってください。")
            AccessSettings()
            TextButton(onClick = cancel) { Text("キャンセル") }
        }
        if (state.access && !agreed) item {
            Text("アクセスを取り消すには端末の設定を開きます。")
            AccessSettings()
        }
        if (!agreed && android.os.Build.VERSION.SDK_INT >= 34) item {
            val context = androidx.compose.ui.platform.LocalContext.current
            var enabled by remember { mutableStateOf(LaterMark.enabled(context)) }
            Text("周囲の人にも保留があると分かります。ロック専用のライブ壁紙にだけ白い点を表示します。ホーム兼用・アクセスなしの場合は非表示です。",
                style = MaterialTheme.typography.bodySmall)
            Check("「あとで」があるときに点を表示", enabled) {
                LaterMark.set(context, it)
                enabled = it
            }
        }
        if (!agreed && rows.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text("この端末の記録を消去", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                Text("記録中は消去後も新しい通知を保存します。")
                TextButton(onClick = {
                    confirm = "すべての記録${rows.countLabel()}を消去します。" to { store.deleteAll() }
                }) { Text("すべて消去 · ${rows.countLabel()}", color = MaterialTheme.colorScheme.error) }
            }
            rows.groupBy { it.packageName }.forEach { (pkg, group) ->
                item {
                    TextButton(onClick = {
                        confirm = "${group.first().label}（$pkg）の記録${group.countLabel()}を消去します。" to { store.deleteApp(pkg) }
                    }) { Text("${group.first().label} の記録を消去 · ${group.countLabel()}") }
                }
            }
        }
        if (editing) {
            item {
                Text("通常の保存期間", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(1, 7).forEach { value ->
                        FilterChip(days == value, { days = value }, { Text("$value 日") })
                    }
                }
                Text("記録するアプリ", style = MaterialTheme.typography.titleMedium)
                Text("タイトルは最大256文字、本文は最大2048文字です。対象を外すと過去の記録も消えます。本文をオフにすると保存済みのタイトルと本文も消えます。",
                    style = MaterialTheme.typography.bodyMedium)
                if (state.candidates.size > 8) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("アプリを検索（選択中 ${selected.size}件）") })
                }
                if (query.isNotBlank() && candidates.isEmpty()) {
                    Text("一致するアプリがありません。")
                } else if (candidates.isEmpty()) {
                    Text("対象のアプリがありません。通知を受け取った後に再確認できます。")
                    TextButton(onClick = { store.refresh() }) { Text("候補を再確認") }
                }
            }
            if (query.isNotEmpty()) item {
                OutlinedButton(onClick = { query = "" }) { Text("絞り込みを解除") }
            }
            items(candidates, key = { it.first }) { (pkg, label) ->
                Card(Modifier.fillMaxWidth()) {
                    Check(label, pkg in selected) {
                        selected = if (it) selected + (pkg to false) else selected - pkg
                    }
                    Text(pkg, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
                    if (pkg in selected) Check("タイトルと本文も保存", selected[pkg] == true) {
                        selected = selected + (pkg to it)
                    }
                }
            }
            item {
                if (starting && !state.connected) Text("通知サービスに未接続です。アクセスと接続を再確認してください。")
                Button(onClick = { save() }, enabled = if (starting) {
                    selected.isNotEmpty() && state.connected && state.access
                } else selected != state.targets || days != state.days) {
                    Text(if (starting) "記録を始める" else if (selected.isEmpty()) "対象をすべて外して停止" else "設定を保存")
                }
                TextButton(onClick = cancel) { Text("キャンセル") }
            }
        }
        if (state.access && agreed) item {
            Text("キャンセルしても端末の許可は変わりません。アクセスを取り消すには端末の設定を開きます。")
            AccessSettings()
        }
    }
    confirm?.let { (message, execute) ->
        ConfirmRemoval(message, { confirm = null }) {
            confirm = null
            execute()
        }
    }
}
