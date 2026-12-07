package com.lockcanvas.app.engine

import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ElementFx
import com.lockcanvas.app.model.EntranceType
import com.lockcanvas.app.model.GaugeSource
import com.lockcanvas.app.model.MotionType
import com.lockcanvas.app.model.TapReaction
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TouchEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** A recent touch on the scene, in screen fractions. */
class TouchPoint(
    val xFraction: Float,
    val yFraction: Float,
    val ageSec: Float,
)

/**
 * Everything about a frame that comes from the user rather than the design:
 * how long ago the screen woke, where it was touched and which parts were
 * tapped. The default describes a scene at rest.
 */
class SceneInteraction(
    val wakeElapsedSec: Float = SETTLED,
    val touches: List<TouchPoint> = emptyList(),
    val elementTapAges: Map<String, Float> = emptyMap(),
) {
    companion object {
        const val SETTLED = 1_000_000f
        val NONE = SceneInteraction()
    }
}

/** Decides how often a design has to be redrawn. Pure, so it is unit-tested. */
object SceneAnimation {
    const val FRAME_INTERVAL_MS = 33L
    const val SECONDS_INTERVAL_MS = 250L
    const val TOUCH_LIFETIME_SEC = 1.5f
    const val TYPEWRITER_DURATION_SEC = 1.4f

    /** Null when the design only changes with time, battery or other data. */
    fun frameIntervalMs(design: CanvasDesign): Long? {
        if (design.animationStyle != AnimationStyle.NONE) return FRAME_INTERVAL_MS
        var needsSeconds = false
        for (element in design.elements) {
            if (!element.visible) continue
            if (element.fx.isAnimated) return FRAME_INTERVAL_MS
            when (element) {
                is AnalogClockElement -> if (element.showSeconds) return FRAME_INTERVAL_MS
                is TextElement ->
                    if (element.dynamicTemplate && "{second}" in element.text) needsSeconds = true
                is BatteryGaugeElement ->
                    if (element.source == GaugeSource.MINUTE_PROGRESS) needsSeconds = true
                else -> Unit
            }
        }
        return if (needsSeconds) SECONDS_INTERVAL_MS else null
    }

    /** Seconds after waking until every entrance animation has finished. */
    fun entranceEndSec(design: CanvasDesign): Float {
        var end = 0f
        for (element in design.elements) {
            if (!element.visible) continue
            val fx = element.fx
            if (fx.entrance == EntranceType.NONE) continue
            end = maxOf(end, fx.entranceDelaySec.coerceAtLeast(0f) + entranceDuration(fx.entrance))
        }
        return end
    }

    fun entranceDuration(entrance: EntranceType): Float =
        if (entrance == EntranceType.TYPEWRITER) TYPEWRITER_DURATION_SEC else ElementFx.ENTRANCE_DURATION_SEC

    fun reactsToTouch(design: CanvasDesign): Boolean =
        design.touchEffect != TouchEffect.NONE ||
            design.animationStyle == AnimationStyle.FIREFLIES ||
            design.elements.any { it.visible && it.fx.tap != TapReaction.NONE }
}

/** Offsets applied to one part for one frame. Reused to avoid allocation. */
class ElementPose {
    var dx = 0f
    var dy = 0f
    var scale = 1f
    var rotation = 0f
    var alpha = 1f
    var hueShift = 0f

    /** Portion of a text that is typed out so far, 0..1. */
    var textReveal = 1f

    fun reset() {
        dx = 0f
        dy = 0f
        scale = 1f
        rotation = 0f
        alpha = 1f
        hueShift = 0f
        textReveal = 1f
    }
}

object MotionMath {
    private const val TWO_PI = (2.0 * PI).toFloat()

