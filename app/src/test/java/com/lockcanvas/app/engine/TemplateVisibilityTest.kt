package com.lockcanvas.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.ShowcasePresets
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.screens.changesFrom
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import java.io.File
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
    private val everyTemplate = PresetDesigns.all()
    private val pixelSp: (Float) -> Float = { it * 1080f / 2.625f / 1.3f }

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
        for (design in everyTemplate) {
            val report = inspectLock(renderer, design, data, width, height, pixel = pixel) {
                it * (if (pixel) 1080f / 2.625f / 1.3f else 360f)
            }
            val size = report.readings.minOfOrNull { it.sizeSp }
            val contrast = report.readings.mapNotNull { it.contrast }.minOrNull()
            val clock = report.clockContrast.values.filterNotNull().minOrNull()
            val hits = report.overlaps.count { it.value.isNotEmpty() }
            println("CHECK ${design.name} $size $contrast $clock ${report.songContrast} $hits ${report.clipped} ${report.incomplete}")
            if (size == null || size < 14f || contrast == null || contrast < 4.5 ||
                clock == null || clock < 4.5 || hits > 0 || report.clipped || report.incomplete ||
                report.readings.any { it.contrast == null } ||
                (pixel && (report.songContrast ?: 0.0) < 4.5) || report.tight.values.any { it.isNotEmpty() } || report.overlaps.size != 6) {
                problems += "${design.name} song=${report.songContrast} tight=${report.tight} ${report.collisions.values.flatten().distinct()}"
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

    private fun problems(design: CanvasDesign, data: DynamicDataSnapshot, width: Int, height: Int, pixel: Boolean, font: Float) =
        inspectLock(renderer, design, data, width, height, pixel = pixel, noticeText = font * 14f / 411.4f, toSp = pixelSp).let {
            listOfNotNull(
                "clipped".takeIf { _ -> it.clipped }, "incomplete".takeIf { _ -> it.incomplete },
                "faint".takeIf { _ -> it.readings.any { line -> line.faint } },
                "clock".takeIf { _ -> it.clockContrast.values.any { ratio -> ratio == null || ratio < 4.5 } },
                "song ${it.songContrast}".takeIf { _ -> pixel && (it.songContrast ?: 0.0) < 4.5 },
                "overlap ${it.overlaps}".takeIf { _ -> it.overlaps.values.any { parts -> parts.isNotEmpty() } },
                "tight ${it.tight}".takeIf { _ -> it.tight.values.any { parts -> parts.isNotEmpty() } },
            )
        }

    @Test fun hoursWeatherAndPowerOnPixel() {
        val failures = mutableListOf<String>()
        val hours = listOf(0, 4, 5, 6, 7, 10, 11, 15, 16, 17, 18, 19, 20, 21)
        val weather = listOf("clear", "rain", "snow", "unknown", "cloudy")
        val power = listOf(3 to false, 100 to true, 55 to true, 100 to false, 15 to false)
        for (design in everyTemplate) {
            hours.forEachIndexed { index, hour ->
                val (level, charging) = power[index % power.size]
                val data = day.copy(hourOfDay = hour, minuteOfHour = index * 4, timeText = "%02d:%02d".format(hour, index * 4),
                    batteryPercent = level, isCharging = charging, weatherKind = weather[index % weather.size])
                val found = problems(design, data, 360, 803, true, listOf(1f, 1.3f, 2f)[index % 3])
                if (found.isNotEmpty()) failures += "${design.name} ${hour}h $found"
            }
            renderer.clearImageCache()
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun otherScreensAndFontScales() {
        val failures = mutableListOf<String>()
        for (design in everyTemplate) {
            for (height in listOf(640, 720, 780, 803, 840)) for (font in listOf(1f, 2f)) {
                val found = problems(design, day, 360, height, false, font)
                if (found.isNotEmpty()) failures += "${design.name} $height $font $found"
            }
            renderer.clearImageCache()
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Check nearly every pixel behind the song, and save the six examples for a visual review. */
    @Test fun songBackdropAndSavedExamples() {
        val folder = File("build/lock-renders").apply { mkdirs() }
        val width = 1080
        val height = 2410
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val failures = mutableListOf<String>()
        for (design in everyTemplate) for (hour in listOf(8, 16, 22)) {
            val data = day.copy(hourOfDay = hour, minuteOfHour = 7, timeText = "%02d:07".format(hour), batteryPercent = 88)
            val probe = LockProbe(bitmap, pixelSp, true)
            for (condition in LockCondition.all) {
                renderer.lockProbe = probe
                renderer.drawScene(Canvas(bitmap), width, height, design, data, animationTimeSec = 1.2f,
                    showMissingImagePlaceholder = false, surface = WallpaperSurface.LOCK)
                renderer.lockProbe = null
                val example = LockExampleDrawing(width.toFloat(), height.toFloat(), data.timeText, condition, true, 14f * 1.3f / 411.4f)
                if (condition == LockCondition(false, 0)) {
                    val song = example.regions.first { it.part == LockPart.SONG }.area
                    val ratios = buildList {
                        for (y in (song.top * height).toInt()..(song.bottom * height).toInt() step 3)
                            for (x in (song.left * width).toInt()..(song.right * width).toInt() step 3)
                                add(ColorUtils.calculateContrast(Color.WHITE, bitmap.getPixel(x, y)))
                    }.sorted()
                    val low = ratios[ratios.size / 100]
                    println("SONG ${design.name} ${hour}h low=${low} median=${ratios[ratios.size / 2]}")
                    if (low < 4.5) failures += "${design.name} $hour $low"
                }
                val parts = example.regions
                for (a in parts) for (b in parts) if (a !== b && a.area.intersects(b.area)) failures += "${a.part} ${b.part}"
                example.draw(Canvas(bitmap))
                if (hour != 16 && condition != LockCondition(false, 1)) continue
                File(folder, "${design.name}-$hour-${if (condition.large) "L" else "S"}${condition.count}.png")
                    .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            renderer.clearImageCache()
        }
        bitmap.recycle()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Pixel draws the large clock in two rows, then the date, in a pale tint of the artwork. */
    @Test fun twoRowClockOnBrightArtwork() {
        val folder = File("build/lock-renders").apply { mkdirs() }
        val width = 540
        val height = 1205
        val clock = Color.rgb(249, 226, 215)
        val bright = setOf(PresetDesigns.ID_PAPER_INK, ShowcasePresets.ID_PETAL_LETTER, PresetDesigns.ID_SUNSET_GRADIENT)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val failures = mutableListOf<String>()
        fun low(top: Float, bottom: Float) = buildList {
            for (y in (top * height).toInt()..(bottom * height).toInt() step 2) for (x in width / 8..width * 7 / 8 step 3)
                add(ColorUtils.calculateContrast(clock, bitmap.getPixel(x, y)))
        }.sorted().let { it[it.size / 100] }
        for (design in everyTemplate) {
            for (hour in listOf(8, 12, 16, 22)) for (step in 0..3) {
                renderer.lockProbe = LockProbe(bitmap, pixelSp, true)
                renderer.drawScene(Canvas(bitmap), width, height, design, day.copy(hourOfDay = hour),
                    animationTimeSec = 2f + step * 4.3f, showMissingImagePlaceholder = false, surface = WallpaperSurface.LOCK)
                renderer.lockProbe = null
                val rows = listOf(low(.255f, .42f), low(.425f, .60f), low(.60f, CatalogLock.TWO_ROW_BOTTOM))
                if (step == 0) println("TWOROW ${design.name} ${hour}h $rows")
                if (design.id in bright && rows.any { it < 4.5 }) failures += "${design.name} $hour $rows"
            }
            File(folder, "tworow-${design.name}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertEquals(design.name, design.id in bright, CatalogLock.clockShade(design.id, day) != null)
            renderer.clearImageCache()
        }
        bitmap.recycle()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun shadeIsAdaptiveAndPixelOnly() {
        for (design in everyTemplate) for (hour in 0..23) {
            val tone = CatalogLock.lowerTone(design.id, day.copy(hourOfDay = hour)) ?: continue
            val shade = CatalogLock.lowerShade(tone)
            val result = ColorUtils.compositeColors(shade, tone.backdrop)
            assertTrue(ColorUtils.calculateContrast(Color.WHITE, result) >= 5.0)
            // A dark sky keeps its own colour, and no artwork is painted over completely.
            if (ColorUtils.calculateContrast(Color.WHITE, tone.backdrop) >= 5.2) assertEquals(0, Color.alpha(shade))
            assertTrue("${design.name} $hour", Color.alpha(shade) < 205)
        }
        // Without a measured song position nothing is darkened.
        val paper = PresetDesigns.paperInk()
        val bitmap = Bitmap.createBitmap(360, 803, Bitmap.Config.ARGB_8888)
        fun low(pixel: Boolean): Double {
            renderer.lockProbe = LockProbe(bitmap, pixelSp, pixel)
            renderer.drawScene(Canvas(bitmap), 360, 803, paper, day, surface = WallpaperSurface.LOCK)
            renderer.lockProbe = null
            return ColorUtils.calculateContrast(Color.WHITE, bitmap.getPixel(180, 657))
        }
        assertTrue(low(true) >= 4.5)
        assertTrue(low(false) < 2)
    }

    @Test fun paperInkFollowsTheLocalTimeOfDay() {
        val expected = (0..23).associateWith {
            when (it) {
                in 5..10 -> "静かな朝"
                in 11..15 -> "穏やかな昼"
                in 16..18 -> "暮れゆく空"
                else -> "静かな夜"
            }
        }
        val paper = PresetDesigns.paperInk()
        val zone = java.util.TimeZone.getDefault()
        try {
            for (id in listOf("Asia/Tokyo", "America/New_York")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id))
                for ((hour, phrase) in expected) for (minute in listOf(0, 59)) {
                    val at = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, 31, hour, minute, if (minute == 0) 0 else 59) }
                    val data = DynamicDataSnapshot.fromSystem(80, false, at.timeInMillis, java.util.Locale.JAPAN)
                    for (surface in listOf(WallpaperSurface.LOCK, WallpaperSurface.HOME, WallpaperSurface.ORIGINAL)) {
                        val scene = renderer.sceneFor(paper, data, 1080, 2410, renderer.catalogSource(paper, surface, 1080, 2410))
                        assertEquals("$id $hour:$minute $surface", phrase,
                            scene.elements.filterIsInstance<TextElement>().single { it.id == "ink_quote" }.text)
                    }
                }
            }
        } finally {
            java.util.TimeZone.setDefault(zone)
        }
    }

    @Test fun savedPaperInkCopiesKeepTheirLayoutAndWords() {
        val old = PresetDesigns.paperInkTwoPhrases().copy(id = "copy")
        assertEquals(PresetDesigns.ID_PAPER_INK, CatalogLock.source(old))
        val mine = PresetDesigns.paperInk().let { paper ->
            paper.copy(id = "mine", elements = paper.elements.map {
                if (it is TextElement && it.id == "ink_quote") it.copy(text = "私の言葉") else it
            })
        }
        assertNull(CatalogLock.source(mine))
        assertEquals("私の言葉", renderer.sceneFor(mine, day.copy(hourOfDay = 8), 1080, 2410, null)
            .elements.filterIsInstance<TextElement>().single { it.id == "ink_quote" }.text)
    }

    @Test fun reportFlagsAFaintSongOnACustomPhoto() {
        fun report(color: Long) = inspectLock(renderer,
            CanvasDesign("mine", "写真", backgroundColorArgb = color, backgroundGradientEnabled = false),
            day, 360, 803, pixel = true, toSp = pixelSp)
        val bright = report(0xFFF4EFE4)
        val dark = report(0xFF101820)
        assertTrue(bright.songContrast!! < 4.5)
        assertTrue(dark.songContrast!! > 4.5)
        assertTrue("背景に紛れる曲名" in bright.changesFrom(dark).second)
        assertTrue("背景に紛れる曲名" in dark.changesFrom(bright).first)
        assertNull(inspectLock(renderer, CanvasDesign("mine", "写真"), day, 360, 640, pixel = false, toSp = pixelSp).songContrast)
    }

    /** Snow, petals, fireflies and falling glyphs keep moving behind the clock and the song. */
    @Test fun movingArtworkStaysQuietBehindSystemText() {
        val width = 540
        val height = 1205
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val failures = mutableListOf<String>()
        for (design in everyTemplate) {
            if (SceneAnimation.frameIntervalMs(design) == null) continue
            val areas = listOf(true, false).flatMap { large ->
                LockExampleDrawing(width.toFloat(), height.toFloat(), "10:08", LockCondition(large, 0), true).regions
                    .filter { it.part == LockPart.SONG || it.part == LockPart.CLOCK }.map { "${it.part}$large" to it.area }
            }.distinctBy { it.second }
            val worst = mutableMapOf<String, Double>()
            for (step in 0..40) {
                renderer.lockProbe = LockProbe(bitmap, pixelSp, true)
                renderer.drawScene(Canvas(bitmap), width, height, design, day.copy(secondOfMinute = step % 60f),
                    animationTimeSec = 2f + step * .83f, showMissingImagePlaceholder = false, surface = WallpaperSurface.LOCK)
                for ((part, area) in areas) {
                    worst[part] = minOf(worst[part] ?: 21.0, renderer.lockProbe!!.white(area)!!)
                }
                renderer.lockProbe = null
            }
            println("MOTION ${design.name} $worst")
            if (worst.values.any { it < 4.5 }) failures += "${design.name} $worst"
            renderer.clearImageCache()
        }
        bitmap.recycle()
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
