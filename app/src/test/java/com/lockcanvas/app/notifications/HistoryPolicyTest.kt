package com.lockcanvas.app.notifications

import org.junit.Assert.*
import org.junit.Test

class HistoryPolicyTest {
    private val pkg = "com.lockcanvas.fixture"
    private val received = 1200L
    private val change = Change(
        key = "opaque", pkg = pkg, at = received, textAllowed = true,
        title = "予定", body = "明日", canOpen = true, truncated = true,
    )
    private val row = requireNotNull(change.apply(null, "配送", received, 7)).copy(id = 42)

    @Test fun fixtureOnlyAndPersonalSelection() {
        listOf(pkg, "$pkg.chat", "$pkg.shop").forEach {
            assertTrue(permitted(it, "self", "uiTest"))
        }
        assertFalse(permitted("$pkg.fake", "self", "uiTest"))
        assertFalse(permitted(pkg, pkg, "debug"))
        assertFalse(permitted(pkg, "self", "release"))
        assertTrue(permitted("other", "self", "debug"))
    }

    @Test fun updatesKeepOriginalExpiryAndHeldSnapshot() {
        val held = row.holdAt(received + DAY)
        val latest = requireNotNull(change.copy(at = received + 2 * DAY, title = "完了")
            .apply(held, "配送", received + 2 * DAY, 7))
        assertEquals(row.id, latest.id)
        assertEquals(row.normalExpiry, latest.normalExpiry)
        assertEquals(received + 30 * DAY, latest.expiresAt)
        assertEquals("予定", latest.heldTitle)
        assertEquals("完了", latest.title)
        assertEquals(received, latest.heldUpdatedAt)
        assertEquals(latest, latest.holdAt(received + 3 * DAY))
        val released = requireNotNull(latest.releaseAt(received + 4 * DAY, false))
        assertNull(released.heldTitle)
        assertNull(released.heldBody)
        assertEquals(row.normalExpiry, released.expiresAt)
    }

    @Test fun shorteningAndReleaseAreInclusiveAtExpiry() {
        val held = row.holdAt(received)
        assertEquals(held, held.releaseAt(row.normalExpiry, false))
        assertNull(held.releaseAt(row.normalExpiry, true))
        assertFalse(row.holdAt(row.normalExpiry).held)
        val targets = mapOf(pkg to true)
        assertNull(row.configure(targets, 1, received + DAY))
        val short = requireNotNull(held.configure(targets, 1, received + DAY))
        assertEquals(received + DAY, short.normalExpiry)
        assertEquals(held.expiresAt, short.expiresAt)
        assertNull(short.configure(targets, 7, short.expiresAt))
    }

    @Test fun disablingAndReenablingTextNeverBackfillsAnExistingPosting() {
        val off = requireNotNull(row.holdAt(received).configure(mapOf(pkg to false), 7, received))
        assertFalse(off.textAllowed || off.truncated || off.heldTruncated)
        assertNull(off.heldBody)
        assertNull(off.heldTitle)
        val on = requireNotNull(off.configure(mapOf(pkg to true), 7, received))
        val update = requireNotNull(change.apply(on, "配送", received + 2, 7))
        assertNull(update.title)
        assertNull(update.body)
        assertFalse(update.textAllowed)
        assertNull(update.configure(emptyMap(), 7, received + 2))
    }

    @Test fun removalAndRepostDoNotReuseAHeldRow() {
        val removed = requireNotNull(change.copy(reason = 2).apply(row.holdAt(received), "配送", received, 7))
        assertFalse(removed.active || removed.canOpen || removed.absent)
        assertTrue(removed.held)
        val repost = requireNotNull(change.apply(null, "配送", received + 10, 7))
        assertEquals(0L, repost.id)
        assertFalse(repost.held)
        assertEquals(received + 10, repost.createdAt)
    }

    @Test fun limitsAndOpaqueIdentifiers() {
        assertEquals("あ", clipped("あ📦い", 2))
        assertEquals(2048, clipped("文".repeat(2100), 2048)?.length)
        assertNotEquals(fingerprint("one", "key"), fingerprint("two", "key"))
        assertEquals(fingerprint("one", "key"), fingerprint("one", "key"))
    }
}
