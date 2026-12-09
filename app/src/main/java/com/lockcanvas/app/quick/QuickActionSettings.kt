package com.lockcanvas.app.quick

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Non-secret quick-action preferences. The payment app is chosen by the user, never hard-coded. */
object QuickActionSettings {
    private const val PREFS = "quick_actions"
    private const val KEY_PAYMENT_PACKAGE = "payment_package"

    fun paymentPackage(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PAYMENT_PACKAGE, null)
            ?.takeIf { it.isNotBlank() }

    fun setPaymentPackage(context: Context, packageName: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .apply { if (packageName.isNullOrBlank()) remove(KEY_PAYMENT_PACKAGE) else putString(KEY_PAYMENT_PACKAGE, packageName) }
            .apply()
    }
}

object QuickApps {
    /** Launchable apps other than this one, sorted by label. Needs the MAIN/LAUNCHER <queries> entry. */
    fun launchableApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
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
}
