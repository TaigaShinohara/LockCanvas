package com.lockcanvas.app.engine

import org.junit.Assert.*
import org.junit.Test

class LockLayoutTest {
    private val aspects = listOf(4f / 3f, 1.6f, 16f / 9f, 2f, 2410f / 1080f, 21f / 9f, 2.45f)
    private val fonts = listOf(1f, 1.3f, 2f).map { it * 14f / 411.4f }

    /** Height left between two stacked areas, in widths. */
    private fun space(upper: ContentArea, lower: ContentArea, aspect: Float) = (lower.top - upper.bottom) * aspect

    @Test fun systemSamplesNeverTouchOneAnother() {
        for (pixel in listOf(true, false)) for (aspect in aspects) for (font in fonts) {
            for (condition in LockCondition.all) {
                val label = "$pixel $aspect $font $condition"
                val layout = LockLayout(aspect, condition, pixel, font)
                val stack = layout.cards + listOfNotNull(layout.shelf)
                assertEquals(label, condition.count, layout.cards.size + layout.hidden)
                assertEquals(label, layout.hidden > 0, layout.shelf != null)
                assertEquals(label, condition.count > 0, layout.notifications != null)
                for ((a, b) in stack.zipWithNext()) assertTrue(label, space(a, b, aspect) > 0f)
                if (stack.isNotEmpty()) {
                    assertTrue(label, stack.first().top > layout.clockBaseline + .005f + LockLayout.GAP / aspect)
                    assertTrue(label, space(stack.last(), layout.sensor, aspect) >= LockLayout.GAP - .0001f)
                }
                // The text keeps its size. A crowded screen folds cards away instead.
                assertTrue(label, stack.all { it.height * aspect >= font * 1.3f })
                assertTrue(label, layout.sensor.bottom < layout.controls.top)
            }
        }
    }

    @Test fun pixelShowsFourUnshrunkNotificationsAboveTheSensor() {
        for (large in listOf(true, false)) {
            val layout = LockLayout(2410f / 1080f, LockCondition(large, 4), true, 14f * 1.3f / 411.4f)
            assertEquals(4, layout.cards.size)
            assertNull(layout.shelf)
            // Version 21 drew each card 176px tall.
            assertTrue(layout.cards.all { it.height * 2410f > 175.5f })
            val dp = (layout.sensor.top - layout.cards.last().bottom) * 2410f / 2.625f
            println("CLEARANCE large=$large notification to sensor ${dp}dp")
            assertTrue(dp >= 8f)
        }
    }

    @Test fun crowdedScreensFoldIntoAShelfInOrder() {
        val layout = LockLayout(16f / 9f, LockCondition(true, 4), false, 14f / 360f)
        assertTrue(layout.hidden in 1..3)
        assertEquals(layout.cards.last().bottom, layout.shelf!!.top, .02f)
    }

    @Test fun crowdingNeedsBothAxesAndExcludesOverlap() {
        val a = ContentArea(.1f, .1f, .3f, .2f)
        assertTrue(a.crowds(ContentArea(.1f, .205f, .3f, .3f), 2f))
        assertFalse(a.crowds(ContentArea(.1f, .212f, .3f, .3f), 2f))
        assertFalse(a.crowds(ContentArea(.5f, .205f, .6f, .3f), 2f))
        assertFalse(a.crowds(a, 2f))
    }
}
