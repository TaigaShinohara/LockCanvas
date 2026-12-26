package com.lockcanvas.app.engine

import com.lockcanvas.app.model.ImageElement
import kotlin.math.ceil

internal val ContentArea.width get() = right - left
internal val ContentArea.height get() = bottom - top
internal val ContentArea.centerX get() = (left + right) / 2f
internal val ContentArea.centerY get() = (top + bottom) / 2f
internal val ContentArea.cutOff get() = left < -.0001f || top < -.0001f || right > 1.0001f || bottom > 1.0001f
internal fun ContentArea.intersects(other: ContentArea) =
    left < other.right && other.left < right && top < other.bottom && other.top < bottom

/** Width and height of a cover crop relative to the frame. The input image is
 * already EXIF-oriented, just as it is when CanvasSceneRenderer draws it. */
internal data class PhotoProjection(val width: Float, val height: Float) {
    fun project(subject: ContentArea, photo: ImageElement): ContentArea {
        val x = (width - 1f) * photo.cropX.coerceIn(0f, 1f)
        val y = (height - 1f) * photo.cropY.coerceIn(0f, 1f)
        return ContentArea(
            subject.left * width - x, subject.top * height - y,
            subject.right * width - x, subject.bottom * height - y,
        )
    }

    /** Source coordinates only. No screen fractions or subject metadata enter a design. */
    fun select(photo: ImageElement, x: Float, y: Float, previous: ContentArea? = null): ContentArea {
        val halfW = (previous?.width ?: (.22f / width)) / 2f
        val halfH = (previous?.height ?: (.10f / height)) / 2f
        val cx = ((x + (width - 1f) * photo.cropX) / width).coerceIn(halfW, 1f - halfW)
        val cy = ((y + (height - 1f) * photo.cropY) / height).coerceIn(halfH, 1f - halfH)
        return ContentArea(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
    }

    fun resize(subject: ContentArea, factor: Float): ContentArea {
        val scale = factor.coerceIn(.06f / (subject.width * width), .92f / (subject.width * width))
        val dx = (subject.width * scale / 2f).coerceAtMost(.5f)
        val dy = (subject.height * scale / 2f).coerceAtMost(.5f)
        val x = subject.centerX.coerceIn(dx, 1f - dx)
        val y = subject.centerY.coerceIn(dy, 1f - dy)
        return ContentArea(x - dx, y - dy, x + dx, y + dy)
    }
}

internal fun coverProjection(imageAspect: Float, frameAspect: Float, zoom: Float): PhotoProjection {
    val scale = zoom.coerceIn(1f, 3f)
    return PhotoProjection(
        maxOf(1f, imageAspect / frameAspect) * scale,
        maxOf(1f, frameAspect / imageAspect) * scale,
    )
}

internal typealias LockRegions = Map<LockCondition, List<LockRegion>>

internal fun ContentArea.conflicts(regions: LockRegions): Map<LockCondition, List<LockPart>> =
    regions.mapValues { (_, areas) -> areas.filter { intersects(it.area) }.map { it.part } }
        .filterValues { it.isNotEmpty() }

/** Enumerate only the positions at which a border starts or stops overlapping
 * an obstacle, plus the closest position to the original framing on each axis.
 * Search zoom in 1% increments, preserving an existing zoom and the 3× limit. */
internal fun photoOptions(
    original: ImageElement,
    imageAspect: Float,
    screenAspect: Float,
    subject: ContentArea,
    regions: LockRegions,
): List<ImageElement> {
    val initial = coverProjection(imageAspect, screenAspect, original.cropZoom).project(subject, original)
    val obstacles = regions.values.flatten().groupingBy { it.area }.eachCount()
    data class Score(val clipped: Float, val conflicts: Int, val zoom: Float, val move: Float) : Comparable<Score> {
        override fun compareTo(other: Score): Int {
            if (clipped != other.clipped) return clipped.compareTo(other.clipped)
            if (conflicts != other.conflicts) return conflicts.compareTo(other.conflicts)
            if (zoom != other.zoom) return zoom.compareTo(other.zoom)
            return move.compareTo(other.move)
        }
    }
    fun score(area: ContentArea, zoom: Float): Score {
        val cut = if (!area.cutOff) 0f else {
            val shownW = (minOf(1f, area.right) - maxOf(0f, area.left)).coerceAtLeast(0f)
            val shownH = (minOf(1f, area.bottom) - maxOf(0f, area.top)).coerceAtLeast(0f)
            1f - shownW * shownH / (area.width * area.height)
        }
        var overlaps = 0
        for ((bounds, count) in obstacles) if (area.intersects(bounds)) overlaps += count
        val dx = (area.centerX - initial.centerX) * screenAspect
        val dy = area.centerY - initial.centerY
        return Score(cut, overlaps, zoom, dx * dx + dy * dy)
    }

    var best = original
    var bestScore = score(initial, original.cropZoom)
    val result = mutableListOf(original)
    if (bestScore.clipped == 0f && bestScore.conflicts == 0) return result
    fun positions(horizontal: Boolean, extent: Float, current: Float): Set<Float> {
        if (extent <= 1.00001f) return setOf(current)
        val start = if (horizontal) subject.left else subject.top
        val end = if (horizontal) subject.right else subject.bottom
        val target = if (horizontal) initial.centerX else initial.centerY
        fun crop(source: Float, screen: Float) = ((source * extent - screen) / (extent - 1f)).coerceIn(0f, 1f)
        return buildSet {
            add(current)
            add(crop((start + end) / 2, target))
            add(crop(start, 0f))
            add(crop(end, 1f))
            for (rect in obstacles.keys) {
                add(crop(end, (if (horizontal) rect.left else rect.top) - .001f))
                add(crop(start, (if (horizontal) rect.right else rect.bottom) + .001f))
            }
        }
    }
    fun tryZoom(zoom: Float) {
        val projection = coverProjection(imageAspect, screenAspect, zoom)
        val xs = positions(true, projection.width, original.cropX)
        val ys = positions(false, projection.height, original.cropY)
        for (x in xs) for (y in ys) {
            val option = original.copy(cropX = x, cropY = y, cropZoom = zoom)
            val score = score(projection.project(subject, option), zoom)
            if (score < bestScore) {
                bestScore = score
                best = option
            }
        }
    }
    tryZoom(original.cropZoom)
    if (best != original) result.add(best)
    for (step in ceil(original.cropZoom * 100f).toInt()..300) {
        if (bestScore.clipped == 0f && bestScore.conflicts == 0) break
        val zoom = step / 100f
        if (zoom > original.cropZoom) tryZoom(zoom)
    }
    if (best != result.last()) result.add(best)
    return result
}
