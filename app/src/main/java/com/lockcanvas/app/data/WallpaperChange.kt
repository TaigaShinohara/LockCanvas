package com.lockcanvas.app.data

import com.lockcanvas.app.model.CanvasDesign
import kotlinx.serialization.Serializable

/** The OS wallpaper ids also change when the same service is selected again. */
@Serializable
data class WallpaperTargets(
    val home: Boolean = false,
    val lock: Boolean = false,
    val known: Boolean = true,
    val homeWallpaperId: Int? = null,
    val lockWallpaperId: Int? = null,
) {
    val inUse get() = home || lock
    val protectActive get() = inUse || !known

    companion object {
        val Unknown = WallpaperTargets(known = false)
    }
}

/**
 * A single recoverable switch. The original artwork may subsequently be edited
 * in the gallery, so retaining just its id or editor history is insufficient.
 * Generations are local to the gallery and never travel in exported designs.
 */
@Serializable
data class WallpaperChange(
    val token: String,
    val beforeId: String,
    val beforeGeneration: Long,
    val before: CanvasDesign?,
    val targetsBefore: WallpaperTargets,
    val selectedId: String,
    val selectedGeneration: Long,
    val targetsAfter: WallpaperTargets? = null,
) {
    fun canUndo(targets: WallpaperTargets): Boolean =
        before != null && before.id == beforeId && targets.known && targets.inUse &&
            targets == (targetsAfter ?: targetsBefore)
}
