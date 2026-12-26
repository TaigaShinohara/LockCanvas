package com.lockcanvas.app

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.lockcanvas.app.data.OptionalFeature.*
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.CalendarResult
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.NextEvent
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.Weather
import com.lockcanvas.app.widget.LockCanvasWidgetProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetStateTest {
    @Test fun reusedViewsDropTitlesAndRedistributeSpace() {
        val app: Context = RuntimeEnvironment.getApplication()
        val now = 1_800_000_000_000L
        val old = Weather(DynamicDataSnapshot.WEATHER_CLEAR, "22℃", now - 30 * 60_000)
        val calendar = CalendarResult(NextEvent("12:00", "非公開予定", now + 1, false))
        for ((width, height) in listOf(180 to 170, 208 to 180, 350 to 340)) {
            fun views(event: Boolean, weather: Boolean, titles: Boolean = true, allowed: Boolean = true,
                      data: CalendarResult = calendar, at: Long = now) =
                LockCanvasWidgetProvider.content(app, buildSet {
                    if (event) add(WIDGET_CALENDAR)
                    if (weather) add(WIDGET_WEATHER)
                    if (titles) add(CALENDAR_TITLES)
                }, width, height, allowed, data, allowed, old, at)
            val root = views(true, true).apply(app, FrameLayout(app))
            val event = root.findViewById<TextView>(R.id.widget_event)
            val forecast = root.findViewById<TextView>(R.id.widget_weather)
            val clock = root.findViewById<TextView>(R.id.widget_time)
            val base = clock.textSize
            assertTrue(event.text.contains("非公開予定"))
            assertTrue(forecast.text.contains("22℃") && forecast.text.contains(" · "))
            for (a in listOf(true, false)) for (b in listOf(true, false)) {
                views(a, b, titles = false).reapply(app, root)
                assertEquals(a, event.visibility == View.VISIBLE)
                assertEquals(b, forecast.visibility == View.VISIBLE)
                assertEquals(if (a) "12:00" else "", event.text.toString())
                assertEquals(b, forecast.text.isNotEmpty())
                if (!a || !b) assertTrue(clock.textSize > base)
                assertEquals(height < 220 && width >= 204, root.findViewById<View>(R.id.widget_compact).visibility == View.VISIBLE)
                assertEquals(width < 204, root.findViewById<View>(R.id.widget_narrow_top).visibility == View.VISIBLE)
            }
            views(true, true, allowed = false).reapply(app, root)
            assertEquals(app.getString(R.string.widget_calendar_permission), event.text.toString())
            assertEquals(app.getString(R.string.widget_location_permission), forecast.text.toString())
            views(true, true, data = CalendarResult(failed = true)).reapply(app, root)
            assertEquals(app.getString(R.string.widget_event_failed), event.text.toString())
            views(true, true, at = now + 86_400_000).reapply(app, root)
            assertEquals(app.getString(R.string.event_none), event.text.toString())
            assertEquals(app.getString(R.string.weather_unavailable), forecast.text.toString())
        }
    }
}
