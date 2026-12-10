package com.lockcanvas.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GradientCacheTest {

    @Test
    fun sameGradientIsBuiltOnce() {
        val cache = GradientCache()
        val first = cache.linear(0f, 0f, 0f, 100f, 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val again = cache.linear(0f, 0f, 0f, 100f, 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        assertSame(first, again)
        assertEquals(1, cache.size)
    }

    @Test
    fun differentGeometryOrColorGetsItsOwnShader() {
        val cache = GradientCache()
        val base = cache.linear(0f, 0f, 0f, 100f, 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        assertNotSame(base, cache.linear(0f, 0f, 0f, 120f, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()))
        assertNotSame(base, cache.linear(0f, 0f, 0f, 100f, 0xFF000000.toInt(), 0xFF00FF00.toInt()))
    }

    @Test
    fun oldestUnusedEntryIsDroppedAtCapacity() {
        val cache = GradientCache(capacity = 2)
        val a = cache.linear(0f, 0f, 0f, 1f, 1, 2)
        cache.linear(0f, 0f, 0f, 2f, 1, 2)
        cache.linear(0f, 0f, 0f, 1f, 1, 2) // touch a so the second one is the eldest
        cache.linear(0f, 0f, 0f, 3f, 1, 2)
        assertEquals(2, cache.size)
        assertSame(a, cache.linear(0f, 0f, 0f, 1f, 1, 2))
    }
}
