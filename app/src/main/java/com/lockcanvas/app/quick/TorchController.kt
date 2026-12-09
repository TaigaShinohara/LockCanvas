package com.lockcanvas.app.quick

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Flashlight control shared by the notification button and the quick-settings tile.
 * The state always comes from the OS torch callback, so it stays correct when another
 * app (or the system tile) changes the light. Needs no camera permission and no unlock.
 */
object TorchController {
    @Volatile var isOn: Boolean = false
        private set

    @Volatile private var cameraId: String? = null
    private var callback: CameraManager.TorchCallback? = null
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val firstState = CompletableDeferred<Unit>()

    fun hasFlash(context: Context): Boolean = findFlashCamera(context) != null

    fun addListener(listener: () -> Unit) { listeners.add(listener) }

    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    @Synchronized
    fun ensureRegistered(context: Context) {
        if (callback != null) return
        val app = context.applicationContext
        val manager = app.getSystemService(CameraManager::class.java) ?: return
        val id = findFlashCamera(app) ?: return
        cameraId = id
        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(changedId: String, enabled: Boolean) {
                if (changedId != id) return
                isOn = enabled
                firstState.complete(Unit)
                listeners.forEach { it() }
            }

            override fun onTorchModeUnavailable(changedId: String) {
                if (changedId != id) return
                isOn = false
                firstState.complete(Unit)
                listeners.forEach { it() }
            }
        }
        manager.registerTorchCallback(cb, Handler(Looper.getMainLooper()))
        callback = cb
    }

    /** Flips the light. Returns false when there is no flash or the camera owns it right now. */
    suspend fun toggle(context: Context): Boolean {
        val app = context.applicationContext
        ensureRegistered(app)
        val id = cameraId ?: return false
        // A fresh process learns the real state from the first callback; wait briefly for it.
        withTimeoutOrNull(500) { firstState.await() }
        val manager = app.getSystemService(CameraManager::class.java) ?: return false
        return try {
            manager.setTorchMode(id, !isOn)
            true
        } catch (_: CameraAccessException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun findFlashCamera(context: Context): String? = try {
        val manager = context.getSystemService(CameraManager::class.java)
        manager?.cameraIdList?.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (_: CameraAccessException) {
        null
    }
}
