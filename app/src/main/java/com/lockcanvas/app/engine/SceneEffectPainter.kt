package com.lockcanvas.app.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ShapeType
import com.lockcanvas.app.model.TouchEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** Unit-sized outlines shared by shape parts and touch effects. */
object ShapePaths {
    private val matrix = Matrix()

    /** Builds [type] centred on the origin inside a [w] x [h] box. False for types drawn directly. */
    fun build(path: Path, type: ShapeType, w: Float, h: Float): Boolean {
        path.reset()
        when (type) {
            ShapeType.STAR -> star(path, 5, 0.42f)
            ShapeType.HEART -> heart(path)
            ShapeType.TRIANGLE -> polygon(path, 3)
            ShapeType.HEXAGON -> polygon(path, 6)
            ShapeType.DIAMOND -> polygon(path, 4)
            ShapeType.RECTANGLE, ShapeType.CIRCLE, ShapeType.PILL -> return false
        }
        matrix.setScale(w / 2f, h / 2f)
        path.transform(matrix)
        return true
    }

    fun star(path: Path, points: Int, innerRatio: Float) {
        val step = PI / points
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) 1f else innerRatio
            val a = -PI / 2 + i * step
            val x = (cos(a) * r).toFloat()
            val y = (sin(a) * r).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    fun polygon(path: Path, sides: Int) {
        for (i in 0 until sides) {
            val a = -PI / 2 + i * 2 * PI / sides
            val x = cos(a).toFloat()
            val y = sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    fun heart(path: Path) {
        path.moveTo(0f, 0.95f)
        path.cubicTo(-1.35f, 0.05f, -0.95f, -1.1f, 0f, -0.42f)
        path.cubicTo(0.95f, -1.1f, 1.35f, 0.05f, 0f, 0.95f)
        path.close()
    }
}

/**
 * Draws full-scene effects. Every effect is a pure function of time, so no
 * particle state has to survive between frames or engine restarts.
 */
class SceneEffectPainter internal constructor(
    /** Shared with the renderer so steady gradients (sky, liquid) are built once. */
    private val gradients: GradientCache,
) {
    constructor() : this(GradientCache())

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val path = Path()
    private val rect = RectF()

    fun drawSky(canvas: Canvas, width: Int, height: Int, snapshot: DynamicDataSnapshot, timeSec: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val hour = snapshot.hourFraction
        val topColor = SkyPalette.topColor(hour)
        val bottomColor = SkyPalette.bottomColor(hour)
        // Snow and stars share this paint and may leave it translucent on the next frame.
        paint.alpha = 255
        paint.shader = gradients.linear(0f, 0f, 0f, h, topColor, bottomColor)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val night = SkyPalette.nightFactor(hour)
        if (night > 0.02f) {
            for (i in 0 until 70) {
                val twinkle = 0.55f + 0.45f * sin(timeSec * (0.5f + 1.6f * rnd(i, 4)) + i)
                paint.color = Color.argb((235 * night * twinkle * (0.4f + 0.6f * rnd(i, 5))).toInt(), 255, 255, 255)
                canvas.drawCircle(
                    rnd(i, 1) * w,
                    rnd(i, 2) * h * 0.72f,
                    (0.5f + 1.5f * rnd(i, 3)) * w / 390f,
                    paint,
                )
            }
        }

        val isDay = hour in 5.5f..18.5f
        val rawU = if (isDay) {
            (hour - 5.5f) / 13f
        } else {
            ((if (hour < 12f) hour + 24f else hour) - 18.5f) / 11f
        }
        val u = rawU.coerceIn(0f, 1f)
        val cx = w * (0.10f + 0.80f * u)
        val arc = sin(PI.toFloat() * u)
        val cy = h * (0.37f - arc * 0.25f)
        if (isDay) {
            val lowSun = 1f - arc
            val disc = SkyPalette.lerpColor(0xFFFFF7DC.toInt(), 0xFFFFB86B.toInt(), lowSun)
            val glowRadius = w * 0.34f
            paint.shader = RadialGradient(
                cx, cy, glowRadius,
                withAlpha(disc, 120), withAlpha(disc, 0), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, glowRadius, paint)
            paint.shader = null
            paint.color = disc
            canvas.drawCircle(cx, cy, w * 0.058f, paint)
        } else {
            val glowRadius = w * 0.22f
            paint.shader = RadialGradient(
                cx, cy, glowRadius,
                Color.argb(70, 226, 232, 255), Color.argb(0, 226, 232, 255), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, glowRadius, paint)
            paint.shader = null
            val r = w * 0.048f
            paint.color = 0xFFF1F5F9.toInt()
            canvas.drawCircle(cx, cy, r, paint)
            // A sky-colored disc over one side turns the moon into a crescent.
            paint.color = SkyPalette.lerpColor(topColor, bottomColor, (cy / h).coerceIn(0f, 1f))
            canvas.drawCircle(cx + r * 0.42f, cy - r * 0.18f, r * 0.86f, paint)
        }
    }

    fun drawEffect(
        canvas: Canvas,
        width: Int,
        height: Int,
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
        timeSec: Float,
        tiltX: Float,
        touches: List<TouchPoint>,
    ) {
        val style = design.animationStyle
        if (style == AnimationStyle.NONE) return
        val w = width.toFloat()
        val h = height.toFloat()
        val unit = (w / 390f).coerceAtLeast(0.25f)
        val intensity = design.effectIntensity.coerceIn(0.2f, 2.5f)
        val t = timeSec * design.effectSpeed.coerceIn(0.1f, 3f)
        val custom = design.effectColorArgb.toInt()
        val hasCustom = design.effectColorArgb != 0L
        paint.shader = null
        paint.style = Paint.Style.FILL

        when (style) {
            AnimationStyle.NONE -> Unit
            AnimationStyle.PULSE_GLOW -> {
                val pulse = 0.5f + 0.5f * sin(t * 1.15f)
                val radius = min(w, h) * (0.42f + 0.08f * pulse)
                val base = if (hasCustom) custom else 0xFF64D2FF.toInt()
                val alpha = ((26 + 28 * pulse) * intensity).toInt().coerceIn(0, 200)
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.52f, radius.coerceAtLeast(1f),
                    withAlpha(base, alpha), withAlpha(base, 0), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(w * 0.5f, h * 0.52f, radius, paint)
                paint.shader = null
            }
            AnimationStyle.FLOATING_PARTICLES -> {
                val count = (18 * intensity).toInt()
                for (i in 0 until count) {
                    val seed = (i + 1) * 1.6180339f
                    val baseX = (seed * 97.3f) % 1f
                    val baseY = (seed * 53.7f) % 1f
                    val speed = 0.015f + (i % 5) * 0.006f
                    val driftX = sin(t * 0.6f + seed * 6.28f) * 0.025f + tiltX * 0.03f
                    val y = frac(baseY - t * speed)
                    val x = (baseX + driftX).coerceIn(0.02f, 0.98f)
                    val twinkle = 0.45f + 0.55f * sin(t * 1.4f + i * 0.9f)
                    val alpha = (28 + (56 * twinkle).toInt()).coerceIn(10, 120)
                    paint.color = when {
                        hasCustom -> withAlpha(custom, alpha)
                        i % 2 == 0 -> Color.argb(alpha, 100, 210, 255)
                        else -> Color.argb(alpha, 192, 132, 252)
                    }
                    canvas.drawCircle(x * w, y * h, (2.2f + (i % 4) * 1.4f) * unit, paint)
                }
            }
            AnimationStyle.SNOW -> {
                val count = (70 * intensity).toInt()
                val base = if (hasCustom) custom else Color.WHITE
                for (i in 0 until count) {
                    val depth = rnd(i, 1)
                    val y = frac(rnd(i, 2) + t * (0.035f + 0.07f * depth))
                    val sway = sin(t * (0.5f + depth) + i) * 0.018f
                    val x = frac(rnd(i, 3) + sway + tiltX * 0.3f * y * (0.4f + depth) + 2f)
                    paint.color = withAlpha(base, (80 + 150 * depth).toInt())
                    canvas.drawCircle(x * w, y * h * 1.04f - h * 0.02f, (1.2f + 3.2f * depth) * unit, paint)
                }
            }
            AnimationStyle.RAIN -> {
                val count = (90 * intensity).toInt()
                val base = if (hasCustom) custom else 0xFFBFE3FF.toInt()
                val slant = 0.06f + tiltX * 0.35f
                stroke.strokeCap = Paint.Cap.ROUND
                for (i in 0 until count) {
                    val depth = rnd(i, 1)
                    val y = frac(rnd(i, 2) + t * (0.9f + 0.9f * depth)) * 1.2f - 0.1f
                    val x = frac(rnd(i, 3) + slant * y + 2f)
                    val len = (14f + 22f * depth) * unit
                    stroke.color = withAlpha(base, (50 + 100 * depth).toInt())
                    stroke.strokeWidth = (0.8f + 0.9f * depth) * unit
                    canvas.drawLine(x * w, y * h, x * w - slant * len, y * h - len, stroke)
                }
                stroke.strokeCap = Paint.Cap.BUTT
            }
            AnimationStyle.STARS -> {
                val count = (90 * intensity).toInt()
                val base = if (hasCustom) custom else Color.WHITE
                for (i in 0 until count) {
                    val twinkle = 0.5f + 0.5f * sin(t * (0.6f + 2f * rnd(i, 4)) + i)
                    paint.color = withAlpha(base, (50 + 205 * twinkle * (0.35f + 0.65f * rnd(i, 5))).toInt())
                    canvas.drawCircle(
                        frac(rnd(i, 1) - tiltX * 0.02f + 1f) * w,
                        rnd(i, 2) * h,
                        (0.6f + 1.7f * rnd(i, 3)) * unit,
                        paint,
                    )
                }
                // One shooting star every few seconds.
                val cycle = t / 6f
                val index = floor(cycle).toInt()
                val k = cycle - index
                if (k < 0.16f) {
                    val p = k / 0.16f
                    val direction = if (rnd(index, 9) > 0.5f) 1f else -1f
                    val startX = (0.2f + 0.6f * rnd(index, 7)) * w
                    val startY = (0.05f + 0.3f * rnd(index, 8)) * h
                    val headX = startX + direction * w * 0.5f * p
                    val headY = startY + h * 0.16f * p
                    val tail = min(p * 3f, 1f) * w * 0.16f
                    val tailX = headX - direction * tail
                    val tailY = headY - tail * 0.32f
                    stroke.shader = LinearGradient(
                        headX, headY, tailX, tailY,
                        withAlpha(base, (255 * (1f - p * p)).toInt()), withAlpha(base, 0),
                        Shader.TileMode.CLAMP,
                    )
                    stroke.strokeWidth = 2.2f * unit
                    stroke.strokeCap = Paint.Cap.ROUND
                    canvas.drawLine(headX, headY, tailX, tailY, stroke)
                    stroke.shader = null
                    stroke.strokeCap = Paint.Cap.BUTT
                }
            }
            AnimationStyle.FIREFLIES -> {
                val count = (20 * intensity).toInt()
                val base = if (hasCustom) custom else 0xFFE4FF8A.toInt()
                val newest = touches.minByOrNull { it.ageSec }
                val pull = newest?.let { (1f - it.ageSec / SceneAnimation.TOUCH_LIFETIME_SEC).coerceIn(0f, 1f) * 0.8f } ?: 0f
                for (i in 0 until count) {
                    var x = 0.5f + 0.46f * sin(t * (0.11f + 0.10f * rnd(i, 1)) + rnd(i, 2) * 6.28f)
                    var y = 0.55f + 0.40f * sin(t * (0.13f + 0.09f * rnd(i, 3)) + rnd(i, 4) * 6.28f)
                    if (newest != null && pull > 0f) {
                        val a = rnd(i, 5) * 6.28f + t * 0.8f
                        val ring = 0.03f + 0.07f * rnd(i, 6)
                        x += (newest.xFraction + cos(a) * ring - x) * pull
                        y += (newest.yFraction + sin(a) * ring * w / h - y) * pull
                    }
                    val glow = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * (1.1f + rnd(i, 7)) + i * 1.7f))
                    val r = (1.6f + 1.6f * rnd(i, 8)) * unit
                    val px = x * w - tiltX * w * 0.02f
                    val py = y * h
                    paint.color = withAlpha(base, (38 * glow).toInt())
                    canvas.drawCircle(px, py, r * 5f, paint)
                    paint.color = withAlpha(base, (80 * glow).toInt())
                    canvas.drawCircle(px, py, r * 2.4f, paint)
                    paint.color = withAlpha(base, (255 * glow).toInt())
                    canvas.drawCircle(px, py, r, paint)
                }
            }
            AnimationStyle.PETALS -> {
                val count = (26 * intensity).toInt()
                for (i in 0 until count) {
                    val depth = rnd(i, 1)
                    val y = frac(rnd(i, 2) + t * (0.03f + 0.045f * depth)) * 1.1f - 0.05f
                    val sway = sin(t * (0.7f + depth) + i * 1.3f) * 0.05f
                    val x = frac(rnd(i, 3) + sway + y * (0.12f + tiltX * 0.3f) + 2f)
                    val r = (4.5f + 5f * depth) * unit
                    val base = when {
                        hasCustom -> custom
                        i % 3 == 0 -> 0xFFFBCFE8.toInt()
                        i % 3 == 1 -> 0xFFF9A8D4.toInt()
                        else -> 0xFFFFE4EF.toInt()
                    }
                    paint.color = withAlpha(base, (120 + 120 * depth).toInt())
                    canvas.save()
                    canvas.translate(x * w, y * h)
                    canvas.rotate(t * 70f * (rnd(i, 4) - 0.5f) * 2f + i * 40f)
                    val flutter = abs(cos(t * (1.2f + rnd(i, 5)) + i)).coerceAtLeast(0.25f)
                    rect.set(-r, -r * 0.55f * flutter, r, r * 0.55f * flutter)
                    canvas.drawOval(rect, paint)
                    canvas.restore()
                }
            }
            AnimationStyle.BUBBLES -> {
                val count = (22 * intensity).toInt()
                val base = if (hasCustom) custom else 0xFFBAE6FD.toInt()
                for (i in 0 until count) {
                    val depth = rnd(i, 1)
                    val y = 1.05f - frac(rnd(i, 2) + t * (0.03f + 0.05f * depth)) * 1.1f
                    val x = rnd(i, 3) + sin(t * 0.8f + i) * 0.015f + tiltX * 0.04f * (1f - y)
                    val r = (3f + 9f * depth) * unit
                    stroke.color = withAlpha(base, (50 + 90 * depth).toInt())
                    stroke.strokeWidth = 1.2f * unit
                    canvas.drawCircle(x * w, y * h, r, stroke)
                    paint.color = withAlpha(base, (22 + 30 * depth).toInt())
                    canvas.drawCircle(x * w, y * h, r, paint)
                    paint.color = withAlpha(Color.WHITE, (90 + 80 * depth).toInt())
                    canvas.drawCircle(x * w - r * 0.35f, y * h - r * 0.35f, r * 0.16f, paint)
                }
            }
            AnimationStyle.AURORA -> {
                val bands = intArrayOf(0xFF34D399.toInt(), 0xFF22D3EE.toInt(), 0xFFA78BFA.toInt())
                val steps = 24
                for (b in bands.indices) {
                    val base = if (hasCustom) custom else bands[b]
                    val baseY = h * (0.16f + 0.13f * b)
                    val depth = h * 0.28f
                    path.reset()
                    for (s in 0..steps) {
                        val fx = s / steps.toFloat()
                        val y = baseY +
                            sin(fx * 3.2f + t * 0.25f * (1f + b * 0.3f) + b * 2f + tiltX) * h * 0.05f +
                            sin(fx * 7.1f - t * 0.18f + b) * h * 0.02f
                        if (s == 0) path.moveTo(0f, y) else path.lineTo(fx * w, y)
                    }
                    path.lineTo(w, baseY + depth)
                    path.lineTo(0f, baseY + depth)
                    path.close()
                    val alpha = ((70 + 30 * sin(t * 0.4f + b)) * intensity.coerceAtMost(1.6f)).toInt().coerceIn(0, 200)
                    paint.shader = LinearGradient(
                        0f, baseY - h * 0.07f, 0f, baseY + depth,
                        withAlpha(base, alpha), withAlpha(base, 0), Shader.TileMode.CLAMP,
                    )
                    canvas.drawPath(path, paint)
                    paint.shader = null
                }
            }
            AnimationStyle.DIGITAL_RAIN -> {
                val base = if (hasCustom) custom else 0xFF34D399.toInt()
                val columns = (16 * intensity.coerceIn(0.6f, 1.6f)).toInt().coerceAtLeast(6)
                val cell = w / columns
                val rows = (h / cell).toInt() + 2
                val trail = 14
                glyphPaint.textSize = cell * 0.86f
                for (c in 0 until columns) {
                    val speed = 0.10f + 0.20f * rnd(c, 1)
                    val head = (frac(rnd(c, 2) + t * speed) * (rows + trail)).toInt()
                    for (j in 0 until trail) {
                        val row = head - j
                        if (row < 0 || row >= rows) continue
                        val flicker = (t * (2f + 3f * rnd(c, 3))).toInt()
                        val glyph = GLYPHS[((rnd(c * 131 + row, flicker % 7) * GLYPHS.length).toInt())
                            .coerceIn(0, GLYPHS.length - 1)]
                        val fade = 1f - j / trail.toFloat()
                        glyphPaint.color = if (j == 0) {
                            withAlpha(SkyPalette.lerpColor(base, Color.WHITE, 0.75f), 255)
                        } else {
                            withAlpha(base, (220 * fade * fade).toInt())
                        }
                        canvas.drawText(glyph.toString(), (c + 0.5f) * cell, (row + 0.85f) * cell, glyphPaint)
                    }
                }
            }
            AnimationStyle.LIQUID -> drawLiquid(canvas, w, h, unit, snapshot, t, tiltX, intensity, custom, hasCustom)
        }
    }

