package com.lockcanvas.app

import com.lockcanvas.app.data.addNewPresets
import com.lockcanvas.app.data.updateLegacyWeatherFallback
import com.lockcanvas.app.engine.RuleEvaluator
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.EditorReducer
import com.lockcanvas.app.ui.EditorUiState
import com.lockcanvas.app.ui.screens.shownCaptions
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import com.lockcanvas.app.wallpaper.isLockSlotActive
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewRegressionTest {
    @Test
    fun reviewNamesTheCaptionByTheWordsOnScreenNow() {
        val ink = PresetDesigns.all().first { it.id == PresetDesigns.ID_PAPER_INK }
        for ((hour, words) in listOf(4 to "静かな夜", 5 to "静かな朝", 11 to "穏やかな昼", 18 to "暮れゆく空", 19 to "静かな夜")) {
            val now = DynamicDataSnapshot("", "", hour, 80, isCharging = false, chargingLabel = "")
            val labels = shownCaptions(ink, now).map { it.label }
            assertTrue("${hour}時 $labels", words in labels)
            assertEquals(1, labels.count { it in setOf("静かな朝", "穏やかな昼", "暮れゆく空", "静かな夜") })
        }
    }

    @Test
    fun homeWallpaperCountsOnlyWhenLockScreenInheritsIt() {
        assertFalse(isLockSlotActive(lockIsOurs = false, lockWallpaperId = 7, homeIsOurs = true))
        assertTrue(isLockSlotActive(lockIsOurs = false, lockWallpaperId = -1, homeIsOurs = true))
        assertTrue(isLockSlotActive(lockIsOurs = true, lockWallpaperId = 7, homeIsOurs = false))
        assertFalse(isLockSlotActive(lockIsOurs = false, lockWallpaperId = -1, homeIsOurs = false))
    }

    @Test
    fun upgradeKeepsSavedDesignsAndAddsPresetsIntroducedAfterTheSavedCatalog() {
        val newIds = setOf(
            PresetDesigns.ID_KOYOMI, PresetDesigns.ID_SORAMOYO, PresetDesigns.ID_NEXT_EVENT,
        )
        val preset = PresetDesigns.defaultDesign().copy(name = "Edited preset")
        val custom = CanvasDesign("custom", "Custom")
        val oldCatalog = listOf(custom, preset) + PresetDesigns.all().filter {
            it.id !in newIds && it.id != preset.id && it.id != PresetDesigns.ID_PAPER_INK
        }

        val migrated = addNewPresets(oldCatalog)
        assertEquals(oldCatalog, migrated.take(oldCatalog.size))
        assertEquals(newIds, migrated.drop(oldCatalog.size).map { it.id }.toSet())
        assertEquals(migrated.size, migrated.map { it.id }.toSet().size)
        assertEquals(migrated, addNewPresets(migrated))
    }

    @Test
    fun savedWeatherPresetCorrectsOnlyItsLegacyDefaultLabels() {
        val preset = PresetDesigns.soramoyo()
        val old = preset.copy(
            id = "duplicated",
            elements = preset.elements.map { element ->
                if (element is TextElement && element.id == "sora_word") element.copy(text = "くもり")
                else if (element is TextElement && element.id == "sora_line") element.copy(text = "Custom note")
                else element
            },
        )
        val updated = updateLegacyWeatherFallback(old)
        val labels = updated.elements.filterIsInstance<TextElement>().associate { it.id to it.text }
        assertEquals(PresetDesigns.WEATHER_UNAVAILABLE_TEXT, labels["sora_word"])
        assertEquals("Custom note", labels["sora_line"])
        assertEquals(old.rules, updated.rules)
        assertEquals(updated, updateLegacyWeatherFallback(updated))
    }

    @Test
    fun weatherCodesOutsideTheForecastMappingRemainUnknown() {
        assertEquals(DynamicDataSnapshot.WEATHER_UNKNOWN, EnvironmentDataProvider.weatherKind(-1))
        assertEquals(DynamicDataSnapshot.WEATHER_RAIN, EnvironmentDataProvider.weatherKind(95))
        assertEquals(DynamicDataSnapshot.WEATHER_SNOW, EnvironmentDataProvider.weatherKind(71))
    }

    @Test
    fun countdownExpiresWhenTheEventStartsAndRefreshesAtTheBoundary() {
        val start = 1_000_000L
        val event = EnvironmentDataProvider.NextEvent("17:00", "Personal", start, allDay = false)
        assertEquals("17:00", event.describe(includeTitle = false))
        assertEquals("17:00 Personal", event.describe(includeTitle = true))
        assertEquals(1, EnvironmentDataProvider.minutesUntilEvent(start, start - 10))
        assertEquals(-1, EnvironmentDataProvider.minutesUntilEvent(start, start))
        assertEquals(-1, EnvironmentDataProvider.minutesUntilEvent(start, start + 60_000L))
        assertEquals(3_000L, EnvironmentDataProvider.refreshDelay(event, start - 3_000L))
    }

    @Test
    fun allDayEventStartsAtLocalMidnightOnTheCalendarDate() {
        val utcMidnight = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli()
        val zone = ZoneId.of("America/Los_Angeles")
        val localStart = EnvironmentDataProvider.localAllDayStart(utcMidnight, zone)
        assertEquals(Instant.parse("2026-11-30T08:00:00Z").toEpochMilli(), localStart)
    }

    @Test
    fun aCompletedSliderDragCanBeUndoneAndRedoneAsOneEdit() {
        val initial = EditorUiState(
            design = CanvasDesign("test", "Test", elements = listOf(TextElement("text"))),
        )
        val during = EditorReducer.updateElement(initial, "text", recordHistory = false) {
            (it as TextElement).copy(fontSizeSp = 31f)
        }
        val final = EditorReducer.updateElement(during, "text", recordHistory = false) {
            (it as TextElement).copy(fontSizeSp = 38f)
        }
        val committed = EditorReducer.commitGestureSnapshot(final, initial.design)
        assertEquals(listOf(initial.design), committed.undoStack)
        val undone = EditorReducer.undo(committed)
        assertEquals(initial.design, undone.design)
        assertEquals(final.design, EditorReducer.redo(undone).design)
    }

    @Test
    fun backgroundRuleTintsExistingFullWallpaperArt() {
        val preset = PresetDesigns.defaultDesign()
        val low = RuleEvaluator.evaluate(preset, DynamicDataSnapshot.sample(batteryPercent = 8)).design
        val high = RuleEvaluator.evaluate(preset, DynamicDataSnapshot.sample(batteryPercent = 90)).design
        assertTrue(low.tintBackgroundImage)
        assertFalse(high.tintBackgroundImage)
        assertEquals(preset.elements.first(), low.elements.first())
        assertEquals(0xFF2B0E17, low.backgroundColorArgb)
    }
}
