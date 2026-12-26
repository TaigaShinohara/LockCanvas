package com.lockcanvas.app.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.lockcanvas.app.BuildConfig
import java.security.MessageDigest

class CaptureService : NotificationListenerService() {
    private val store by lazy { CaptureStore.get(this) }

    override fun onListenerConnected() = store.connected(this)
    override fun onListenerDisconnected() = store.disconnected(this)

    override fun onDestroy() {
        store.disconnected(this)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = store.receive(this, sbn, null)

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) =
        store.receive(this, sbn, null, rankingMap)

    // The short callbacks still establish disappearance, never who dismissed it.
    override fun onNotificationRemoved(sbn: StatusBarNotification) = store.receive(this, sbn, 0)

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) =
        store.receive(this, sbn, 0)

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) =
        store.receive(this, sbn, reason)
}

class ExpiryService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        CaptureStore.get(this).cleanup { jobFinished(params, it) }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

internal fun permitted(pkg: String, self: String, variant: String = BuildConfig.BUILD_TYPE) =
    pkg != self && (variant == "debug" || variant == "device" || (variant == "uiTest" && pkg in setOf(
        "com.lockcanvas.fixture", "com.lockcanvas.fixture.chat", "com.lockcanvas.fixture.shop",
    )))

internal fun StatusBarNotification.personal(self: String) =
    user == Process.myUserHandle() && permitted(packageName, self)

internal fun StatusBarNotification.protectedContent(
    rankings: NotificationListenerService.RankingMap? = null,
): Boolean {
    if (notification.visibility == Notification.VISIBILITY_SECRET) return true
    if (rankings == null) return false
    val ranking = NotificationListenerService.Ranking()
    if (!rankings.getRanking(key, ranking)) return true
    return ranking.channel?.lockscreenVisibility == Notification.VISIBILITY_SECRET ||
        (Build.VERSION.SDK_INT >= 31 &&
            ranking.lockscreenVisibilityOverride == Notification.VISIBILITY_SECRET)
}

internal fun StatusBarNotification.action(): PendingIntent? = notification.contentIntent?.takeIf {
    it.creatorPackage == packageName && it.creatorUserHandle == user &&
        (Build.VERSION.SDK_INT < 31 || it.isActivity)
}

// Only salted identifiers cross the storage boundary. Notification keys and group
// names may themselves include a sender or conversation name.
internal fun fingerprint(salt: String, value: String): String =
    java.util.Base64.getEncoder().encodeToString(
        MessageDigest.getInstance("SHA-256").digest("$salt\u0000$value".toByteArray())
    )

internal fun clipped(value: CharSequence?, limit: Int): String? {
    if (value == null) return null
    var end = minOf(value.length, limit)
    if (end > 0 && value[end - 1].isHighSurrogate()) end--
    return value.subSequence(0, end).toString()
}

internal data class Change(
    val key: String,
    val pkg: String,
    val at: Long,
    val reason: Int? = null,
    val secret: Boolean = false,
    val summary: Boolean = false,
    val group: String? = null,
    val textAllowed: Boolean = false,
    val title: String? = null,
    val body: String? = null,
    val truncated: Boolean = false,
    val canOpen: Boolean = false,
) {
    fun apply(previous: HistoryRow?, label: String, now: Long, days: Int): HistoryRow? {
        // A late callback for a previous incarnation of a reused key must not
        // end the newer posting or replace its text with an older snapshot.
        if (previous != null && at < previous.updatedAt) return previous
        if (reason != null) return previous?.copy(active = false, reason = reason, canOpen = false)
        val allowed = textAllowed && previous?.textAllowed != false
        return (previous ?: HistoryRow(
            packageName = pkg, label = label, postedAt = at, updatedAt = at,
            createdAt = now, normalExpiry = now + days * DAY, matchId = key,
        )).copy(
            updatedAt = at, summary = summary, groupId = group,
            textAllowed = allowed, title = title.takeIf { allowed }, body = body.takeIf { allowed },
            truncated = allowed && truncated, canOpen = canOpen,
        )
    }
}

internal fun StatusBarNotification.change(key: String, salt: String, text: Boolean): Change {
    val extras = if (text) notification.extras else null
    val title = extras?.getCharSequence(Notification.EXTRA_TITLE)
    val body = extras?.getCharSequence(Notification.EXTRA_TEXT)
    return Change(
        key, packageName, postTime,
        summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        group = if (isGroup) fingerprint(salt, groupKey) else null,
        textAllowed = text, title = clipped(title, 256), body = clipped(body, 2048),
        truncated = (title?.length ?: 0) > 256 || (body?.length ?: 0) > 2048,
        canOpen = action() != null,
    )
}
