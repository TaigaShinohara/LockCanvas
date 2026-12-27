package com.lockcanvas.app.ui.history

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import com.lockcanvas.app.BuildConfig
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.notifications.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The isolated instrumentation build reports only timing boundaries, never
// text, ids or counts. The timestamp ends at Compose draw, before presentation.
internal object HistoryDrawTiming {
    var input: (() -> Unit)? = null
    var draw: ((Boolean) -> Unit)? = null
}

private fun Modifier.timedResult(empty: Boolean): Modifier =
    if (BuildConfig.BUILD_TYPE != "uiTest") this else drawWithContent {
        drawContent()
        HistoryDrawTiming.draw?.invoke(empty)
    }

private val timestamp = DateTimeFormatter.ofPattern("M月d日 HH:mm")
private val minute = DateTimeFormatter.ofPattern("HH:mm")
private val second = DateTimeFormatter.ofPattern("HH:mm:ss")
private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())
internal fun Long.stamp() = local().format(timestamp)
internal fun Long.date() = local().toLocalDate()
private fun LocalDate.name(today: LocalDate) = when (this) {
    today -> "今日"
    today.minusDays(1) -> "昨日"
    else -> format(DateTimeFormatter.ofPattern("M月d日"))
}

internal fun HistoryRow.status() = when {
    unknown -> "状態不明"
    active -> "掲載中"
    absent -> "再確認時に通知なし"
    else -> "消えた通知"
}

internal fun CaptureState.status() = when {
    failed -> "保存エラー。端末の空き容量を確認してください"
    !access -> "通知へのアクセスなし"
    targets.isEmpty() -> "記録対象なし"
    !recording -> when (gaps.firstOrNull { it.untilAt == null }?.reason) {
        GapReason.DISCONNECTED -> "接続中断のため記録を停止中"
        GapReason.FAILED -> "保存失敗のため記録を停止中"
        GapReason.CLOCK -> "時刻変更のため記録を停止中"
        GapReason.OVERLOAD -> "受信集中のため記録を停止中"
        GapReason.ACCESS -> "通知アクセスが途切れたため記録を停止中"
        else -> "記録を停止中"
    }
    connected -> sessionAt?.let { "記録中・今回 ${it.stamp()}から" } ?: "記録中"
    gaps.any { it.untilAt == null } -> "接続が途切れています"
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
    Text("今探す", style = MaterialTheme.typography.titleMedium)
    Text("Pixel では以前から「通知履歴」がオンなら、過去24時間の通知を確認できます。設定 → 通知 → 通知履歴を開きます。", style = MaterialTheme.typography.bodyMedium)
    if (!unavailable) OutlinedButton(onClick = {
        unavailable = runCatching {
            activity.startActivity(Intent("android.settings.NOTIFICATION_HISTORY"))
        }.isFailure
    }) { Text("端末の通知履歴を開く") }
    else Text("直接開けませんでした。端末の設定で「通知履歴」を検索してください。")
}

