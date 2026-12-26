package com.lockcanvas.app.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.lockcanvas.app.data.WallpaperTargets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal fun isLockSlotActive(
    lockIsOurs: Boolean,
    lockWallpaperId: Int,
    homeIsOurs: Boolean,
): Boolean = lockIsOurs || (lockWallpaperId < 0 && homeIsOurs)

object WallpaperLauncher {
    private val _legacyEngines = MutableStateFlow(0)
    internal val legacyEngines = _legacyEngines.asStateFlow()

    internal fun onLegacyEngineConnected() = _legacyEngines.update { it + 1 }

    internal fun onLegacyEngineDisconnected() = _legacyEngines.update { (it - 1).coerceAtLeast(0) }


    fun launchLiveWallpaperPicker(context: Context, launch: (Intent) -> Unit): Boolean {
        val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, LockCanvasWallpaperService::class.java),
            )
        return tryLaunch(preview, launch) ||
            tryLaunch(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER), launch)
    }

    private fun tryLaunch(intent: Intent, launch: (Intent) -> Unit): Boolean = try {
        launch(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        // The Activity can be recreated between committing the selection and launching.
        false
    }

    /** Read the two slots together. A failed or changing observation is not "unused". */
    fun targets(context: Context): WallpaperTargets = try {
        val manager = WallpaperManager.getInstance(context)
        val target = ComponentName(context, LockCanvasWallpaperService::class.java)
        val homeId = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        val lockId = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
        val home: Boolean
        val separateLock: Boolean
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            home = manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)?.component == target
            separateLock = manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component == target
        } else {
            // Older Android binds the actual wallpaper separately from its preview.
            val reported = manager.wallpaperInfo?.component
            home = if (reported != null) reported == target else _legacyEngines.value > 0
            separateLock = false
        }
        if (homeId != manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) ||
            lockId != manager.getWallpaperId(WallpaperManager.FLAG_LOCK)) {
            WallpaperTargets.Unknown
        } else {
            WallpaperTargets(
                home = home,
                lock = isLockSlotActive(separateLock, lockId, home),
                homeWallpaperId = homeId,
                lockWallpaperId = lockId,
            )
        }
    } catch (_: RuntimeException) {
        WallpaperTargets.Unknown
    }
}
