package com.lockcanvas.app.notifications

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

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

data class HistoryGap(
    val id: Long = 0,
    val fromAt: Long,
    val untilAt: Long? = null,
)

internal data class Source(val packageName: String, val textAllowed: Boolean)

internal data class Consent(
    val id: Int = 1,
    val days: Int = 7,
    val startedAt: Long? = null,
    val lastConfirmed: Long? = null,
    val running: Boolean = false,
    val generation: Long = 0,
    val salt: String = java.util.UUID.randomUUID().toString(),
)

internal class HistoryDatabase(context: Context, name: String? = "lockcanvas-history.db") :
    SQLiteOpenHelper(context, name, null, 1) {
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
        error("History migration required from $oldVersion to $newVersion")
    }
}

internal class HistoryDao(private val helper: HistoryDatabase) {
    private val db get() = helper.writableDatabase
    private val expired = "((heldAt IS NULL AND normalExpiry<=?) OR createdAt<=?)"

    private fun <T> read(sql: String, vararg args: String, convert: Cursor.() -> T): List<T> =
        db.rawQuery(sql, args).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.convert()) }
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
        running = flag("running"),
        generation = requireNotNull(number("generation")),
        salt = requireNotNull(text("salt")),
    )

    private fun values(value: Consent) = ContentValues().apply {
        put("id", value.id)
        put("days", value.days)
        put("startedAt", value.startedAt)
        put("lastConfirmed", value.lastConfirmed)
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
    )

    private fun values(value: HistoryGap) = ContentValues().apply {
        put("fromAt", value.fromAt)
        put("untilAt", value.untilAt)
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

    fun endGap(now: Long) {
        db.execSQL("UPDATE HistoryGap SET untilAt=? WHERE untilAt IS NULL", arrayOf(now))
    }

    fun expireGaps(old: Long) {
        db.delete("HistoryGap", "untilAt<=?", arrayOf(old.toString()))
    }

    fun clearGaps() {
        db.delete("HistoryGap", null, null)
    }
}
