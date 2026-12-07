package com.lockcanvas.app.model

import kotlinx.serialization.Serializable

/** Motion that keeps looping while the lock screen is visible. */
@Serializable
enum class MotionType {
    NONE,
    FLOAT,
    PULSE,
    SPIN,
    SWING,
    BLINK,
    ORBIT,
    DRIFT,
    GLITCH,
    RAINBOW,
}

/** One-shot animation played each time the screen wakes. */
@Serializable
enum class EntranceType {
    NONE,
    FADE,
    RISE,
    DROP,
    ZOOM,
    SPIN_IN,
    TYPEWRITER,
}

/** One-shot animation played when the part itself is tapped. */
@Serializable
enum class TapReaction {
    NONE,
    BOUNCE,
    SPIN,
    SHAKE,
    FLASH,
    POP,
}

/** What a touch anywhere on the wallpaper leaves behind. */
@Serializable
enum class TouchEffect {
    NONE,
    RIPPLE,
    SPARKLE,
    HEARTS,
}

@Serializable
enum class BackgroundMode {
    /** The colors picked by the user. */
    STATIC,

    /** A sky that follows the real time of day, with sun, moon and stars. */
    TIME_OF_DAY,
}

@Serializable
enum class TextFont {
    SANS,
    SERIF,
    MONO,
    CONDENSED,
    LIGHT,
    CURSIVE,
}

@Serializable
enum class GaugeSource {
    BATTERY,
    DAY_PROGRESS,
    YEAR_PROGRESS,
    HOUR_PROGRESS,
    MINUTE_PROGRESS,
}

@Serializable
enum class ClockFaceStyle {
    MINIMAL,
    TICKS,
    NUMERALS,
}

/**
 * Per-part animation and interaction settings. Everything defaults to "off",
 * so designs saved before this existed read back unchanged.
 */
@Serializable
data class ElementFx(
    val motion: MotionType = MotionType.NONE,
    /** Multiplier on the loop speed, 0.25..3. */
    val speed: Float = 1f,
    /** Multiplier on the size of the motion, 0.25..3. */
    val amount: Float = 1f,
    /** Loop offset in 0..1 so that parts sharing a motion do not move in sync. */
    val phase: Float = 0f,
    val entrance: EntranceType = EntranceType.NONE,
    val entranceDelaySec: Float = 0f,
    val tap: TapReaction = TapReaction.NONE,
    /** Extra movement with device tilt, -1..1. Negative moves against the tilt. */
    val tiltDepth: Float = 0f,
) {
    val isAnimated: Boolean get() = motion != MotionType.NONE
    val isDefault: Boolean get() = this == NONE

    companion object {
        val NONE = ElementFx()
        const val ENTRANCE_DURATION_SEC = 0.7f
        const val TAP_DURATION_SEC = 0.75f
    }
}
