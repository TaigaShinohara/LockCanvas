package com.lockcanvas.app.ui.history

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.notifications.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())
internal fun Long.stamp() = local().format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
private fun Long.date() = local().toLocalDate()
private fun LocalDate.name(today: LocalDate) = when (this) {
    today -> "今日"
    today.minusDays(1) -> "昨日"
    else -> format(DateTimeFormatter.ofPattern("M月d日"))
}

internal data class HistoryFilter(
    val later: Boolean = false,
    val query: String = "",
    val app: String? = null,
    val day: LocalDate? = null,
    val removed: Boolean = false,
    val all: Boolean = later,
) {
    fun scope(rows: List<HistoryRow>, now: Long, days: Int) = rows.filter {
        it.expiresAt > now && (!later || it.held) && (app == null || it.packageName == app) &&
            (!removed || it.reason != null) &&
            (if (day != null) it.updatedAt.date() == day else all || it.updatedAt >= now - days * DAY)
    }

    fun matches(row: HistoryRow): Boolean {
        val term = query.trim()
        return row.label.contains(term, ignoreCase = true) ||
            row.savedWords().any { it.contains(term, ignoreCase = true) }
    }
}

internal fun HistoryRow.savedWords() = if (!textAllowed) emptyList()
    else listOfNotNull(title, body, heldTitle, heldBody).filter(String::isNotBlank)

internal fun HistoryRow.status() = when {
    unknown -> "状態不明"
    active -> "掲載中"
    absent -> "再確認時に通知なし"
    else -> "消去を確認"
}

internal fun CaptureState.status() = when {
    failed -> "保存エラー。端末の空き容量を確認してください"
    !access -> "通知へのアクセスなし"
    targets.isEmpty() -> "記録対象なし"
    !recording -> "記録を停止中"
    connected -> "記録中"
    gap -> "接続が途切れています"
    else -> "接続の準備中"
}

@Composable
private fun Choice(title: String, choices: List<String>, select: (Int) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { show = true }) { Text("$title ▾") }
        DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
            choices.forEachIndexed { index, label ->
                DropdownMenuItem(text = { Text(label) }, onClick = { show = false; select(index) })
            }
        }
    }
}