internal fun HistoryGap.description(): String {
    val label = when (reason) {
        GapReason.CLOCK -> return "端末の時刻変更・記録範囲は不明です"
        GapReason.MANUAL -> "手動停止"
        GapReason.EMPTY -> "対象なし"
        GapReason.ACCESS -> "通知アクセスなし"
        GapReason.DISCONNECTED -> "接続中断"
        GapReason.OVERLOAD -> "受信集中"
        GapReason.FAILED -> "保存失敗"
        GapReason.UNKNOWN -> "理由不明"
    }
    val note = if (reason == GapReason.MANUAL || reason == GapReason.EMPTY) "記録なし" else "記録に抜けの可能性"
    return "$label ${fromAt.stamp()}〜${untilAt?.stamp() ?: "現在"}・$note"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchFilters(
    state: CaptureState, today: LocalDate, filter: HistoryFilter, update: (HistoryFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    filter.trend?.let { Text(it.description(), style = MaterialTheme.typography.bodyMedium) }
    val app = filter.app?.let { state.candidates[it] ?: it }
    val day = filter.day?.let { "更新日　${it.name(today)}" }
    if (!expanded && (app != null || day != null)) {
        Text(listOfNotNull(app, day).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
    }
    OutlinedTextField(
        filter.query, {
            if (BuildConfig.BUILD_TYPE == "uiTest") HistoryDrawTiming.input?.invoke()
            update(filter.copy(query = it))
        }, Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(if (state.counts.text > 0) "アプリ名・保存した言葉で検索" else "アプリ名で検索") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(!filter.removed && !filter.later, {
            update(filter.copy(removed = false, uncertain = false, later = false))
        }, { Text("すべて") })
        FilterChip(filter.removed, {
            update(filter.copy(removed = !filter.removed, uncertain = false))
        }, { Text("消えた通知") })
        FilterChip(filter.later, {
            update(filter.switchLater())
        }, { Text("あとで") })
        TextButton(onClick = { expanded = !expanded }) { Text("絞り込み ${filter.conditions}") }
        if (filter.conditions > 0) TextButton(onClick = {
            update(HistoryFilter(later = filter.later, removed = filter.removed, uncertain = filter.uncertain))
        }) { Text("条件を解除") }
    }
    if (filter.removed) {
        Text(if (filter.uncertain) "終了を確認できなかった通知です。"
            else "終了を確認した通知です。送信元の取り消しも含みます。", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { update(filter.copy(uncertain = !filter.uncertain)) }) {
            Text(if (filter.uncertain) "消えた通知に戻る" else "別の候補を見る（再確認時になし・状態不明）")
        }
    }
    if (expanded) {
        val apps = state.byApp.keys.toList()
        fun label(pkg: String) = state.candidates[pkg] ?: pkg
        val period = if (filter.later) "全保留期間" else "直近${state.days}日"
        val dates = (0L..30L).map { today.minusDays(it) }
        Text(if (filter.trend != null) "日付を選ぶと傾向の条件を外し、更新日で探します。"
            else "日付は通知の更新日です。", style = MaterialTheme.typography.bodyMedium)
        FlowRow {
            Choice(filter.day?.name(today) ?: filter.trend?.window?.dateLabel() ?: period,
                listOf(period) + dates.map { it.name(today) }) {
                update(filter.copy(day = dates.getOrNull(it - 1), trend = null))
            }
            Choice(filter.app?.let(::label) ?: "すべてのアプリ",
                listOf("すべてのアプリ") + apps.map { "${label(it)}\n$it" }) {
                update(filter.copy(app = apps.getOrNull(it - 1)))
            }
        }
    }
}

@Composable
internal fun HistoryList(
    store: CaptureStore, state: CaptureState, pages: HistoryPages, now: Long,
    scroll: LazyListState, filter: HistoryFilter, reload: () -> Unit, update: (HistoryFilter) -> Unit,
    select: (Long) -> Unit, settings: () -> Unit,
) {
    val today = now.date()
    val shown = remember(pages.rows, now, filter, state.days) { filter.scope(pages.rows, now, state.days) }
    val duplicates = remember(shown) { shown.groupingBy { it.packageName to it.updatedAt / 60000 }.eachCount() }
    val gaps = remember(state.gaps, filter.day, filter.trend, filter.later, state.days, now) {
        state.gaps.filter { filter.intersects(it, now, state.days) }
    }
    val fresh = pages.arrivals?.let { it != state.arrivals } == true
    var expanded by remember { mutableStateOf(false) }
    LazyColumn(
        state = scroll, contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item("status") {
            Column {
                if (!filter.later && state.counts.held > 0) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(state.status(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { update(HistoryFilter(later = true)) }) { Text("あとでを見る") }
                    }
                } else Text(state.status(), style = MaterialTheme.typography.bodyMedium)
                if (state.stale) Text("記録が変わりました。内容を再確認してください。")
                if (state.failed || state.recording && !state.connected) {
                    TextButton(onClick = { store.refresh() }) { Text("再確認") }
                }
                gaps.firstOrNull()?.let { Text(it.description(), style = MaterialTheme.typography.bodySmall) }
                if (gaps.size > 1) TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "閉じる" else "ほかの未記録・未確認期間を見る")
                }
                if (expanded) gaps.drop(1).forEach { Text(it.description()) }
            }
        }
        if (state.revision == 0L) {
            item("initial") { Text("記録を確認中…") }
            return@LazyColumn
        }
        if (state.counts.total == 0) {
            item("empty") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StandardHistory()
                    if (state.failed) return@Column
                    HorizontalDivider()
                    Text("次から残す", style = MaterialTheme.typography.titleMedium)
                    Text("記録開始後の対象アプリの通知だけが残ります。開始前の通知は取り込めません。")
                    Button(onClick = settings) { Text("記録の設定へ") }
                }
            }
            return@LazyColumn
        }
        item("filters") {
            Column {
                SearchFilters(state, today, filter, update)
                if (pages.hiddenHeld) {
                    Text("絞り込みで非表示の保留があります")
                    TextButton(onClick = { update(HistoryFilter(later = true)) }) { Text("すべて見る") }
                }
                if (fresh) TextButton(onClick = reload) { Text("新しい記録を見る") }
            }
        }
        if (!pages.loading && shown.isEmpty() && !pages.more) item("none") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("この条件の記録はありません", Modifier.timedResult(true), style = MaterialTheme.typography.titleMedium)
                state.startedAt?.let { Text("記録の開始　${it.stamp()}") }
                Text("現在の対象 ${state.targets.size}アプリ・本文あり ${state.targets.values.count { it }}アプリ")
                filter.app?.let {
                    when (state.targets[it]) {
                        null -> Text("このアプリは現在、記録対象外です。")
                        false -> Text("現在、このアプリの本文は保存していません。")
                        true -> Unit
                    }
                }
                if (filter.later) Text("「あとで」は最初の記録から最長30日間残ります。")
                Text("開始前や対象外の通知、保存期限を過ぎた記録、保存していない言葉は見つかりません。")
                if (filter != HistoryFilter()) OutlinedButton(onClick = { update(HistoryFilter()) }) { Text("すべての条件を解除") }
                StandardHistory()
            }
        }
        itemsIndexed(shown, key = { _, row -> row.id }) { index, row ->
            val repeated = (duplicates[row.packageName to row.updatedAt / 60000] ?: 0) > 1
            if (row.compactSummary()) {
                Column(Modifier.fillMaxWidth().then(if (index == 0) Modifier.timedResult(false) else Modifier)
                    .heightIn(min = 48.dp).clickable { select(row.id) }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    val time = row.updatedAt.local().format(if (repeated) second else minute)
                    Text("${row.updatedAt.date().name(today)} $time　${row.label}", style = MaterialTheme.typography.bodyMedium)
                    Text("$SUMMARY_NOTE · ${row.status()}", style = MaterialTheme.typography.bodySmall)
                }
                return@itemsIndexed
            }
            Card(if (index == 0) Modifier.fillMaxWidth().timedResult(false) else Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().clickable { select(row.id) }.padding(start = 12.dp, top = 8.dp, end = 12.dp)) {
                    val time = row.updatedAt.local().format(if (repeated) second else minute)
                    Text("${row.updatedAt.date().name(today)} $time　${row.label}", style = MaterialTheme.typography.titleMedium)
                    if (filter.trend != null) Text("初回記録　${row.createdAt.stamp()}", style = MaterialTheme.typography.bodySmall)
                    if (row.matchSource(filter.query) == "保留時の本文に一致") Text("保留時の本文に一致", style = MaterialTheme.typography.labelMedium)
                    Text(row.excerpt(filter.query), maxLines = if (LocalDensity.current.fontScale >= 1.6f) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(row.status(), SUMMARY_NOTE.takeIf { row.summary },
                        "受信順 #${row.id}".takeIf { repeated }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    if (repeated && !row.textAllowed) Text("保存内容だけでは区別できません")
                }
                HoldButton(store, row, now)
            }
        }
        if (pages.loading) item("loading") {
            TextButton(onClick = { pages.cancelled = true; pages.loading = false }) { Text("検索中・取り消す") }
        } else if (pages.more) item("more") {
            OutlinedButton(onClick = { pages.cancelled = false; pages.loading = true }) {
                Text(if (shown.isEmpty()) "再検索" else "続きを見る")
            }
        }
    }
}
