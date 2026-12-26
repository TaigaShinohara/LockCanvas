package com.lockcanvas.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AnimationStyle {
    NONE,
    FLOATING_PARTICLES,
    PULSE_GLOW,
    SNOW,
    RAIN,
    STARS,
    FIREFLIES,
    PETALS,
    BUBBLES,
    AURORA,
    DIGITAL_RAIN,

    /** The screen fills with liquid up to the battery level. */
    LIQUID,
}

@Serializable
enum class BatteryGaugeStyle {
    BAR,
    CIRCULAR,
}

@Serializable
enum class ShapeType {
    RECTANGLE,
    CIRCLE,
    PILL,
    STAR,
    HEART,
    TRIANGLE,
    HEXAGON,
    DIAMOND,
}

@Serializable
sealed class CanvasElement {
    abstract val id: String
    abstract val xFraction: Float
    abstract val yFraction: Float
    abstract val scale: Float
    abstract val rotationDegrees: Float
    abstract val alpha: Float
    abstract val zIndex: Int
    abstract val visible: Boolean
    abstract val fx: ElementFx

    fun withPosition(xFraction: Float, yFraction: Float): CanvasElement = when (this) {
        is TextElement -> copy(xFraction = xFraction, yFraction = yFraction)
        is BatteryGaugeElement -> copy(xFraction = xFraction, yFraction = yFraction)
        is ShapeElement -> copy(xFraction = xFraction, yFraction = yFraction)
        is ImageElement -> copy(xFraction = xFraction, yFraction = yFraction)
        is AnalogClockElement -> copy(xFraction = xFraction, yFraction = yFraction)
    }

    fun withVisibility(visible: Boolean): CanvasElement = when (this) {
        is TextElement -> copy(visible = visible)
        is BatteryGaugeElement -> copy(visible = visible)
        is ShapeElement -> copy(visible = visible)
        is ImageElement -> copy(visible = visible)
        is AnalogClockElement -> copy(visible = visible)
    }

    fun withFx(fx: ElementFx): CanvasElement = when (this) {
        is TextElement -> copy(fx = fx)
        is BatteryGaugeElement -> copy(fx = fx)
        is ShapeElement -> copy(fx = fx)
        is ImageElement -> copy(fx = fx)
        is AnalogClockElement -> copy(fx = fx)
    }

    fun withId(id: String): CanvasElement = when (this) {
        is TextElement -> copy(id = id)
        is BatteryGaugeElement -> copy(id = id)
        is ShapeElement -> copy(id = id)
        is ImageElement -> copy(id = id)
        is AnalogClockElement -> copy(id = id)
    }

    fun withTransform(
        scale: Float = this.scale,
        rotationDegrees: Float = this.rotationDegrees,
        alpha: Float = this.alpha,
        zIndex: Int = this.zIndex,
    ): CanvasElement = when (this) {
        is TextElement -> copy(
            scale = scale,
            rotationDegrees = rotationDegrees,
            alpha = alpha,
            zIndex = zIndex,
        )
        is BatteryGaugeElement -> copy(
            scale = scale,
            rotationDegrees = rotationDegrees,
            alpha = alpha,
            zIndex = zIndex,
        )
        is ShapeElement -> copy(
            scale = scale,
            rotationDegrees = rotationDegrees,
            alpha = alpha,
            zIndex = zIndex,
        )
        is ImageElement -> copy(
            scale = scale,
            rotationDegrees = rotationDegrees,
            alpha = alpha,
            zIndex = zIndex,
        )
        is AnalogClockElement -> copy(
            scale = scale,
            rotationDegrees = rotationDegrees,
            alpha = alpha,
            zIndex = zIndex,
        )
    }
}

@Serializable
@SerialName("text")
data class TextElement(
    override val id: String,
    override val xFraction: Float = 0.5f,
    override val yFraction: Float = 0.5f,
    override val scale: Float = 1f,
    override val rotationDegrees: Float = 0f,
    override val alpha: Float = 1f,
    override val zIndex: Int = 10,
    override val visible: Boolean = true,
    val text: String = "LockCanvas",
    val colorArgb: Long = 0xFFFFFFFF,
    val fontSizeSp: Float = 24f,
    val bold: Boolean = false,
    val dynamicTemplate: Boolean = true,
    override val fx: ElementFx = ElementFx.NONE,
    val font: TextFont = TextFont.SANS,
    /** Extra spacing between letters in em, -0.05..0.5. */
    val letterSpacing: Float = 0f,
    /** Neon-style glow radius. 0 keeps the plain drop shadow. */
    val glowDp: Float = 0f,
    /** Bottom color of a vertical gradient. 0 means a single color. */
    val gradientColorArgb: Long = 0L,
    /** A short, high-contrast shadow in place of the ordinary shadow or glow. */
    val contrastShadow: Boolean = false,
) : CanvasElement()

