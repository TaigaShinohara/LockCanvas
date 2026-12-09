package com.lockcanvas.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OptionalFeature(val key: String) {
    WALLPAPER_CALENDAR("wallpaper_calendar"),
    WIDGET_CALENDAR("widget_calendar"),
    WALLPAPER_WEATHER("wallpaper_weather"),
    WIDGET_WEATHER("widget_weather"),
    CALENDAR_TITLES("calendar_titles"),
    TILT("tilt"),
    CHARGING_ANIMATION("charging_animation"),
    QUICK_NOTIFICATION("quick_notification"),
    QUICK_TODO_ON_LOCKSCREEN("quick_todo_on_lockscreen"),
}

class FeatureSettings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("optional_features", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(
        OptionalFeature.entries.filterTo(mutableSetOf()) { prefs.getBoolean(it.key, false) }.toSet(),
    )
    val enabled = _enabled.asStateFlow()

    init {
        val legacy = context.getSharedPreferences("widget_state", Context.MODE_PRIVATE)
        if (legacy.contains("next_event_text")) legacy.edit().remove("next_event_text").apply()
    }

    @Synchronized
    fun setEnabled(feature: OptionalFeature, enabled: Boolean) {
        prefs.edit().putBoolean(feature.key, enabled).apply()
        _enabled.value = if (enabled) _enabled.value + feature else _enabled.value - feature
    }

    companion object {
        @Volatile private var instance: FeatureSettings? = null

        fun getInstance(context: Context): FeatureSettings = instance ?: synchronized(this) {
            instance ?: FeatureSettings(context.applicationContext).also { instance = it }
        }
    }
}
