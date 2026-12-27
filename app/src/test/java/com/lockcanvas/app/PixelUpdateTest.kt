package com.lockcanvas.app

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lockcanvas.app.data.RefreshAurora
import com.lockcanvas.app.data.decodeStoredDesigns
import com.lockcanvas.app.data.encodeStoredDesigns
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.screens.captionName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PixelUpdateTest {
    @Test fun namesExplainDynamicFieldsOnly() {
        val line = TextElement("line", text = "{charging_status} · {battery}")
        assertEquals("充電状態・電池残量", captionName(line))
        assertEquals("日付", captionName(line.copy(text = "{date}")))
        assertEquals(line.text, captionName(line.copy(dynamicTemplate = false)))
    }

    @Test fun replacesOnlyUntouchedTemplateAndPreservesSelectedArtwork() = runBlocking {
        val catalog = stringPreferencesKey("designs_json")
        val active = stringPreferencesKey("active_design_id")
        val old = PresetDesigns.originalAurora()
        val mine = old.copy(id = "mine", name = "私の壁紙")
        val before = mutablePreferencesOf(catalog to encodeStoredDesigns(listOf(old, mine), emptyList()), active to old.id)
        val result = RefreshAurora.migrate(before)
        val designs = decodeStoredDesigns(result[catalog]).designs
        assertTrue(PresetDesigns.defaultDesign() in designs)
        assertTrue(mine in designs)
        assertEquals(old.elements, designs.single { it.id == result[active] }.elements)
        assertFalse(RefreshAurora.shouldMigrate(result))
        val edited = mutablePreferencesOf(catalog to encodeStoredDesigns(listOf(old.copy(name = "変更済み")), emptyList()))
        assertFalse(RefreshAurora.shouldMigrate(edited))
    }
}
