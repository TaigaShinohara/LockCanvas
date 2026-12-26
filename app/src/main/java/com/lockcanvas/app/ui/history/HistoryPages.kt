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
    val all: Boolean = later,
    val uncertain: Boolean = false,
) {
    val conditions get() = listOf(query.isNotBlank(), app != null, day != null).count { it }

    fun scope(rows: List<HistoryRow>, now: Long, days: Int) = rows.filter { includes(it, now, days) }

    fun includes(row: HistoryRow, now: Long, days: Int) =
        row.expiresAt > now && (!later || row.held) && (app == null || row.packageName == app) &&
            (!removed || if (uncertain) row.absent || row.unknown else row.reason != null) &&
            (if (day != null) row.updatedAt.date() == day else later || all || row.updatedAt >= now - days * DAY)

    fun intersects(gap: HistoryGap, now: Long, days: Int): Boolean {
        if (gap.reason == GapReason.CLOCK) return true
        val zone = ZoneId.systemDefault()
        val from = day?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
            ?: now - (if (later || all) 30 else days) * DAY
        val end = day?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        return (gap.untilAt ?: Long.MAX_VALUE) > from && (end == null || gap.fromAt < end)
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
            val batch = store.page(state.revision, loaded.lastOrNull(), filter.query) {
                filter.includes(it, now, state.days) && filter.matches(it)
            } ?: return@LaunchedEffect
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
    LaunchedEffect(pages, state.revision) {
        if (filter.later && (filter.conditions > 0 || filter.removed) && state.counts.held > 0) {
            pages.hiddenHeld = store.page(state.revision) {
                it.held && (!filter.includes(it, now, state.days) || !filter.matches(it))
            }?.isNotEmpty() == true
        }
    }
    return pages
}
