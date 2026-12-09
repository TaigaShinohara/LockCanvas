package com.lockcanvas.app

import android.net.Uri
import com.lockcanvas.app.data.CanvasImageStore
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MissingImageTest {
    @Test
    fun onlyVanishedAppStorageFilesCountAsMissing() {
        val existing = File.createTempFile("img_", ".webp").apply { deleteOnExit() }
        val gone = File(existing.parentFile, "img_gone_${System.nanoTime()}.webp")
        assertFalse(CanvasImageStore.isMissing(Uri.fromFile(existing).toString()))
        assertTrue(CanvasImageStore.isMissing(Uri.fromFile(gone).toString()))
        // Photo Picker URIs are not ours to judge.
        assertFalse(CanvasImageStore.isMissing("content://media/picker/0/1"))
    }

    @Test
    fun designCountsEveryLostPhoto() {
        val gone = File("/nonexistent/img_a.webp")
        val design = CanvasDesign(
            id = "d",
            name = "d",
            elements = listOf(
                ImageElement(id = "a", uriString = Uri.fromFile(gone).toString()),
                ImageElement(id = "b", uriString = ""),
            ),
        )
        assertEquals(1, CanvasImageStore.missingImageCount(design))
    }
}
