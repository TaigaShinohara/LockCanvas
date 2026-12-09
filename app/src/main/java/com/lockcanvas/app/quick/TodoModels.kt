package com.lockcanvas.app.quick

import com.lockcanvas.app.data.LockCanvasJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class TodoItem(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val createdAt: Long = 0L,
)

/** Pure list operations for ToDo items. No Android dependencies, so they are unit-tested. */
object TodoOps {
    const val MAX_TITLE_LENGTH = 80
    const val MAX_ITEMS = 200

    /** Trims, collapses whitespace runs into one space and caps the length. */
    fun normalizeTitle(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE_LENGTH).trim()

    fun add(list: List<TodoItem>, rawTitle: String, id: String, now: Long): List<TodoItem> {
        val title = normalizeTitle(rawTitle)
        if (title.isEmpty() || list.size >= MAX_ITEMS || list.any { it.id == id }) return list
        return list + TodoItem(id = id, title = title, done = false, createdAt = now)
    }

    fun setDone(list: List<TodoItem>, id: String, done: Boolean): List<TodoItem> =
        list.map { if (it.id == id) it.copy(done = done) else it }

    fun rename(list: List<TodoItem>, id: String, rawTitle: String): List<TodoItem> {
        val title = normalizeTitle(rawTitle)
        if (title.isEmpty()) return list
        return list.map { if (it.id == id) it.copy(title = title) else it }
    }

    fun remove(list: List<TodoItem>, id: String): List<TodoItem> = list.filterNot { it.id == id }

    fun clearDone(list: List<TodoItem>): List<TodoItem> = list.filterNot { it.done }

    fun pending(list: List<TodoItem>): List<TodoItem> = list.filterNot { it.done }

    fun encode(list: List<TodoItem>): String = LockCanvasJson.encodeToString(list)

    /** Unreadable or missing data yields an empty list; it never throws. */
    fun decode(raw: String?): List<TodoItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { LockCanvasJson.decodeFromString<List<TodoItem>>(raw) }
            .getOrDefault(emptyList())
    }
}

/** What the ToDo notification should show. Null from [QuickNotificationModel.todo] means "no notification". */
data class TodoNotificationModel(
    val pendingCount: Int,
    val shown: List<TodoItem>,
    val hiddenCount: Int,
    val contentOnLockScreen: Boolean,
)

object QuickNotificationModel {
    const val MAX_SHOWN = 3
    const val BUTTON_LABEL_MAX = 10

    fun todo(todos: List<TodoItem>, contentOnLockScreen: Boolean): TodoNotificationModel? {
        val pending = TodoOps.pending(todos)
        if (pending.isEmpty()) return null
        val shown = pending.take(MAX_SHOWN)
        return TodoNotificationModel(pending.size, shown, pending.size - shown.size, contentOnLockScreen)
    }

    /** Notification buttons are narrow; long titles are cut with an ellipsis. */
    fun buttonLabel(title: String): String =
        if (title.length <= BUTTON_LABEL_MAX) title else title.take(BUTTON_LABEL_MAX - 1) + "…"
}

data class AppEntry(val label: String, val packageName: String)

object AppFilter {
    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim()
        if (q.isEmpty()) return apps
        return apps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }
}
