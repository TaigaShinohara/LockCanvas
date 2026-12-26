package com.lockcanvas.app

import com.lockcanvas.app.data.DesignBundle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignBundleTest {
    private val photo = byteArrayOf(1, 2, 3, 4)

    private fun designWithPhoto(uri: String = "file:///data/img_a.webp") = CanvasDesign(
        id = "mine", name = "旅の写真", hideOnHomeScreen = true,
        elements = listOf(ImageElement(id = "bg", uriString = uri)),
    )

    @Test
    fun roundTripKeepsDesignAndPhotos() {
        val design = designWithPhoto()
        val raw = DesignBundle.encode(design) { photo }
        val decoded = DesignBundle.decode(raw) as DesignBundle.Decoded.Ok
        assertEquals(design, decoded.design)
        assertArrayEquals(photo, decoded.images.getValue("file:///data/img_a.webp"))
    }

    @Test
    fun importGetsFreshIdAndLocalPhotoPath() {
        val decoded = DesignBundle.decode(DesignBundle.encode(designWithPhoto()) { photo }) as DesignBundle.Decoded.Ok
        val local = DesignBundle.toLocalDesign(decoded, saveImage = { "file:///mine/img_new.webp" }, newId = "design_new")
        assertEquals("design_new", local.id)
        assertEquals("file:///mine/img_new.webp", (local.elements.single() as ImageElement).uriString)
        assertTrue(local.hideOnHomeScreen)
    }

    @Test
    fun paths_not_shipped_in_the_file_are_never_kept() {
        val raw = DesignBundle.encode(designWithPhoto("file:///data/other/secret.db")) { null }
        val decoded = DesignBundle.decode(raw) as DesignBundle.Decoded.Ok
        val local = DesignBundle.toLocalDesign(decoded, saveImage = { error("no image") })
        assertEquals("", (local.elements.single() as ImageElement).uriString)
    }

    @Test fun incompletePhotosCannotBecomeSavedWorks() {
        val design = designWithPhoto()
        assertTrue(runCatching { DesignBundle.encode(design, requireAll = true) { null } }.isFailure)
        val absent = DesignBundle.decode(DesignBundle.encode(design) { null }) as DesignBundle.Decoded.Ok
        assertEquals(null, DesignBundle.importComplete(absent) { error("missing bytes") })
        val valid = DesignBundle.decode(DesignBundle.encode(design) { photo }) as DesignBundle.Decoded.Ok
        assertEquals(null, DesignBundle.importComplete(valid) { null })
        assertTrue(DesignBundle.importComplete(valid) { "file:///mine/img_test.webp" } != null)
    }

    @Test
    fun presetsSurviveRoundTrip() {
        PresetDesigns.all().forEach { preset ->
            val decoded = DesignBundle.decode(DesignBundle.encode(preset) { null }) as DesignBundle.Decoded.Ok
            assertEquals(preset, decoded.design)
            assertNotEquals(preset.id, DesignBundle.toLocalDesign(decoded, { null }).id)
        }
    }

    @Test
    fun foreignOrBrokenFilesAreRefused() {
        assertEquals(DesignBundle.Decoded.Invalid, DesignBundle.decode("not json"))
        assertEquals(DesignBundle.Decoded.Invalid, DesignBundle.decode("[]"))
        assertEquals(DesignBundle.Decoded.Invalid, DesignBundle.decode("""{"format":"other","version":1}"""))
        assertEquals(
            DesignBundle.Decoded.TooNew,
            DesignBundle.decode("""{"format":"lockcanvas-design","version":99}"""),
        )
        assertEquals(
            DesignBundle.Decoded.Invalid,
            DesignBundle.decode("""{"format":"lockcanvas-design","version":1,"design":{"bogus":1}}"""),
        )
    }
}
