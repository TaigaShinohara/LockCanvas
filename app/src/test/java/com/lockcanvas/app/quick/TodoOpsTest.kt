package com.lockcanvas.app.quick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoOpsTest {

    private fun list(vararg titles: String): List<TodoItem> =
        titles.mapIndexed { i, t -> TodoItem(id = "id$i", title = t, createdAt = i.toLong()) }

    @Test
    fun add_trimsAndCollapsesWhitespace() {
        val result = TodoOps.add(emptyList(), "  牛乳   を\t買う  ", "a", 10L)
        assertEquals(1, result.size)
        assertEquals("牛乳 を 買う", result[0].title)
        assertFalse(result[0].done)
        assertEquals(10L, result[0].createdAt)
    }

    @Test
    fun add_ignoresBlankTitle() {
        assertTrue(TodoOps.add(emptyList(), "   \n ", "a", 0L).isEmpty())
    }

    @Test
    fun add_capsTitleLength() {
        val result = TodoOps.add(emptyList(), "x".repeat(500), "a", 0L)
        assertEquals(TodoOps.MAX_TITLE_LENGTH, result[0].title.length)
    }

    @Test
    fun add_stopsAtMaxItems() {
        val full = (0 until TodoOps.MAX_ITEMS).map { TodoItem("id$it", "t$it") }
        assertEquals(full, TodoOps.add(full, "one more", "new", 0L))
    }

    @Test
    fun add_rejectsDuplicateId() {
        val one = TodoOps.add(emptyList(), "a", "same", 0L)
        assertEquals(one, TodoOps.add(one, "b", "same", 1L))
    }

    @Test
    fun setDone_onlyChangesTarget() {
        val result = TodoOps.setDone(list("a", "b"), "id1", true)
        assertFalse(result[0].done)
        assertTrue(result[1].done)
    }

    @Test
    fun rename_blankKeepsOriginal() {
        val original = list("a")
        assertEquals(original, TodoOps.rename(original, "id0", "   "))
        assertEquals("b", TodoOps.rename(original, "id0", " b ")[0].title)
    }

    @Test
    fun removeAndClearDone() {
        val items = TodoOps.setDone(list("a", "b", "c"), "id1", true)
        assertEquals(listOf("a", "c"), TodoOps.clearDone(items).map { it.title })
        assertEquals(listOf("a", "b"), TodoOps.remove(items, "id2").map { it.title })
    }

    @Test
    fun encodeDecode_roundTrips() {
        val items = TodoOps.setDone(list("a", "日本語"), "id0", true)
        assertEquals(items, TodoOps.decode(TodoOps.encode(items)))
    }

    @Test
    fun decode_toleratesMissingOrBrokenData() {
        assertTrue(TodoOps.decode(null).isEmpty())
        assertTrue(TodoOps.decode("").isEmpty())
        assertTrue(TodoOps.decode("not json").isEmpty())
    }

    @Test
    fun notificationModel_nullWhenNothingPending() {
        assertNull(QuickNotificationModel.todo(emptyList(), true))
        val allDone = TodoOps.setDone(list("a"), "id0", true)
        assertNull(QuickNotificationModel.todo(allDone, true))
    }

    @Test
    fun notificationModel_showsFirstThreePendingAndCountsRest() {
        val items = TodoOps.setDone(list("a", "b", "c", "d", "e"), "id0", true)
        val model = QuickNotificationModel.todo(items, contentOnLockScreen = false)!!
        assertEquals(4, model.pendingCount)
        assertEquals(listOf("b", "c", "d"), model.shown.map { it.title })
        assertEquals(1, model.hiddenCount)
        assertFalse(model.contentOnLockScreen)
    }

    @Test
    fun buttonLabel_truncatesLongTitles() {
        assertEquals("短い", QuickNotificationModel.buttonLabel("短い"))
        val label = QuickNotificationModel.buttonLabel("あいうえおかきくけこさしす")
        assertEquals(QuickNotificationModel.BUTTON_LABEL_MAX, label.length)
        assertTrue(label.endsWith("…"))
    }

    @Test
    fun appFilter_matchesLabelOrPackageIgnoringCase() {
        val apps = listOf(AppEntry("Pay App", "com.example.pay"), AppEntry("Camera", "com.example.cam"))
        assertEquals(apps, AppFilter.filter(apps, "  "))
        assertEquals(listOf(apps[0]), AppFilter.filter(apps, "PAY"))
        assertEquals(listOf(apps[1]), AppFilter.filter(apps, "example.cam"))
        assertTrue(AppFilter.filter(apps, "zzz").isEmpty())
    }
}
