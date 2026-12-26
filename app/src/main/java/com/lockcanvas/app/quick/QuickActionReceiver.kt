package com.lockcanvas.app.quick

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles notification buttons (flashlight, ToDo check) without unlocking the device, and restores
 * the notification after boot or an app update.
 */
class QuickActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            QuickNotifications.ACTION_TORCH -> async { TorchController.toggle(app) }
            QuickNotifications.ACTION_TODO_DONE -> {
                if (!QuickNotifications.isEnabled(app) ||
                    com.lockcanvas.app.data.OptionalFeature.QUICK_TODO_ON_LOCKSCREEN !in
                        com.lockcanvas.app.data.FeatureSettings.getInstance(app).enabled.value
                ) return
                val id = intent.getStringExtra(QuickNotifications.EXTRA_TODO_ID) ?: return
                async { TodoRepository.getInstance(app).setDone(id, true) }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> QuickNotifications.sync(app)
        }
    }

    private fun async(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }
}
