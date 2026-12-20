package com.lockcanvas.app.engine

/** Conservative portrait regions. Android does not expose launcher cell or notification bounds. */
enum class WallpaperSurface(val top: Float, val bottom: Float) {
    HOME(.18f, .53f),
    // With no notifications Android 12+ may use a two-line clock down to 72%.
    LOCK(if (android.os.Build.VERSION.SDK_INT >= 31) .745f else .64f, .865f),
    ORIGINAL(0f, 1f),
}

internal data class Placement(val scale: Float = 1f, val dx: Float = 0f, val dy: Float = 0f)

internal fun WallpaperSurface.fit(
    width: Float, height: Float, left: Float, upper: Float, right: Float, lower: Float,
): Placement {
    if (this == WallpaperSurface.ORIGINAL || right <= left || lower <= upper) return Placement()
    val scale = minOf(1f, width * .92f / (right - left), height * (bottom - top) / (lower - upper))
    // Preserve the composition, moving it only as far as required to clear system UI.
    fun offset(min: Float, max: Float, start: Float, end: Float): Float {
        val center = (min + max) / 2f
        val lo = start - min * scale
        return (center * (1f - scale)).coerceIn(lo, maxOf(lo, end - max * scale))
    }
    return Placement(scale, offset(left, right, width * .04f, width * .96f),
        offset(upper, lower, top * height, bottom * height))
}
