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

internal fun HistoryCounts.countLabel() = "全${total}件（個別${total - summaries}、まとめ${summaries}。うち保留${held}）"

internal fun changes(byApp: Map<String, HistoryCounts>, targets: Map<String, Boolean>, days: Int): String {
    var removed = HistoryCounts()
    var shortened = HistoryCounts()
    var cleared = 0
    var held = 0
    byApp.forEach { (pkg, count) ->
        if (pkg !in targets) {
            removed += count
        } else {
            if (days == 1) shortened += HistoryCounts(total = count.shortens, summaries = count.shortensSummaries)
            if (targets[pkg] == false) {
                cleared += count.text - if (days == 1) count.shortensText else 0
                held += count.heldText
            }
        }
    }
    return listOfNotNull(
        if (removed.total > 0) "対象解除で${removed.countLabel()}を消去します。" else null,
        if (shortened.total > 0) "期間短縮で${shortened.countLabel()}を消去します。" else null,
        if (cleared > 0) "残る${cleared}件（うち保留${held}）のタイトルと本文を保留時の分も消去します。" else null,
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
    store: CaptureStore, state: CaptureState, agreed: Boolean,
    agree: () -> Unit, cancel: () -> Unit, done: () -> Unit,
) {
    var selected by remember(state.targets, agreed) { mutableStateOf(state.targets) }
    var days by remember(state.days, agreed) { mutableIntStateOf(state.days) }
    var confirm by remember(selected, days) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var query by remember(agreed) { mutableStateOf("") }
    val returning = !state.recording && state.targets.isNotEmpty() && !agreed
    var manage by remember(returning, state.targets, state.days) { mutableStateOf(false) }
    val editing = state.recording || agreed && state.access || returning && manage
    val candidates = remember(state.candidates, state.targets, agreed, state.recording, query) {
        state.candidates.filterKeys { state.recording || agreed || it in state.targets }
            .toList().filter { (pkg, label) -> label.contains(query, true) || pkg.contains(query, true) }
            .sortedBy { it.second }
    }
    val starting = !state.recording && (agreed || returning && !manage)
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(state.revision) {
        if (saving && (state.failed || state.stale || (starting && !state.connected))) saving = false
        if (saving && state.targets == selected && state.days == days && (!starting || state.recording)) {
            saving = false
            done()
        }
    }
    fun save() {
        val commit = {
            saving = true
            if (starting) store.start(selected, days, state.revision) else store.configure(selected, days, state.revision)
        }
        val warning = changes(state.byApp, selected, days)
        if (warning.isEmpty()) commit() else confirm = warning to commit
    }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(state.stale) { if (state.stale) scroll.scrollToItem(0) }
    LaunchedEffect(agreed, state.recording) { scroll.scrollToItem(0) }
    val footer: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            if (starting && !state.connected) Text("未接続です。アクセスと接続を再確認してください。")
            Text("選択 ${selected.size}アプリ・本文あり ${selected.values.count { it }}・保存${days}日",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth(), enabled = !saving && !state.failed &&
                if (starting) selected.isNotEmpty() && state.connected && state.access
                else selected != state.targets || days != state.days) {
                Text(if (starting && state.targets.isNotEmpty()) "変更して記録を再開" else if (starting) "記録を始める" else if (selected.isEmpty()) "対象をすべて外して停止" else if (manage) "停止したまま保存" else "設定を保存")
            }
            if (starting) TextButton(onClick = cancel) { Text("キャンセル") }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pinned = editing && maxHeight >= 430.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.6f
        Column {
            LazyColumn(modifier = Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(state.status(), style = MaterialTheme.typography.titleMedium)
                    if (state.stale) Text("記録が変わったため実行しませんでした。対象と件数を再確認してください。")
                    if (state.failed || agreed && !state.connected) {
                        TextButton(onClick = { store.refresh() }) { Text("アクセスと接続を再確認") }
                    }
                }
                if (state.recording) item {
                    Text("停止後も記録は期限まで残ります。端末の通知アクセスは別途解除できます。")
                    OutlinedButton(onClick = { store.stop() }) { Text("記録を停止") }
                }
                if (returning) {
                    item {
                        Text(if (manage) "停止したまま設定を変更" else "前回の記録設定",
                            style = MaterialTheme.typography.titleMedium)
                        if (!manage) {
                            Text("対象 ${state.targets.size}アプリ・本文あり ${state.targets.values.count { it }}・保存${state.days}日")
                            Text("再開後の新しい通知から記録します。停止中の通知は取り込めません。")
                        }
                    }
                    if (!manage) {
                        items(state.targets.toList()) { (pkg, body) ->
                            Column {
                                Text(state.candidates[pkg] ?: pkg, style = MaterialTheme.typography.titleSmall)
                                Text(pkg, style = MaterialTheme.typography.bodySmall)
                                Text(if (body) "タイトルと本文も保存" else "タイトルと本文は保存しない")
                            }
                        }
                        item {
                            Text("通知アクセスでは対象外の通知も届きます。保存は選んだアプリだけです。本文には認証コードなどが含まれる場合があります。")
                            when {
                                !state.access -> Text("端末で通知アクセスを許可し、戻ってから再開してください。")
                                !state.connected || state.failed -> Text("接続と記録状態を確認してください。")
                            }
                            if (state.access && (!state.connected || state.failed)) {
                                TextButton(onClick = { store.refresh() }) { Text("接続を再確認") }
                            }
                            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth(),
                                enabled = !saving && !state.failed && state.connected && state.access) {
                                Text("内容を確認して再開")
                            }
                            OutlinedButton(onClick = agree, enabled = !saving && state.access) {
                                Text("対象や期間を変更して再開")
                            }
                            TextButton(onClick = cancel, enabled = !saving) { Text("今はしない") }
                        }
                    }
                    item {
                        TextButton(onClick = {
                            selected = state.targets
                            days = state.days
                            manage = !manage
                        }, enabled = !saving) {
                            Text(if (manage) "変更せず再開の確認に戻る" else "停止したまま設定を変更")
                        }
                    }
                }
                if (!state.recording && !agreed && !returning) item {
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
                if ((state.access || returning) && !agreed) item {
                    if (state.access) Text("アクセスを取り消すには端末の設定を開きます。")
                    AccessSettings()
                }
                if (!agreed) item {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    var enabled by remember { mutableStateOf(LaterMark.enabled(context)) }
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        Check("「あとで」があるときに点を表示", enabled) {
                            LaterMark.set(context, it)
                            enabled = it
                        }
                    }
                    MarkExample(state, enabled)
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
                    if (!pinned) item { footer() }
                }
                if (!agreed && (state.counts.total > 0 || state.gaps.isNotEmpty() || state.startedAt != null)) {
                    item {
                        HorizontalDivider()
                        Text("この端末の記録を消去", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                        Text("一覧で省略したまとめ通知も含みます。記録中は消去後も新しい通知を保存します。")
                        TextButton(onClick = {
                            confirm = "記録${state.counts.countLabel()}と過去の記録期間を消去します。" to { store.deleteAll(state.revision) }
                        }) { Text("すべて消去 · ${state.counts.countLabel()}", color = MaterialTheme.colorScheme.error) }
                    }
                    state.byApp.forEach { (pkg, count) ->
                        item {
                            val label = state.candidates[pkg] ?: pkg
                            TextButton(onClick = {
                                confirm = "$label（$pkg）の記録${count.countLabel()}を消去します。" to { store.deleteApp(pkg, state.revision) }
                            }) { Text("$label の記録を消去 · ${count.countLabel()}") }
                        }
                    }
                }
                if (state.access && agreed) item {
                    Text("キャンセルしても端末の許可は変わりません。アクセスを取り消すには端末の設定を開きます。")
                    AccessSettings()
                }
            }
            if (pinned) footer()
        }
    }
    confirm?.let { (message, execute) ->
        ConfirmRemoval(message, { confirm = null }) {
            confirm = null
            execute()
        }
    }
}
