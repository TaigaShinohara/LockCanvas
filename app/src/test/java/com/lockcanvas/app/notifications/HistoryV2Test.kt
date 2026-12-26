package com.lockcanvas.app.notifications

import android.app.Application
import android.database.sqlite.SQLiteException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryV2Test {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val row = HistoryRow(packageName = "fixture", label = "模擬", postedAt = 1,
        createdAt = 1, updatedAt = 2, normalExpiry = 7 * DAY + 1, title = "配達",
        body = "配送中", textAllowed = true, matchId = "key", groupId = "group")

    @Test fun v1RollbackRetryPreservesConsentAndHeldText() {
        val name = "fixture-${java.util.UUID.randomUUID()}.db"
        HistoryDatabase(app, name).use { helper ->
            app.openOrCreateDatabase(name, 0, null).use { db ->
                helper.createV1(db)
                db.execSQL("INSERT INTO Consent VALUES (1,7,1,2,0,11,'salt')")
                db.execSQL("INSERT INTO Source VALUES ('fixture',1)")
                db.execSQL("INSERT INTO HistoryGap VALUES (1,2,3)")
                db.execSQL("CREATE INDEX by_app ON Source(packageName)")
                db.version = 1
            }
            assertThrows(SQLiteException::class.java) { helper.writableDatabase }
            app.openOrCreateDatabase(name, 0, null).use { db ->
                assertEquals(1, db.version)
                db.rawQuery("SELECT * FROM Consent", null).use { assertEquals(-1, it.getColumnIndex("sessionAt")) }
                db.execSQL("DROP INDEX by_app")
                db.execSQL("""
                    INSERT INTO HistoryRow VALUES
                    (42,'fixture','模擬',1,2,1,${7 * DAY + 1},'配達','配送中',1,0,0,1,0,NULL,
                     3,2,'配達','配送中',0,0,'key','group')
                """)
            }
            val dao = helper.history()
            assertEquals(Consent(startedAt = 1, lastConfirmed = 2, generation = 11, salt = "salt"), dao.consent())
            assertEquals(listOf(Source("fixture", true)), dao.sources())
            assertEquals(HistoryGap(1, 2, 3), dao.gaps().single())
            assertEquals(row.holdAt(3).copy(id = 42), dao.row(42))
            assertEquals(2, helper.writableDatabase.version)
        }
    }

    @Test fun gapsHaveOneOpenReasonAndRollbackIsExplicit() {
        HistoryDatabase(app, null).use { db ->
            val dao = db.history()
            dao.beginGap(1, GapReason.MANUAL)
            dao.beginGap(2, GapReason.MANUAL)
            dao.beginGap(3, GapReason.ACCESS)
            assertEquals(1, dao.gaps().count { it.untilAt == null })
            assertEquals(3L, dao.gaps().last().untilAt)
            dao.endGap(2)
            assertEquals(GapReason.CLOCK, dao.gaps().first().reason)
            dao.expireGaps(3)
            assertTrue(dao.gaps().isEmpty())
        }
    }

    @Test fun pagesShareGroupVisibilityAndCountsIncludeHiddenRows() {
        HistoryDatabase(app, null).use { db ->
            val dao = db.history()
            val child = dao.add(row.holdAt(3))
            repeat(100) { dao.add(row.copy(matchId = "key$it", groupId = null)) }
            val summary = dao.add(row.copy(summary = true, matchId = "parent"))
            val held = dao.add(row.copy(summary = true, matchId = "held").holdAt(3))
            val now = 2 * DAY
            val pages = generateSequence(dao.page(now)) { page ->
                if (page.size < 50) null else dao.page(now, page.last())
            }.flatten().map { it.id }.toList()
            assertEquals((held downTo child).filterNot { it == summary }, pages)
            val fallback = HistoryDao(db, useKeyset = false, useAggregates = false)
            assertEquals(fallback.page(now), dao.page(now))
            for (at in listOf(1L, DAY, DAY + 1, now, 7 * DAY + 1, 30 * DAY + 1)) {
                assertEquals(fallback.counts(at), dao.counts(at))
            }
            val counts = dao.counts(now).getValue("fixture")
            assertEquals(103, counts.total)
            assertEquals(2, counts.summaries)
            assertEquals(2, counts.held)
            assertEquals(101, counts.shortensText)
            assertEquals(1, counts.shortensSummaries)
            assertEquals(2, counts.heldText)
            dao.addSources(listOf(Source("fixture", false)))
            dao.configure(1, now)
            assertEquals(listOf(held, child), dao.rows().map { it.id })
            assertTrue(dao.rows().all { it.title == null && it.body == null &&
                it.heldTitle == null && it.heldBody == null && !it.textAllowed })
            assertTrue(dao.counts(30 * DAY + 1).isEmpty())
            dao.clearSources()
            dao.configure(7, now)
            assertTrue(dao.rows().isEmpty())
        }
    }
}
