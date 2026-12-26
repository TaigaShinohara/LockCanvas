package com.lockcanvas.app.notifications

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.CancellationSignal

internal const val DAY = 86_400_000L

data class HistoryRow(
    val id: Long = 0,
    val packageName: String,
    val label: String,
    val postedAt: Long,
    val updatedAt: Long,
    val createdAt: Long,
    val normalExpiry: Long,
    val title: String? = null,
    val body: String? = null,
    val textAllowed: Boolean = false,
    val truncated: Boolean = false,
    val summary: Boolean = false,
    val active: Boolean = true,
    val unknown: Boolean = false,
    val reason: Int? = null,
    val heldAt: Long? = null,
    val heldUpdatedAt: Long? = null,
    val heldTitle: String? = null,
    val heldBody: String? = null,
    val heldTruncated: Boolean = false,
    val canOpen: Boolean = false,
    val matchId: String = "",
    val groupId: String? = null,
) {
    val held get() = heldAt != null
    val expiresAt get() = if (held) createdAt + 30 * DAY else normalExpiry
    val absent get() = !unknown && !active && reason == null

    internal fun holdAt(now: Long) = if (held || now >= expiresAt) this else copy(
        heldAt = now, heldUpdatedAt = updatedAt, heldTitle = title, heldBody = body,
        heldTruncated = truncated,
    )

    internal fun releaseAt(now: Long, confirm: Boolean): HistoryRow? = when {
        now >= normalExpiry -> if (confirm) null else this
        else -> copy(heldAt = null, heldUpdatedAt = null, heldTitle = null, heldBody = null,
            heldTruncated = false)
    }

    internal fun configure(targets: Map<String, Boolean>, days: Int, now: Long): HistoryRow? {
        val allowed = targets[packageName] ?: return null
        val row = copy(normalExpiry = createdAt + DAY * days)
        if (now >= expiresAt || now >= row.expiresAt) return null
        return if (allowed) row else row.copy(
            textAllowed = false, body = null, title = null, truncated = false,
            heldTitle = null, heldBody = null, heldTruncated = false,
        )
    }
}

enum class GapReason { UNKNOWN, MANUAL, EMPTY, DISCONNECTED, ACCESS, FAILED, OVERLOAD, CLOCK }

data class HistoryCounts(
    val total: Int = 0,
    val summaries: Int = 0,
    val held: Int = 0,
    val text: Int = 0,
    val shortens: Int = 0,
    val shortensText: Int = 0,
    val shortensSummaries: Int = 0,
    val heldText: Int = 0,
    val nextExpiry: Long? = null,
    val heldUntil: Long? = null,
    val nextShortening: Long? = null,
    val nextHeldNormalExpiry: Long? = null,
) {
    operator fun plus(other: HistoryCounts) = HistoryCounts(
        total + other.total, summaries + other.summaries, held + other.held,
        text + other.text, shortens + other.shortens,
        shortensText + other.shortensText, shortensSummaries + other.shortensSummaries,
        heldText + other.heldText,
        listOfNotNull(nextExpiry, other.nextExpiry).minOrNull(),
        listOfNotNull(heldUntil, other.heldUntil).maxOrNull(),
        listOfNotNull(nextShortening, other.nextShortening).minOrNull(),
        listOfNotNull(nextHeldNormalExpiry, other.nextHeldNormalExpiry).minOrNull(),
    )
}

data class HistoryGap(
    val id: Long = 0,
    val fromAt: Long,
    val untilAt: Long? = null,
    val reason: GapReason = GapReason.UNKNOWN,
)

internal data class Source(val packageName: String, val textAllowed: Boolean)

internal data class HistoryCriteria(
    val app: String? = null,
    val held: Boolean = false,
    val removed: Boolean = false,
    val uncertain: Boolean = false,
    val updated: TimeSpan? = null,
    val trend: TrendSelection? = null,
) {
    fun includes(row: HistoryRow, now: Long) =
        row.expiresAt > now && (!held || row.held) && (app == null || row.packageName == app) &&
            (!removed || if (uncertain) row.absent || row.unknown else row.reason != null) &&
            (updated == null || row.updatedAt in updated) && (trend == null || trend.includes(row, now))
}

