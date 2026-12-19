package com.lockcanvas.app.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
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
    }

    fun isHomeActive(context: Context): Boolean = try {
        WallpaperManager.getInstance(context).wallpaperInfo?.component ==
            ComponentName(context, LockCanvasWallpaperService::class.java)
    } catch (_: SecurityException) {
        false
    }

    fun isLockCanvasActive(context: Context): Boolean = try {
        val manager = WallpaperManager.getInstance(context)
        val target = ComponentName(context, LockCanvasWallpaperService::class.java)
        val lockId = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            isLockSlotActive(
                lockIsOurs = manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component == target,
                lockWallpaperId = lockId,
                homeIsOurs = lockId < 0 &&
                    manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)?.component == target,
            )
        } else {
            // On older Android the system binds the actual wallpaper separately
            // from its preview. This avoids requesting broad package visibility.
            isLockSlotActive(
                lockIsOurs = false,
                lockWallpaperId = lockId,
                homeIsOurs = lockId < 0 && (_legacyEngines.value > 0 || manager.wallpaperInfo?.component == target),
            )
        }
    } catch (_: SecurityException) {
        false
    }
}
