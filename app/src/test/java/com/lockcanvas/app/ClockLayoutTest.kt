package com.lockcanvas.app

import com.lockcanvas.app.data.updateLegacyClockLayout
import com.lockcanvas.app.engine.TemplateFormatter
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockLayoutTest {
    @Test
    fun timeTextFollowsTwelveOrTwentyFourHourSetting() {
        val afternoon = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 8, 15, 5, 0)
        }.timeInMillis
        val h24 = DynamicDataSnapshot.fromSystem(80, false, afternoon, Locale.US, use24Hour = true)
        val h12 = DynamicDataSnapshot.fromSystem(80, false, afternoon, Locale.US, use24Hour = false)
        assertEquals("15:05", h24.timeText)
        assertEquals("3:05", h12.timeText)
    }

    @Test
    fun weekdaysFollowTheSnapshotLocaleAndSystemDate() {
        val timestamp = 1795968000000L
        val japanese = DynamicDataSnapshot.fromSystem(80, false, timestamp, Locale.JAPAN)
        val english = DynamicDataSnapshot.fromSystem(80, false, timestamp, Locale.US)
        val expectedJa = java.text.SimpleDateFormat("EEEE", Locale.JAPAN).format(java.util.Date(timestamp))
        val expectedEn = java.text.SimpleDateFormat("EEEE", Locale.US).format(java.util.Date(timestamp))
        assertEquals(expectedJa, TemplateFormatter.format("{weekday}", japanese))
        assertEquals(expectedEn, TemplateFormatter.format("{weekday}", english))
        assertEquals("Monday · Monday", TemplateFormatter.format("{weekday} · {weekday}",
            DynamicDataSnapshot.sample(weekdayText = "Monday")))
    }

    @Test
    fun unmodifiedLegacyClockIsHiddenAndCustomPositionsArePreserved() {
        val preset = PresetDesigns.defaultDesign()
        val legacy = preset.copy(elements = preset.elements.map {
            when (it.id) {
                "min_time" -> (it as TextElement).copy(visible = true)
                "min_card" -> (it as com.lockcanvas.app.model.ShapeElement).copy(yFraction = 0.525f, heightFraction = 0.295f)
                "min_date" -> it.withPosition(it.xFraction, 0.445f)
                "min_battery_bar" -> it.withPosition(it.xFraction, 0.583f)
                "min_status" -> it.withPosition(it.xFraction, 0.630f)
                else -> it
            }
        })
        val migrated = updateLegacyClockLayout(legacy)
        assertFalse(migrated.elements.first { it.id == "min_time" }.visible)
        assertEquals(0.795f, migrated.elements.first { it.id == "min_card" }.yFraction, 0.001f)
        assertEquals(migrated, updateLegacyClockLayout(migrated))
        val edited = legacy.copy(elements = legacy.elements.map {
            if (it.id == "min_date") it.withPosition(it.xFraction, 0.3f) else it
        })
        assertEquals(edited, updateLegacyClockLayout(edited))
    }

    @Test
    fun clockFieldsAreHiddenInNewPresetsAndMonoDoesNotRepeatTheWeekday() {
        val clockIds = setOf("min_time", "mono_time", "sunset_time", "ink_time",
            "koyomi_time", "sora_time", "next_time")
        val clocks = PresetDesigns.all().flatMap { it.elements }.filter { it.id in clockIds }
        assertEquals(clockIds.size, clocks.size)
        assertTrue(clocks.none { it.visible })
        assertEquals("{date}", (PresetDesigns.monoType().elements.first { it.id == "mono_date" } as TextElement).text)
    }
}