    fun compute(
        out: ElementPose,
        fx: ElementFx,
        timeSec: Float,
        wakeElapsedSec: Float,
        tapAgeSec: Float?,
        unit: Float,
        width: Float,
        height: Float,
        xFraction: Float,
    ) {
        out.reset()
        if (fx.isDefault) return
        val amount = fx.amount.coerceIn(0f, 4f)
        val ts = timeSec * fx.speed.coerceIn(0.05f, 5f)
        val ph = fx.phase * TWO_PI

        when (fx.motion) {
            MotionType.NONE -> Unit
            MotionType.FLOAT -> {
                out.dy = sin(ts * 1.6f + ph) * 9f * unit * amount
                out.dx = sin(ts * 1.1f + ph * 1.7f) * 3.5f * unit * amount
            }
            MotionType.PULSE -> out.scale = 1f + 0.07f * amount * sin(ts * 2.8f + ph)
            MotionType.SPIN -> out.rotation = (ts * 48f + fx.phase * 360f) % 360f
            MotionType.SWING -> out.rotation = sin(ts * 2.2f + ph) * 9f * amount
            MotionType.BLINK -> {
                val depth = (0.75f * amount).coerceIn(0f, 1f)
                out.alpha = 1f - depth * (0.5f - 0.5f * cos(ts * 3.2f + ph))
            }
            MotionType.ORBIT -> {
                val radius = 42f * unit * amount
                out.dx = cos(ts * 0.9f + ph) * radius
                out.dy = sin(ts * 0.9f + ph) * radius
            }
            MotionType.DRIFT -> {
                // Crosses the screen and re-enters from the other side.
                val span = 1.4f
                val travelled = xFraction + 0.2f + ts * 0.035f * amount + fx.phase * span
                val wrapped = travelled - floor(travelled / span) * span - 0.2f
                out.dx = (wrapped - xFraction) * width
            }
            MotionType.GLITCH -> {
                val cycle = ts * 0.9f + fx.phase
                if (cycle - floor(cycle) < 0.14f) {
                    out.dx = sin(ts * 97f) * 6f * unit * amount
                    out.dy = cos(ts * 71f) * 2f * unit * amount
                    out.alpha = 0.72f
                }
            }
            MotionType.RAINBOW -> {
                val hue = ts * 40f + fx.phase * 360f
                // Never exactly zero, which would read as "no tint".
                out.hueShift = (hue - floor(hue / 360f) * 360f).coerceAtLeast(0.01f)
            }
        }

        if (fx.entrance != EntranceType.NONE) {
            val duration = SceneAnimation.entranceDuration(fx.entrance)
            val p = ((wakeElapsedSec - fx.entranceDelaySec.coerceAtLeast(0f)) / duration).coerceIn(0f, 1f)
            if (p < 1f) {
                val e = easeOutCubic(p)
                when (fx.entrance) {
                    EntranceType.NONE -> Unit
                    EntranceType.FADE -> out.alpha *= e
                    EntranceType.RISE -> {
                        out.dy += (1f - e) * 46f * unit
                        out.alpha *= e
                    }
                    EntranceType.DROP -> {
                        out.dy -= (1f - easeOutBounce(p)) * height * 0.35f
                        out.alpha *= min(1f, p * 4f)
                    }
                    EntranceType.ZOOM -> {
                        out.scale *= 0.55f + 0.45f * easeOutBack(p)
                        out.alpha *= min(1f, p * 3f)
                    }
                    EntranceType.SPIN_IN -> {
                        out.rotation += (1f - e) * -200f
                        out.scale *= 0.4f + 0.6f * e
                        out.alpha *= e
                    }
                    EntranceType.TYPEWRITER -> {
                        out.textReveal = p
                        out.alpha *= min(1f, p * 6f)
                    }
                }
            }
        }

        if (fx.tap != TapReaction.NONE && tapAgeSec != null &&
            tapAgeSec >= 0f && tapAgeSec < ElementFx.TAP_DURATION_SEC
        ) {
            val k = tapAgeSec / ElementFx.TAP_DURATION_SEC
            when (fx.tap) {
                TapReaction.NONE -> Unit
                TapReaction.BOUNCE -> out.scale *= 1f + 0.3f * exp(-3.5f * k) * sin(k * 14f)
                TapReaction.SPIN -> out.rotation += 360f * easeOutCubic(k)
                TapReaction.SHAKE -> out.dx += sin(k * 44f) * 11f * unit * (1f - k)
                TapReaction.FLASH -> out.alpha *= 0.25f + 0.75f * abs(cos(k * PI.toFloat() * 3f))
                TapReaction.POP -> out.scale *= 1f + 0.45f * sin(PI.toFloat() * k)
            }
        }
        out.alpha = out.alpha.coerceIn(0f, 1f)
    }

