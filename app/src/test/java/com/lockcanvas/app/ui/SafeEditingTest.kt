package com.lockcanvas.app.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lockcanvas.app.data.DesignRepository
import com.lockcanvas.app.data.LockCanvasJson
import com.lockcanvas.app.data.ProtectTemplates
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.screens.kinds
import com.lockcanvas.app.ui.screens.CaptionChange
import com.lockcanvas.app.ui.screens.captionChanges
import com.lockcanvas.app.ui.screens.captionTargets
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SafeEditingTest {
    @get:Rule val folder = TemporaryFolder()
    private val preset = PresetDesigns.defaultDesign()

    @Test
    fun nearbyCaptionsFollowScreenOrderEvenWhenAddedBottomFirst() {
        val bottom = TextElement(id = "b", text = "MOON", yFraction = .52f)
        val top = bottom.copy(id = "a", yFraction = .48f)
        val targets = captionTargets(listOf(bottom, top))
        assertEquals(listOf("a", "b"), targets.map { it.element.id })
        assertEquals(listOf("中央の上側", "中央の下側"), targets.map { it.location })
        val right = top.copy(id = "right", xFraction = .56f)
        assertEquals(listOf("中央の左側", "中央の右側"), captionTargets(listOf(right, top)).map { it.location })
        val front = top.copy(id = "front", zIndex = 12)
        assertEquals("front", captionTargets(listOf(front, top)).first().element.id)
    }

    @Test
    fun summaryCoversAllChangesInBothDirections() {
        val first = TextElement(id = "a", text = "MOON")
        val moved = first.copy(colorArgb = 0xFF00F5D4, fontSizeSp = 10f, xFraction = .8f, yFraction = .8f)
        assertEquals("右下", captionTargets(listOf(moved)).single().location)
        val kinds = listOf("色", "大きさ", "位置")
        assertEquals(kinds, CaptionChange(first, moved).kinds())
        assertEquals(kinds, CaptionChange(moved, first).kinds())
        assertEquals(listOf("追加"), CaptionChange(null, first).kinds())
        assertEquals(listOf("削除"), CaptionChange(first, null).kinds())
    }

    @Test
    fun sameCaptionCanBeIdentifiedEvenWhenPositionsOverlap() {
        val top = TextElement(id = "top", text = "MOON", yFraction = .3f)
        val bottom = top.copy(id = "bottom", yFraction = .65f)
        val overlap = bottom.copy(id = "overlap")
        val targets = captionTargets(listOf(top, bottom, overlap))
        assertEquals(listOf("上", "下の手前", "下の奥"), targets.map { it.location })
        assertEquals(listOf("top", "overlap", "bottom"), targets.map { it.element.id })
    }

    @Test
    fun compareRetainsAppearanceChangesWithIdenticalWordingAndPhoto() {
        val text = TextElement(id = "text", text = "MOON")
        val photo = ImageElement(id = "photo")
        val before = CanvasDesign("a", "作品", elements = listOf(photo, text))
        val revised = text.copy(colorArgb = 0xFFC084FC, fontSizeSp = 29f, yFraction = .63f)
        val after = before.copy(elements = listOf(photo, revised))
        assertEquals(listOf(CaptionChange(text, revised)), captionChanges(before, after))
        assertEquals(listOf(CaptionChange(revised, text)), captionChanges(after, before))
        assertTrue(captionChanges(before, before).isEmpty())
    }

    @Test
    fun compareShowsChangedTextEvenWhenBothVersionsUseTheSamePhoto() {
        val photo = ImageElement(id = "photo", uriString = "file:///image.webp")
        val current = CanvasDesign("a", "作品", elements = listOf(photo, TextElement(id = "caption", text = "MOON")))
        val revised = current.copy(elements = listOf(photo, TextElement(id = "caption", text = "MOONLIGHT")))
        assertEquals(listOf(CaptionChange(current.elements[1] as TextElement, revised.elements[1] as TextElement)), captionChanges(current, revised))
        assertEquals(listOf(CaptionChange(revised.elements[1] as TextElement, current.elements[1] as TextElement)), captionChanges(revised, current))
    }

    @Test
    fun returningToPreviousWallpaperIsPersistentAndChecksBothIds() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("wallpaper-switch.preferences_pb")
        }
        val repo = DesignRepository(store)
        val a = repo.saveDesign(CanvasDesign("a", "A"), activate = true)
        assertNull(repo.previousWallpaperId.first())
        repo.confirmWallpaper()
        val b = repo.saveDesign(CanvasDesign("b", "B"))
        assertTrue(repo.selectWallpaper(b.id, wallpaperInUse = true))
        repo.confirmWallpaper()
        val reopened = DesignRepository(store)
        assertEquals(a.id, reopened.previousWallpaperId.first())
        assertNull(reopened.undoWallpaperSwitch(a.id, b.id))
        assertEquals(b.id, reopened.activeDesignIdFlow.first())
        assertEquals(a, reopened.undoWallpaperSwitch(b.id, a.id))
        assertEquals(a.id, reopened.activeDesignIdFlow.first())
        assertNull(reopened.previousWallpaperId.first())
        assertNull(reopened.pendingWallpaperIdFlow.first())
    }

    @Test
    fun restoreUsesTheVersionShownAndKeepsItsOriginalTimestamp() = runTest {
        val repo = DesignRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("restore-preview.preferences_pb")
        })
        val a = repo.saveDesign(CanvasDesign("a", "A"))
        val b = repo.saveDesign(a.copy(name = "B"))
        val shown = repo.previousVersion(a.id)!!
        assertEquals(a, shown.design)
        assertEquals(a, repo.restorePrevious(a.id, shown))
        assertNull(repo.restorePrevious(a.id, shown))
        val undo = repo.previousVersion(a.id)!!
        assertTrue(undo.undoRestore)
        assertEquals(b, undo.design)
        assertEquals(b, repo.restorePrevious(a.id, undo))
        assertFalse(repo.previousVersion(a.id)!!.undoRestore)
    }

    @Test
    fun consecutiveCaptionsGetSeparatePositionsAndUndoRestoresTheFirst() {
        var state = EditorUiState(design = emptyDesign(emptyList()))
        fun caption(id: String) = TextElement(id = id, text = id, yFraction = state.design.newTextY())
        state = EditorReducer.addElement(state, caption("A"))
        val both = EditorReducer.addElement(state, caption("B"))
        assertEquals(2, both.design.elements.map { it.yFraction }.distinct().size)
        val previous = EditorReducer.undo(both)
        assertEquals(state.design, previous.design)
        assertEquals(both.design, EditorReducer.redo(previous).design)
    }

    @Test
    fun untouchedNewDesignStartsEmptyAndUsesFirstAvailablePersonalNumber() {
        val first = emptyDesign(PresetDesigns.all())
        assertEquals("マイデザイン 1", first.name)
        assertTrue(first.elements.isEmpty())
        assertEquals("マイデザイン 2", emptyDesign(listOf(first)).name)
        assertNotEquals(first.id, emptyDesign(emptyList()).id)
    }

    @Test
    fun migrationPreservesLegacyEditsAndAllPointersExactlyOnce() = runTest {
        val legacy = preset.copy(backgroundColorArgb = 1234L)
        val catalog = stringPreferencesKey("designs_json")
        val active = stringPreferencesKey("active_design_id")
        val pending = stringPreferencesKey("pending_wallpaper_id")
        val draft = stringPreferencesKey("editor_draft_json")
        val prefs = mutablePreferencesOf(
            catalog to LockCanvasJson.encodeToString(listOf(legacy)),
            active to legacy.id, pending to legacy.id,
            draft to LockCanvasJson.encodeToString(legacy.copy(name = "下書き")),
        )
        val result = ProtectTemplates.migrate(prefs)
        val all = LockCanvasJson.decodeFromString<List<CanvasDesign>>(result[catalog]!!)
        assertTrue(preset in all)
        val personal = all.single { it.id !in PresetDesigns.ids }
        assertEquals(legacy, personal.copy(id = legacy.id, name = legacy.name))
        assertEquals(personal.id, result[active])
        assertEquals(personal.id, result[pending])
        assertEquals(legacy.copy(id = personal.id, name = "下書き"),
            LockCanvasJson.decodeFromString<CanvasDesign>(result[draft]!!))
        assertFalse(ProtectTemplates.shouldMigrate(result))
        assertEquals(result, ProtectTemplates.migrate(result))
    }

    @Test
    fun noPersonalDuplicatesFromTimestampsOrDamagedCatalog() = runTest {
        val catalog = stringPreferencesKey("designs_json")
        val clean = mutablePreferencesOf(catalog to LockCanvasJson.encodeToString(listOf(preset.copy(updatedAtEpochMs = 1))))
        val migrated = ProtectTemplates.migrate(clean)
        assertEquals(PresetDesigns.all(), LockCanvasJson.decodeFromString<List<CanvasDesign>>(migrated[catalog]!!))
        val damaged = mutablePreferencesOf(catalog to "unreadable")
        assertEquals(damaged, ProtectTemplates.migrate(damaged))
    }

    @Test
    fun templateIsProtectedWhenSavingApplyingOrDeleting() = runTest {
        val repo = DesignRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("templates.preferences_pb")
        })
        val edit = preset.copy(name = "変更後")
        val first = repo.saveDesign(edit)
        val applied = repo.saveDesign(edit, activate = true)
        assertEquals("変更後", first.name)
        assertEquals("変更後 2", applied.name)
        assertNotEquals(first.id, applied.id)
        assertNotEquals(preset.id, applied.id)
        repo.deleteDesign(preset.id)
        assertTrue(preset in repo.designsFlow.first())
        assertEquals(applied, repo.activeDesignFlow.first())
        assertEquals(applied.id, repo.pendingWallpaperIdFlow.first())
        assertNull(repo.restorePrevious(preset.id))
    }

    @Test
    fun previousPhotoSurvivesResaveAndRestoreCanBeReversed() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("previous.preferences_pb")
        }
        val repo = DesignRepository(store)
        fun photo(name: String) = ImageElement(id = "photo", uriString = "file:///local/img_$name.webp")
        val before = repo.saveDesign(CanvasDesign("mine", "作品", elements = listOf(photo("a"))))
        val after = repo.saveDesign(before.copy(elements = listOf(photo("b"))))
        repo.saveDesign(after, activate = true)
        val reopened = DesignRepository(store)
        assertEquals(setOf("mine"), reopened.restorableIds.first())
        assertTrue(reopened.imageReferences().containsAll(listOf(photo("a").uriString, photo("b").uriString)))
        assertEquals(before.elements, reopened.restorePrevious("mine")!!.elements)
        assertEquals(before.elements, reopened.activeDesignFlow.first().elements)
        assertEquals(after.elements, reopened.restorePrevious("mine")!!.elements)
        reopened.deleteDesign("mine")
        assertTrue(reopened.restorableIds.first().isEmpty())
        assertFalse(photo("a").uriString in reopened.imageReferences())
    }
}
