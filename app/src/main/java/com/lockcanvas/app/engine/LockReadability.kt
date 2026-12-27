package com.lockcanvas.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.TextElement

/** Samples collected while drawing into an editor-only software canvas.
 * Nothing from this check is retained by the wallpaper service or saved design. */
internal data class TextReading(val id: String, val sizeSp: Float, val contrast: Double?) {
    val small get() = sizeSp < 14f
    val faint get() = contrast != null && contrast < 4.5
}

internal data class LockReport(
    val regions: LockRegions,
    val readings: List<TextReading>,
    val clockContrast: Map<Boolean, Double?>,
    val overlaps: Map<LockCondition, Set<LockPart>>,
    val images: Map<String, Float>,
    val clipped: Boolean,
    val incomplete: Boolean,
    val frames: Int,
    val collisions: Map<LockCondition, Set<Pair<String, LockPart>>> = emptyMap(),
    /** Parts of the design that clear a system part by less than [LockLayout.GAP]. */
    val tight: Map<LockCondition, Set<LockPart>> = emptyMap(),
    /** White song sample against the artwork. Null where its position is unknown. */
    val songContrast: Double? = null,
)

internal class LockProbe(
    private val bitmap: Bitmap,
    private val toSp: (Float) -> Float,
    val pixel: Boolean,
) {
    val images = mutableMapOf<String, Float>()
    val readings = mutableListOf<TextReading>()
    val painted = mutableListOf<Pair<String, ContentArea>>()
    private val foreground = mutableMapOf<String, ContentArea>()
    val subjectObstacles get() = foreground.values.map { LockRegion(LockPart.DESIGN, it) }
    var clipped = false
    var incomplete = false

    @Suppress("DEPRECATION") // Only a software bitmap canvas created below, never a hardware canvas.
    private fun transform(canvas: Canvas) = Matrix().also { canvas.getMatrix(it) }

    fun bounds(canvas: Canvas, local: RectF, id: String, obstacle: Boolean = true) {
        val bounds = RectF(local)
        transform(canvas).mapRect(bounds)
        val area = ContentArea(
            bounds.left / bitmap.width, bounds.top / bitmap.height,
            bounds.right / bitmap.width, bounds.bottom / bitmap.height,
        )
        painted.add(id to area)
        if (obstacle) {
            // Keep each caption and its motion envelope together. Bound the
            // search for very dense imported designs by combining the rest.
            val key = if (foreground.size < 8 || id in foreground) id else "…"
            val previous = foreground[key]
            foreground[key] = if (previous == null) area else ContentArea(
                minOf(previous.left, area.left), minOf(previous.top, area.top),
                maxOf(previous.right, area.right), maxOf(previous.bottom, area.bottom),
            )
        }
        val clip = canvas.clipBounds
        if (area.cutOff || !RectF(clip).contains(local)) clipped = true
    }

    fun image(element: ImageElement, aspect: Float?) {
        if (aspect == null) incomplete = true else images[element.id] = aspect
    }

    /** Read the actual layer below the text before drawing it, including photo,
     * scrim, tint, particles and any earlier parts. Shadows are not counted. */
    fun line(
        canvas: Canvas, id: String, paint: Paint, width: Float, baseline: Float,
        gradientEnd: Int? = null, totalHeight: Float = 0f,
    ) {
        if (width <= 0f) return
        val local = RectF(-width / 2, baseline + paint.ascent(), width / 2, baseline + paint.descent())
        bounds(canvas, local, id)
        val matrix = transform(canvas)
        val size = toSp(matrix.mapRadius(paint.textSize) / bitmap.width)
        val color = paint.color
        val contrast = sample(local, matrix) { y ->
            if (gradientEnd == null || totalHeight <= 0f) color else {
                val end = ColorUtils.setAlphaComponent(gradientEnd, Color.alpha(color))
                ColorUtils.blendARGB(color, end, (y / totalHeight + .5f).coerceIn(0f, 1f))
            }
        }
        readings.add(TextReading(id, size, contrast))
    }

    /** The clock and song samples are white, as are the stock ones over this wallpaper. */
    fun white(area: ContentArea): Double? = sample(
        RectF(area.left * bitmap.width, area.top * bitmap.height, area.right * bitmap.width, area.bottom * bitmap.height),
        Matrix(),
    ) { Color.WHITE }

    private fun sample(rect: RectF, matrix: Matrix, color: (Float) -> Int): Double? {
        val point = FloatArray(2)
        var worst: Double? = null
        for (row in 0..2) for (column in 0..6) {
            val localY = rect.top + rect.height() * (row + .5f) / 3f
            point[0] = rect.left + rect.width() * (column + .5f) / 7f
            point[1] = localY
            matrix.mapPoints(point)
            if (point[0] !in 0f..<bitmap.width.toFloat() || point[1] !in 0f..<bitmap.height.toFloat()) {
                incomplete = true
                continue
            }
            val background = bitmap.getPixel(point[0].toInt(), point[1].toInt())
            if (Color.alpha(background) != 255) {
                incomplete = true
                continue
            }
            val ratio = ColorUtils.calculateContrast(color(localY), background)
            worst = minOf(worst ?: ratio, ratio)
        }
        return worst
    }
}