@Composable
private fun StandardHistory() {
    val activity = checkNotNull(LocalActivity.current)
    var unavailable by remember { mutableStateOf(false) }
    Text("すでに消した通知を探す", style = MaterialTheme.typography.titleMedium)
    Text("Pixel では以前から「通知履歴」がオンなら、過去24時間の通知を確認できます。設定 → 通知 → 通知履歴を開きます。", style = MaterialTheme.typography.bodyMedium)
    if (!unavailable) OutlinedButton(onClick = {
        unavailable = runCatching {
            activity.startActivity(Intent("android.settings.NOTIFICATION_HISTORY"))
        }.isFailure
    }) { Text("端末の通知履歴を開く") }
    else Text("直接開けませんでした。端末の設定で「通知履歴」を検索してください。")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryList(
    store: CaptureStore, state: CaptureState, rows: List<HistoryRow>, now: Long,
    scroll: LazyListState, filter: HistoryFilter, update: (HistoryFilter) -> Unit,
    select: (Long) -> Unit, settings: () -> Unit,
) {
    val today = now.date()
    val scope = remember(rows, filter.copy(query = ""), now, state.days) {
        filter.scope(rows, now, state.days)
    }
    val shown = remember(scope, filter.query) { scope.filter(filter::matches) }
    val duplicates = remember(shown) { shown.groupingBy { it.packageName to it.updatedAt / 60000 }.eachCount() }
    val apps = remember(rows, state.targets, state.candidates) {
        state.targets.keys.associateWith { state.candidates[it] ?: it } + rows.associate { it.packageName to it.label }
    }
    val dates = remember(rows, today) {
        (listOf(today, today.minusDays(1)) + rows.map { it.updatedAt.date() }).distinct()
    }
    var expanded by remember { mutableStateOf(false) }
    LazyColumn(
        state = scroll, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item("status") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOfNotNull(state.status(), state.startedAt?.let { "${it.stamp()} から" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.failed || state.recording && !state.connected) {
                    TextButton(onClick = { store.refresh() }) { Text("再確認") }
                }
                if (state.gaps.isNotEmpty()) {
                    val gap = state.gaps.first()
                    Text("${gap.fromAt.stamp()} 〜 ${gap.untilAt?.stamp() ?: "現在"}\nこの間の通知が抜けている可能性があります。",
                        style = MaterialTheme.typography.bodyMedium)
                    if (state.gaps.size > 1) TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "閉じる" else "ほかの未確認期間を見る")
                    }
                    if (expanded) state.gaps.drop(1).forEach {
                        Text("${it.fromAt.stamp()} 〜 ${it.untilAt?.stamp() ?: "現在"}")
                    }
                }
                if (rows.isEmpty() && !state.recording) {
                    StandardHistory()
                    HorizontalDivider()
                    Text("今から選んだアプリの通知を記録できます。開始前の通知は取り込めません。")
                    Button(onClick = settings) { Text("記録の設定へ") }
                }
            }
        }
        item("filters") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(!filter.later, { update(HistoryFilter()) }, { Text("履歴") })
                    FilterChip(filter.later, { update(HistoryFilter(later = true)) }, { Text("あとで") })
                }
                OutlinedTextField(
                    filter.query, { update(filter.copy(query = it)) }, Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (scope.any { it.savedWords().isNotEmpty() }) "アプリ名・保存した言葉で検索" else "アプリ名で検索") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
                )
                val recent = "直近${state.days}日"
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Choice(filter.day?.name(today) ?: if (filter.all) "全期間" else recent,
                        listOf(recent, "全期間") + dates.map { it.name(today) }) {
                        update(filter.copy(day = dates.getOrNull(it - 2), all = it == 1))
                    }
                    Choice(filter.app?.let { apps[it] ?: it } ?: "すべてのアプリ",
                        listOf("すべてのアプリ") + apps.map { (pkg, label) -> "$label\n$pkg" }) {
                        update(filter.copy(app = apps.keys.elementAtOrNull(it - 1)))
                    }
                    FilterChip(filter.removed, { update(filter.copy(removed = !filter.removed)) }, { Text("消去を確認") })
                    if (filter != HistoryFilter(later = filter.later)) {
                        TextButton(onClick = { update(HistoryFilter(later = filter.later)) }) { Text("条件を解除") }
                    }
                }
            }
        }
        if (shown.isEmpty()) item("none") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("この条件の記録はありません", style = MaterialTheme.typography.titleMedium)
                Text("記録対象　" + state.targets.keys.joinToString("、") { apps[it] ?: it }.ifEmpty { "未選択" })
                if (filter.later) Text("履歴で「あとで」を選ぶと、最初の記録から30日間ここに残ります。")
                if (rows.isNotEmpty() || state.recording) StandardHistory()
            }
        }
        if (shown.isNotEmpty()) item("quiet-help") {
            Text("「音・振動の設定」で同じ種類の通知をまとめてサイレントにできます。配達なども含まれる場合はご注意ください。元に戻すには「デフォルト」を選びます。",
                style = MaterialTheme.typography.bodySmall)
        }
        itemsIndexed(shown, key = { _, row -> row.id }) { index, row ->
            if (shown.getOrNull(index - 1)?.updatedAt?.date() != row.updatedAt.date()) {
                Text(row.updatedAt.date().name(today), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            val repeated = (duplicates[row.packageName to row.updatedAt / 60000] ?: 0) > 1
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().clickable { select(row.id) }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val time = row.updatedAt.local().format(DateTimeFormatter.ofPattern(if (repeated) "HH:mm:ss" else "HH:mm"))
                    Text("$time　${row.label}", style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(row.status(), "まとめ通知".takeIf { row.summary },
                        "受信順 #${row.id}".takeIf { repeated }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    Text(row.savedWords().firstOrNull() ?: if (row.textAllowed) "本文を取得できませんでした" else "本文は保存していません",
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (repeated && row.savedWords().isEmpty()) {
                        Text("保存内容だけでは区別できません", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                FlowRow(Modifier.padding(horizontal = 8.dp)) {
                    HoldButton(store, row, now)
                    QuietShortcut(store, row)
                }
            }
        }
    }
}
