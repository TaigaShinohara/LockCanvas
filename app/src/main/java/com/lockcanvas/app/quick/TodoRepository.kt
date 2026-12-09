package com.lockcanvas.app.quick

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.todoDataStore: DataStore<Preferences> by preferencesDataStore(name = "lock_canvas_todos")
private val TODOS_JSON_KEY = stringPreferencesKey("todos_json")

/**
 * ToDo persistence (DataStore, same approach as DesignRepository). Every write also refreshes
 * the lock-screen notification so the app, the notification buttons and the tiles stay in sync.
 */
class TodoRepository private constructor(private val context: Context) {

    val todos: Flow<List<TodoItem>> = context.todoDataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { TodoOps.decode(it[TODOS_JSON_KEY]) }

    suspend fun current(): List<TodoItem> = todos.first()

    suspend fun add(title: String): Boolean {
        var added = false
        update { list ->
            val next = TodoOps.add(list, title, UUID.randomUUID().toString(), System.currentTimeMillis())
            added = next.size > list.size
            next
        }
        return added
    }

    suspend fun setDone(id: String, done: Boolean) = update { TodoOps.setDone(it, id, done) }

    suspend fun rename(id: String, title: String) = update { TodoOps.rename(it, id, title) }

    suspend fun remove(id: String) = update { TodoOps.remove(it, id) }

    suspend fun clearDone() = update { TodoOps.clearDone(it) }

    private suspend fun update(transform: (List<TodoItem>) -> List<TodoItem>) {
        var result: List<TodoItem> = emptyList()
        context.todoDataStore.edit { prefs ->
            result = transform(TodoOps.decode(prefs[TODOS_JSON_KEY]))
            prefs[TODOS_JSON_KEY] = TodoOps.encode(result)
        }
        QuickNotifications.postTodo(context, result)
    }

    companion object {
        @Volatile private var instance: TodoRepository? = null

        fun getInstance(context: Context): TodoRepository = instance ?: synchronized(this) {
            instance ?: TodoRepository(context.applicationContext).also { instance = it }
        }
    }
}
