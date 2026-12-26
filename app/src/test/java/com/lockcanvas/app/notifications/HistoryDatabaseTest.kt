package com.lockcanvas.app.notifications

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryDatabaseTest {
    @Test fun sameKeyRepostInterruptionAndExpiry() {
        val db = HistoryDatabase(RuntimeEnvironment.getApplication(), null)
        try {
            val dao = db.history()
            val row = HistoryRow(packageName = "pkg", label = "模擬", postedAt = 0,
                createdAt = 0, updatedAt = 0, normalExpiry = DAY, matchId = "key")
            val id = dao.add(row.holdAt(0))
            dao.update(requireNotNull(dao.active("key")).copy(active = false, reason = 2))
            assertNull(dao.active("key"))
            val second = dao.add(row)
            assertNotEquals(id, second)
            assertEquals(listOf("key"), dao.expiringActive(DAY, DAY - 30 * DAY))
            dao.interrupt()
            assertTrue(requireNotNull(dao.row(second)).unknown)
            dao.expire(DAY, DAY - 30 * DAY)
            assertEquals(id, dao.rows().single().id)
            dao.expire(30 * DAY, 0)
            assertTrue(dao.rows().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun consentAndHistoryRollbackTogether() {
        HistoryDatabase(RuntimeEnvironment.getApplication(), null).use { db ->
            val dao = db.history()
            val granted = Consent(running = true, generation = 4, startedAt = 1, lastConfirmed = 2)
            val source = Source("pkg", true)
            val row = HistoryRow(packageName = "pkg", label = "模擬", postedAt = 1, createdAt = 1,
                updatedAt = 2, normalExpiry = DAY, title = "配達", body = "模擬", textAllowed = true,
                matchId = "key", groupId = "group").holdAt(3)
            db.runInTransaction {
                dao.save(granted)
                dao.addSources(listOf(source))
                dao.add(row)
            }
            val id = dao.rows().single().id
            assertThrows(IllegalStateException::class.java) {
                db.runInTransaction {
                    dao.clearSources()
                    dao.delete(id)
                    dao.save(granted.copy(running = false))
                    error("rollback")
                }
            }
            assertEquals(granted, dao.consent())
            assertEquals(listOf(source), dao.sources())
            assertEquals(row.copy(id = id), dao.row(id))
            dao.addGap(HistoryGap(fromAt = 3))
            dao.endGap(4)
            assertEquals(4L, dao.gaps().single().untilAt)
            dao.expireGaps(4)
            assertTrue(dao.gaps().isEmpty())
        }
    }
}
