package com.lockcanvas.app.notifications

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class CaptureState(
    val rows: List<HistoryRow> = emptyList(),
    val allRows: List<HistoryRow> = rows,
    val targets: Map<String, Boolean> = emptyMap(),
    val candidates: Map<String, String> = emptyMap(),
    val access: Boolean = false,
    val connected: Boolean = false,
    val recording: Boolean = false,
    val failed: Boolean = false,
    val gaps: List<HistoryGap> = emptyList(),
    val startedAt: Long? = null,
    val days: Int = 7,
) {
    val gap get() = gaps.isNotEmpty()
}

private data class Session(
    val generation: Long,
    val targets: Map<String, Boolean>,
    val salt: String,
    val after: Long,
    val blocked: MutableSet<String>,
    // Accessed by listener callbacks before extracting fields. Unlike blocked,
    // this also includes existing metadata-only rows when text is first enabled.
    val noText: MutableSet<String>,
)

/** Single writer. Permission changes invalidate callbacks synchronously, even
 * while the DB thread is busy. Only immutable, bounded fields enter its queue. */
class CaptureStore private constructor(private val app: android.app.Application) {
    companion object {
        @Volatile private var instance: CaptureStore? = null
        fun get(context: Context): CaptureStore = instance ?: synchronized(this) {
            instance ?: CaptureStore(context.applicationContext as android.app.Application).also { instance = it }
        }
    }

    private val database by lazy {
        HistoryDatabase(app)
    }
    private val dao get() = database.history()
    private val worker = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val pending = AtomicInteger()
    private val epoch = AtomicLong()
    private val changing = AtomicLong()
    private val raced = AtomicLong()
    @Volatile private var changingTargets: Set<String> = emptySet()
    private val mutable = MutableStateFlow(CaptureState())
    val state: StateFlow<CaptureState> = mutable
    @Volatile private var listener: CaptureService? = null
    @Volatile private var session: Session? = null
    private var observed = emptyMap<String, String>()
    private var installed = emptyMap<String, String>()
    private var expiry: java.util.concurrent.ScheduledFuture<*>? = null
    private var fault = false

    private fun access() = runCatching {
        val users = requireNotNull(app.getSystemService(UserManager::class.java))
        val component = ComponentName(app, CaptureService::class.java)
        // Earlier versions cannot identify a managed profile with this API.
        val personal = if (Build.VERSION.SDK_INT >= 30) !users.isManagedProfile else users.isSystemUser
        users.isUserUnlocked && personal && if (Build.VERSION.SDK_INT >= 27) {
            requireNotNull(app.getSystemService(NotificationManager::class.java))
                .isNotificationListenerAccessGranted(component)
        } else {
            Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners")
                ?.split(':')?.any { ComponentName.unflattenFromString(it) == component } == true
        }
    }.getOrDefault(false)

