package com.lockcanvas.app.engine

import org.junit.Assert.*
import org.junit.Test

class WallpaperPlacementTest {
    @Test fun preservesSafeContentAndOriginalLayout() {
        assertEquals(Placement(), WallpaperSurface.HOME.fit(100f, 200f, 20f, 50f, 80f, 100f))
        assertEquals(Placement(), WallpaperSurface.ORIGINAL.fit(100f, 200f, -5f, 0f, 140f, 230f))
    }

    @Test fun fitsLargeAndOffscreenGroupsWithoutChangingTheirProportions() {
        for (surface in listOf(WallpaperSurface.HOME, WallpaperSurface.LOCK)) {
            for (height in listOf(575f, 800f, 280f)) {
                val fit = surface.fit(320f, height, -300f, 80f, 620f, 780f)
                assertTrue(fit.scale in .001f..1f)
                assertTrue(80 * fit.scale + fit.dy >= height * surface.top - .001f)
                assertTrue(780 * fit.scale + fit.dy <= height * surface.bottom + .001f)
                assertTrue(-300 * fit.scale + fit.dx >= 12.799f)
                assertTrue(620 * fit.scale + fit.dx <= 307.201f)
            }
        }
    }
}