    private fun drawLiquid(
        canvas: Canvas,
        w: Float,
        h: Float,
        unit: Float,
        snapshot: DynamicDataSnapshot,
        t: Float,
        tiltX: Float,
        intensity: Float,
        custom: Int,
        hasCustom: Boolean,
    ) {
        val level = snapshot.batteryPercent.coerceIn(0, 100) / 100f
        val surfaceY = h * (0.97f - level * 0.93f)
        val base = when {
            hasCustom -> custom
            snapshot.batteryPercent <= 15 -> 0xFFF87171.toInt()
            snapshot.batteryPercent <= 40 -> 0xFFFBBF24.toInt()
            else -> 0xFF22D3EE.toInt()
        }
        // Liquid stays level with the ground while the phone tilts.
        val slope = (tiltX * 0.5f).coerceIn(-0.45f, 0.45f)
        val amp = 7f * unit * (if (snapshot.isCharging) 1.5f else 1f)
        val steps = 28
        for (layer in 0..1) {
            val phase = if (layer == 0) 1.9f else 0f
            val direction = if (layer == 0) -1f else 1f
            path.reset()
            path.moveTo(0f, h)
            for (s in 0..steps) {
                val fx = s / steps.toFloat()
                val y = surfaceY + (fx - 0.5f) * w * slope +
                    sin(fx * 8.2f + direction * t * 1.4f + phase) * amp +
                    sin(fx * 17f - direction * t * 0.9f + phase) * amp * 0.4f
                path.lineTo(fx * w, y)
            }
            path.lineTo(w, h)
            path.close()
            if (layer == 0) {
                paint.shader = null
                paint.color = withAlpha(base, 70)
            } else {
                paint.shader = gradients.linear(
                    0f, surfaceY - amp * 2f, 0f, h,
                    withAlpha(base, 150), withAlpha(SkyPalette.lerpColor(base, Color.BLACK, 0.45f), 215),
                )
            }
            canvas.drawPath(path, paint)
            paint.shader = null
        }
        val bubbles = ((if (snapshot.isCharging) 22 else 10) * intensity).toInt()
        val rise = if (snapshot.isCharging) 2.2f else 1f
        for (i in 0 until bubbles) {
            val x = rnd(i, 1)
            val k = frac(rnd(i, 2) + t * rise * (0.05f + 0.08f * rnd(i, 3)))
            val y = h - (h - surfaceY - amp) * k
            if (y < surfaceY) continue
            paint.color = withAlpha(Color.WHITE, (30 + 60 * (1f - k)).toInt())
            canvas.drawCircle(
                (x + sin(t + i) * 0.01f) * w,
                y,
                (1.5f + 3.5f * rnd(i, 4)) * unit,
                paint,
            )
        }
    }

