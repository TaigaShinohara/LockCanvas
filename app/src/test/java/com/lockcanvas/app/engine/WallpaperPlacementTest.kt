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

    @Test fun pixelPortraitClearsSensorShelfAndSongAtBothResolutions() {
        for (factor in listOf(1f, 1.2f)) {
            val width = 1080f * factor
            val height = 2410f * factor
            for (size in listOf(60f, 1600f)) {
                val fit = WallpaperSurface.LOCK.fit(width, height, -size, -size, size, size, pixel = true)
                assertTrue(fit.dx - size * fit.scale > 638f * factor)
                assertTrue(fit.dx + size * fit.scale < width)
                assertTrue(fit.dy - size * fit.scale > 1668f * factor)
                assertTrue(fit.dy + size * fit.scale < 1950f * factor)
            }
            val roomy = WallpaperSurface.ROOMY_LOCK.area(portrait = true, pixel = true)
            assertTrue(roomy.bottom * height < 1667f * factor)
        }
    }

    @Test fun pixelOverridesOnlyPortraitLockSurfaces() {
        for (surface in WallpaperSurface.entries) {
            assertEquals(surface.area(false, false), surface.area(false, true))
            if (surface != WallpaperSurface.LOCK && surface != WallpaperSurface.ROOMY_LOCK) {
                assertEquals(surface.area(true, false), surface.area(true, true))
            }
        }
    }
}