internal data class Consent(
    val id: Int = 1,
    val days: Int = 7,
    val startedAt: Long? = null,
    val lastConfirmed: Long? = null,
    val sessionAt: Long? = null,
    val running: Boolean = false,
    val generation: Long = 0,
    val salt: String = java.util.UUID.randomUUID().toString(),
)

internal class HistoryDatabase(context: Context, name: String? = "lockcanvas-history.db") :
    SQLiteOpenHelper(context, name, null, 2) {
    private val dao = HistoryDao(this)

    fun history() = dao

    fun runInTransaction(block: () -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.rawQuery("PRAGMA secure_delete=ON", null).use {
            check(it.moveToFirst() && it.getInt(0) == 1)
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createV1(db)
        onUpgrade(db, 1, 2)
    }

    internal fun createV1(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE Consent(
                id INTEGER PRIMARY KEY CHECK(id=1),
                days INTEGER NOT NULL CHECK(days IN (1,7)),
                startedAt INTEGER,
                lastConfirmed INTEGER,
                running INTEGER NOT NULL,
                generation INTEGER NOT NULL,
                salt TEXT NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE Source(
                packageName TEXT NOT NULL PRIMARY KEY,
                textAllowed INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE HistoryGap(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fromAt INTEGER NOT NULL,
                untilAt INTEGER
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE HistoryRow(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                packageName TEXT NOT NULL,
                label TEXT NOT NULL,
                postedAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                normalExpiry INTEGER NOT NULL,
                title TEXT,
                body TEXT,
                textAllowed INTEGER NOT NULL,
                truncated INTEGER NOT NULL,
                summary INTEGER NOT NULL,
                active INTEGER NOT NULL,
                unknown INTEGER NOT NULL,
                reason INTEGER,
                heldAt INTEGER,
                heldUpdatedAt INTEGER,
                heldTitle TEXT,
                heldBody TEXT,
                heldTruncated INTEGER NOT NULL,
                canOpen INTEGER NOT NULL,
                matchId TEXT NOT NULL,
                groupId TEXT,
                CHECK(textAllowed=1 OR (title IS NULL AND body IS NULL AND heldTitle IS NULL AND heldBody IS NULL)),
                CHECK(heldAt IS NOT NULL OR (heldTitle IS NULL AND heldBody IS NULL))
            )
        """.trimIndent())
        db.execSQL("CREATE UNIQUE INDEX active_key ON HistoryRow(matchId) WHERE active=1")
        db.execSQL("CREATE INDEX latest ON HistoryRow(updatedAt DESC, id DESC)")
        db.execSQL("CREATE INDEX normal_expiry ON HistoryRow(normalExpiry) WHERE heldAt IS NULL")
        db.execSQL("CREATE INDEX oldest ON HistoryRow(createdAt)")
        db.execSQL("CREATE INDEX gap_end ON HistoryGap(untilAt)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // SQLiteOpenHelper wraps the entire upgrade (including user_version) in one transaction.
        check(oldVersion == 1 && newVersion == 2)
        db.execSQL("ALTER TABLE Consent ADD COLUMN sessionAt INTEGER")
        db.execSQL("ALTER TABLE HistoryGap ADD COLUMN reason TEXT NOT NULL DEFAULT 'UNKNOWN'")
        db.execSQL("CREATE INDEX children ON HistoryRow(groupId) WHERE summary=0")
        db.execSQL("CREATE INDEX by_app ON HistoryRow(packageName)")
    }
}

// Independent rollback switches for a corrective build. Both paths keep v2,
// consent, expiration, visibility and confirmation rules.
internal class HistoryDao(
    private val helper: HistoryDatabase,
    private val useKeyset: Boolean = true,
    private val useAggregates: Boolean = true,
) {
    private val db get() = helper.writableDatabase
    private val expired = "((heldAt IS NULL AND normalExpiry<=?) OR createdAt<=?)"

    private fun <T> read(
        sql: String, vararg args: String, signal: CancellationSignal? = null, convert: Cursor.() -> T,
    ): List<T> {
        signal?.throwIfCanceled()
        return db.rawQuery(sql, args, signal).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.convert()) }
        }
    }

    private fun Cursor.number(name: String): Long? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getLong(index)
    }

    private fun Cursor.text(name: String): String? = getString(getColumnIndexOrThrow(name))
    private fun Cursor.flag(name: String) = getInt(getColumnIndexOrThrow(name)) != 0

    private fun Cursor.readConsent() = Consent(
        id = requireNotNull(number("id")?.toInt()),
        days = requireNotNull(number("days")?.toInt()),
        startedAt = number("startedAt"),
        lastConfirmed = number("lastConfirmed"),
        sessionAt = number("sessionAt"),
        running = flag("running"),
        generation = requireNotNull(number("generation")),
        salt = requireNotNull(text("salt")),
    )

    private fun values(value: Consent) = ContentValues().apply {
        put("id", value.id)
        put("days", value.days)
        put("startedAt", value.startedAt)
        put("lastConfirmed", value.lastConfirmed)
        put("sessionAt", value.sessionAt)
        put("running", value.running)
        put("generation", value.generation)
        put("salt", value.salt)
    }

    private fun Cursor.readSource() = Source(
        packageName = requireNotNull(text("packageName")),
        textAllowed = flag("textAllowed"),
    )

    private fun values(value: Source) = ContentValues().apply {
        put("packageName", value.packageName)
        put("textAllowed", value.textAllowed)
    }

    private fun Cursor.readHistoryGap() = HistoryGap(
        id = requireNotNull(number("id")),
        fromAt = requireNotNull(number("fromAt")),
        untilAt = number("untilAt"),
        reason = GapReason.valueOf(requireNotNull(text("reason"))),
    )

    private fun values(value: HistoryGap) = ContentValues().apply {
        put("fromAt", value.fromAt)
        put("untilAt", value.untilAt)
        put("reason", value.reason.name)
    }

    private fun Cursor.readHistoryRow() = HistoryRow(
        id = requireNotNull(number("id")),
        packageName = requireNotNull(text("packageName")),
        label = requireNotNull(text("label")),
        postedAt = requireNotNull(number("postedAt")),
        updatedAt = requireNotNull(number("updatedAt")),
        createdAt = requireNotNull(number("createdAt")),
        normalExpiry = requireNotNull(number("normalExpiry")),
        title = text("title"),
        body = text("body"),
        textAllowed = flag("textAllowed"),
        truncated = flag("truncated"),
        summary = flag("summary"),
        active = flag("active"),
        unknown = flag("unknown"),
        reason = number("reason")?.toInt(),
        heldAt = number("heldAt"),
        heldUpdatedAt = number("heldUpdatedAt"),
        heldTitle = text("heldTitle"),
        heldBody = text("heldBody"),
        heldTruncated = flag("heldTruncated"),
        canOpen = flag("canOpen"),
        matchId = requireNotNull(text("matchId")),
        groupId = text("groupId"),
    )

    private fun values(value: HistoryRow) = ContentValues().apply {
        put("packageName", value.packageName)
        put("label", value.label)
        put("postedAt", value.postedAt)
        put("updatedAt", value.updatedAt)
        put("createdAt", value.createdAt)
        put("normalExpiry", value.normalExpiry)
        put("title", value.title)
        put("body", value.body)
        put("textAllowed", value.textAllowed)
        put("truncated", value.truncated)
        put("summary", value.summary)
        put("active", value.active)
        put("unknown", value.unknown)
        put("reason", value.reason)
        put("heldAt", value.heldAt)
        put("heldUpdatedAt", value.heldUpdatedAt)
        put("heldTitle", value.heldTitle)
        put("heldBody", value.heldBody)
        put("heldTruncated", value.heldTruncated)
        put("canOpen", value.canOpen)
        put("matchId", value.matchId)
        put("groupId", value.groupId)
    }

    fun consent(): Consent? = read("SELECT * FROM Consent WHERE id=1") { readConsent() }.singleOrNull()

    fun save(value: Consent) {
        check(db.replaceOrThrow("Consent", null, values(value)) > 0)
    }

    fun sources(): List<Source> = read("SELECT * FROM Source") { readSource() }

    fun clearSources() {
        db.delete("Source", null, null)
    }

    fun addSources(value: List<Source>) {
        value.forEach { db.insertOrThrow("Source", null, values(it)) }
    }

    fun rows(): List<HistoryRow> =
        read("SELECT * FROM HistoryRow ORDER BY updatedAt DESC, id DESC") { readHistoryRow() }

    // Keyset rather than OFFSET. Explicit first comparison permits an index seek on old SQLite.
    fun page(
        now: Long, after: HistoryRow? = null, limit: Int = 50, query: String = "",
        criteria: HistoryCriteria = HistoryCriteria(), signal: CancellationSignal? = null,
    ): List<HistoryRow> {
        require(limit in 1..256)
        if (!useKeyset) {
            val all = rows().filter { it.expiresAt > now }
            val children = all.filterNot { it.summary }.mapNotNull { it.groupId }.toSet()
            return all.asSequence().filter {
                after == null || it.updatedAt < after.updatedAt ||
                    (it.updatedAt == after.updatedAt && it.id < after.id)
            }.filterNot { it.summary && !it.held && it.groupId in children }
                .filter { criteria.includes(it, now) }.take(limit).toList()
        }
        val cutoff = now - 30 * DAY
        val before = if (after == null) "" else
            "AND r.updatedAt<=${after.updatedAt} AND (r.updatedAt<${after.updatedAt} OR r.id<${after.id})"
        // Only a literal, case-invariant substring can reject candidates.
        // Mixed or case-sensitive scripts still use the Kotlin comparison for the full term.
        val literal = literalPart.find(query.trim())?.value
        val predicate = if (literal == null) "" else """
            AND (instr(r.label, ?1) OR (r.textAllowed=1 AND (
                instr(r.title, ?1) OR instr(r.body, ?1) OR
                (r.heldAt IS NOT NULL AND (instr(r.heldTitle, ?1) OR instr(r.heldBody, ?1)))
            )))
        """
        val scope = buildString {
            if (criteria.app != null) append(" AND r.packageName=?")
            if (criteria.held) append(" AND r.heldAt IS NOT NULL")
            if (criteria.removed) append(if (criteria.uncertain)
                " AND (r.unknown=1 OR (r.active=0 AND r.reason IS NULL))" else " AND r.reason IS NOT NULL")
            criteria.updated?.let { append(" AND r.updatedAt>=${it.start} AND r.updatedAt<${it.end}") }
            criteria.trend?.let { append(" AND ${it.predicate(now)}") }
        }
        return read("""
            SELECT r.* FROM HistoryRow r
            WHERE (r.heldAt IS NOT NULL OR r.normalExpiry>$now) AND r.createdAt>$cutoff
              $before $predicate $scope
              AND (r.summary=0 OR r.heldAt IS NOT NULL OR NOT EXISTS (
                SELECT 1 FROM HistoryRow child
                WHERE child.groupId=r.groupId AND child.summary=0 AND child.createdAt>$cutoff
                  AND (child.heldAt IS NOT NULL OR child.normalExpiry>$now)
              ))
            ORDER BY r.updatedAt DESC, r.id DESC LIMIT $limit
        """, *listOfNotNull(literal, criteria.app).toTypedArray(), signal = signal) { readHistoryRow() }
    }

    private val literalPart = Regex("[ぁ-ゖァ-ヺ一-鿿ー0-9_!%+]+")

    private fun List<TimeSpan>.createdWithin() = joinToString(" OR ", "(", ")") {
        "(r.createdAt>=${it.start} AND r.createdAt<${it.end})"
    }

    private fun TrendSelection.predicate(now: Long) =
        "r.summary=0 AND r.normalExpiry>$now AND r.createdAt<=$now AND ${spans.createdWithin()}"

    /** No text, titles, notification identifiers or order of events are read for trends. */
    fun trends(window: TrendWindow, now: Long, signal: CancellationSignal? = null): List<SenderTrend> {
        val columns = TimeBand.entries.joinToString { "SUM(${window.bands.getValue(it).createdWithin()})" }
        return read("""
            SELECT r.packageName, $columns FROM HistoryRow r
            WHERE ${TrendSelection(window).predicate(now)} AND r.createdAt>${now - 30 * DAY}
            GROUP BY r.packageName ORDER BY COUNT(*) DESC, r.packageName
        """, signal = signal) {
            SenderTrend(getString(0), TimeBand.entries.associateWith { getInt(it.ordinal + 1) })
        }
    }

    private fun referenceCounts(now: Long) = rows().filter { it.expiresAt > now }
        .groupBy { it.packageName }.mapValues { (_, entries) ->
            val shortening = entries.filter { !it.held && it.createdAt <= now - DAY }
            val held = entries.filter { it.held }
            HistoryCounts(
                entries.size, entries.count { it.summary }, held.size, entries.count { it.textAllowed },
                shortening.size, shortening.count { it.textAllowed }, shortening.count { it.summary },
                held.count { it.textAllowed }, entries.minOf { it.expiresAt }, held.maxOfOrNull { it.expiresAt },
                entries.filter { !it.held && it.createdAt > now - DAY }.minOfOrNull { it.createdAt + DAY },
                held.filter { it.normalExpiry > now }.minOfOrNull { it.normalExpiry },
            )
        }

    fun counts(now: Long): Map<String, HistoryCounts> = if (!useAggregates) referenceCounts(now) else read("""
        SELECT packageName, COUNT(*), SUM(summary), COUNT(heldAt), SUM(textAllowed),
               SUM(heldAt IS NULL AND createdAt<=${now - DAY}),
               SUM(heldAt IS NULL AND createdAt<=${now - DAY} AND textAllowed=1),
               SUM(heldAt IS NULL AND createdAt<=${now - DAY} AND summary=1),
               SUM(heldAt IS NOT NULL AND textAllowed=1),
               MIN(CASE WHEN heldAt IS NULL THEN normalExpiry ELSE createdAt+${30 * DAY} END),
               MAX(CASE WHEN heldAt IS NOT NULL THEN createdAt+${30 * DAY} END),
               MIN(CASE WHEN heldAt IS NULL AND createdAt>${now - DAY} THEN createdAt+$DAY END),
               MIN(CASE WHEN heldAt IS NOT NULL AND normalExpiry>$now THEN normalExpiry END)
        FROM HistoryRow WHERE (heldAt IS NOT NULL OR normalExpiry>$now) AND createdAt>${now - 30 * DAY}
        GROUP BY packageName
    """) {
        getString(0) to HistoryCounts(getInt(1), getInt(2), getInt(3), getInt(4), getInt(5),
            getInt(6), getInt(7), getInt(8), getLong(9), if (isNull(10)) null else getLong(10),
            if (isNull(11)) null else getLong(11), if (isNull(12)) null else getLong(12))
    }.toMap()

    fun configure(days: Int, now: Long) {
        db.execSQL("DELETE FROM HistoryRow WHERE packageName NOT IN (SELECT packageName FROM Source)")
        db.execSQL("""
            UPDATE HistoryRow SET textAllowed=0, title=NULL, body=NULL, truncated=0,
                heldTitle=NULL, heldBody=NULL, heldTruncated=0
            WHERE textAllowed=1 AND packageName IN (SELECT packageName FROM Source WHERE textAllowed=0)
        """)
        db.execSQL("UPDATE HistoryRow SET normalExpiry=createdAt+? WHERE normalExpiry!=createdAt+?",
            arrayOf(days * DAY, days * DAY))
        expire(now, now - 30 * DAY)
    }

    fun unresolved() = read("SELECT * FROM HistoryRow WHERE active=1 OR unknown=1") { readHistoryRow() }

    fun activeKeys(id: Long?, pkg: String?): List<String> {
        val where = when {
            id != null -> " AND id=?"
            pkg != null -> " AND packageName=?"
            else -> ""
        }
        return read("SELECT matchId FROM HistoryRow WHERE active=1$where",
            *listOfNotNull(id?.toString() ?: pkg).toTypedArray()) { getString(0) }
    }

    fun clear(packageName: String? = null) {
        if (packageName == null) db.delete("HistoryRow", null, null)
        else db.delete("HistoryRow", "packageName=?", arrayOf(packageName))
    }

    fun row(id: Long): HistoryRow? =
        read("SELECT * FROM HistoryRow WHERE id=?", id.toString()) { readHistoryRow() }.singleOrNull()

    fun active(key: String): HistoryRow? =
        read("SELECT * FROM HistoryRow WHERE active=1 AND matchId=?", key) { readHistoryRow() }.singleOrNull()

    fun add(value: HistoryRow): Long {
        require(value.id == 0L)
        return db.insertOrThrow("HistoryRow", null, values(value))
    }

    fun update(value: HistoryRow) {
        check(db.update("HistoryRow", values(value), "id=?", arrayOf(value.id.toString())) == 1)
    }

    fun delete(id: Long) {
        db.delete("HistoryRow", "id=?", arrayOf(id.toString()))
    }

    fun expiringActive(now: Long, old: Long): List<String> =
        read("SELECT matchId FROM HistoryRow WHERE active=1 AND $expired", now.toString(), old.toString()) {
            requireNotNull(text("matchId"))
        }

    fun expire(now: Long, old: Long) {
        db.delete("HistoryRow", expired, arrayOf(now.toString(), old.toString()))
    }

    fun interrupt() {
        db.execSQL("UPDATE HistoryRow SET active=0, unknown=1, canOpen=0 WHERE active=1")
    }

    fun gaps(): List<HistoryGap> = read("SELECT * FROM HistoryGap ORDER BY id DESC") { readHistoryGap() }

    fun addGap(value: HistoryGap) {
        db.insertOrThrow("HistoryGap", null, values(value))
    }

    fun beginGap(at: Long, reason: GapReason) {
        val open = read("SELECT * FROM HistoryGap WHERE untilAt IS NULL ORDER BY id DESC") { readHistoryGap() }
        if (open.size == 1 && open.single().reason == reason && open.single().fromAt <= at) return
        endGap(at)
        addGap(HistoryGap(fromAt = at, reason = reason))
    }

    fun endGap(now: Long) {
        db.execSQL("""
            UPDATE HistoryGap SET untilAt=?, reason=CASE WHEN fromAt>? THEN 'CLOCK' ELSE reason END
            WHERE untilAt IS NULL
        """, arrayOf(now, now))
    }

    fun expireGaps(old: Long) {
        db.delete("HistoryGap", "untilAt<=?", arrayOf(old.toString()))
        db.execSQL("UPDATE HistoryGap SET fromAt=? WHERE fromAt<?", arrayOf(old, old))
        db.execSQL("""
            UPDATE Consent SET startedAt=MAX(startedAt,?), sessionAt=MAX(sessionAt,?),
                lastConfirmed=MAX(lastConfirmed,?)
            WHERE startedAt<? OR sessionAt<? OR lastConfirmed<?
        """, Array(6) { old })
    }

    fun clearGaps() {
        db.delete("HistoryGap", null, null)
    }
}