    fun drawTouchEffect(
        canvas: Canvas,
        width: Int,
        height: Int,
        effect: TouchEffect,
        colorArgb: Long,
        touches: List<TouchPoint>,
    ) {
        if (effect == TouchEffect.NONE || touches.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val unit = (w / 390f).coerceAtLeast(0.25f)
        val hasCustom = colorArgb != 0L
        paint.shader = null
        for ((index, touch) in touches.withIndex()) {
            val k = touch.ageSec / SceneAnimation.TOUCH_LIFETIME_SEC
            if (k < 0f || k >= 1f) continue
            val cx = touch.xFraction * w
            val cy = touch.yFraction * h
            when (effect) {
                TouchEffect.NONE -> Unit
                TouchEffect.RIPPLE -> {
                    val base = if (hasCustom) colorArgb.toInt() else Color.WHITE
                    for (ring in 0..2) {
                        val kk = k * 1.25f - ring * 0.14f
                        if (kk <= 0f || kk >= 1f) continue
                        stroke.color = withAlpha(base, (180 * (1f - kk)).toInt())
                        stroke.strokeWidth = (0.6f + 2.4f * (1f - kk)) * unit
                        canvas.drawCircle(cx, cy, MotionMath.easeOutCubic(kk) * w * 0.26f, stroke)
                    }
                }
                TouchEffect.SPARKLE -> {
                    for (i in 0 until 9) {
                        val seed = index * 31 + i
                        val a = i * 0.698f + rnd(seed, 1) * 0.6f
                        val dist = MotionMath.easeOutCubic(k) * (34f + 56f * rnd(seed, 2)) * unit
                        val px = cx + cos(a) * dist
                        val py = cy + sin(a) * dist + k * k * 34f * unit
                        val size = (2.5f + 4f * rnd(seed, 3)) * unit * (1f - k)
                        val base = when {
                            hasCustom -> colorArgb.toInt()
                            i % 3 == 0 -> Color.WHITE
                            i % 3 == 1 -> 0xFFFDE68A.toInt()
                            else -> 0xFF7DD3FC.toInt()
                        }
                        paint.color = withAlpha(base, (255 * (1f - k)).toInt())
                        path.reset()
                        ShapePaths.star(path, 4, 0.28f)
                        canvas.save()
                        canvas.translate(px, py)
                        canvas.rotate(k * 180f + i * 20f)
                        canvas.scale(size, size)
                        canvas.drawPath(path, paint)
                        canvas.restore()
                    }
                }
                TouchEffect.HEARTS -> {
                    for (i in 0 until 5) {
                        val seed = index * 17 + i
                        val px = cx + (rnd(seed, 1) - 0.5f) * 70f * unit + sin(k * 6f + i) * 8f * unit
                        val py = cy - k * (80f + 70f * rnd(seed, 2)) * unit
                        val grow = sin(min(k * 4f, 1f) * PI.toFloat() / 2f)
                        val size = (6f + 6f * rnd(seed, 3)) * unit * (0.4f + 0.6f * grow)
                        val base = when {
                            hasCustom -> colorArgb.toInt()
                            i % 2 == 0 -> 0xFFFB7185.toInt()
                            else -> 0xFFF9A8D4.toInt()
                        }
                        paint.color = withAlpha(base, (255 * (1f - k * k)).toInt())
                        path.reset()
                        ShapePaths.heart(path)
                        canvas.save()
                        canvas.translate(px, py)
                        canvas.rotate((rnd(seed, 4) - 0.5f) * 40f)
                        canvas.scale(size, size)
                        canvas.drawPath(path, paint)
                        canvas.restore()
                    }
                }
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun frac(value: Float): Float = value - floor(value)

    /** Stable pseudo-random value in 0..1 for particle [index]. */
    private fun rnd(index: Int, salt: Int): Float {
        val x = sin(index * 12.9898 + salt * 78.233) * 43758.5453
        return (x - floor(x)).toFloat()
    }

    private companion object {
        const val GLYPHS = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎ0123456789"
    }
}
