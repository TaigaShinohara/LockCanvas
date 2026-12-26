package com.lockcanvas.app.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.lockcanvas.app.data.DesignRepository
import com.lockcanvas.app.data.WallpaperTargets
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.ui.screens.previewStatus
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WallpaperRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    private fun TestScope.store() = PreferenceDataStoreFactory.create(scope = backgroundScope) {
        folder.root.resolve("switch.preferences_pb")
    }

    private val home = WallpaperTargets(home = true, homeWallpaperId = 1, lockWallpaperId = 2)
    private val both = home.copy(lock = true, lockWallpaperId = -1)
    private val lock = home.copy(home = false, lock = true)

    private fun photo(name: String) = ImageElement(id = "bg", uriString = "file:///local/img_$name.webp")
    private fun design(id: String, name: String) = CanvasDesign(id, id, elements = listOf(photo(name)))

    @Test fun saveOnlyProtectsActiveAndUnknownSlotsWithinTheTransaction() = runTest {
        val repo = DesignRepository(store())
        val active = repo.saveDesign(design("a", "original"), activate = true)
        repo.observeWallpaper(both, repo.wallpaperChange.first())
        for (targets in listOf(home, lock, both, WallpaperTargets.Unknown)) {
            val edit = design("a", "new")
            repo.saveDraft(edit)
            val copy = repo.saveDesign(edit, targets = targets)
            assertNotEquals(active.id, copy.id)
            assertEquals(active, repo.activeDesignFlow.first())
            assertNull(repo.readDraft())
            assertNull(repo.pendingWallpaperIdFlow.first())
        }
    }

    @Test fun originalPhotoSurvivesGalleryEditsAndIsRecoveredWithoutOverwritingThem() = runTest {
        val store = store()
        val repo = DesignRepository(store)
        val original = repo.saveDesign(design("a", "one"), activate = true)
        repo.observeWallpaper(lock, repo.wallpaperChange.first())
        val selected = repo.saveDesign(design("b", "other"), activate = true, targets = lock)
        repo.observeWallpaper(lock, repo.wallpaperChange.first())
        repo.saveDesign(design("a", "two"), targets = lock)
        val latest = repo.saveDesign(design("a", "three"), targets = lock)
        val reopened = DesignRepository(store)
        assertEquals(selected, reopened.activeDesignFlow.first())
        assertTrue(photo("one").uriString in reopened.imageReferences())
        val change = reopened.wallpaperChange.first()!!
        assertEquals(original, change.before)
        assertNull(reopened.undoWallpaperSwitch(change, home))
        assertNull(reopened.undoWallpaperSwitch(change, lock.copy(lockWallpaperId = 77)))
        val restored = reopened.undoWallpaperSwitch(change, lock)!!
        assertNotEquals(original.id, restored.id)
        assertEquals(original.elements, restored.elements)
        assertTrue(latest in reopened.designsFlow.first())
        assertEquals(restored, reopened.activeDesignFlow.first())
        assertNull(reopened.wallpaperChange.first())
        assertTrue(photo("one").uriString in reopened.imageReferences())
    }

    @Test fun sameIdRepeatedUpdatesRejectStaleUndoAndPickerCallback() = runTest {
        val store = store()
        val repo = DesignRepository(store)
        val original = repo.saveDesign(design("a", "one"), activate = true)
        repo.observeWallpaper(both, repo.wallpaperChange.first())
        val second = repo.saveDesign(design("a", "two"), activate = true, targets = both)
        val stale = repo.wallpaperChange.first()!!
        assertEquals(original, stale.before)
        val third = repo.saveDesign(design("a", "three"), activate = true, targets = both)
        val reopened = DesignRepository(store)
        val current = reopened.wallpaperChange.first()!!
        assertTrue(current.selectedGeneration > stale.selectedGeneration)
        reopened.observeWallpaper(both, stale)
        assertEquals("a", reopened.pendingWallpaperIdFlow.first())
        assertNull(reopened.undoWallpaperSwitch(stale, both))
        assertEquals(third, reopened.activeDesignFlow.first())
        reopened.observeWallpaper(both, current)
        assertNull(reopened.pendingWallpaperIdFlow.first())
        assertEquals(second, reopened.undoWallpaperSwitch(reopened.wallpaperChange.first()!!, both))
        assertEquals(third, reopened.previousVersion("a")!!.design)
        assertTrue(photo("three").uriString in reopened.imageReferences())
    }

    @Test fun cancelledHomeOnlySwitchCanResumeAndReturnToActualPreviousDesign() = runTest {
        val store = store()
        val repo = DesignRepository(store)
        val original = repo.saveDesign(design("a", "home"), activate = true)
        repo.observeWallpaper(home, repo.wallpaperChange.first())
        val next = repo.saveDesign(design("b", "next"), activate = true, targets = home)
        val reopened = DesignRepository(store)
        val pending = reopened.wallpaperChange.first()!!
        reopened.observeWallpaper(WallpaperTargets.Unknown, pending)
        assertEquals(pending, reopened.wallpaperChange.first())
        reopened.observeWallpaper(home, pending)
        assertEquals(next.id, reopened.pendingWallpaperIdFlow.first())
        assertTrue(home.previewStatus(selected = true, pending = true).startsWith("ホームに反映済み"))
        assertTrue(reopened.selectWallpaper(next.id, targets = home))
        val retry = reopened.wallpaperChange.first()!!
        assertEquals(original, retry.before)
        assertNotEquals(pending.token, retry.token)
        reopened.observeWallpaper(both, pending)
        assertEquals(next.id, reopened.pendingWallpaperIdFlow.first())
        reopened.observeWallpaper(both, retry)
        assertNull(reopened.pendingWallpaperIdFlow.first())
        val confirmed = reopened.wallpaperChange.first()!!
        assertFalse(confirmed.canUndo(home))
        assertEquals(original, reopened.undoWallpaperSwitch(confirmed, both))
    }

    @Test fun laterExternalSlotChangeWithoutRetryDoesNotReenableUndo() = runTest {
        val repo = DesignRepository(store())
        repo.saveDesign(design("a", "first"), activate = true)
        repo.saveDesign(design("b", "second"), activate = true, targets = home)
        repo.observeWallpaper(home, repo.wallpaperChange.first())
        repo.observeWallpaper(both, repo.wallpaperChange.first())
        val current = repo.wallpaperChange.first()!!
        assertFalse(current.canUndo(both))
        assertNull(repo.undoWallpaperSwitch(current, both))
        assertEquals("b", repo.activeDesignFlow.first().id)
    }

    @Test fun externalWallpaperDoesNotProvideAnInventedUndo() = runTest {
        val repo = DesignRepository(store())
        repo.saveDesign(design("a", "one"), activate = true)
        repo.saveDesign(design("b", "two"), activate = true, targets = WallpaperTargets())
        val pending = repo.wallpaperChange.first()!!
        assertNull(pending.before)
        repo.observeWallpaper(WallpaperTargets(), pending)
        assertEquals("b", repo.pendingWallpaperIdFlow.first())
        assertFalse(pending.canUndo(lock))
        assertNull(repo.undoWallpaperSwitch(pending, lock))
    }

    @Test fun failedWriteRetainsPreviousVersionAndCommittedDraftTogether() = runTest {
        val store = store()
        val repo = DesignRepository(store)
        val original = repo.saveDesign(design("a", "one"), activate = true)
        repo.observeWallpaper(lock, repo.wallpaperChange.first())
        val change = repo.wallpaperChange.first()
        val draft = design("a", "two")
        repo.saveDraft(draft)
        val failing = DesignRepository(object : DataStore<Preferences> by store {
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                transform(store.data.first())
                throw IOException("simulated full disk")
            }
        })
        val error = runCatching { failing.saveDesign(draft, activate = true, targets = lock) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(original, repo.activeDesignFlow.first())
        assertEquals(change, repo.wallpaperChange.first())
        assertEquals(draft, repo.readDraft())
        assertTrue(repo.imageReferences().containsAll(listOf(photo("one").uriString, photo("two").uriString)))
    }
}