@Serializable
@SerialName("battery_gauge")
data class BatteryGaugeElement(
    override val id: String,
    override val xFraction: Float = 0.5f,
    override val yFraction: Float = 0.56f,
    override val scale: Float = 1f,
    override val rotationDegrees: Float = 0f,
    override val alpha: Float = 1f,
    override val zIndex: Int = 10,
    override val visible: Boolean = true,
    val style: BatteryGaugeStyle = BatteryGaugeStyle.BAR,
    val widthFraction: Float = 0.58f,
    val heightFraction: Float = 0.045f,
    val activeColorArgb: Long = 0xFF34D399,
    val trackColorArgb: Long = 0x33FFFFFF,
    val textColorArgb: Long = 0xFFFFFFFF,
    val showLabel: Boolean = true,
    override val fx: ElementFx = ElementFx.NONE,
    val source: GaugeSource = GaugeSource.BATTERY,
) : CanvasElement()

@Serializable
@SerialName("shape")
data class ShapeElement(
    override val id: String,
    override val xFraction: Float = 0.5f,
    override val yFraction: Float = 0.52f,
    override val scale: Float = 1f,
    override val rotationDegrees: Float = 0f,
    override val alpha: Float = 1f,
    override val zIndex: Int = 0,
    override val visible: Boolean = true,
    val shapeType: ShapeType = ShapeType.RECTANGLE,
    val widthFraction: Float = 0.76f,
    val heightFraction: Float = 0.16f,
    val fillColorArgb: Long = 0x22FFFFFF,
    val strokeColorArgb: Long = 0x55FFFFFF,
    val strokeWidthDp: Float = 1.5f,
    val cornerRadiusDp: Float = 24f,
    override val fx: ElementFx = ElementFx.NONE,
    val glowDp: Float = 0f,
    /** Second fill color for a top-to-bottom gradient. 0 means a flat fill. */
    val fillColor2Argb: Long = 0L,
) : CanvasElement()

@Serializable
@SerialName("image")
data class ImageElement(
    override val id: String,
    override val xFraction: Float = 0.5f,
    override val yFraction: Float = 0.5f,
    override val scale: Float = 1f,
    override val rotationDegrees: Float = 0f,
    override val alpha: Float = 1f,
    override val zIndex: Int = 5,
    override val visible: Boolean = true,
    val uriString: String = "",
    val widthFraction: Float = 0.36f,
    val heightFraction: Float = 0.20f,
    val cornerRadiusDp: Float = 18f,
    override val fx: ElementFx = ElementFx.NONE,
    // Defaults preserve the original centered cover crop for older designs.
    val cropX: Float = .5f,
    val cropY: Float = .5f,
    val cropZoom: Float = 1f,
    val topShade: Float = 0f,
) : CanvasElement()

@Serializable
@SerialName("analog_clock")
data class AnalogClockElement(
    override val id: String,
    override val xFraction: Float = 0.5f,
    override val yFraction: Float = 0.5f,
    override val scale: Float = 1f,
    override val rotationDegrees: Float = 0f,
    override val alpha: Float = 1f,
    override val zIndex: Int = 10,
    override val visible: Boolean = true,
    override val fx: ElementFx = ElementFx.NONE,
    /** Diameter as a fraction of the screen width. */
    val sizeFraction: Float = 0.62f,
    val faceStyle: ClockFaceStyle = ClockFaceStyle.TICKS,
    val faceColorArgb: Long = 0x22FFFFFF,
    val handColorArgb: Long = 0xFFF8FAFC,
    val accentColorArgb: Long = 0xFFF87171,
    val showSeconds: Boolean = true,
) : CanvasElement()

@Serializable
data class CanvasDesign(
    val id: String,
    val name: String,
    val backgroundColorArgb: Long = 0xFF0B1020,
    val secondaryBackgroundColorArgb: Long = 0xFF16223D,
    val backgroundGradientEnabled: Boolean = true,
    val animationStyle: AnimationStyle = AnimationStyle.NONE,
    val elements: List<CanvasElement> = emptyList(),
    val rules: List<ConditionalRule> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
    val tintBackgroundImage: Boolean = false,
    val backgroundMode: BackgroundMode = BackgroundMode.STATIC,
    /** Color of the scene effect. 0 uses the effect's own colors. */
    val effectColorArgb: Long = 0L,
    /** Amount of particles, 0.3..2. */
    val effectIntensity: Float = 1f,
    /** Speed of the scene effect, 0.3..2.5. */
    val effectSpeed: Float = 1f,
    val touchEffect: TouchEffect = TouchEffect.NONE,
    /** One line shown under the name in the gallery, telling what is special about it. */
    val description: String = "",
    /** When set, the home screen shows only the background; the lock screen keeps everything. */
    val hideOnHomeScreen: Boolean = false,
    /** Black veil over a full-screen background photo, 0..0.7, so text stays readable. */
    val backgroundDim: Float = 0f,
    val hideOnLockScreen: Boolean = false,
    val raiseHomeContent: Boolean = false,
    val roomyLockContent: Boolean = false,
)
