package com.lockcanvas.app.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lockcanvas.app.data.DesignRepository
import com.lockcanvas.app.model.CanvasDesign
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WallpaperFlowTest {
    @get:Rule val folder = TemporaryFolder()

    private val moon = CanvasDesign("moon", "満月の禅")
    private val aurora = CanvasDesign("aurora", "オーロラガラス")

    @Test
    fun savingAnotherDesignThenUsingItNeverResumesTheOldSelection() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("gallery.preferences_pb")
        }
        val repository = DesignRepository(store)
        repository.saveDesign(moon, activate = true)
        val saved = repository.saveDesign(aurora)
        assertEquals(moon.id, repository.activeDesignFlow.first().id)
        assertTrue(repository.selectWallpaper(saved.id))
        val reopened = DesignRepository(store)
        assertEquals(saved, reopened.activeDesignFlow.first())
        assertEquals(saved.id, reopened.pendingWallpaperIdFlow.first())
        assertFalse(reopened.selectWallpaper("missing"))
        assertEquals(saved, reopened.activeDesignFlow.first())
        reopened.confirmWallpaper()
        assertNull(reopened.pendingWallpaperIdFlow.first())
    }

    @Test
    fun savingInUseDesignAsCopyPreservesWallpaperAndClearsDraft() = runTest {
        val repository = DesignRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("editor.preferences_pb")
        })
        val original = repository.saveDesign(moon, activate = true)
        val edit = EditorUiState(design = original.copy(name = "夜空"), hasUnsavedChanges = true)
        repository.saveDraft(edit.design)
        val copy = edit.saveTarget(original.id, wallpaperInUse = true, apply = false)
        assertNotEquals(original.id, copy.id)
        val saved = repository.saveDesign(copy, draftId = original.id)
        assertNull(repository.readDraft())
        assertEquals(original, repository.activeDesignFlow.first())
        assertTrue(repository.designsFlow.first().contains(saved))
        assertTrue(repository.selectWallpaper(saved.id))
        repository.deleteDesign(saved.id)
        assertNull(repository.pendingWallpaperIdFlow.first())
    }

    @Test
    fun explicitApplyKeepsEditedIdentityAndCanResume() = runTest {
        val repository = DesignRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("apply.preferences_pb")
        })
        repository.saveDesign(moon, activate = true)
        val edit = EditorUiState(design = aurora, hasUnsavedChanges = true)
        val target = edit.saveTarget(moon.id, wallpaperInUse = true, apply = true)
        val saved = repository.saveDesign(target, activate = true)
        assertEquals(saved, repository.activeDesignFlow.first())
        assertEquals(aurora.id, repository.pendingWallpaperIdFlow.first())
        assertEquals(aurora, edit.saveTarget(aurora.id, wallpaperInUse = true, apply = true))
        assertEquals(aurora, edit.saveTarget(aurora.id, wallpaperInUse = false, apply = false))
        assertEquals(aurora, edit.saveTarget(moon.id, wallpaperInUse = true, apply = false))
    }
}
