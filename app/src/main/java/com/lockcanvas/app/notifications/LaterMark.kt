package com.lockcanvas.app.notifications

import android.app.WallpaperManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Only an expiry instant crosses into the live renderer. Nothing is stored in a design. */
internal object LaterMark {
    private fun prefs(context: Context) = context.getSharedPreferences("later_mark", Context.MODE_PRIVATE)
    private val choice = MutableStateFlow<Boolean?>(null)
    private val until = MutableStateFlow(0L)
    val changes = combine(choice, until) { enabled, deadline ->
        if (enabled == true) deadline else 0L
    }.distinctUntilChanged()

    fun enabled(context: Context): Boolean =
        choice.value ?: prefs(context).getBoolean("enabled", false).also { choice.compareAndSet(null, it) }

    fun set(context: Context, value: Boolean) {
        if (!value) invalidate()
        choice.value = value
        prefs(context).edit().putBoolean("enabled", value).apply()
        if (value) CaptureStore.get(context).refresh()
    }

    fun invalidate() {
        until.value = 0L
    }

    fun update(state: CaptureState) {
        until.value = deadline(state)
    }

    internal fun deadline(state: CaptureState) = if (state.failed || !state.access) 0L
        else state.counts.heldUntil ?: state.rows.filter { it.held }.maxOfOrNull { it.expiresAt } ?: 0L

    fun visible(flags: Int, locked: Boolean, preview: Boolean, deadline: Long, now: Long) =
        flags == WallpaperManager.FLAG_LOCK && locked && !preview && deadline > now
}
