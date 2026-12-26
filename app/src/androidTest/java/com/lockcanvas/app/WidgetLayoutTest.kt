package com.lockcanvas.app

import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.lockcanvas.app.data.OptionalFeature.*
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.CalendarResult
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider.NextEvent
import com.lockcanvas.app.widget.LockCanvasWidgetProvider
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class WidgetLayoutTest {
    @Test fun reusedRemoteViewsKeepFourControlsInBoundsAndClearPrivateText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val now = 1_800_000_000_000L
        val sample = CalendarResult(NextEvent("18:00", "模擬予定", now + 1, false))
        val sizes = listOf(180 to 170, 208 to 180, 340 to 300)
        for (scale in listOf(1f, 1.3f, 2f)) for ((width, height) in sizes) {
            val checkLayout = FutureTask<Unit> {
                val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                    fontScale = scale
                })
                fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
                fun exact(value: Int) = View.MeasureSpec.makeMeasureSpec(dp(value), View.MeasureSpec.EXACTLY)
                fun views(calendar: Boolean, weather: Boolean) = LockCanvasWidgetProvider.content(context, buildSet {
                    if (calendar) add(WIDGET_CALENDAR)
                    if (weather) add(WIDGET_WEATHER)
                    add(CALENDAR_TITLES)
                }, width, height, true, sample, false, null, now)
                val root = views(true, true).apply(context, FrameLayout(context)) as ViewGroup
                val event = root.findViewById<TextView>(R.id.widget_event)
                assertTrue(event.text.contains("模擬予定"))
                for (calendar in listOf(true, false)) for (weather in listOf(true, false)) {
                    views(calendar, weather).reapply(context, root)
                    root.measure(exact(width), exact(height))
                    root.layout(0, 0, dp(width), dp(height))
                    val model = "${width}x$height font=$scale calendar=$calendar weather=$weather"
                    assertEquals(model, calendar, event.text.isNotEmpty())
                    var controls = 0
                    for (i in 0 until root.childCount) {
                        val row = root.getChildAt(i)
                        if (row.visibility != View.VISIBLE) continue
                        assertTrue("$model row=$i [${row.top},${row.bottom}]",
                            row.top >= 0 && row.bottom <= root.height && row.height > 0)
                        if (row !is ViewGroup) continue
                        for (j in 0 until row.childCount) {
                            val button = row.getChildAt(j)
                            val label = if (button is TextView) button.text else button.contentDescription
                            assertFalse(model, label.isNullOrBlank())
                            assertTrue("$model row=$i button=$j ${button.width}x${button.height}",
                                button.width >= dp(48) - 1 && button.height >= dp(48) - 1 &&
                                    row.left + button.left >= 0 && row.left + button.right <= root.width &&
                                    button.top >= 0 && button.bottom <= row.height)
                            controls++
                        }
                    }
                    assertEquals(model, 4, controls)
                }
            }
            instrumentation.runOnMainSync(checkLayout)
            checkLayout.get()
        }
    }
}
