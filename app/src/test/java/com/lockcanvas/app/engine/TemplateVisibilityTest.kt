package com.lockcanvas.app.engine

import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TemplateVisibilityTest {
    private val renderer = CanvasSceneRenderer(RuntimeEnvironment.getApplication())
    private val day = DynamicDataSnapshot.sample(hourOfDay = 12, monthOfYear = 12, dayOfMonth = 27,
        dateText = "12月27日 (日)", weekdayText = "日曜日", batteryPercent = 100)
    private val catalog = PresetDesigns.all().filterNot { it.id == PresetDesigns.ID_MINIMAL_CLOCK }

    @Test fun pixelAt130Percent() {
        checkScenes(day, 720, 1606, true)
        checkScenes(day.copy(hourOfDay = 23, batteryPercent = 4, weatherTempText = "-12℃",
            weatherKind = DynamicDataSnapshot.WEATHER_SNOW, dayOfYear = 1, minutesToNextEvent = 599,
            lockEvent = DynamicDataSnapshot.LockEvent("12/28", "08:59", "とても長い予定の名前\n👪")), 540, 1205, true)
    }

    @Test fun otherPortraitWithUnavailableData() {
        checkScenes(day.copy(weatherTempText = "", weatherKind = DynamicDataSnapshot.WEATHER_UNKNOWN,
            nextEventText = "", minutesToNextEvent = -1), 450, 800, false)
    }

    private fun checkScenes(data: DynamicDataSnapshot, width: Int, height: Int, pixel: Boolean) {
        val problems = mutableListOf<String>()
        for (design in catalog) {
            val report = inspectLock(renderer, design, data, width, height, pixel = pixel) {
                it * (if (pixel) 1080f / 2.625f / 1.3f else 360f)
            }
            val size = report.readings.minOfOrNull { it.sizeSp }
            val contrast = report.readings.mapNotNull { it.contrast }.minOrNull()
            val clock = report.clockContrast.values.filterNotNull().minOrNull()
            val hits = report.overlaps.count { it.value.isNotEmpty() }
            println("CHECK ${design.name} $size $contrast $clock $hits ${report.clipped} ${report.incomplete}")
            if (size == null || size < 14f || contrast == null || contrast < 4.5 ||
                clock == null || clock < 4.5 || hits > 0 || report.clipped || report.incomplete ||
                report.readings.any { it.contrast == null } || report.overlaps.size != 6) {
                problems += "${design.name} ${report.collisions.values.flatten().distinct()}"
            }
            renderer.clearImageCache()
        }
        assertTrue(problems.toString(), problems.isEmpty())
    }

    @Test fun catalogOnlyAndLockOnly() {
        assertEquals(15, catalog.size)
        assertNull(CatalogLock.source(PresetDesigns.defaultDesign()))
        for (design in catalog) {
            assertEquals(design.id, CatalogLock.source(design.copy(id = "copy")))
            assertNull(CatalogLock.source(design.copy(elements = design.elements.dropLast(1))))
            fun source(surface: WallpaperSurface) = renderer.catalogSource(design, surface, 540, 1205)
            assertNull(source(WallpaperSurface.HOME))
            assertNull(source(WallpaperSurface.ORIGINAL))
            assertNull(renderer.catalogSource(design.copy(roomyLockContent = true), WallpaperSurface.LOCK, 540, 1205))
            assertNull(renderer.catalogSource(design.copy(hideOnLockScreen = true), WallpaperSurface.LOCK, 540, 1205))
            val scene = renderer.sceneFor(design, day, 540, 1205, source(WallpaperSurface.LOCK))
            assertTrue(design.name, scene.elements.filterIsInstance<TextElement>().all {
                it.text.isNotBlank() && !it.text.contains('{') && !it.text.endsWith("…")
            })
        }
    }

    @Test fun calendarOptInAndLongTitles() {
        val calendar = OptionalFeature.WALLPAPER_CALENDAR
        val titles = OptionalFeature.CALENDAR_TITLES
        val design = PresetDesigns.nextEvent()
        val event = EnvironmentDataProvider.NextEvent("12/27 09:30", "打合せの長い題名です", 9000000L, false)
        fun lines(enabled: Set<OptionalFeature>, active: Boolean = true): List<String> {
            val provider = EnvironmentDataProvider.DisplayData(event = event.takeIf { active })
            val snapshot = provider.addTo(day, enabled, RuntimeEnvironment.getApplication(), now = 0L)
            return renderer.sceneFor(design, snapshot, 540, 1205, design.id)
                .elements.filterIsInstance<TextElement>().map { it.text }
        }
        assertTrue("表示オフ" in lines(setOf(titles)))
        assertTrue("予定なし" in lines(setOf(calendar), false))
        assertFalse(lines(setOf(calendar)).any { "打合" in it })
        val visible = lines(setOf(calendar, titles))
        assertTrue(visible.any { it.startsWith("打合") && it.endsWith("…") })
        assertTrue(visible.any { it.matches(Regex("[0-9]{2}:[0-9]{2}")) })
    }
}