/** Run off the main thread on a separate renderer, never concurrently with a live preview. */
internal fun inspectLock(
    renderer: CanvasSceneRenderer,
    design: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    width: Int,
    height: Int,
    charging: Boolean = false,
    pixel: Boolean = PixelLockLayout.enabled,
    noticeText: Float = LockLayout.NOTICE_TEXT,
    toSp: (Float) -> Float,
): LockReport {
    val regions = LockCondition.all.associateWith {
        LockExampleDrawing(width.toFloat(), height.toFloat(), snapshot.timeText, it, pixel, noticeText).regions
    }
    val source = renderer.catalogSource(design, WallpaperSurface.LOCK, width, height, pixel)
    val effective = renderer.sceneFor(design, snapshot, width, height, source, pixel)
    val entrance = SceneAnimation.entranceEndSec(effective)
    val moving = SceneAnimation.frameIntervalMs(effective) != null || charging
    val times = buildList {
        add(1.2f)
        if (moving) addAll(listOf(.3f, 3.8f))
        if (entrance > 0f) add(entrance * .7f)
    }
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val probe = LockProbe(bitmap, toSp, pixel)
    val clock = mutableMapOf<Boolean, Double?>()
    val songArea = regions.values.first().firstOrNull { it.part == LockPart.SONG }?.area
    var song: Double? = null
    try {
        val canvas = Canvas(bitmap)
        renderer.lockProbe = probe
        times.forEachIndexed { index, time ->
            bitmap.eraseColor(Color.TRANSPARENT)
            val interaction = if (entrance > 0f && index == times.lastIndex) SceneInteraction(time) else SceneInteraction.NONE
            renderer.drawScene(
                canvas, width, height, design,
                snapshot.copy(secondOfMinute = (snapshot.secondOfMinute + time - times.first() + 60f) % 60f),
                animationTimeSec = time, showChargingAnimation = charging, interaction = interaction,
                showMissingImagePlaceholder = false, surface = WallpaperSurface.LOCK,
            )
            for ((condition, parts) in regions) {
                if (condition.count != 0) continue
                val ratio = probe.white(parts.first { it.part == LockPart.CLOCK }.area) ?: continue
                clock[condition.large] = minOf(clock[condition.large] ?: ratio, ratio)
            }
            songArea?.let(probe::white)?.let { song = minOf(song ?: it, it) }
        }
        val collisions = regions.mapValues { (_, parts) ->
            buildSet {
                for (region in parts) for ((id, area) in probe.painted) {
                    if (area.intersects(region.area)) add(id to region.part)
                }
            }
        }
        val aspect = height.toFloat() / width
        val tight = regions.mapValues { (_, parts) ->
            parts.filter { region -> probe.painted.any { (_, area) -> area.crowds(region.area, aspect) } }
                .mapTo(mutableSetOf()) { it.part }
        }
        val overlap = collisions.mapValues { (_, hits) -> hits.map { it.second }.toSet() }
        val missingText = !design.hideOnLockScreen && effective.elements.filterIsInstance<TextElement>()
            .any { text -> text.visible && probe.readings.none { it.id == text.id } }
        val subjectObstacles = probe.subjectObstacles
        return LockReport(
            regions.mapValues { it.value + subjectObstacles }, probe.readings, clock, overlap, probe.images, probe.clipped,
            probe.incomplete || missingText || charging, times.size, collisions, tight, song,
        )
    } finally {
        renderer.lockProbe = null
        bitmap.recycle()
    }
}
