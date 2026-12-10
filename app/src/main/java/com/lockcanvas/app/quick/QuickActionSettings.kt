package com.lockcanvas.app.quick

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore

/** Non-secret quick-action preferences. The payment and camera apps are chosen by the user, never hard-coded. */
object QuickActionSettings {
    private const val PREFS = "quick_actions"
    private const val KEY_PAYMENT_PACKAGE = "payment_package"
    private const val KEY_CAMERA_PACKAGE = "camera_package"

    fun paymentPackage(context: Context): String? = read(context, KEY_PAYMENT_PACKAGE)

    fun setPaymentPackage(context: Context, packageName: String?) = write(context, KEY_PAYMENT_PACKAGE, packageName)

    fun cameraPackage(context: Context): String? = read(context, KEY_CAMERA_PACKAGE)

    fun setCameraPackage(context: Context, packageName: String?) = write(context, KEY_CAMERA_PACKAGE, packageName)

    private fun read(context: Context, key: String): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null)
            ?.takeIf { it.isNotBlank() }

    private fun write(context: Context, key: String, packageName: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .apply { if (packageName.isNullOrBlank()) remove(key) else putString(key, packageName) }
            .apply()
    }
}

object QuickApps {
    /** Launchable apps other than this one, sorted by label. Needs the MAIN/LAUNCHER <queries> entry. */
    fun launchableApps(context: Context): List<AppEntry> =
        appsFor(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))

    /** Apps that open a still-image camera. Needs the STILL_IMAGE_CAMERA <queries> entry. */
    fun cameraApps(context: Context): List<AppEntry> =
        appsFor(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

    private fun appsFor(context: Context, intent: Intent): List<AppEntry> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val infos = pm.queryIntentActivities(intent, 0)
        return infos
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun labelOf(context: Context, packageName: String): String? = try {
        val pm = context.packageManager
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Launch intent for the configured payment app, or null when unset or uninstalled. */
    fun paymentIntent(context: Context): Intent? {
        val pkg = QuickActionSettings.paymentPackage(context) ?: return null
        return context.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Opens the camera app itself (a capture request would discard the photo). Uses the camera
     * app chosen in settings; when unset or uninstalled, the OS picks the default camera or shows
     * its chooser when several apps can handle it.
     */
    fun cameraIntent(context: Context): Intent {
        val generic = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pkg = QuickActionSettings.cameraPackage(context) ?: return generic
        val chosen = Intent(generic).setPackage(pkg)
        @Suppress("DEPRECATION")
        val resolvable = context.packageManager.queryIntentActivities(chosen, 0).isNotEmpty()
        return if (resolvable) chosen else generic
    }
}