    fun easeOutCubic(p: Float): Float {
        val q = 1f - p.coerceIn(0f, 1f)
        return 1f - q * q * q
    }

    fun easeOutBack(p: Float): Float {
        val c1 = 1.70158f
        val q = p.coerceIn(0f, 1f) - 1f
        return 1f + (c1 + 1f) * q * q * q + c1 * q * q
    }

    fun easeOutBounce(p: Float): Float {
        var x = p.coerceIn(0f, 1f)
        val n = 7.5625f
        val d = 2.75f
        return when {
            x < 1f / d -> n * x * x
            x < 2f / d -> { x -= 1.5f / d; n * x * x + 0.75f }
            x < 2.5f / d -> { x -= 2.25f / d; n * x * x + 0.9375f }
            else -> { x -= 2.625f / d; n * x * x + 0.984375f }
        }
    }
}

/**
 * Sky colors for a time of day, interpolated between a few keyframes so the
 * background moves from night through sunrise, day and sunset.
 */
object SkyPalette {
    private val hours = floatArrayOf(0f, 4.5f, 6f, 7.5f, 10f, 15f, 17.2f, 18.4f, 19.6f, 21f, 24f)
    private val top = intArrayOf(
        0xFF040A22.toInt(), 0xFF0C1438.toInt(), 0xFF3B4C8C.toInt(), 0xFF5B8FD6.toInt(),
        0xFF3A8BE0.toInt(), 0xFF2F7FD8.toInt(), 0xFF4A62B0.toInt(), 0xFF3A3478.toInt(),
        0xFF191B4D.toInt(), 0xFF080E2C.toInt(), 0xFF040A22.toInt(),
    )
    private val bottom = intArrayOf(
        0xFF101C40.toInt(), 0xFF2A2456.toInt(), 0xFFF2A07B.toInt(), 0xFFF9D8A8.toInt(),
        0xFFAEDCF9.toInt(), 0xFFC4E6FB.toInt(), 0xFFFBB36B.toInt(), 0xFFEE6F57.toInt(),
        0xFF7A3F6E.toInt(), 0xFF1B1D4A.toInt(), 0xFF101C40.toInt(),
    )

    fun topColor(hourFraction: Float): Int = sample(top, hourFraction)
    fun bottomColor(hourFraction: Float): Int = sample(bottom, hourFraction)

    /** 1 in the middle of the night, 0 in daylight. */
    fun nightFactor(hourFraction: Float): Float {
        val h = wrap(hourFraction)
        return when {
            h < 4.8f || h >= 20f -> 1f
            h < 6.4f -> 1f - (h - 4.8f) / 1.6f
            h < 18.2f -> 0f
            else -> (h - 18.2f) / 1.8f
        }.coerceIn(0f, 1f)
    }

    private fun wrap(hourFraction: Float): Float {
        val h = hourFraction % 24f
        return if (h < 0f) h + 24f else h
    }

    private fun sample(colors: IntArray, hourFraction: Float): Int {
        val h = wrap(hourFraction)
        var i = 0
        while (i < hours.size - 2 && h >= hours[i + 1]) i++
        val t = ((h - hours[i]) / (hours[i + 1] - hours[i])).coerceIn(0f, 1f)
        return lerpColor(colors[i], colors[i + 1], t)
    }

    fun lerpColor(a: Int, b: Int, t: Float): Int {
        val aa = a ushr 24 and 0xFF
        val ar = a ushr 16 and 0xFF
        val ag = a ushr 8 and 0xFF
        val ab = a and 0xFF
        val ba = b ushr 24 and 0xFF
        val br = b ushr 16 and 0xFF
        val bg = b ushr 8 and 0xFF
        val bb = b and 0xFF
        return ((aa + (ba - aa) * t).toInt() shl 24) or
            ((ar + (br - ar) * t).toInt() shl 16) or
            ((ag + (bg - ag) * t).toInt() shl 8) or
            (ab + (bb - ab) * t).toInt()
    }
}
