package com.lockcanvas.app.engine

import com.lockcanvas.app.data.LockCanvasJson
import com.lockcanvas.app.data.addShowcasePresets
import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.BackgroundMode
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ConditionalRule
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ElementFx
import com.lockcanvas.app.model.EntranceType
import com.lockcanvas.app.model.MotionType
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.RuleAction
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.ShowcasePresets
import com.lockcanvas.app.model.TapReaction
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TouchEffect
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneMotionTest {

    private fun design(vararg elements: TextElement, style: AnimationStyle = AnimationStyle.NONE) =
        CanvasDesign(id = "d", name = "d", animationStyle = style, elements = elements.toList())

    private fun pose(
        fx: ElementFx,
        timeSec: Float = 0f,
        wake: Float = SceneInteraction.SETTLED,
        tapAge: Float? = null,
    ) = ElementPose().also {
        MotionMath.compute(it, fx, timeSec, wake, tapAge, unit = 1f, width = 1000f, height = 2000f, xFraction = 0.5f)
    }

    @Test
    fun aStillDesignNeverAsksForFrames() {
        assertNull(SceneAnimation.frameIntervalMs(design(TextElement(id = "t", text = "{time}"))))
    }

    @Test
    fun hiddenAnimatedPartsDoNotKeepTheLoopRunning() {
        val hidden = TextElement(id = "t", visible = false, fx = ElementFx(motion = MotionType.FLOAT))
        assertNull(SceneAnimation.frameIntervalMs(design(hidden)))
    }

    @Test
    fun framePolicyFollowsWhatTheDesignShows() {
        assertEquals(
            SceneAnimation.FRAME_INTERVAL_MS,
            SceneAnimation.frameIntervalMs(design(TextElement(id = "t"), style = AnimationStyle.SNOW)),
        )
        assertEquals(
            SceneAnimation.FRAME_INTERVAL_MS,
            SceneAnimation.frameIntervalMs(design(TextElement(id = "t", fx = ElementFx(motion = MotionType.PULSE)))),
        )
        assertEquals(
            SceneAnimation.SECONDS_INTERVAL_MS,
            SceneAnimation.frameIntervalMs(design(TextElement(id = "t", text = "{hour}:{minute}:{second}"))),
        )
        val clock = CanvasDesign(id = "d", name = "d", elements = listOf(AnalogClockElement(id = "c", showSeconds = true)))
        assertEquals(SceneAnimation.FRAME_INTERVAL_MS, SceneAnimation.frameIntervalMs(clock))
    }

    @Test
    fun entranceEndCoversTheLatestPart() {
        val d = design(
            TextElement(id = "a", fx = ElementFx(entrance = EntranceType.FADE)),
            TextElement(id = "b", fx = ElementFx(entrance = EntranceType.TYPEWRITER, entranceDelaySec = 1f)),
        )
        assertEquals(1f + SceneAnimation.TYPEWRITER_DURATION_SEC, SceneAnimation.entranceEndSec(d), 0.0001f)
        assertEquals(0f, SceneAnimation.entranceEndSec(design(TextElement(id = "a"))), 0f)
    }

    @Test
    fun touchIsOnlyRequestedWhenSomethingReacts() {
        assertFalse(SceneAnimation.reactsToTouch(design(TextElement(id = "a"))))
        assertTrue(SceneAnimation.reactsToTouch(design(TextElement(id = "a", fx = ElementFx(tap = TapReaction.POP)))))
        assertTrue(SceneAnimation.reactsToTouch(design(TextElement(id = "a")).copy(touchEffect = TouchEffect.RIPPLE)))
        assertTrue(SceneAnimation.reactsToTouch(design(TextElement(id = "a"), style = AnimationStyle.FIREFLIES)))
    }

    @Test
    fun defaultFxLeavesThePartUntouched() {
        val p = pose(ElementFx.NONE, timeSec = 12.3f, wake = 0f, tapAge = 0.1f)
        assertEquals(0f, p.dx, 0f)
        assertEquals(0f, p.dy, 0f)
        assertEquals(1f, p.scale, 0f)
        assertEquals(1f, p.alpha, 0f)
        assertEquals(1f, p.textReveal, 0f)
    }

    @Test
    fun entranceStartsHiddenAndSettlesExactly() {
        for (entrance in EntranceType.entries.filter { it != EntranceType.NONE }) {
            val fx = ElementFx(entrance = entrance, entranceDelaySec = 0.5f)
            assertEquals("$entrance before its delay", 0f, pose(fx, wake = 0.2f).alpha, 0.0001f)
            val settled = pose(fx, wake = 0.5f + SceneAnimation.entranceDuration(entrance))
            assertEquals("$entrance alpha", 1f, settled.alpha, 0.0001f)
            assertEquals("$entrance dy", 0f, settled.dy, 0.0001f)
            assertEquals("$entrance scale", 1f, settled.scale, 0.0001f)
            assertEquals("$entrance rotation", 0f, settled.rotation, 0.0001f)
            assertEquals("$entrance reveal", 1f, settled.textReveal, 0.0001f)
        }
    }

    @Test
    fun tapReactionEndsAfterItsDuration() {
        val fx = ElementFx(tap = TapReaction.POP)
        assertTrue(pose(fx, tapAge = ElementFx.TAP_DURATION_SEC / 2f).scale > 1.3f)
        assertEquals(1f, pose(fx, tapAge = ElementFx.TAP_DURATION_SEC).scale, 0f)
        assertEquals(1f, pose(fx, tapAge = null).scale, 0f)
    }

    @Test
    fun loopingMotionStaysWithinItsAmount() {
        val fx = ElementFx(motion = MotionType.BLINK, amount = 4f)
        var t = 0f
        while (t < 20f) {
            val a = pose(fx, timeSec = t).alpha
            assertTrue("alpha $a at $t", a in 0f..1f)
            t += 0.07f
        }
        val drift = ElementFx(motion = MotionType.DRIFT)
        t = 0f
        while (t < 200f) {
            val x = 0.5f + pose(drift, timeSec = t).dx / 1000f
            assertTrue("drift x $x at $t", x >= -0.21f && x <= 1.21f)
            t += 1.3f
        }
    }

    @Test
    fun skyIsDarkAtNightBrightAtNoonAndSeamlessAtMidnight() {
        assertEquals(1f, SkyPalette.nightFactor(0f), 0f)
        assertEquals(1f, SkyPalette.nightFactor(23.5f), 0f)
        assertEquals(0f, SkyPalette.nightFactor(12f), 0f)
        assertEquals(SkyPalette.topColor(0f), SkyPalette.topColor(24f))
        assertEquals(SkyPalette.bottomColor(0f), SkyPalette.bottomColor(23.9999f))
        fun luma(c: Int) = (c ushr 16 and 0xFF) + (c ushr 8 and 0xFF) + (c and 0xFF)
        assertTrue(luma(SkyPalette.bottomColor(12f)) > luma(SkyPalette.bottomColor(2f)) * 3)
    }

    @Test
    fun newTokensAreFilledIn() {
        val snapshot = DynamicDataSnapshot.sample(hourOfDay = 7, minuteOfHour = 5, secondOfMinute = 9.8f)
        assertEquals(
            "07:05:09 2026/11/23 おはよう",
            TemplateFormatter.format("{hour}:{minute}:{second} {year}/{month}/{day} {greeting}", snapshot),
        )
        assertEquals("${365 - 327}", TemplateFormatter.format("{year_left}", snapshot))
        assertEquals("おやすみなさい", TemplateFormatter.greeting(2))
        assertEquals("こんばんは", TemplateFormatter.greeting(19))
    }

    @Test
    fun rulesCanSwapTheEffectAndRecolorAPart() {
        val d = design(TextElement(id = "t", colorArgb = 0xFFFFFFFF)).copy(
            rules = listOf(
                ConditionalRule("r1", "rain", condition = RuleCondition.IsCharging, action = RuleAction.SetAnimation(AnimationStyle.RAIN)),
                ConditionalRule("r2", "red", condition = RuleCondition.BatteryBelow(20), action = RuleAction.OverrideElementColor("t", 0xFFFF0000)),
            ),
        )
        val charging = RuleEvaluator.evaluate(d, DynamicDataSnapshot.sample(isCharging = true, batteryPercent = 80)).design
        assertEquals(AnimationStyle.RAIN, charging.animationStyle)
        assertEquals(0xFFFFFFFF, (charging.elements[0] as TextElement).colorArgb)

        val low = RuleEvaluator.evaluate(d, DynamicDataSnapshot.sample(batteryPercent = 10)).design
        assertEquals(AnimationStyle.NONE, low.animationStyle)
        assertEquals(0xFFFF0000, (low.elements[0] as TextElement).colorArgb)
    }

    @Test
    fun backgroundOverrideWinsOverTheLivingSky() {
        val d = design(TextElement(id = "t")).copy(
            backgroundMode = BackgroundMode.TIME_OF_DAY,
            rules = listOf(
                ConditionalRule("r", "low", condition = RuleCondition.BatteryBelow(20), action = RuleAction.OverrideBackground(0xFF330000)),
            ),
        )
        val low = RuleEvaluator.evaluate(d, DynamicDataSnapshot.sample(batteryPercent = 5)).design
        assertEquals(BackgroundMode.STATIC, low.backgroundMode)
    }

    @Test
    fun designsSavedBeforeThisVersionStillOpen() {
        val old = """
            {"id":"x","name":"Old","animationStyle":"PULSE_GLOW","elements":[
              {"type":"text","id":"t","text":"{time}","fontSizeSp":64.0},
              {"type":"battery_gauge","id":"b"},
              {"type":"shape","id":"s"}
            ],"rules":[{"id":"r","name":"n","condition":{"type":"is_charging"},
              "action":{"type":"override_background","colorArgb":4278190080}}]}
        """.trimIndent()
        val design = LockCanvasJson.decodeFromString(CanvasDesign.serializer(), old)
        assertEquals(3, design.elements.size)
        assertTrue(design.elements.all { it.fx.isDefault })
        assertEquals(BackgroundMode.STATIC, design.backgroundMode)
        assertEquals(TouchEffect.NONE, design.touchEffect)
        assertNull(SceneAnimation.frameIntervalMs(design.copy(animationStyle = AnimationStyle.NONE)))
    }

    @Test
    fun everyTemplateSurvivesSavingAndLoading() {
        for (preset in PresetDesigns.all()) {
            val json = LockCanvasJson.encodeToString(preset)
            assertEquals(preset.name, preset, LockCanvasJson.decodeFromString(CanvasDesign.serializer(), json))
        }
    }

    @Test
    fun showcaseTemplatesArriveAfterTheFirstDesignWithoutTouchingOthers() {
        val mine = CanvasDesign(id = "mine", name = "Mine")
        val other = CanvasDesign(id = "other", name = "Other")
        val existing = ShowcasePresets.all().first()
        val result = addShowcasePresets(listOf(mine, existing, other))

        assertEquals("mine", result.first().id)
        assertEquals(2 + ShowcasePresets.all().size, result.size)
        assertEquals(result.size, result.map { it.id }.toSet().size)
        assertTrue(result.indexOf(other) > result.indexOf(mine))
        assertEquals(result, addShowcasePresets(result))
        assertEquals(ShowcasePresets.all().map { it.id }, addShowcasePresets(emptyList()).map { it.id })
    }

    @Test
    fun showcaseTemplatesActuallyMove() {
        for (preset in ShowcasePresets.all()) {
            assertTrue("${preset.name} should say what it does", preset.description.isNotBlank())
            assertEquals(preset.name, SceneAnimation.FRAME_INTERVAL_MS, SceneAnimation.frameIntervalMs(preset))
        }
    }
}
