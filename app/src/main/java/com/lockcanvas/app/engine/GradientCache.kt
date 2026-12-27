package com.lockcanvas.app.engine

import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils

/**
 * Reuses two-color linear gradients across frames. The wallpaper redraws about 30
 * times a second, and backgrounds, the sky, shapes and text usually draw the exact
 * same gradient every frame, so building a new shader each time only made garbage.
 * Shaders are immutable once built, so handing out the same one is safe.
 *
 * Gradients whose position or color changes every frame (moving glows, meteors)
 * should not go through here: they would only push the steady ones out.
 */
internal class GradientCache(private val capacity: Int = 32) {
    private data class Key(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val color0: Int,
        val color1: Int,
        val eased: Boolean = false,
    )

    private val shaders = object : LinkedHashMap<Key, Shader>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Shader>?): Boolean =
            size > capacity
    }

    fun linear(x0: Float, y0: Float, x1: Float, y1: Float, color0: Int, color1: Int): Shader =
        shaders.getOrPut(Key(x0, y0, x1, y1, color0, color1)) {
            LinearGradient(x0, y0, x1, y1, color0, color1, Shader.TileMode.CLAMP)
        }

    /** A vertical fade from [top] to [bottom] without a visible edge where it starts or ends. */
    fun softFade(y0: Float, y1: Float, top: Int, bottom: Int): Shader =
        shaders.getOrPut(Key(0f, y0, 0f, y1, top, bottom, eased = true)) {
            val stops = FloatArray(9) { it / 8f }
            val colors = IntArray(stops.size) {
                val t = stops[it]
                ColorUtils.blendARGB(top, bottom, t * t * (3 - 2 * t))
            }
            LinearGradient(0f, y0, 0f, y1, colors, stops, Shader.TileMode.CLAMP)
        }

    val size: Int get() = shaders.size
}
