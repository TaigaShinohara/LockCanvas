package com.lockcanvas.app.notifications

import java.time.LocalDate
import java.time.ZoneId

internal enum class TrendPeriod(val label: String) {
    TODAY("今日"), YESTERDAY("昨日"), WEEK("直近7日");

    fun window(today: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = when (this) {
        TODAY -> TrendWindow(today, today, zone)
        YESTERDAY -> TrendWindow(today.minusDays(1), today.minusDays(1), zone)
        WEEK -> TrendWindow(today.minusDays(6), today, zone)
    }
}

internal enum class TimeBand(val hour: Int) {
    NIGHT(0), MORNING(6), AFTERNOON(12), EVENING(18);
    val label get() = "${hour}〜${hour + 6}時"
}

internal data class TimeSpan(val start: Long, val end: Long) {
    operator fun contains(at: Long) = at >= start && at < end
    fun intersects(gap: HistoryGap) = gap.fromAt < end && (gap.untilAt ?: Long.MAX_VALUE) > start
}

/** SQLite localtime and a fixed 24 h UTC offset both fail on some DST boundaries.
 * Resolve the actual civil intervals once and share them with the drill-down. */
internal data class TrendWindow(val first: LocalDate, val last: LocalDate, val zone: ZoneId) {
    init {
        require(last >= first && last <= first.plusDays(6))
    }

    private fun LocalDate.at(hour: Int) =
        atStartOfDay().plusHours(hour.toLong()).atZone(zone).toInstant().toEpochMilli()

    val span = TimeSpan(first.at(0), last.at(24))
    val bands = TimeBand.entries.associateWith { band ->
        generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.map {
            TimeSpan(it.at(band.hour), it.at(band.hour + 6))
        }.toList()
    }
}

internal data class TrendSelection(val window: TrendWindow, val band: TimeBand? = null) {
    val spans = if (band == null) listOf(window.span) else window.bands.getValue(band)

    fun includes(row: HistoryRow, now: Long) =
        !row.summary && row.normalExpiry > now && row.createdAt <= now && spans.any { row.createdAt in it }
}

internal data class SenderTrend(val packageName: String, val counts: Map<TimeBand, Int>) {
    val total = counts.values.sum()
}
