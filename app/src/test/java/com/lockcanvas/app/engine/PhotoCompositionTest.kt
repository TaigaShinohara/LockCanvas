package com.lockcanvas.app.engine

import com.lockcanvas.app.data.DesignBundle
import com.lockcanvas.app.data.LockCanvasJson
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.EditorReducer
import com.lockcanvas.app.ui.EditorUiState
import com.lockcanvas.app.ui.screens.readabilityOptions
import com.lockcanvas.app.ui.screens.withPhoto
import org.junit.Assert.*
import org.junit.Test

class PhotoCompositionTest {
    private val photo = ImageElement(
        id = "background", widthFraction = 1f, heightFraction = 1f,
        uriString = "file:///sample.webp", zIndex = -1, cornerRadiusDp = 0f,
    )
    private fun screen(block: ContentArea) = LockCondition.all.associateWith {
        listOf(LockRegion(LockPart.CLOCK, block))
    }

    @Test fun normalizedSourceRoundTripsBothOrientationsAndExistingZoom() {
        for (image in listOf(.3f, .5f, 1f, 1.8f)) for (zoom in listOf(1f, 1.45f, 3f)) {
            val previous = photo.copy(cropX = .14f, cropY = .8f, cropZoom = zoom)
            val projection = coverProjection(image, .5f, zoom)
            val source = projection.select(previous, .18f, .68f)
            assertFalse(source.cutOff)
            val projected = projection.project(source, previous)
            assertEquals(.18f, projected.centerX, .0001f)
            assertEquals(.68f, projected.centerY, .0001f)
            val edge = projection.select(previous, 0f, 1f)
            assertFalse(projection.resize(edge, 5f).cutOff)
            assertFalse(projection.resize(edge, .01f).cutOff)
        }
    }

    @Test fun panFirstWithoutEnlargingOrChangingOtherFields() {
        val blocks = screen(ContentArea(.34f, .35f, .65f, .65f))
        val original = photo.copy(cropZoom = 1.25f, topShade = .6f)
        val projection = coverProjection(1.5f, .5f, original.cropZoom)
        val subject = projection.select(original, .5f, .5f)
        val choices = photoOptions(original, 1.5f, .5f, subject, blocks)
        assertEquals(2, choices.size)
        assertEquals(original, choices.first())
        val moved = choices.last()
        assertEquals(original.copy(cropX = moved.cropX, cropY = moved.cropY), moved)
        val frame = projection.project(subject, moved)
        assertFalse(frame.cutOff)
        assertTrue(frame.conflicts(blocks).isEmpty())
    }

    @Test fun minimumZoomWhenPanIsImpossibleAndNeverAboveThree() {
        val blocks = screen(ContentArea(0f, .35f, 1f, .65f))
        val subject = coverProjection(.5f, .5f, 1f).select(photo, .5f, .5f)
        val choices = photoOptions(photo, .5f, .5f, subject, blocks)
        // Even at the full travel one edge is 0.45 * zoom away from the border.
        // Clearing .65 plus the .001 safety margin needs 1.447, rounded up to 1.45.
        assertEquals(1.45f, choices.last().cropZoom, .001f)
        assertEquals(2, choices.size)
        val moved = choices.last()
        val projected = coverProjection(.5f, .5f, moved.cropZoom).project(subject, moved)
        assertFalse(projected.cutOff)
        assertTrue(projected.conflicts(blocks).isEmpty())
        val impossible = screen(ContentArea(0f, 0f, 1f, 1f))
        val max = photo.copy(cropZoom = 3f)
        assertEquals(listOf(max), photoOptions(max, .5f, .5f, subject, impossible))
        assertEquals(6, subject.conflicts(impossible).size)
    }

    @Test fun aSubjectAtTheCutEdgeIsRecoveredBeforeAvoidingSystemText() {
        val source = coverProjection(2f, .5f, 1f).select(photo, 0f, .5f)
        val blocks = screen(ContentArea(0f, .36f, 1f, .66f))
        val choices = photoOptions(photo, 2f, .5f, source, blocks)
        assertEquals(3, choices.size)
        choices.drop(1).forEach {
            assertTrue(it.cropX in 0f..1f && it.cropY in 0f..1f && it.cropZoom in 1f..3f)
            assertFalse(coverProjection(2f, .5f, it.cropZoom).project(source, it).cutOff)
        }
        val original = CanvasDesign("mine", "写真", elements = listOf(photo))
        val after = original.withPhoto(choices.last())
        val edited = EditorReducer.updateDesign(EditorUiState(original), true) { after }
        assertEquals(original, EditorReducer.undo(edited).design)
        val raw = DesignBundle.encode(after) { byteArrayOf(3, 5) }
        assertTrue(!raw.contains("subject"))
        assertEquals(after, (DesignBundle.decode(raw) as DesignBundle.Decoded.Ok).design)
    }

    @Test fun comparisonDoesNotMutateTheDesignAndAdoptionIsOneUndo() {
        val old = LockCanvasJson.decodeFromString<TextElement>("""{"id":"caption","text":"{time}"}""")
        assertFalse(old.contrastShadow)
        val original = CanvasDesign("mine", "夜", elements = listOf(
            photo, old, old.copy(id = "second"), old.copy(id = "hidden", visible = false),
        ))
        val initial = EditorUiState(original)
        val choices = readabilityOptions(original, DynamicDataSnapshot.sample(), setOf(photo.id))
        assertEquals(original, choices.first().design)
        assertEquals(initial.design, original)
        assertFalse(initial.canUndo)
        val shadow = choices.first { it.label == "文字に影" }.design
        assertEquals(listOf(true, true, false), shadow.elements.filterIsInstance<TextElement>().map { it.contrastShadow })
        val updated = EditorReducer.updateDesign(initial, true) { shadow }
        assertEquals(1, updated.undoStack.size)
        assertEquals(original, EditorReducer.undo(updated).design)
        val hidden = original.copy(hideOnLockScreen = true)
        assertEquals(1, readabilityOptions(hidden, DynamicDataSnapshot.sample(), emptySet()).size)
    }
}
