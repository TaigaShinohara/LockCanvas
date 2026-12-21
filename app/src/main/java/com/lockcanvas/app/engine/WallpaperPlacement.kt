package com.lockcanvas.app.engine

import com.lockcanvas.app.model.CanvasDesign

/** Conservative portrait regions. Android does not expose launcher cell or notification bounds. */
enum class WallpaperSurface(val top: Float, val bottom: Float) {
    HOME(.18f, .53f),
    // With no notifications Android 12+ may use a two-line clock down to 72%.
    LOCK(if (android.os.Build.VERSION.SDK_INT >= 31) .745f else .64f, .865f),
    HIGH_HOME(.17f, .38f),
    ROOMY_LOCK(.36f, .855f),
    ORIGINAL(0f, 1f);

    internal fun adjusted(design: CanvasDesign) = when {
        this == HOME && design.raiseHomeContent -> HIGH_HOME
        this == LOCK && design.roomyLockContent -> ROOMY_LOCK
        else -> this
    }

    internal fun backgroundOnly(design: CanvasDesign) = when (this) {
        HOME, HIGH_HOME -> design.hideOnHomeScreen
        LOCK, ROOMY_LOCK -> design.hideOnLockScreen
        ORIGINAL -> false
    }
}

// Measured on Pixel 10 Pro at 1080 × 2410. Use fractions for other display resolutions.
internal object PixelLockLayout {
    val enabled = android.os.Build.MODEL == "Pixel 10 Pro"
    val previewAspect = if (enabled) 1080f / 2410f else 9f / 19.5f
    const val fingerprintY = 1765f / 2410f
    const val fingerprintRadius = 98f / 1080f
    const val songY = 1974f / 2410f
    // Right of the sensor, below the notification shelf and above Now Playing.
    val standard = ContentArea(.625f, .70f, .96f, .78f)
    val roomy = ContentArea(.04f, .36f, .96f, .67f)
}

internal data class ContentArea(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal fun WallpaperSurface.area(portrait: Boolean, pixel: Boolean = PixelLockLayout.enabled): ContentArea =
    when {
        portrait && pixel && this == WallpaperSurface.LOCK -> PixelLockLayout.standard
        portrait && pixel && this == WallpaperSurface.ROOMY_LOCK -> PixelLockLayout.roomy
        else -> ContentArea(.04f, top, .96f, bottom)
    }

internal data class Placement(val scale: Float = 1f, val dx: Float = 0f, val dy: Float = 0f)

internal fun WallpaperSurface.fit(
    width: Float, height: Float, left: Float, upper: Float, right: Float, lower: Float,
    pixel: Boolean = PixelLockLayout.enabled,
): Placement {
    if (this == WallpaperSurface.ORIGINAL || right <= left || lower <= upper) return Placement()
    val area = area(height > width, pixel)
    val scale = minOf(
        1f, width * (area.right - area.left) / (right - left),
        height * (area.bottom - area.top) / (lower - upper),
    )
    if (area == PixelLockLayout.standard) {
        return Placement(
            scale,
            (width * (area.left + area.right) - scale * (left + right)) / 2f,
            (height * (area.top + area.bottom) - scale * (upper + lower)) / 2f,
        )
    }
    // Preserve the composition, moving it only as far as required to clear system UI.
    fun offset(min: Float, max: Float, start: Float, end: Float): Float {
        val center = (min + max) / 2f
        val lo = start - min * scale
        return (center * (1f - scale)).coerceIn(lo, maxOf(lo, end - max * scale))
    }
    val dy = if (this == WallpaperSurface.HIGH_HOME) {
        top * height - upper * scale
    } else offset(upper, lower, area.top * height, area.bottom * height)
    return Placement(scale, offset(left, right, width * area.left, width * area.right), dy)
}
