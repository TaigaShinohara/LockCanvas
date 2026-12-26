package com.lockcanvas.app.ui.guide

import android.content.Context
import com.lockcanvas.app.BuildConfig
import java.io.File

internal val historyEnabled = BuildConfig.BUILD_TYPE in setOf("debug", "uiTest", "device")

internal enum class StartPage(val label: String) {
    Guide("整える"), History("通知"), Wallpaper("壁紙");

    companion object {
        val available get() = entries.filter { it != History || historyEnabled }

        fun load(context: Context): StartPage {
            val prefs = context.getSharedPreferences("navigation", Context.MODE_PRIVATE)
            val saved = prefs.getString("start", null)
            if (saved != null) return available.firstOrNull { it.name == saved } ?: Wallpaper
            val existing = File(context.filesDir, "datastore/lock_canvas_designs.preferences_pb").exists()
            val fresh = runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                info.firstInstallTime == info.lastUpdateTime
            }.getOrDefault(false)
            return initial(existing, fresh).also { it.save(context) }
        }

        internal fun initial(existing: Boolean, fresh: Boolean) =
            if (!existing && fresh) Guide else Wallpaper
    }

    fun save(context: Context) {
        context.getSharedPreferences("navigation", Context.MODE_PRIVATE).edit().putString("start", name).apply()
    }
}