    private fun label(pkg: String) = runCatching {
        val pm = app.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).take(128).toString()
    }.getOrDefault(pkg)

    private fun findApps() {
        installed = app.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
        ).map { it.activityInfo.packageName }.distinct().filter { permitted(it, app.packageName) }
            .associateWith { label(it) }
    }

    private fun schedule() {
        val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
        val id = 0x4c4348
        if (scheduler.getPendingJob(id) == null) {
            val job = JobInfo.Builder(id, ComponentName(app, ExpiryService::class.java))
                .setPeriodic(12 * 60 * 60 * 1000L)
                .setPersisted(true).build()
            check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
        }
    }

    private fun runTask(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // Leave an unclosed interval durable even if writing the gap itself fails.
            session = null
            epoch.incrementAndGet()
            fault = true
            LaterMark.update(CaptureState())
            val now = System.currentTimeMillis()
            mutable.value = state.value.copy(
                failed = true, recording = false,
                allRows = state.value.allRows.filter { it.expiresAt > now },
                rows = state.value.rows.filter { it.expiresAt > now }.map { it.copy(canOpen = false) },
            )
        }
    }

    private fun interrupt(c: Consent): Consent {
        if (!c.running) return c
        dao.interrupt()
        dao.addGap(HistoryGap(fromAt = c.lastConfirmed ?: requireNotNull(c.startedAt)))
        return c.copy(running = false).also { dao.save(it) }
    }

    private fun prune(now: Long) {
        session?.let {
            val keys = dao.expiringActive(now, now - 30 * DAY)
            it.blocked.addAll(keys)
            it.noText.addAll(keys)
        }
        dao.expire(now, now - 30 * DAY)
        dao.expireGaps(now - 30 * DAY)
    }

    private fun reconcile() {
        val granted = access()
        if (!granted || listener == null) session = null
        if (!granted) observed = emptyMap()
        database.runInTransaction {
            val c = dao.consent()
            if (c != null && session == null) interrupt(c)
            prune(System.currentTimeMillis())
        }
        publish()
    }

    private fun publish() {
        val c = dao.consent() ?: Consent()
        val granted = access()
        val now = System.currentTimeMillis()
        val all = dao.rows().filter { it.expiresAt > now }
        val groups = all.filterNot { it.summary }.mapNotNull { it.groupId }.toSet()
        val targets = dao.sources().associate { it.packageName to it.textAllowed }
        val recording = c.running && granted && session?.generation == epoch.get()
        mutable.value = CaptureState(
            allRows = all,
            rows = all.filterNot { it.summary && !it.held && it.groupId in groups }
                .map { if (recording) it else it.copy(canOpen = false) },
            targets = targets,
            candidates = installed + (if (granted) observed else emptyMap()) +
                targets.keys.filterNot { it in installed }.associateWith { label(it) },
            access = granted, connected = granted && listener != null,
            recording = recording, failed = fault, gaps = dao.gaps(),
            startedAt = c.startedAt, days = c.days,
        )
        LaterMark.update(mutable.value)
        expiry?.cancel(false)
        expiry = all.minOfOrNull { it.expiresAt }?.let {
            worker.schedule({ runTask { reconcile() } }, maxOf(1L, it - now), TimeUnit.MILLISECONDS)
        }
    }

    fun refresh() = worker.execute {
        runTask {
            findApps()
            fault = false
            reconcile()
            if (state.value.rows.isNotEmpty()) schedule()
        }
    }

    internal fun cleanup(done: (Boolean) -> Unit) = worker.execute {
        runTask { reconcile() }
        done(fault)
    }

    internal fun connected(service: CaptureService) {
        listener = service
        epoch.incrementAndGet()
        session = null
        worker.execute {
            runTask {
                if (access()) {
                    observed = service.activeNotifications.orEmpty()
                        .filter { it.personal(app.packageName) && !it.protectedContent() }
                        .map { it.packageName }.distinct().associateWith { label(it) }
                }
                reconcile()
            }
        }
    }

    internal fun disconnected(service: CaptureService) {
        if (listener !== service) return
        listener = null
        epoch.incrementAndGet()
        session = null
        worker.execute { runTask { reconcile() } }
    }

    fun start(targets: Map<String, Boolean>, days: Int) =
        boundary(targets.toMap(), days, true)

    fun configure(targets: Map<String, Boolean>, days: Int) =
        boundary(targets.toMap(), days, if (targets.isEmpty()) false else null)

    fun stop() = boundary(run = false)
    fun delete(id: Long) = boundary(remove = { it.id == id })
    fun deleteApp(packageName: String) = boundary(remove = { it.packageName == packageName })
    fun deleteAll() = boundary(clear = true, remove = { true })

    private fun boundary(
        selected: Map<String, Boolean>? = null,
        duration: Int? = null,
        run: Boolean? = null,
        clear: Boolean = false,
        remove: (HistoryRow) -> Boolean = { false },
    ) {
        val token = epoch.incrementAndGet()
        changingTargets = selected?.keys ?: state.value.targets.keys
        changing.set(token)
        if (pending.get() > 0) raced.set(token)
        worker.execute {
            runTask {
                val old = session
                session = null
                val previous = dao.consent() ?: Consent()
                val targets = selected ?: dao.sources().associate { it.packageName to it.textAllowed }
                val days = duration ?: previous.days
                require(days == 1 || days == 7)
                require(targets.keys.all { permitted(it, app.packageName) })
                val service = listener
                val enable = (run ?: (old != null)) && token == epoch.get() &&
                    service != null && access() && targets.isNotEmpty()
                if (run == true) check(enable)
                val active = if (enable) {
                    schedule()
                    requireNotNull(service?.activeNotifications)
                        .filter { it.personal(app.packageName) && it.packageName in targets }
                        .associateBy { fingerprint(previous.salt, it.key) }
                } else emptyMap()
                val now = System.currentTimeMillis()
                val blocked = active.keys.toMutableSet()
                val noText = ConcurrentHashMap.newKeySet<String>().apply { addAll(blocked) }
                database.runInTransaction {
                    prune(now)
                    if (old == null || (!enable && run != false)) interrupt(previous)
                    if (selected != null) {
                        dao.clearSources()
                        dao.addSources(targets.map { Source(it.key, it.value) })
                    }
                    if (clear) dao.clearGaps()
                    if (enable) dao.endGap(now)
                    dao.rows().forEach { row ->
                        val next = row.configure(targets, days, now)
                        val current = active[row.matchId]
                        when {
                            remove(row) || next == null -> dao.delete(row.id)
                            enable && (row.active || row.unknown) && current == null ->
                                dao.update(next.copy(active = false, unknown = false, canOpen = false))
                            row.active && enable && old != null && current != null &&
                                current.postTime == row.updatedAt && !current.protectedContent() -> {
                                blocked.remove(row.matchId)
                                if (next.textAllowed) noText.remove(row.matchId)
                                dao.update(next)
                            }
                            row.active -> dao.update(next.copy(active = false, unknown = true, canOpen = false))
                            next != row -> dao.update(next)
                        }
                    }
                    dao.save(previous.copy(
                        days = days, running = enable, generation = token,
                        startedAt = if (enable) previous.startedAt ?: now else previous.startedAt,
                        lastConfirmed = if (enable) now else previous.lastConfirmed,
                    ))
                    if (enable) check(access() && service === listener)
                }
                if (enable && token == epoch.get()) {
                    session = Session(token, targets, previous.salt, now, blocked, noText)
                }
                fault = false
                changing.compareAndSet(token, 0)
                if (enable && raced.get() == token) {
                    // A skipped removal can make an update indistinguishable from
                    // a new posting using the same key. Require a fresh snapshot.
                    session = null
                    database.runInTransaction { interrupt(requireNotNull(dao.consent())) }
                }
                publish()
            }
            changing.compareAndSet(token, 0)
        }
    }

    fun hold(id: Long) = changeRow(id) { row, now -> row.holdAt(now) }
    fun release(id: Long, confirmDelete: Boolean = false) =
        changeRow(id) { row, now -> row.releaseAt(now, confirmDelete) }

    private fun changeRow(id: Long, transform: (HistoryRow, Long) -> HistoryRow?) = worker.execute {
        runTask {
            database.runInTransaction {
                val now = System.currentTimeMillis()
                prune(now)
                dao.row(id)?.let { row ->
                    val next = transform(row, now)
                    if (next == null) {
                        if (row.active) session?.let {
                            it.blocked.add(row.matchId)
                            it.noText.add(row.matchId)
                        }
                        dao.delete(id)
                    } else dao.update(next)
                }
            }
            publish()
        }
    }

    internal fun receive(
        service: CaptureService, sbn: StatusBarNotification, reason: Int?, rankings: RankingMap? = null,
    ) {
        if (service !== listener || !sbn.personal(app.packageName)) return
        val boundary = changing.get()
        if (boundary != 0L) {
            if (sbn.packageName in changingTargets) raced.set(boundary)
            return
        }
        val current = session
        if (current == null || sbn.packageName !in current.targets) {
            val pkg = sbn.packageName
            if (reason != null || pkg in state.value.candidates || sbn.protectedContent(rankings)) return
            if (pending.incrementAndGet() <= 128) {
                worker.execute {
                    try {
                        runTask {
                            if (listener === service && access() && pkg !in observed) {
                                observed = observed + (pkg to label(pkg))
                                publish()
                            }
                        }
                    } finally { pending.decrementAndGet() }
                }
            } else {
                pending.decrementAndGet()
            }
            return
        }
        if (current.generation != epoch.get()) return
        if (!access()) {
            suspendCapture(current)
            return
        }
        if (pending.incrementAndGet() > 128) {
            pending.decrementAndGet()
            suspendCapture(current)
            return
        }
        val event = try {
            val key = fingerprint(current.salt, sbn.key)
            when {
                reason != null -> {
                    current.noText.remove(key)
                    Change(key, sbn.packageName, sbn.postTime, reason)
                }
                sbn.protectedContent(rankings) -> {
                    current.noText.add(key)
                    Change(key, sbn.packageName, sbn.postTime, secret = true)
                }
                else -> sbn.change(key, current.salt,
                    current.targets[sbn.packageName] == true && key !in current.noText && sbn.postTime > current.after)
            }
        } catch (_: RuntimeException) {
            pending.decrementAndGet()
            suspendCapture(current)
            return
        }
        worker.execute {
            try {
                runTask {
                    if (session !== current || current.generation != epoch.get()) return@runTask
                    if (!access()) {
                        suspendCapture(current)
                        return@runTask
                    }
                    if (event.reason == null && event.key in current.blocked) return@runTask
                    if (event.reason == null && event.at <= current.after) {
                        current.blocked.add(event.key)
                        dao.addGap(HistoryGap(fromAt = event.at, untilAt = System.currentTimeMillis()))
                        publish()
                        return@runTask
                    }
                    database.runInTransaction {
                        val now = System.currentTimeMillis()
                        prune(now)
                        val c = requireNotNull(dao.consent())
                        check(c.running && c.generation == current.generation)
                        val old = dao.active(event.key)
                        if (event.secret) {
                            current.blocked.add(event.key)
                            if (old != null) dao.update(old.copy(active = false, unknown = true, canOpen = false))
                        }
                        if (event.reason != null) current.blocked.remove(event.key)
                        if (event.key !in current.blocked) {
                            val row = event.apply(old, old?.label ?: label(event.pkg), now, c.days)
                            if (row != null) {
                                if (old == null) dao.add(row) else dao.update(row)
                            }
                        }
                        check(access() && current.generation == epoch.get() && session === current)
                        dao.save(c.copy(lastConfirmed = now))
                    }
                    publish()
                }
            } finally { pending.decrementAndGet() }
        }
    }

    private fun suspendCapture(current: Session) {
        if (epoch.compareAndSet(current.generation, current.generation + 1)) {
            session = null
            worker.execute { runTask { reconcile() } }
        }
    }

    private fun live(id: Long): StatusBarNotification? {
        val current = session ?: return null
        if (current.generation != epoch.get() || pending.get() > 0 || !access()) return null
        val keyguard = requireNotNull(app.getSystemService(KeyguardManager::class.java))
        if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked) return null
        val row = state.value.rows.singleOrNull { it.id == id && it.active } ?: return null
        if (row.expiresAt <= System.currentTimeMillis()) return null
        val service = listener ?: return null
        val rankings = service.currentRanking
        return service.activeNotifications?.singleOrNull {
            it.personal(app.packageName) && !it.protectedContent(rankings) && it.packageName == row.packageName &&
                it.postTime == row.updatedAt && fingerprint(current.salt, it.key) == row.matchId
        }?.takeIf { epoch.get() == current.generation }
    }

    fun channel(id: Long): String? = runCatching { live(id)?.notification?.channelId }.getOrNull()

    fun open(id: Long, activity: Activity): Boolean = runCatching {
        if (!activity.hasWindowFocus() || activity.isFinishing) return false
        val action = live(id)?.action() ?: return false
        action.send()
        true
    }.getOrDefault(false)
}
