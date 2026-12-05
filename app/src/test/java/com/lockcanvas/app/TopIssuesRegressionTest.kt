package com.lockcanvas.app

import com.lockcanvas.app.data.decodeStoredDesigns
import com.lockcanvas.app.data.encodeStoredDesigns
import com.lockcanvas.app.data.imageUrisIn
import com.lockcanvas.app.engine.bitmapSampleSize
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.EditorReducer
import com.lockcanvas.app.ui.EditorUiState
import com.lockcanvas.app.ui.isFullBackground
import com.lockcanvas.app.ui.screens.defaultRuleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopIssuesRegressionTest {

    private val unknown =
        """{"id":"future","name":"F","elements":[{"type":"video","uri":"file:///d/canvas_images/img_a.webp"}]}"""

    @Test
    fun unreadableDesignsSurviveARewrite() {
        val readable = encodeStoredDesigns(listOf(CanvasDesign(id = "mine", name = "Mine")), emptyList())
        val raw = readable.dropLast(1) + ",$unknown]"

        val stored = decodeStoredDesigns(raw)
        assertEquals(listOf("mine"), stored.designs.map { it.id })

        val rewritten = decodeStoredDesigns(encodeStoredDesigns(stored.designs, stored.unreadable))
        assertEquals(stored.unreadable, rewritten.unreadable)
        assertEquals(
            setOf("file:///d/canvas_images/img_a.webp"),
            imageUrisIn(stored.unreadable.single().toString()),
        )
    }

    @Test
    fun brokenJsonIsFlaggedAndStandInsDoNotReuseIds() {
        assertTrue(decodeStoredDesigns("[{").corrupt)
        val clash = """[{"id":"${PresetDesigns.ID_MINIMAL_CLOCK}","elements":[{"type":"video"}]}]"""
        assertTrue(decodeStoredDesigns(clash).designs.none { it.id == PresetDesigns.ID_MINIMAL_CLOCK })
    }

    @Test
    fun photoReplacesTheBackgroundInOneUndoStep() {
        val start = EditorUiState(design = PresetDesigns.minimalClockAndBattery())
        val next = EditorReducer.setBackgroundImage(start, ImageElement(id = "photo", scale = 2f))

        val backgrounds = next.design.elements.filter { it.isFullBackground() }
        assertEquals(listOf("photo"), backgrounds.map { it.id })
        assertEquals("photo", next.design.elements.minByOrNull { it.zIndex }?.id)
        assertTrue(backgrounds.single().zIndex < 0)
        assertEquals(start.design, EditorReducer.undo(next).design)
    }

    @Test
    fun partsAddedOverABackgroundStayInTheForeground() {
        val empty = EditorUiState(design = CanvasDesign(id = "d", name = "d"))
        val withPhoto = EditorReducer.setBackgroundImage(empty, ImageElement(id = "photo"))
        val added = EditorReducer.addElement(withPhoto, TextElement(id = "t"))
        assertEquals(0, added.design.elements.first { it.id == "t" }.zIndex)
    }

    @Test
    fun ruleTargetSkipsBackgroundAndHiddenParts() {
        val elements = PresetDesigns.minimalClockAndBattery().elements
        assertEquals("min_status", defaultRuleTarget(elements))
    }

    @Test
    fun backgroundsAreNotDownsampledBelowScreenSize() {
        assertEquals(1, bitmapSampleSize(900, 1600, 1080f, 2400f))
        assertEquals(1, bitmapSampleSize(1800, 2400, 1080f, 2400f))
        assertTrue(bitmapSampleSize(1800, 2400, 150f, 270f) >= 4)
    }
}
