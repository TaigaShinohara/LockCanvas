package com.lockcanvas.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every template with the real renderer. Besides catching crashes in the
 * drawing code, it writes the frames to build/preset-renders for a visual check.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresetRenderTest {
    private val width = 780
    private val height = 1688
    private val outDir = File("build/preset-renders").apply { mkdirs() }

    private fun render(
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
        timeSec: Float,
        interaction: SceneInteraction,
        name: String,
        tilt: Float = 0f,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        CanvasSceneRenderer(RuntimeEnvironment.getApplication()).drawScene(
            canvas = Canvas(bitmap),
            width = width,
            height = height,
            design = design,
            snapshot = snapshot,
            animationTimeSec = timeSec,
            parallaxX = tilt,
            interaction = interaction,
        )
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    @Test
    fun everyPresetDrawsAtRestDuringEntranceAndWhileTouched() {
        val day = DynamicDataSnapshot.sample(hourOfDay = 10, batteryPercent = 64, dateText = "12月6日 (日)", weekdayText = "日曜日")
        val touched = SceneInteraction(
            wakeElapsedSec = 30f,
            touches = listOf(TouchPoint(0.5f, 0.62f, 0.35f), TouchPoint(0.3f, 0.4f, 0.8f)),
            elementTapAges = PresetDesigns.all().flatMap { it.elements }.associate { it.id to 0.2f },
        )
        for (design in PresetDesigns.all()) {
            val rest = render(design, day, 7.3f, SceneInteraction.NONE, "${design.id}_rest")
            render(design, day, 0.45f, SceneInteraction(wakeElapsedSec = 0.45f), "${design.id}_entrance")
            render(design, day, 7.3f, touched, "${design.id}_touch", tilt = 0.5f)
            val first = rest.getPixel(0, 0)
            val varied = (0 until height step 40).any { y -> (0 until width step 40).any { x -> rest.getPixel(x, y) != first } }
            assertTrue("${design.id} drew a blank frame", varied)
        }
    }

    @Test
    fun livingSkyChangesThroughTheDay() {
        val sky = PresetDesigns.all().first { it.id == com.lockcanvas.app.model.ShowcasePresets.ID_LIVING_SKY }
        val corners = listOf(1, 6, 12, 18, 22).map { hour ->
            val frame = render(
                sky,
                DynamicDataSnapshot.sample(hourOfDay = hour, minuteOfHour = 10, dateText = "12月6日 (日)"),
                3f,
                SceneInteraction.NONE,
                "sky_${hour}h",
            )
            frame.getPixel(4, height - 4)
        }
        assertTrue("sky should differ between hours", corners.toSet().size >= 4)
        render(
            sky,
            DynamicDataSnapshot.sample(hourOfDay = 15, weatherKind = DynamicDataSnapshot.WEATHER_RAIN, dateText = "12月6日 (日)"),
            3f,
            SceneInteraction.NONE,
            "sky_rain",
        )
    }
}
