package com.lockcanvas.app.ui.history

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.notifications.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class TrendState {
    var period by mutableStateOf(TrendPeriod.TODAY)
    var expanded by mutableStateOf(false)
    var selected by mutableStateOf<String?>(null)
    val scroll = LazyListState()
}

internal fun TrendWindow.dateLabel(): String {
    val format = DateTimeFormatter.ofPattern("M月d日")
    return if (first == last) first.format(format) else "${first.format(format)}〜${last.format(format)}"
}

internal fun TrendSelection.description() =
    "初回記録日　${window.dateLabel()}" + (band?.let { "　${it.label}" } ?: "") +
        "・通常期限内の個別通知（取消済みを含む）"

@Composable
private fun StandardNotificationSettings() {
    val activity = checkNotNull(LocalActivity.current)
    var fallback by remember { mutableStateOf(false) }
    Text("通知アクセスを許可しなくても、端末でアプリごとの通知を確認できます。")
    if (fallback) Text("端末の設定 → 通知 → アプリの通知を開いてください。")
    else OutlinedButton(onClick = {
        fallback = listOf("android.settings.ALL_APPS_NOTIFICATION_SETTINGS", "android.settings.NOTIFICATION_SETTINGS")
            .none { action -> runCatching { activity.startActivity(Intent(action)) }.isSuccess }
    }) { Text("端末の通知設定を開く") }
}

@Composable
private fun CountBar(label: String, count: Int, largest: Int, actionLabel: String, action: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = count > 0, onClickLabel = actionLabel, role = Role.Button, onClick = action)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("$label　${count}件", style = MaterialTheme.typography.titleSmall)
        Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (count > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(count.toFloat() / largest)
                .background(MaterialTheme.colorScheme.primary))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryTrends(
    store: CaptureStore, state: CaptureState, now: Long, view: TrendState,
    settings: () -> Unit, open: (HistoryFilter) -> Unit,
) {
    val today = now.date()
    val zone = ZoneId.systemDefault()
    val window = remember(view.period, today, zone) { view.period.window(today, zone) }
    // Keep only the choices in the session. Destroy all counts on leaving the protected screen.
    var report by remember(window, state.revision) { mutableStateOf<List<SenderTrend>?>(null) }
    LaunchedEffect(window, state.revision) {
        if (!state.failed && state.revision > 0) report = store.trends(state.revision, window)
    }
    val senders = report
    if (senders == null && !state.failed) {
        // Do not clamp the saved scroll position to a temporary one-item list.
        Text("集計中…", Modifier.padding(16.dp))
        return
    }
    val cutoff = maxOf(window.span.start, now - state.days * DAY, state.startedAt ?: Long.MIN_VALUE)
    val end = minOf(now, window.span.end)
    val gaps = state.gaps.filter { it.reason == GapReason.CLOCK || window.span.intersects(it) }
    LazyColumn(
        state = view.scroll, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("period") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!state.access) StandardNotificationSettings()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrendPeriod.entries.forEach { period ->
                        FilterChip(view.period == period, onClick = {
                            view.period = period
                            view.selected = null
                            view.expanded = false
                        }, label = { Text(period.label) })
                    }
                }
                Text("残っている記録の件数です。実際に鳴った回数は分かりません。")
                Text(TrendSelection(window).description(), style = MaterialTheme.typography.bodyMedium)
                Text("更新は1件。まとめ通知と通常期限を過ぎた保留は除きます。",
                    style = MaterialTheme.typography.bodySmall)
                Text(state.status(), style = MaterialTheme.typography.bodyMedium)
                if (cutoff > window.span.start && cutoff < end) {
                    Text("保存期間は${state.days}日。対象期間のうち ${cutoff.stamp()} 以降の記録だけを集計します。")
                } else if (cutoff >= end && !state.failed) {
                    Text("通常の保存期間（${state.days}日）と記録開始時刻の範囲外です。")
                }
                gaps.firstOrNull()?.let { Text(it.description(), style = MaterialTheme.typography.bodyMedium) }
                if (gaps.size > 1) {
                    var expanded by remember(window) { mutableStateOf(false) }
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "閉じる" else "ほかの未記録・未確認期間を見る")
                    }
                    if (expanded) gaps.drop(1).forEach { Text(it.description()) }
                }
            }
        }
        when {
            senders == null -> item { OutlinedButton(onClick = { store.refresh() }) { Text("保存状態を再確認") } }
            senders.isEmpty() -> item {
                Column {
                    Text("この期間に集計できる記録はありません。")
                    Text("記録開始後の対象アプリだけが残ります。本文の保存は不要です。")
                    TextButton(onClick = settings) { Text("記録の設定へ") }
                }
            }
            else -> {
                item("senders") {
                    Text("送信元を選んで時間帯を見る", style = MaterialTheme.typography.titleMedium)
                }
                val shown = if (view.expanded) senders else senders.take(3)
                itemsIndexed(shown, key = { _, sender -> "sender:${sender.packageName}" }) { index, sender ->
                    val pkg = sender.packageName
                    val name = state.candidates[pkg] ?: pkg
                    val selected = view.selected == pkg
                    Column {
                        CountBar(name, sender.total, senders.first().total,
                            if (selected) "時間帯を閉じる" else "時間帯を表示") {
                            view.selected = if (selected) null else pkg
                            if (!selected) view.scroll.requestScrollToItem(index + 2)
                        }
                        if (selected) {
                            if (name != pkg) Text(pkg, style = MaterialTheme.typography.bodySmall)
                            fun show(band: TimeBand?) = open(HistoryFilter(app = pkg, trend = TrendSelection(window, band)))
                            OutlinedButton(onClick = { show(null) }) { Text("このアプリの記録を見る（${sender.total}件）") }
                            val peak = sender.counts.values.maxOrNull() ?: 0
                            sender.counts.forEach { (band, count) ->
                                CountBar(band.label, count, peak, "この時間帯の記録を見る") { show(band) }
                            }
                        }
                    }
                }
                if (senders.size > 3) item("more") {
                    TextButton(onClick = {
                        if (view.expanded) view.selected = null
                        view.expanded = !view.expanded
                    }) { Text(if (view.expanded) "上位3件だけ見る" else "すべての送信元を見る（${senders.size}件）") }
                }
            }
        }
    }
}
