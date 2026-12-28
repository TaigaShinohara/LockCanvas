package com.lockcanvas.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import com.lockcanvas.app.data.CanvasImageStore
import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.BackgroundMode
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.BatteryGaugeStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.CanvasElement
import com.lockcanvas.app.model.ClockFaceStyle
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.GaugeSource
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.ShapeElement
import com.lockcanvas.app.model.ShapeType
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TextFont
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class CanvasSceneRenderer(
    private val context: Context? = null,
) {
    internal var lockProbe: LockProbe? = null
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#64D2FF")
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val guideFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, 255, 255, 255)
    }
    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(140, 148, 163, 184)
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val guideTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 226, 232, 240)
        textAlign = Paint.Align.CENTER
    }

    private val workRect = RectF()
    private val workClipPath = Path()
    private val shapePath = Path()
    private val textBounds = Rect()
    private val gradients = GradientCache()
    private val effects = SceneEffectPainter(gradients)
    private val chargingArcRect = RectF()
    private val chargingBold: Typeface by lazy { Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val chargingRegular: Typeface by lazy { Typeface.create(Typeface.DEFAULT, Typeface.NORMAL) }
    private val pose = ElementPose()
    private val hsv = FloatArray(3)
    private val typefaces = HashMap<Int, Typeface>()

    // Per-part modifiers set while that part is drawn (see MotionMath).
    private var frameAlpha = 1f
    private var frameHue = 0f
    private var frameTextReveal = 1f

    // Bounded by bytes: full-screen bitmaps and thumbnails differ widely in size.
    private val bitmapCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 6).coerceAtMost(64L * 1024 * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun drawScene(
        canvas: Canvas,
        width: Int,
        height: Int,
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
        animationTimeSec: Float = 0f,
        selectedElementId: String? = null,
        showSafeAreaGuides: Boolean = false,
        parallaxX: Float = 0f,
        parallaxY: Float = 0f,
        showChargingAnimation: Boolean = false,
        interaction: SceneInteraction = SceneInteraction.NONE,
        /** The editor shows a labelled box for a lost photo; the lock screen draws nothing instead. */
        showMissingImagePlaceholder: Boolean = true,
        surface: WallpaperSurface = WallpaperSurface.ORIGINAL,
    ) {
        if (width <= 0 || height <= 0) return
        this.showMissingImagePlaceholder = showMissingImagePlaceholder

        val unitScale = (width / 390f).coerceAtLeast(0.25f)
        val source = catalogSource(design, surface, width, height)
        val effective = sceneFor(design, snapshot, width, height, source)

        drawBackground(canvas, width, height, effective, snapshot, animationTimeSec)

        val backgroundOnly = surface.backgroundOnly(design)
        val sortedElements = effective.elements
            .filter { it.visible && (!backgroundOnly || it.isBackdrop()) }
            .sortedBy { it.zIndex }

        val backgroundImage = sortedElements.firstOrNull() as? ImageElement
        val hasFullBackground = backgroundImage != null &&
            backgroundImage.widthFraction >= 1f && backgroundImage.heightFraction >= 1f
        if (!hasFullBackground && !backgroundOnly) {
            effects.drawEffect(
                canvas, width, height, effective, snapshot, animationTimeSec, parallaxX, interaction.touches,
            )
        }
        val target = surface.adjusted(design)
        val area = target.area(height > width, lockProbe?.pixel ?: PixelLockLayout.enabled)
        var lowerShadePending = source != null && (lockProbe?.pixel ?: PixelLockLayout.enabled)
        val fit = if (source != null) Placement() else placement(target, sortedElements, width, height, unitScale, snapshot)
        for (element in sortedElements) {
            if (lowerShadePending && element.zIndex >= CatalogLock.PANEL) {
                // Over the artwork and its particles, but never over the captions.
                lowerShadePending = false
                drawLowerClockShade(canvas, width, height, source!!, snapshot)
                drawLowerShade(canvas, width, height, source, snapshot)
            }
            canvas.save()
            if (!element.isBackdrop()) {
                // Keep motion and parallax out of the system controls, including during wake-up.
                if (source == null && (area == PixelLockLayout.standard || area == PixelLockLayout.roomy)) {
                    canvas.clipRect(
                        (area.left - .02f) * width, (area.top - .006f) * height,
                        (area.right + .02f) * width, (area.bottom + .012f) * height,
                    )
                }
                canvas.translate(fit.dx, fit.dy)
                canvas.scale(fit.scale, fit.scale)
            }
            val cx = element.xFraction * width
            val cy = element.yFraction * height
            // Gyro parallax: background layers (zIndex < 0) drift against the
            // tilt and are slightly enlarged so their edges never show, while
            // foreground elements drift a little with the tilt. The relative
            // motion between the two is what reads as depth.
            val isBackgroundLayer = element.zIndex < 0
            val anchored = source != null && element.zIndex >= CatalogLock.PANEL
            val shiftX = if (anchored) 0f else if (isBackgroundLayer) {
                -parallaxX * width * 0.035f
            } else {
                parallaxX * width * 0.012f
            }
            val shiftY = if (anchored) 0f else if (isBackgroundLayer) {
                -parallaxY * height * 0.020f
            } else {
                parallaxY * height * 0.007f
            }
            val fx = element.fx
            MotionMath.compute(
                out = pose,
                fx = fx,
                timeSec = animationTimeSec,
                wakeElapsedSec = interaction.wakeElapsedSec,
                tapAgeSec = interaction.elementTapAges[element.id],
                unit = unitScale,
                width = width.toFloat(),
                height = height.toFloat(),
                xFraction = element.xFraction,
            )
            frameAlpha = pose.alpha
            frameHue = pose.hueShift
            frameTextReveal = pose.textReveal
            canvas.translate(
                cx + shiftX + pose.dx + parallaxX * width * 0.06f * fx.tiltDepth,
                cy + shiftY + pose.dy + parallaxY * height * 0.035f * fx.tiltDepth,
            )
            if (isBackgroundLayer && (parallaxX != 0f || parallaxY != 0f)) {
                canvas.scale(1.09f, 1.09f)
            }
            val rotation = element.rotationDegrees + pose.rotation
            if (rotation != 0f) {
                canvas.rotate(rotation)
            }
            val scale = element.scale * pose.scale
            if (scale != 1f) {
                canvas.scale(scale, scale)
            }

            val elementBounds = when (element) {
                is ShapeElement -> drawShape(canvas, width, height, unitScale, element)
                is TextElement -> drawText(canvas, unitScale, element, snapshot)
                is BatteryGaugeElement -> drawBatteryGauge(canvas, width, height, unitScale, element, snapshot)
                is ImageElement -> drawImage(canvas, width, height, unitScale, element)
                is AnalogClockElement -> drawAnalogClock(canvas, width, unitScale, element, snapshot)
            }
            if (lockProbe != null && element !is TextElement && !element.isBackdrop() &&
                (source == null || anchored)) {
                lockProbe?.bounds(canvas, elementBounds, element.id, obstacle = element is AnalogClockElement)
            }
            frameAlpha = 1f
            frameHue = 0f
            frameTextReveal = 1f

            if (selectedElementId != null && element.id == selectedElementId) {
                drawSelectionBox(canvas, elementBounds, unitScale)
            }
            canvas.restore()
            if (hasFullBackground && element === backgroundImage) {
                if (effective.tintBackgroundImage) {
                    drawBackground(canvas, width, height, effective, snapshot, animationTimeSec, alpha = 175)
                }
                if (effective.backgroundDim > 0f) {
                    canvas.drawColor(Color.argb((255 * effective.backgroundDim.coerceIn(0f, 0.7f)).toInt(), 0, 0, 0))
                }
                if (!backgroundOnly) effects.drawEffect(
                    canvas, width, height, effective, snapshot, animationTimeSec, parallaxX, interaction.touches,
                )
            }
        }

        if (source != null) {
            // Keep the white system clock readable over a bright sky or photo.
            val end = clockShadeEnd(height)
            val shade = CatalogLock.shade(source)
            val lower = clockShade(source, snapshot)
            bgPaint.shader = gradients.softFade(
                height * .36f, end, shade, lower ?: ColorUtils.setAlphaComponent(shade, 0),
            )
            bgPaint.alpha = 255
            canvas.drawRect(0f, 0f, width.toFloat(), end, bgPaint)
            bgPaint.shader = null
        }
        if (backgroundOnly) return
        effects.drawTouchEffect(
            canvas, width, height, effective.touchEffect, effective.effectColorArgb, interaction.touches,
        )

        if (snapshot.isCharging && showChargingAnimation) {
            drawChargingOverlay(canvas, width, height, unitScale, snapshot, animationTimeSec, surface.adjusted(design))
        }

        if (showSafeAreaGuides) {
            drawSafeAreaGuides(canvas, width, height, unitScale)
        }
    }

    private var clockShadeSource: String? = null
    private var clockShade: Int? = null

    /** The two-row clock was measured on Pixel, and these tones never change with the data. */
    private fun clockShade(source: String, data: DynamicDataSnapshot): Int? {
        if (!(lockProbe?.pixel ?: PixelLockLayout.enabled)) return null
        if (source != clockShadeSource) {
            clockShadeSource = source
            clockShade = CatalogLock.clockShade(source, data)
        }
        return clockShade
    }

    /** On a whole pixel, so the two parts of the clock's shade meet without a line. */
    private fun clockShadeEnd(height: Int) = (height * .54f).roundToInt().toFloat()

    /** Carry the clock's shade past its second row and the date, then let the artwork back in. */
    private fun drawLowerClockShade(canvas: Canvas, width: Int, height: Int, source: String, data: DynamicDataSnapshot) {
        val shade = clockShade(source, data) ?: return
        val bottom = height * CatalogLock.TWO_ROW_FADE_END
        bgPaint.shader = gradients.softFade(
            height * CatalogLock.TWO_ROW_BOTTOM, bottom, shade, ColorUtils.setAlphaComponent(shade, 0),
        )
        bgPaint.alpha = 255
        canvas.drawRect(0f, clockShadeEnd(height), width.toFloat(), bottom, bgPaint)
        bgPaint.shader = null
    }

    private var lowerTone: LowerTone? = null
    private var lowerShade = 0

    /** Deepen the lower artwork just enough for Now Playing, whose measured place is on Pixel. */
    private fun drawLowerShade(canvas: Canvas, width: Int, height: Int, source: String, data: DynamicDataSnapshot) {
        val tone = CatalogLock.lowerTone(source, data) ?: return
        if (tone != lowerTone) {
            lowerTone = tone
            lowerShade = CatalogLock.lowerShade(tone)
        }
        if (Color.alpha(lowerShade) == 0) return
        val top = height * .62f
        val full = height * .80f
        bgPaint.shader = gradients.softFade(top, full, ColorUtils.setAlphaComponent(lowerShade, 0), lowerShade)
        bgPaint.alpha = 255
        canvas.drawRect(0f, top, width.toFloat(), height.toFloat(), bgPaint)
        bgPaint.shader = null
    }

    /**
     * Full-screen charging mode: while the device is charging, a dark veil
     * turns the scene into a dedicated charging screen with a pulsing
     * progress ring, the battery percent, and bubbles rising through the
     * frame. Needs no extra permission: charging state comes from the
     * battery broadcast the engine already listens to.
     */
    private fun drawChargingOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        baseUnit: Float,
        snapshot: DynamicDataSnapshot,
        animationTimeSec: Float,
        surface: WallpaperSurface,
    ) {
        // Veil over the design.
        fxPaint.shader = null
        fxPaint.color = Color.argb(168, 3, 8, 14)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fxPaint)

        val area = surface.area(height > width, lockProbe?.pixel ?: PixelLockLayout.enabled)
        val centerX = width * (area.left + area.right) / 2f
        val centerY = height * (area.top + area.bottom) / 2f
        val pulse = 0.5f + 0.5f * sin(animationTimeSec * 2.2f)
        val radius = min(width * .30f, height * (area.bottom - area.top) * .39f) * (1f + 0.02f * pulse)
        val unitScale = if (area == PixelLockLayout.standard) min(baseUnit, radius / 100f) else baseUnit

        // Rising bubbles behind the ring.
        val bubbleCount = 14
        for (i in 0 until bubbleCount) {
            val seed = (i + 1) * 2.399963f
            val baseX = ((seed * 71.7f) % 1f).coerceIn(0.04f, 0.96f)
            val speed = 0.030f + (i % 5) * 0.011f
            val y = (1f - ((seed * 31.3f) % 1f + animationTimeSec * speed) % 1f)
            val bubbleRadius = (2.0f + (i % 4) * 1.6f) * unitScale
            val fade = (1f - y).coerceIn(0f, 1f)
            fxPaint.color = Color.argb((30 + 70 * fade).toInt(), 110, 231, 183)
            canvas.drawCircle(baseX * width, y * height, bubbleRadius, fxPaint)
        }

        // Soft outer glow ring.
        strokePaint.color = Color.argb((26 + 40 * pulse).toInt(), 52, 211, 153)
        strokePaint.strokeWidth = 22f * unitScale
        canvas.drawCircle(centerX, centerY, radius + 14f * unitScale, strokePaint)

        // Track ring.
        strokePaint.color = Color.argb(64, 255, 255, 255)
        strokePaint.strokeWidth = 10f * unitScale
        canvas.drawCircle(centerX, centerY, radius, strokePaint)

        // Progress arc for the battery percent.
        val arcRect = chargingArcRect.apply {
            set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        }
        strokePaint.color = Color.rgb(52, 211, 153)
        strokePaint.strokeWidth = 10f * unitScale
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(
            arcRect,
            -90f,
            360f * (snapshot.batteryPercent.coerceIn(0, 100) / 100f),
            false,
            strokePaint,
        )
        strokePaint.strokeCap = Paint.Cap.BUTT

        // Percent and label inside the ring.
        textPaint.color = Color.WHITE
        textPaint.textSize = 52f * unitScale
        textPaint.typeface = chargingBold
        val percentText = "${snapshot.batteryPercent.coerceIn(0, 100)}%"
        textPaint.getTextBounds(percentText, 0, percentText.length, textBounds)
        canvas.drawText(
            percentText,
            centerX,
            centerY + textBounds.height() / 2f - 8f * unitScale,
            textPaint,
        )
        textPaint.textSize = 16f * unitScale
        textPaint.typeface = chargingRegular
        textPaint.color = Color.rgb(167, 243, 208)
        canvas.drawText("充電中", centerX, centerY + 30f * unitScale, textPaint)
    }

    internal fun catalogSource(
        design: CanvasDesign, surface: WallpaperSurface, width: Int, height: Int,
        pixel: Boolean = lockProbe?.pixel ?: PixelLockLayout.enabled,
    ) =
        if (surface.adjusted(design) == WallpaperSurface.LOCK && !design.hideOnLockScreen &&
            height >= width * 1.6f) CatalogLock.source(design, pixel) else null

    internal fun sceneFor(
        design: CanvasDesign, snapshot: DynamicDataSnapshot, width: Int, height: Int, source: String?,
        pixel: Boolean = lockProbe?.pixel ?: PixelLockLayout.enabled,
    ): CanvasDesign {
        val scene = RuleEvaluator.evaluate(design, snapshot).design
        if (source == null) return scene
        val unit = (width / 390f).coerceAtLeast(.25f)
        return CatalogLock.arrange(source, scene, snapshot, height.toFloat() / width, pixel) { text ->
            configureTextPaint(text, unit)
            val single = text.text.replace('\n', ' ')
            val limit = 117f * unit
            if (textPaint.measureText(single) <= limit) text.copy(text = single)
            else {
                val boundaries = android.icu.text.BreakIterator.getCharacterInstance()
                boundaries.setText(single)
                var end = 0
                var next = boundaries.next()
                while (next != android.icu.text.BreakIterator.DONE &&
                    textPaint.measureText(single.substring(0, next) + "…") <= limit) {
                    end = next
                    next = boundaries.next()
                }
                text.copy(text = single.substring(0, end) + "…")
            }
        }
    }

    private fun CanvasElement.isBackdrop() =
        this is ImageElement && widthFraction >= 1f && heightFraction >= 1f

    private fun placement(
        surface: WallpaperSurface, elements: List<CanvasElement>, width: Int, height: Int,
        unit: Float, snapshot: DynamicDataSnapshot,
    ): Placement {
        if (surface == WallpaperSurface.ORIGINAL) return Placement()
        val group = RectF()
        for (item in elements) {
            if (item.isBackdrop()) continue
            val rect = measureElementLocalBounds(item, width, height, unit, snapshot)
            val radians = Math.toRadians(item.rotationDegrees.toDouble())
            val c = kotlin.math.abs(cos(radians)).toFloat()
            val s = kotlin.math.abs(sin(radians)).toFloat()
            val x = item.xFraction * width
            val y = item.yFraction * height
            val rx = (rect.width() * c + rect.height() * s) * item.scale / 2
            val ry = (rect.height() * c + rect.width() * s) * item.scale / 2
            group.union(x - rx, y - ry, x + rx, y + ry)
        }
        return surface.fit(
            width.toFloat(), height.toFloat(), group.left, group.top, group.right, group.bottom,
            lockProbe?.pixel ?: PixelLockLayout.enabled,
        )
    }

    fun hitTestElement(
        touchX: Float,
        touchY: Float,
        width: Int,
        height: Int,
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
        editing: Boolean = false,
        selectedId: String? = null,
        surface: WallpaperSurface = WallpaperSurface.ORIGINAL,
    ): CanvasElement? {
        if (width <= 0 || height <= 0) return null
        val unitScale = (width / 390f).coerceAtLeast(0.25f)
        val source = catalogSource(design, surface, width, height)
        val effective = sceneFor(design, snapshot, width, height, source)
        if (surface.backgroundOnly(design)) return null
        val sortedDesc = effective.elements
            .filter { it.visible }
            .sortedByDescending { it.zIndex }

        // Two small captions may share a touch target. Only disambiguate in the editor.
        var nearest: TextElement? = null
        var distance = Float.MAX_VALUE
        val fit = if (source != null) Placement() else placement(surface.adjusted(design), sortedDesc, width, height, unitScale, snapshot)
        val minHitHalf = 22f * unitScale
        for (element in sortedDesc) {
            val cx = element.xFraction * width
            val cy = element.yFraction * height
            val dx = (if (element.isBackdrop()) touchX else (touchX - fit.dx) / fit.scale) - cx
            val dy = (if (element.isBackdrop()) touchY else (touchY - fit.dy) / fit.scale) - cy
            val rad = -element.rotationDegrees * (PI / 180.0)
            val cosR = cos(rad).toFloat()
            val sinR = sin(rad).toFloat()
            val scale = element.scale.coerceAtLeast(0.1f)
            val localX = (dx * cosR - dy * sinR) / scale
            val localY = (dx * sinR + dy * cosR) / scale

            val bounds = measureElementLocalBounds(element, width, height, unitScale, snapshot)
            val halfW = maxOf(bounds.width() / 2f, minHitHalf)
            val halfH = maxOf(bounds.height() / 2f, minHitHalf)
            if (localX in -halfW..halfW && localY in -halfH..halfH) {
                if (!editing || element !is TextElement) return nearest ?: element
                val squared = dx * dx + dy * dy
                if (squared < distance || (squared == distance && element.id == selectedId)) {
                    nearest = element
                    distance = squared
                }
            }
        }
        return nearest
    }

    private var showMissingImagePlaceholder = true
    /** Photos that could not be opened. Retrying every frame would only throw again. */
    private val unreadableImages: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Pixel size of each photo, packed as width shl 32 or height. Imported photos get a
     * fresh file name, so a size never goes stale. Without it every frame opened the
     * file just to read its header before it could even look in the cache.
     */
    private val imageSizes = ConcurrentHashMap<String, Long>()

    /**
     * When set, photos that are not in memory yet are decoded on a background thread
     * instead of the drawing thread, and this runs on the main thread once one is ready.
     * The wallpaper uses it so the lock screen never stalls on a decode; the in-app
     * previews leave it null and decode inline as before.
     */
    var onImagesReady: (() -> Unit)? = null
    private val decodingImages: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /**
     * Background mode only: the decoded photos of the design being shown, held outside
     * the LRU cache. A photo larger than the cache (possible on low-memory phones) would
     * otherwise be dropped right after decoding and the frame would never be ready.
     * [imagesReady] trims it to the current design.
     */
    private val pinnedBitmaps = ConcurrentHashMap<String, Bitmap>()
    /** Bumped by [clearImageCache] so a decode that finishes afterwards is dropped. */
    @Volatile private var cacheGeneration = 0

    fun clearImageCache() {
        cacheGeneration++
        bitmapCache.evictAll()
        pinnedBitmaps.clear()
        unreadableImages.clear()
        imageSizes.clear()
    }

    /**
     * True when every photo the design shows is in memory (or known to be unreadable),
     * so a frame can be drawn complete. Otherwise starts the missing decodes in the
     * background (see [onImagesReady]) and returns false.
     */
    fun imagesReady(design: CanvasDesign, width: Int, height: Int): Boolean {
        if (context == null || width <= 0 || height <= 0) return true
        var ready = true
        var shownKeys: HashSet<String>? = null
        for (element in design.elements) {
            if (element !is ImageElement || !element.visible) continue
            val uriString = element.uriString
            val targetW = imageTargetWidth(element, width)
            val targetH = imageTargetHeight(element, height)
            imageSizes[uriString]?.let {
                (shownKeys ?: HashSet<String>().also { set -> shownKeys = set }) +=
                    bitmapCacheKey(uriString, it, targetW, targetH)
            }
            if (loadBitmapSafely(uriString, targetW, targetH) == null &&
                uriString.isNotBlank() && uriString !in unreadableImages
            ) {
                ready = false
            }
        }
        if (pinnedBitmaps.isNotEmpty()) pinnedBitmaps.keys.retainAll(shownKeys.orEmpty())
        return ready
    }

    // Size the photo is drawn at, including the part's own scale. Matches drawImage.
    private fun imageTargetWidth(element: ImageElement, width: Int): Float =
        (element.widthFraction * width).coerceAtLeast(24f) * element.scale.coerceAtLeast(0.1f)

    private fun imageTargetHeight(element: ImageElement, height: Int): Float =
        (element.heightFraction * height).coerceAtLeast(24f) * element.scale.coerceAtLeast(0.1f)

    private fun drawBackground(
        canvas: Canvas,
        width: Int,
        height: Int,
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
        animationTimeSec: Float,
        alpha: Int = 255,
    ) {
        if (design.backgroundMode == BackgroundMode.TIME_OF_DAY && alpha == 255) {
            effects.drawSky(canvas, width, height, snapshot, animationTimeSec)
            return
        }
        val primary = design.backgroundColorArgb.toInt()
        if (design.backgroundGradientEnabled) {
            val secondary = design.secondaryBackgroundColorArgb.toInt()
            bgPaint.shader = gradients.linear(0f, 0f, 0f, height.toFloat(), primary, secondary)
        } else {
            bgPaint.shader = null
            bgPaint.color = primary
        }
        bgPaint.alpha = alpha
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        bgPaint.alpha = 255
    }

    private fun drawShape(
        canvas: Canvas,
        width: Int,
        height: Int,
        unitScale: Float,
        element: ShapeElement,
    ): RectF {
        val w = (element.widthFraction * width).coerceAtLeast(8f)
        val h = (element.heightFraction * height).coerceAtLeast(8f)
        val alphaFactor = element.alpha.coerceIn(0f, 1f)

        fillPaint.color = applyAlpha(element.fillColorArgb.toInt(), alphaFactor)
        strokePaint.color = applyAlpha(element.strokeColorArgb.toInt(), alphaFactor)
        strokePaint.strokeWidth = (element.strokeWidthDp * unitScale).coerceAtLeast(0f)
        if (element.fillColor2Argb != 0L) {
            fillPaint.shader = gradients.linear(
                0f, -h / 2f, 0f, h / 2f,
                fillPaint.color, applyAlpha(element.fillColor2Argb.toInt(), alphaFactor),
            )
        }
        if (element.glowDp > 0f) {
            val glowSource = if (Color.alpha(strokePaint.color) > 0 && strokePaint.strokeWidth > 0f) {
                element.strokeColorArgb
            } else {
                element.fillColorArgb
            }
            val glowColor = applyAlpha(glowSource.toInt() or 0xFF000000.toInt(), alphaFactor)
            fillPaint.setShadowLayer(element.glowDp * unitScale, 0f, 0f, glowColor)
            strokePaint.setShadowLayer(element.glowDp * unitScale, 0f, 0f, glowColor)
        }
        val bounds = drawShapeOutline(canvas, element, w, h, unitScale)
        fillPaint.shader = null
        fillPaint.clearShadowLayer()
        strokePaint.clearShadowLayer()
        return bounds
    }

    private fun drawShapeOutline(
        canvas: Canvas,
        element: ShapeElement,
        w: Float,
        h: Float,
        unitScale: Float,
    ): RectF {
        return when (element.shapeType) {
            ShapeType.CIRCLE -> {
                val radius = min(w, h) / 2f
                canvas.drawCircle(0f, 0f, radius, fillPaint)
                if (strokePaint.strokeWidth > 0f && Color.alpha(strokePaint.color) > 0) {
                    canvas.drawCircle(0f, 0f, radius, strokePaint)
                }
                RectF(-radius, -radius, radius, radius)
            }
            ShapeType.PILL -> {
                workRect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                val radius = min(w, h) / 2f
                canvas.drawRoundRect(workRect, radius, radius, fillPaint)
                if (strokePaint.strokeWidth > 0f && Color.alpha(strokePaint.color) > 0) {
                    canvas.drawRoundRect(workRect, radius, radius, strokePaint)
                }
                RectF(workRect)
            }
            ShapeType.RECTANGLE -> {
                workRect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                val radius = (element.cornerRadiusDp * unitScale).coerceAtLeast(0f)
                canvas.drawRoundRect(workRect, radius, radius, fillPaint)
                if (strokePaint.strokeWidth > 0f && Color.alpha(strokePaint.color) > 0) {
                    canvas.drawRoundRect(workRect, radius, radius, strokePaint)
                }
                RectF(workRect)
            }
            ShapeType.STAR, ShapeType.HEART, ShapeType.TRIANGLE, ShapeType.HEXAGON, ShapeType.DIAMOND -> {
                ShapePaths.build(shapePath, element.shapeType, w, h)
                canvas.drawPath(shapePath, fillPaint)
                if (strokePaint.strokeWidth > 0f && Color.alpha(strokePaint.color) > 0) {
                    strokePaint.strokeJoin = Paint.Join.ROUND
                    canvas.drawPath(shapePath, strokePaint)
                }
                RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            }
        }
    }

    private fun typefaceFor(font: TextFont, bold: Boolean): Typeface {
        val key = font.ordinal * 2 + if (bold) 1 else 0
        return typefaces.getOrPut(key) {
            val style = if (bold) Typeface.BOLD else Typeface.NORMAL
            when (font) {
                TextFont.SANS -> if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                TextFont.SERIF -> Typeface.create(Typeface.SERIF, style)
                TextFont.MONO -> Typeface.create(Typeface.MONOSPACE, style)
                TextFont.CONDENSED -> Typeface.create("sans-serif-condensed", style)
                TextFont.LIGHT -> Typeface.create(if (bold) "sans-serif-light" else "sans-serif-thin", Typeface.NORMAL)
                TextFont.CURSIVE -> Typeface.create("cursive", style)
            }
        }
    }

    private fun configureTextPaint(element: TextElement, unitScale: Float) {
        textPaint.textSize = (element.fontSizeSp * unitScale).coerceAtLeast(1f)
        textPaint.typeface = typefaceFor(element.font, element.bold)
        textPaint.letterSpacing = element.letterSpacing.coerceIn(-0.1f, 1f)
    }

    // Wrap only on grapheme boundaries so a joined emoji stays intact. The text
    // stored in the design retains the original line breaks for editing and undo.
    private fun captionLines(text: String, unit: Float): List<String> {
        val limit = 350f * unit
        return text.split('\n').flatMap { line ->
            if (textPaint.measureText(line) <= limit) return@flatMap listOf(line)
            val boundaries = android.icu.text.BreakIterator.getCharacterInstance()
            boundaries.setText(line)
            buildList {
                var start = 0
                while (start < line.length) {
                    val count = textPaint.breakText(line, start, line.length, true, limit, null)
                    val end = start + count
                    val split = when {
                        end == line.length -> end
                        count == 0 -> boundaries.following(start)
                        boundaries.isBoundary(end) -> end
                        else -> boundaries.preceding(end).takeIf { it > start } ?: boundaries.following(start)
                    }
                    add(line.substring(start, split))
                    start = split
                }
            }
        }
    }

    private fun drawText(
        canvas: Canvas,
        unitScale: Float,
        element: TextElement,
        snapshot: DynamicDataSnapshot,
    ): RectF {
        val resolvedText = if (element.dynamicTemplate) {
            TemplateFormatter.format(element.text, snapshot)
        } else {
            element.text
        }
        val alphaFactor = element.alpha.coerceIn(0f, 1f)

        textPaint.color = applyAlpha(element.colorArgb.toInt(), alphaFactor)
        configureTextPaint(element, unitScale)
        val lines = captionLines(resolvedText, unitScale)
        if (element.contrastShadow) {
            val ink = if (androidx.core.graphics.ColorUtils.calculateLuminance(textPaint.color) > .18)
                Color.BLACK else Color.WHITE
            textPaint.setShadowLayer(
                2f * unitScale, 0f, .7f * unitScale,
                androidx.core.graphics.ColorUtils.setAlphaComponent(ink, textPaint.alpha),
            )
        } else if (element.glowDp > 0f) {
            textPaint.setShadowLayer(
                element.glowDp * unitScale,
                0f,
                0f,
                applyAlpha(element.colorArgb.toInt() or 0xFF000000.toInt(), alphaFactor),
            )
        } else {
            textPaint.setShadowLayer(
                4f * unitScale,
                0f,
                1.5f * unitScale,
                Color.argb((110 * alphaFactor * frameAlpha).toInt(), 0, 0, 0),
            )
        }
        // Typewriter entrance: only the first part of the text is drawn yet.
        var remaining = if (frameTextReveal >= 1f) {
            Int.MAX_VALUE
        } else {
            (lines.sumOf { it.length } * frameTextReveal).toInt()
        }

        val fm = textPaint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) * 1.15f
        val totalHeight = lineHeight * lines.size
        var maxLineWidth = 0f

        if (element.gradientColorArgb != 0L) {
            val paintAlpha = Color.alpha(textPaint.color)
            textPaint.shader = gradients.linear(
                0f, -totalHeight / 2f, 0f, totalHeight / 2f,
                textPaint.color or 0xFF000000.toInt(),
                applyAlpha(element.gradientColorArgb.toInt(), 1f) or 0xFF000000.toInt(),
            )
            textPaint.alpha = paintAlpha
        }
        var baselineY = -totalHeight / 2f - fm.ascent
        for (line in lines) {
            val lw = textPaint.measureText(line)
            if (lw > maxLineWidth) maxLineWidth = lw
            if (remaining > 0) lockProbe?.line(
                canvas, element.id, textPaint, lw, baselineY,
                if (element.gradientColorArgb == 0L) null else applyAlpha(element.gradientColorArgb.toInt(), 1f),
                totalHeight,
            )
            if (remaining >= line.length) {
                canvas.drawText(line, 0f, baselineY, textPaint)
            } else if (remaining > 0) {
                // Keep the typed part where it will end up once the line is complete.
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(line, 0, remaining, -lw / 2f, baselineY, textPaint)
                textPaint.textAlign = Paint.Align.CENTER
            }
            remaining = (remaining - line.length).coerceAtLeast(0)
            baselineY += lineHeight
        }
        textPaint.clearShadowLayer()
        textPaint.shader = null
        textPaint.letterSpacing = 0f

        val halfW = (maxLineWidth / 2f).coerceAtLeast(16f * unitScale)
        val halfH = (totalHeight / 2f).coerceAtLeast(12f * unitScale)
        return RectF(-halfW, -halfH, halfW, halfH)
    }

    private fun drawBatteryGauge(
        canvas: Canvas,
        width: Int,
        height: Int,
        unitScale: Float,
        element: BatteryGaugeElement,
        snapshot: DynamicDataSnapshot,
    ): RectF {
        val w = (element.widthFraction * width).coerceAtLeast(24f)
        val h = (element.heightFraction * height).coerceAtLeast(12f)
        val alphaFactor = element.alpha.coerceIn(0f, 1f)
        val fraction = gaugeFraction(element.source, snapshot)
        val percentLabel = "${(fraction * 100f).toInt()}%"

        return when (element.style) {
            BatteryGaugeStyle.BAR -> {
                workRect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                val radius = h / 2f
                fillPaint.color = applyAlpha(element.trackColorArgb.toInt(), alphaFactor)
                canvas.drawRoundRect(workRect, radius, radius, fillPaint)

                val activeW = (w * fraction).coerceAtLeast(if (fraction > 0f) h else 0f)
                if (activeW > 0f) {
                    val activeRect = RectF(-w / 2f, -h / 2f, -w / 2f + activeW, h / 2f)
                    fillPaint.color = applyAlpha(element.activeColorArgb.toInt(), alphaFactor)
                    canvas.drawRoundRect(activeRect, radius, radius, fillPaint)
                }

                if (element.showLabel) {
                    val label = percentLabel
                    textPaint.color = applyAlpha(element.textColorArgb.toInt(), alphaFactor)
                    textPaint.textSize = (h * 0.62f).coerceIn(10f * unitScale, 18f * unitScale)
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.getTextBounds(label, 0, label.length, textBounds)
                    lockProbe?.line(canvas, element.id, textPaint, textPaint.measureText(label), textBounds.height() / 2f)
                    canvas.drawText(label, 0f, textBounds.height() / 2f, textPaint)
                }
                RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            }
            BatteryGaugeStyle.CIRCULAR -> {
                val diameter = min(w, h)
                val radius = diameter / 2f
                val ringWidth = (diameter * 0.10f).coerceIn(4f * unitScale, 14f * unitScale)
                val arcRadius = (radius - ringWidth / 2f).coerceAtLeast(4f)
                workRect.set(-arcRadius, -arcRadius, arcRadius, arcRadius)

                strokePaint.strokeWidth = ringWidth
                strokePaint.strokeCap = Paint.Cap.ROUND
                strokePaint.color = applyAlpha(element.trackColorArgb.toInt(), alphaFactor)
                canvas.drawArc(workRect, 0f, 360f, false, strokePaint)

                strokePaint.color = applyAlpha(element.activeColorArgb.toInt(), alphaFactor)
                canvas.drawArc(workRect, -90f, 360f * fraction, false, strokePaint)

                if (element.showLabel) {
                    val label = percentLabel
                    textPaint.color = applyAlpha(element.textColorArgb.toInt(), alphaFactor)
                    textPaint.textSize = (diameter * 0.24f).coerceAtLeast(12f * unitScale)
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.getTextBounds(label, 0, label.length, textBounds)
                    lockProbe?.line(canvas, element.id, textPaint, textPaint.measureText(label), textBounds.height() / 2f)
                    canvas.drawText(label, 0f, textBounds.height() / 2f, textPaint)
                }
                RectF(-radius, -radius, radius, radius)
            }
        }
    }

    private fun drawImage(
        canvas: Canvas,
        width: Int,
        height: Int,
        unitScale: Float,
        element: ImageElement,
    ): RectF {
        val w = (element.widthFraction * width).coerceAtLeast(24f)
        val h = (element.heightFraction * height).coerceAtLeast(24f)
        val radius = (element.cornerRadiusDp * unitScale).coerceAtLeast(0f)
        val bounds = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        val alphaFactor = element.alpha.coerceIn(0f, 1f)

        val bitmap = loadBitmapSafely(
            element.uriString,
            imageTargetWidth(element, width),
            imageTargetHeight(element, height),
        )
        if (bitmap != null && !bitmap.isRecycled) {
            canvas.save()
            workClipPath.reset()
            workClipPath.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            canvas.clipPath(workClipPath)

            // Restrict panning to overflow so the frame remains covered.
            val aspect = bitmap.width.toFloat() / bitmap.height
            lockProbe?.image(element, aspect)
            val cover = coverProjection(aspect, w / h, element.cropZoom)
            val drawW = w * cover.width
            val drawH = h * cover.height
            val x = bounds.left - (drawW - w) * element.cropX.coerceIn(0f, 1f)
            val y = bounds.top - (drawH - h) * element.cropY.coerceIn(0f, 1f)
            val dest = RectF(x, y, x + drawW, y + drawH)
            fillPaint.alpha = (255 * alphaFactor * frameAlpha).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bitmap, null, dest, fillPaint)
            if (element.topShade > 0f) {
                fillPaint.alpha = 255
                fillPaint.shader = gradients.linear(
                    0f, bounds.top, 0f, .30f * h,
                    applyAlpha(Color.BLACK, alphaFactor * element.topShade.coerceIn(0f, .9f)), Color.TRANSPARENT,
                )
                canvas.drawRect(bounds, fillPaint)
                fillPaint.shader = null
            }
            fillPaint.alpha = 255
            canvas.restore()
        } else if (!showMissingImagePlaceholder) {
            lockProbe?.image(element, null)
        } else {
            fillPaint.color = applyAlpha(Color.argb(60, 148, 163, 184), alphaFactor)
            strokePaint.color = applyAlpha(Color.argb(140, 203, 213, 225), alphaFactor)
            strokePaint.strokeWidth = 1.5f * unitScale
            canvas.drawRoundRect(bounds, radius, radius, fillPaint)
            canvas.drawRoundRect(bounds, radius, radius, strokePaint)

            textPaint.color = applyAlpha(Color.argb(200, 226, 232, 240), alphaFactor)
            textPaint.textSize = 12f * unitScale
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText("Image", 0f, 4f * unitScale, textPaint)
        }
        return bounds
    }

    private fun drawAnalogClock(
        canvas: Canvas,
        width: Int,
        unitScale: Float,
        element: AnalogClockElement,
        snapshot: DynamicDataSnapshot,
    ): RectF {
        val radius = (element.sizeFraction * width / 2f).coerceAtLeast(16f)
        val alphaFactor = element.alpha.coerceIn(0f, 1f)
        val hand = applyAlpha(element.handColorArgb.toInt(), alphaFactor)
        val accent = applyAlpha(element.accentColorArgb.toInt(), alphaFactor)

        fillPaint.color = applyAlpha(element.faceColorArgb.toInt(), alphaFactor)
        if (Color.alpha(fillPaint.color) > 0) canvas.drawCircle(0f, 0f, radius, fillPaint)

        strokePaint.strokeCap = Paint.Cap.ROUND
        if (element.faceStyle != ClockFaceStyle.MINIMAL) {
            for (i in 0 until 60) {
                val major = i % 5 == 0
                if (!major && element.faceStyle == ClockFaceStyle.NUMERALS) continue
                val angle = i * 6f * (PI / 180.0)
                val outer = radius * 0.93f
                val inner = radius * (if (major) 0.82f else 0.89f)
                strokePaint.color = applyAlpha(element.handColorArgb.toInt(), alphaFactor * (if (major) 0.9f else 0.4f))
                strokePaint.strokeWidth = (if (major) 2.2f else 1f) * unitScale
                canvas.drawLine(
                    (sin(angle) * inner).toFloat(), (-cos(angle) * inner).toFloat(),
                    (sin(angle) * outer).toFloat(), (-cos(angle) * outer).toFloat(),
                    strokePaint,
                )
            }
        }
        if (element.faceStyle == ClockFaceStyle.NUMERALS) {
            textPaint.color = hand
            textPaint.textSize = radius * 0.2f
            textPaint.typeface = Typeface.DEFAULT_BOLD
            for (n in intArrayOf(12, 3, 6, 9)) {
                val angle = n * 30f * (PI / 180.0)
                val label = n.toString()
                textPaint.getTextBounds(label, 0, label.length, textBounds)
                canvas.drawText(
                    label,
                    (sin(angle) * radius * 0.66f).toFloat(),
                    (-cos(angle) * radius * 0.66f).toFloat() + textBounds.height() / 2f,
                    textPaint,
                )
            }
        }

        val seconds = snapshot.secondOfMinute
        val minutes = snapshot.minuteOfHour + seconds / 60f
        val hours = (snapshot.hourOfDay % 12) + minutes / 60f
        drawClockHand(canvas, hours * 30f, radius * 0.50f, 5.5f * unitScale, hand)
        drawClockHand(canvas, minutes * 6f, radius * 0.76f, 3.6f * unitScale, hand)
        if (element.showSeconds) {
            drawClockHand(canvas, seconds * 6f, radius * 0.84f, 1.6f * unitScale, accent, tail = radius * 0.16f)
        }
        strokePaint.strokeCap = Paint.Cap.BUTT
        fillPaint.color = if (element.showSeconds) accent else hand
        canvas.drawCircle(0f, 0f, 4.2f * unitScale, fillPaint)
        return RectF(-radius, -radius, radius, radius)
    }

    private fun drawClockHand(
        canvas: Canvas,
        degrees: Float,
        length: Float,
        strokeWidth: Float,
        color: Int,
        tail: Float = 0f,
    ) {
        val angle = degrees * (PI / 180.0)
        val sx = sin(angle).toFloat()
        val cy = -cos(angle).toFloat()
        strokePaint.color = color
        strokePaint.strokeWidth = strokeWidth
        canvas.drawLine(-sx * tail, -cy * tail, sx * length, cy * length, strokePaint)
    }

    private fun gaugeFraction(source: GaugeSource, snapshot: DynamicDataSnapshot): Float = when (source) {
        GaugeSource.BATTERY -> snapshot.batteryPercent.coerceIn(0, 100) / 100f
        GaugeSource.DAY_PROGRESS -> snapshot.dayProgress
        GaugeSource.YEAR_PROGRESS -> snapshot.yearProgress
        GaugeSource.HOUR_PROGRESS -> (snapshot.minuteOfHour + snapshot.secondOfMinute / 60f) / 60f
        GaugeSource.MINUTE_PROGRESS -> snapshot.secondOfMinute / 60f
    }.coerceIn(0f, 1f)

    private fun loadBitmapSafely(uriString: String, targetWidth: Float, targetHeight: Float): Bitmap? {
        val ctx = context ?: return null
        if (uriString.isBlank() || uriString in unreadableImages) return null
        val async = onImagesReady != null
        val size = imageSizes[uriString] ?: run {
            // Reading the header is file I/O too: in background mode leave it to the worker.
            if (async) {
                requestDecode(ctx, uriString, targetWidth, targetHeight)
                return null
            }
            readImageSize(ctx, uriString) ?: return null
        }
        val cacheKey = bitmapCacheKey(uriString, size, targetWidth, targetHeight)
        (bitmapCache.get(cacheKey) ?: pinnedBitmaps[cacheKey])?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        if (async) {
            requestDecode(ctx, uriString, targetWidth, targetHeight)
            return null
        }
        return decodeIntoCache(ctx, uriString, sampleSizeFor(size, targetWidth, targetHeight), cacheKey)
    }

    private fun sampleSizeFor(size: Long, targetWidth: Float, targetHeight: Float): Int =
        bitmapSampleSize((size ushr 32).toInt(), size.toInt(), targetWidth, targetHeight)

    private fun bitmapCacheKey(uriString: String, size: Long, targetWidth: Float, targetHeight: Float): String =
        "$uriString@${sampleSizeFor(size, targetWidth, targetHeight)}"

    private fun readImageSize(ctx: Context, uriString: String): Long? {
        val size = runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(Uri.parse(uriString))?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) null
            else (opts.outWidth.toLong() shl 32) or opts.outHeight.toLong()
        }.getOrNull()
        if (size == null) unreadableImages += uriString else imageSizes[uriString] = size
        return size
    }

    private fun decodeIntoCache(ctx: Context, uriString: String, sampleSize: Int, cacheKey: String): Bitmap? {
        val generation = cacheGeneration
        return runCatching {
            val uri = Uri.parse(uriString)
            val resolver = ctx.contentResolver
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val rawBmp = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
            val bmp = rawBmp?.let { CanvasImageStore.applyExifOrientation(resolver, uri, it) }
            if (bmp == null) {
                unreadableImages += uriString
            } else if (generation == cacheGeneration) {
                bitmapCache.put(cacheKey, bmp)
                if (onImagesReady != null) pinnedBitmaps[cacheKey] = bmp
            }
            bmp
        }.onFailure { unreadableImages += uriString }.getOrNull()
    }

    /** Decodes one photo on the shared worker thread, once per photo at a time. */
    private fun requestDecode(ctx: Context, uriString: String, targetWidth: Float, targetHeight: Float) {
        if (!decodingImages.add(uriString)) return
        val generation = cacheGeneration
        imageDecoder.execute {
            try {
                if (generation != cacheGeneration) return@execute
                val size = imageSizes[uriString] ?: readImageSize(ctx, uriString) ?: return@execute
                val cacheKey = bitmapCacheKey(uriString, size, targetWidth, targetHeight)
                if (bitmapCache.get(cacheKey) == null && pinnedBitmaps[cacheKey] == null) {
                    decodeIntoCache(ctx, uriString, sampleSizeFor(size, targetWidth, targetHeight), cacheKey)
                }
            } finally {
                decodingImages.remove(uriString)
                if (generation == cacheGeneration) {
                    mainHandler.post { onImagesReady?.invoke() }
                }
            }
        }
    }


    private fun drawSelectionBox(canvas: Canvas, bounds: RectF, unitScale: Float) {
        val pad = 8f * unitScale
        workRect.set(bounds.left - pad, bounds.top - pad, bounds.right + pad, bounds.bottom + pad)
        selectionPaint.strokeWidth = 2f * unitScale
        canvas.drawRoundRect(workRect, 8f * unitScale, 8f * unitScale, selectionPaint)

        val handleR = 4.5f * unitScale
        fillPaint.color = Color.parseColor("#64D2FF")
        canvas.drawCircle(workRect.left, workRect.top, handleR, fillPaint)
        canvas.drawCircle(workRect.right, workRect.top, handleR, fillPaint)
        canvas.drawCircle(workRect.left, workRect.bottom, handleR, fillPaint)
        canvas.drawCircle(workRect.right, workRect.bottom, handleR, fillPaint)
    }

    private fun drawSafeAreaGuides(
        canvas: Canvas,
        width: Int,
        height: Int,
        unitScale: Float,
    ) {
        val topUnsafeBottom = height * 0.28f
        val bottomUnsafeTop = height * 0.80f

        canvas.drawRect(0f, 0f, width.toFloat(), topUnsafeBottom, guideFillPaint)
        canvas.drawRect(0f, bottomUnsafeTop, width.toFloat(), height.toFloat(), guideFillPaint)

        guideLinePaint.strokeWidth = 1.5f * unitScale
        canvas.drawLine(0f, topUnsafeBottom, width.toFloat(), topUnsafeBottom, guideLinePaint)
        canvas.drawLine(0f, bottomUnsafeTop, width.toFloat(), bottomUnsafeTop, guideLinePaint)

        val topLabel = "時計・通知の目安"
        val bottomLabel = "指紋認証などの目安"
        guideTextPaint.textSize = 14f * unitScale
        canvas.drawText(topLabel, width / 2f, topUnsafeBottom - 10f * unitScale, guideTextPaint)
        canvas.drawText(bottomLabel, width / 2f, height - 14f * unitScale, guideTextPaint)
    }

    private fun measureElementLocalBounds(
        element: CanvasElement,
        width: Int,
        height: Int,
        unitScale: Float,
        snapshot: DynamicDataSnapshot,
    ): RectF = when (element) {
        is ShapeElement -> {
            val w = (element.widthFraction * width).coerceAtLeast(8f)
            val h = (element.heightFraction * height).coerceAtLeast(8f)
            if (element.shapeType == ShapeType.CIRCLE) {
                val r = min(w, h) / 2f
                RectF(-r, -r, r, r)
            } else {
                RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            }
        }
        is BatteryGaugeElement -> {
            val w = (element.widthFraction * width).coerceAtLeast(24f)
            val h = (element.heightFraction * height).coerceAtLeast(12f)
            if (element.style == BatteryGaugeStyle.CIRCULAR) {
                val r = min(w, h) / 2f
                RectF(-r, -r, r, r)
            } else {
                RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            }
        }
        is ImageElement -> {
            val w = (element.widthFraction * width).coerceAtLeast(24f)
            val h = (element.heightFraction * height).coerceAtLeast(24f)
            RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        }
        is AnalogClockElement -> {
            val r = (element.sizeFraction * width / 2f).coerceAtLeast(16f)
            RectF(-r, -r, r, r)
        }
        is TextElement -> {
            val resolved = if (element.dynamicTemplate) {
                TemplateFormatter.format(element.text, snapshot)
            } else {
                element.text
            }
            configureTextPaint(element, unitScale)
            val lines = captionLines(resolved, unitScale)
            val maxW = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
            val fm = textPaint.fontMetrics
            textPaint.letterSpacing = 0f
            val totalH = (fm.descent - fm.ascent) * 1.15f * lines.size
            RectF(
                -(maxW / 2f).coerceAtLeast(16f * unitScale),
                -(totalH / 2f).coerceAtLeast(12f * unitScale),
                (maxW / 2f).coerceAtLeast(16f * unitScale),
                (totalH / 2f).coerceAtLeast(12f * unitScale),
            )
        }
    }

    private fun applyAlpha(argb: Int, alphaFactor: Float): Int {
        val baseAlpha = Color.alpha(argb)
        val outAlpha = (baseAlpha * alphaFactor * frameAlpha).toInt().coerceIn(0, 255)
        if (frameHue != 0f) {
            // Rainbow motion: rotate the hue, lifting near-white colors so the cycle shows.
            Color.colorToHSV(argb, hsv)
            hsv[0] = (hsv[0] + frameHue) % 360f
            hsv[1] = hsv[1].coerceAtLeast(0.6f)
            hsv[2] = hsv[2].coerceAtLeast(0.85f)
            return Color.HSVToColor(outAlpha, hsv)
        }
        return Color.argb(outAlpha, Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}

/** One background thread shared by every renderer for photo decoding. */
private val imageDecoder: ExecutorService by lazy {
    Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LockCanvas-image").apply { isDaemon = true }
    }
}

private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

/**
 * Largest power-of-two downsampling that still center-crops into the target
 * without upscaling. Both orientations are checked because EXIF rotation is
 * applied after decoding.
 */
internal fun bitmapSampleSize(width: Int, height: Int, targetWidth: Float, targetHeight: Float): Int {
    if (width <= 0 || height <= 0) return 1
    val coverScale = maxOf(
        targetWidth / width, targetHeight / height,
        targetWidth / height, targetHeight / width,
    )
    var sample = 1
    while (sample * 2 * coverScale <= 1f) sample *= 2
    return sample
}
