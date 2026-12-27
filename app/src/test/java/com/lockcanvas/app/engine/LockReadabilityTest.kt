package com.lockcanvas.app.engine

import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.ui.screens.changesFrom
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ElementFx
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.MotionType
import com.lockcanvas.app.model.TextElement
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LockReadabilityTest {
    @get:Rule val folder = TemporaryFolder()

    private fun fixture(light: Boolean): ImageElement {
        val file = folder.newFile()
        val image = Bitmap.createBitmap(if (light) 64 else 32, if (light) 32 else 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val v = (if (light) 234 else 0) + (x + y) % 20
            image.setPixel(x, y, Color.rgb(v, v, v))
        }
        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        image.recycle()
        return ImageElement(
            "photo", uriString = Uri.fromFile(file).toString(), zIndex = -10,
            widthFraction = 1f, heightFraction = 1f, cornerRadiusDp = 0f,
        )
    }

    @Test fun auroraKeepsDateAndBatteryReadableBesidePixelSensor() {
        val renderer = CanvasSceneRenderer(RuntimeEnvironment.getApplication())
        val original = PresetDesigns.defaultDesign()
        for (level in listOf(9, 15, 80, 100)) {
            val data = DynamicDataSnapshot.sample(batteryPercent = level, isCharging = level == 100)
                .copy(monthOfYear = 12, dayOfMonth = 27)
            fun inspect(design: CanvasDesign) = inspectLock(renderer, design, data, 720, 1606, pixel = true) {
                it * 1080f / 2.625f / 1.3f
            }
            val result = inspect(original)
            assertEquals(setOf("min_date", "min_status"), result.readings.map { it.id }.toSet())
            assertTrue(result.readings.toString(), result.readings.all { !it.small && (it.contrast ?: 0.0) >= 4.5 })
            assertFalse(result.clipped)
            assertEquals(6, result.overlaps.size)
            assertTrue(result.overlaps.toString(), result.overlaps.values.all { it.isEmpty() })
            val roomy = inspect(original.copy(roomyLockContent = true))
            assertTrue(roomy.changesFrom(result).second.any { "通知" in it })
            assertTrue(result.changesFrom(roomy).first.any { "通知" in it })
        }
        renderer.clearImageCache()
    }

    @Test fun limitsUseRenderedPlacementAndSampledBackdrop() {
        val renderer = CanvasSceneRenderer(RuntimeEnvironment.getApplication())
        val caption = TextElement("caption", text = "{time}", fontSizeSp = 18f, yFraction = .5f)
        val long = caption.copy(text = "長い本文と改行を含む例です。".repeat(12))
        fun inspect(text: TextElement, image: ImageElement, roomy: Boolean = true) =
            inspectLock(
                renderer, CanvasDesign("test", "仮", elements = listOf(image, text), roomyLockContent = roomy),
                DynamicDataSnapshot.sample(), 390, 870, pixel = true,
            ) { it * 390f }
        val dark = fixture(false)
        val day = inspect(caption, fixture(true))
        val night = inspect(caption, dark)
        assertTrue(day.readings.single().faint)
        assertFalse(night.readings.single().faint)
        assertEquals(18f, night.readings.single().sizeSp, .05f)
        assertTrue(night.overlaps.getValue(LockCondition(false, 4)).contains(LockPart.NOTIFICATIONS))
        assertFalse(night.overlaps.getValue(LockCondition(true, 0)).contains(LockPart.NOTIFICATIONS))
        assertTrue(inspect(long, dark, false).readings.all { it.small })
        assertTrue(inspect(caption.copy(fx = ElementFx(motion = MotionType.FLOAT)), dark).frames >= 3)
        assertTrue(inspect(caption, dark.copy(uriString = "")).incomplete)
        assertNull(renderer.lockProbe)
    }

    /** 2 photos × 2 device profiles × 2 placements × 5 captions × 5 times
     * × 2 user font scales × 6 examples. Software renders, not device evidence. */
    @Test fun drawAndCheck2400LockExamples() {
        val renderer = CanvasSceneRenderer(RuntimeEnvironment.getApplication())
        val caption = TextElement("text", text = "{time}", fontSizeSp = 24f)
        val captions = listOf(
            caption,
            caption.copy(text = "長い予定と動く時計 {time}。\n朝から夜まで歩く一日の記録。".repeat(3)),
            caption.copy(fx = ElementFx(motion = MotionType.FLOAT), contrastShadow = true),
            caption.copy(text = "日付 {date}", rotationDegrees = 21f, scale = .6f),
            caption.copy(text = "予定 {next_event}", alpha = .65f, fontSizeSp = 12f),
        )
        var checked = 0
        var conflicts = 0
        var small = 0
        var faint = 0
        for (photo in listOf(fixture(true), fixture(false))) for (pixel in listOf(true, false)) {
            val w = if (pixel) 216 else 160
            val h = if (pixel) 482 else 320
            val scene = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frame)
            for (roomy in listOf(false, true)) for (text in captions) {
                val design = CanvasDesign("test", "確認", elements = listOf(photo, text), roomyLockContent = roomy)
                for (time in listOf("00:00", "07:05", "11:11", "18:48", "23:59")) {
                    val data = DynamicDataSnapshot.sample(timeText = time)
                    for (font in listOf(1f, 2f)) {
                        val probe = LockProbe(scene, { it * (if (pixel) 390f else 320f) / font }, pixel)
                        renderer.lockProbe = probe
                        try {
                            renderer.drawScene(
                                Canvas(scene), w, h, design, data, animationTimeSec = data.timeText.first().digitToInt() + .3f,
                                surface = WallpaperSurface.LOCK,
                            )
                        } finally {
                            renderer.lockProbe = null
                        }
                        assertTrue(probe.readings.isNotEmpty())
                        assertTrue(probe.readings.all { it.sizeSp > 0f && it.contrast?.let { ratio -> ratio in 1.0..21.01 } == true })
                        assertTrue(probe.images.containsKey(photo.id))
                        for (condition in LockCondition.all) {
                            val example = LockExampleDrawing(w.toFloat(), h.toFloat(), time, condition, pixel)
                            canvas.drawBitmap(scene, 0f, 0f, null)
                            example.draw(canvas)
                            val cards = example.regions.filter { it.part == LockPart.NOTIFICATIONS }
                            assertEquals(condition.count > 0, cards.isNotEmpty())
                            assertTrue(example.regions.any { it.part == LockPart.AUTH })
                            assertFalse("No overlay at $time $condition", frame.sameAs(scene))
                            val hits = example.regions.filter { region -> probe.painted.any { it.second.intersects(region.area) } }
                            if (condition.count == 0) assertFalse(hits.any { it.part == LockPart.NOTIFICATIONS })
                            if (pixel && !roomy) assertFalse(hits.any { it.part == LockPart.AUTH })
                            if (hits.isNotEmpty()) conflicts++
                            if (probe.readings.any { it.small }) small++
                            if (probe.readings.any { it.faint }) faint++
                            checked++
                        }
                    }
                }
            }
            scene.recycle()
            frame.recycle()
        }
        assertEquals(2400, checked)
        assertTrue(conflicts in 1 until checked)
        assertTrue(small in 1 until checked)
        assertTrue(faint in 1 until checked)
        println("Lock examples checked=$checked withOverlap=$conflicts under14sp=$small below4.5=$faint")
    }
}
