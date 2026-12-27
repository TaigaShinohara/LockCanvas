package com.lockcanvas.app.ui.history

import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyListState
import com.lockcanvas.app.notifications.*
import java.time.LocalDate
import java.time.ZoneId

internal data class HistoryFilter(
    val later: Boolean = false,
    val query: String = "",
    val app: String? = null,
    val day: LocalDate? = null,
    val removed: Boolean = false,
    val uncertain: Boolean = false,
    val trend: TrendSelection? = null,
) {
    val conditions get() = listOf(query.isNotBlank(), app != null, day != null, trend != null).count { it }

    fun switchLater() = copy(later = !later, removed = false, uncertain = false, trend = null)

    fun criteria(now: Long, days: Int): HistoryCriteria {
        val updated = when {
            day != null -> {
                val zone = ZoneId.systemDefault()
                TimeSpan(day.atStartOfDay(zone).toInstant().toEpochMilli(),
                    day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            }
            later || trend != null -> null
            else -> TimeSpan(now - days * DAY, Long.MAX_VALUE)
        }
        return HistoryCriteria(app, later, removed, uncertain, updated, trend)
    }

    fun scope(rows: List<HistoryRow>, now: Long, days: Int): List<HistoryRow> {
        val scope = criteria(now, days)
        return rows.filter { scope.includes(it, now) }
    }

    fun includes(row: HistoryRow, now: Long, days: Int) = criteria(now, days).includes(row, now)

    fun intersects(gap: HistoryGap, now: Long, days: Int): Boolean {
        if (gap.reason == GapReason.CLOCK) return true
        if (trend != null) return trend.spans.any { it.intersects(gap) }
        val range = criteria(now, days).updated ?: TimeSpan(now - 30 * DAY, Long.MAX_VALUE)
        return range.intersects(gap)
    }

    fun matches(row: HistoryRow) = query.isBlank() || row.matchSource(query) != null
}

private fun HistoryRow.match(query: String): Pair<String, String>? {
    val term = query.trim().takeIf { it.isNotEmpty() } ?: return null
    if (label.contains(term, true)) return "送信元に一致" to label
    if (!textAllowed) return null
    fun find(title: String?, body: String?) =
        listOfNotNull(title, body).firstOrNull { it.contains(term, true) }
    find(title, body)?.let { return "最新の本文に一致" to it }
    if (held) find(heldTitle, heldBody)?.let { return "保留時の本文に一致" to it }
    return null
}

internal fun HistoryRow.matchSource(query: String) = match(query)?.first

internal fun HistoryRow.compactSummary() =
    summary && !held && (!textAllowed || (title.isNullOrBlank() && body.isNullOrBlank()))

internal const val SUMMARY_NOTE = "まとめ通知・傾向の集計対象外"

internal fun HistoryRow.excerpt(query: String): String {
    if (!textAllowed) return "本文は保存していません"
    val hit = match(query)?.second?.takeUnless { it == label }
    if (hit != null) {
        val start = (hit.indexOf(query.trim(), ignoreCase = true) - 6).coerceAtLeast(0)
        return (if (start > 0) "…" else "") + hit.substring(start).replace('\n', ' ')
    }
    return listOfNotNull(title, body).firstOrNull(String::isNotBlank) ?: "本文を取得できませんでした"
}

// Only retained in the unlocked composition. Keep the loaded pages alive under detail.
internal class HistoryPages {
    var rows by mutableStateOf(emptyList<HistoryRow>())
    var arrivals by mutableStateOf<Long?>(null)
    var loading by mutableStateOf(true)
    var cancelled by mutableStateOf(false)
    var more by mutableStateOf(true)
    var hiddenHeld by mutableStateOf(false)
}

private class Anchor {
    var rowId: Long? = null
    var index = 0
    var offset = 0
}

@Composable
internal fun rememberPages(
    store: CaptureStore, state: CaptureState, filter: HistoryFilter, now: Long, reload: Int, scroll: LazyListState,
): HistoryPages {
    val anchor = remember(filter, reload) { Anchor() }
    val pages = remember(filter, state.contents, state.days, reload) { HistoryPages() }
    LaunchedEffect(pages, pages.loading) {
        if (!pages.loading && pages.rows.isNotEmpty()) {
            snapshotFlow { scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    anchor.index = index
                    anchor.offset = offset
                    anchor.rowId = pages.rows.getOrNull(index - 2)?.id
                }
        }
    }
    LaunchedEffect(pages, pages.loading, state.revision) {
        if (!pages.loading || state.counts.total == 0) return@LaunchedEffect
        val initial = pages.arrivals == null
        val restore = initial && (anchor.index > 0 || anchor.offset > 0)
        val loaded = pages.rows.toMutableList()
        do {
            val batch = store.page(state.revision, loaded.lastOrNull(), filter.query,
                criteria = filter.criteria(now, state.days), matches = filter::matches)
            if (batch == null || !pages.loading) {
                if (state.revision == store.state.value.revision) pages.loading = false
                return@LaunchedEffect
            }
            loaded.addAll(batch)
            pages.more = batch.size == 50
            // Load only enough to cover the former viewport after an invalidation.
        } while (restore && pages.more && loaded.size < anchor.index + 4)
        if (initial) pages.arrivals = state.arrivals
        pages.rows = loaded
        if (restore) {
            // The status and search occupy the first two items.
            val index = loaded.indexOfFirst { it.id == anchor.rowId }
            scroll.requestScrollToItem(if (index < 0) anchor.index else index + 2, anchor.offset)
        }
        pages.loading = false
    }
    LaunchedEffect(pages, pages.loading, state.revision) {
        if (!pages.loading && !pages.cancelled && filter.later &&
            (filter.conditions > 0 || filter.removed) && state.counts.held > 0) {
            // A completed page already tells us whether any held records were hidden.
            // For long result sets stop at the first excluded hold.
            val scope = filter.criteria(now, state.days)
            pages.hiddenHeld = if (!pages.more && pages.arrivals == state.arrivals) {
                pages.rows.size < state.counts.held
            } else store.page(state.revision, criteria = HistoryCriteria(held = true), limit = 1) {
                !scope.includes(it, now) || !filter.matches(it)
            }?.isNotEmpty() == true
        }
    }
    return pages
}
