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
import com.lockcanvas.app.BuildConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class CaptureState(
    val rows: List<HistoryRow> = emptyList(),
    val revision: Long = 0,
    val arrivals: Long = 0,
    val contents: Long = 0,
    val stale: Boolean = false,
    val counts: HistoryCounts = HistoryCounts(),
    val byApp: Map<String, HistoryCounts> = emptyMap(),
    val nextExpiry: Long? = null,
    val sessionAt: Long? = null,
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
    private val serial = worker.asCoroutineDispatcher()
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
            changing.set(0)
            runCatching {
                database.runInTransaction { dao.consent()?.let { interrupt(it, GapReason.FAILED) } }
            }
            mutable.value = CaptureState(
                failed = true, revision = state.value.revision + 1,
                contents = state.value.contents + 1, arrivals = state.value.arrivals,
            )
        }
    }

    private fun interrupt(c: Consent, reason: GapReason = GapReason.DISCONNECTED) {
        if (!c.running) return
        dao.interrupt()
        val at = c.lastConfirmed ?: requireNotNull(c.startedAt)
        val now = System.currentTimeMillis()
        dao.beginGap(at, if (at > now) GapReason.CLOCK else reason)
        dao.save(c.copy(running = false, sessionAt = null))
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

    private fun reconcile(reason: GapReason = GapReason.DISCONNECTED) {
        val granted = access()
        if (!granted || listener == null) session = null
        if (!granted) observed = emptyMap()
        database.runInTransaction {
            val c = dao.consent()
            if (c != null) {
                if (c.running && (c.lastConfirmed ?: 0) > System.currentTimeMillis()) {
                    session = null
                    epoch.incrementAndGet()
                }
                if (session == null) interrupt(c, when {
                    fault -> GapReason.FAILED
                    !granted -> GapReason.ACCESS
                    else -> reason
                })
            }
            prune(System.currentTimeMillis())
        }
        publish()
    }

    private fun publish(inserted: Boolean = false, stale: Boolean = false) {
        val c = dao.consent() ?: Consent()
        val granted = access()
        val now = System.currentTimeMillis()
        val previous = state.value
        val byApp = dao.counts(now)
        val counts = byApp.values.fold(HistoryCounts(), HistoryCounts::plus)
        val targets = dao.sources().associate { it.packageName to it.textAllowed }
        val recording = c.running && granted && session?.generation == epoch.get()
        val appendOnly = inserted && previous.counts.total + 1 == counts.total &&
            previous.access == granted && previous.recording == recording
        mutable.value = CaptureState(
            // Test fixtures observe the first page without a UI. Shipping builds
            // retain no notification content in this process-wide StateFlow.
            rows = if (BuildConfig.BUILD_TYPE in setOf("uiTest", "debug")) {
                dao.page(now).map { if (recording) it else it.copy(canOpen = false) }
            } else emptyList(),
            revision = previous.revision + 1,
            contents = previous.contents + if (appendOnly) 0 else 1,
            arrivals = previous.arrivals + if (inserted) 1 else 0,
            counts = counts, byApp = byApp, nextExpiry = counts.nextExpiry, stale = stale,
            sessionAt = c.sessionAt.takeIf { recording },
            targets = targets,
            candidates = installed + (if (granted) observed else emptyMap()) +
                targets.keys.filterNot { it in installed }.associateWith { label(it) },
            access = granted, connected = granted && listener != null,
            recording = recording, failed = fault, gaps = dao.gaps(),
            startedAt = c.startedAt, days = c.days,
        )
        LaterMark.update(mutable.value)
        expiry?.cancel(false)
        expiry = listOfNotNull(counts.nextExpiry, counts.nextShortening).minOrNull()?.let {
            worker.schedule({ runTask { reconcile() } }, maxOf(1L, it - now), TimeUnit.MILLISECONDS)
        }
    }

    fun refresh() = worker.execute {
        runTask {
            findApps()
            reconcile()
            if (fault) {
                fault = false
                publish()
            }
            if (state.value.counts.total > 0) schedule()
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

    fun start(targets: Map<String, Boolean>, days: Int, revision: Long = state.value.revision) =
        boundary(targets.toMap(), days, true, expected = revision)

    fun configure(targets: Map<String, Boolean>, days: Int, revision: Long = state.value.revision) =
        boundary(targets.toMap(), days, if (targets.isEmpty()) false else null, expected = revision)

    fun stop() = boundary(run = false)
    fun delete(id: Long, revision: Long = state.value.revision) = boundary(removeId = id, expected = revision)
    fun deleteApp(packageName: String, revision: Long = state.value.revision) =
        boundary(removeApp = packageName, expected = revision)
    fun deleteAll(revision: Long = state.value.revision) = boundary(clear = true, expected = revision)

    private fun boundary(
        selected: Map<String, Boolean>? = null,
        duration: Int? = null,
        run: Boolean? = null,
        clear: Boolean = false,
        removeId: Long? = null,
        removeApp: String? = null,
        expected: Long? = null,
    ) {
        if (expected != null && expected != state.value.revision) {
            worker.execute { runTask { publish(stale = true) } }
            return
        }
        val token = epoch.incrementAndGet()
        changingTargets = selected?.keys ?: state.value.targets.keys
        changing.set(token)
        if (pending.get() > 0) raced.set(token)
        worker.execute {
            runTask {
                val old = session
                val snapshot = state.value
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
                val stale = expected != null && (expected != snapshot.revision ||
                    snapshot.byApp != dao.counts(now))
                if (stale) {
                    // The callback barrier is already up. Keep the old consent and never
                    // apply a changed scope. Any skipped callback forces a visible gap.
                    changing.compareAndSet(token, 0)
                    if (token == epoch.get() && old != null && raced.get() != token && access()) {
                        session = old.copy(generation = token)
                        dao.consent()?.let { dao.save(it.copy(generation = token)) }
                    } else if (old != null) {
                        session = null
                        database.runInTransaction { dao.consent()?.let { interrupt(it) } }
                    }
                    publish(stale = true)
                    return@runTask
                }
                session = null
                val blocked = active.keys.toMutableSet()
                val noText = ConcurrentHashMap.newKeySet<String>().apply { addAll(blocked) }
                database.runInTransaction {
                    prune(now)
                    val consent = dao.consent() ?: previous
                    if (old == null || (!enable && run != false)) interrupt(consent)
                    if (selected != null) {
                        dao.clearSources()
                        dao.addSources(targets.map { Source(it.key, it.value) })
                        dao.configure(days, now)
                    }
                    when {
                        clear -> {
                            dao.clear()
                            dao.clearGaps()
                        }
                        removeId != null -> dao.delete(removeId)
                        removeApp != null -> dao.clear(removeApp)
                    }
                    if (enable) dao.endGap(now)
                    else if (run == false && consent.startedAt != null) {
                        dao.beginGap(now, if (targets.isEmpty()) GapReason.EMPTY else GapReason.MANUAL)
                    }
                    if (!enable) dao.interrupt()
                    else dao.unresolved().forEach { row ->
                        val current = active[row.matchId]
                        when {
                            current == null -> dao.update(row.copy(active = false, unknown = false, canOpen = false))
                            row.active && old != null &&
                                current.postTime == row.updatedAt && !current.protectedContent() -> {
                                blocked.remove(row.matchId)
                                if (row.textAllowed) noText.remove(row.matchId)
                            }
                            row.active -> dao.update(row.copy(active = false, unknown = true, canOpen = false))
                        }
                    }
                    dao.save(consent.copy(
                        days = days, running = enable, generation = token,
                        startedAt = if (clear) now.takeIf { enable } else consent.startedAt ?: now.takeIf { enable },
                        sessionAt = when {
                            !enable -> null
                            clear || old == null -> now
                            else -> consent.sessionAt ?: now
                        },
                        lastConfirmed = if (enable) now else null,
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

    fun hold(id: Long, expected: HistoryRow? = null) =
        changeRow(id, expected) { row, now -> row.holdAt(now) }
    fun release(id: Long, confirmDelete: Boolean = false, expected: HistoryRow? = null) =
        changeRow(id, expected) { row, now -> row.releaseAt(now, confirmDelete) }

    private fun changeRow(id: Long, expected: HistoryRow?, transform: (HistoryRow, Long) -> HistoryRow?) = worker.execute {
        runTask {
            database.runInTransaction {
                val now = System.currentTimeMillis()
                prune(now)
                lookup(id)?.takeIf { expected == null || it == expected }?.let { row ->
                    val next = transform(row, now)
                    if (next == null) {
                        if (row.active) session?.let {
                            it.blocked.add(row.matchId)
                            it.noText.add(row.matchId)
                        }
                        dao.delete(id)
                    } else if (next != row) dao.update(next)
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
            suspendCapture(current, GapReason.OVERLOAD)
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
                        dao.addGap(HistoryGap(fromAt = current.after, untilAt = System.currentTimeMillis(), reason = GapReason.CLOCK))
                        publish()
                        return@runTask
                    }
                    var inserted = false
                    database.runInTransaction {
                        val now = System.currentTimeMillis()
                        prune(now)
                        val c = requireNotNull(dao.consent())
                        check(c.running && c.generation == current.generation)
                        if ((c.lastConfirmed ?: 0) > now) {
                            session = null
                            epoch.incrementAndGet()
                            interrupt(c, GapReason.CLOCK)
                            return@runInTransaction
                        }
                        val old = dao.active(event.key)
                        if (event.secret) {
                            current.blocked.add(event.key)
                            if (old != null) dao.update(old.copy(active = false, unknown = true, canOpen = false))
                        }
                        if (event.reason != null) current.blocked.remove(event.key)
                        if (event.key !in current.blocked) {
                            val row = event.apply(old, old?.label ?: label(event.pkg), now, c.days)
                            if (row != null) {
                                if (old == null) {
                                    dao.add(row)
                                    inserted = true
                                } else dao.update(row)
                            }
                        }
                        check(access() && current.generation == epoch.get() && session === current)
                        dao.save(c.copy(lastConfirmed = now))
                    }
                    publish(inserted = inserted)
                }
            } finally { pending.decrementAndGet() }
        }
    }

    private fun suspendCapture(current: Session, reason: GapReason = GapReason.DISCONNECTED) {
        if (epoch.compareAndSet(current.generation, current.generation + 1)) {
            session = null
            worker.execute { runTask { reconcile(reason) } }
        }
    }

    private fun unlocked(): Boolean {
        val keyguard = app.getSystemService(KeyguardManager::class.java) ?: return false
        return !keyguard.isDeviceLocked && !keyguard.isKeyguardLocked
    }

    private fun checked(row: HistoryRow, snapshot: CaptureState): HistoryRow? {
        val allowed = snapshot.targets[row.packageName] ?: return null
        if (row.expiresAt <= System.currentTimeMillis() || (row.textAllowed && !allowed)) return null
        return if (snapshot.recording) row else row.copy(canOpen = false)
    }

    // Yield the writer after each bounded scan so notification callbacks never wait
    // for a whole search. A changed publication invalidates the entire partial result.
    suspend fun page(
        revision: Long, after: HistoryRow? = null, query: String = "", matches: (HistoryRow) -> Boolean,
    ): List<HistoryRow>? {
        val snapshot = state.value
        if (revision != snapshot.revision || snapshot.failed || !unlocked()) return null
        val result = ArrayList<HistoryRow>(50)
        var cursor = after
        while (result.size < 50) {
            val batch = withContext(serial) {
                if (state.value.revision != revision) return@withContext null
                var rows: List<HistoryRow>? = null
                runTask { rows = dao.page(System.currentTimeMillis(), cursor, 128, query) }
                rows
            } ?: return null
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                for (entry in batch) {
                    val row = checked(entry, snapshot) ?: continue
                    if (matches(row)) result.add(row)
                    if (result.size == 50) break
                }
            }
            if (batch.size < 128) break
            cursor = batch.last()
        }
        return result.takeIf { revision == state.value.revision && unlocked() &&
            result.none { it.expiresAt <= System.currentTimeMillis() } }
    }

    private fun lookup(id: Long): HistoryRow? {
        val snapshot = state.value
        if (snapshot.failed || !unlocked() || changing.get() != 0L) return null
        return dao.row(id)?.let { checked(it, snapshot) }
    }

    suspend fun detail(id: Long): HistoryRow? = withContext(serial) {
        var row: HistoryRow? = null
        runTask { row = lookup(id) }
        row
    }

    private fun live(id: Long, expected: HistoryRow?): StatusBarNotification? {
        val current = session ?: return null
        if (current.generation != epoch.get() || pending.get() > 0 || !access()) return null
        val row = lookup(id)?.takeIf { it.active && (expected == null || it == expected) } ?: return null
        val service = listener ?: return null
        val rankings = service.currentRanking
        return service.activeNotifications?.singleOrNull {
            it.personal(app.packageName) && !it.protectedContent(rankings) && it.packageName == row.packageName &&
                it.postTime == row.updatedAt && fingerprint(current.salt, it.key) == row.matchId
        }?.takeIf { epoch.get() == current.generation && session === current && pending.get() == 0 &&
            unlocked() && access() && row.expiresAt > System.currentTimeMillis() }
    }

    suspend fun channel(id: Long, expected: HistoryRow? = null): String? = withContext(serial) {
        runCatching { live(id, expected)?.notification?.channelId }.getOrNull()
    }

    suspend fun open(id: Long, activity: Activity, expected: HistoryRow? = null): Boolean {
        if (!activity.hasWindowFocus() || activity.isFinishing) return false
        val generation = epoch.get()
        val revision = state.value.revision
        val action = withContext(serial) {
            runCatching { live(id, expected)?.action() }.getOrNull()
        } ?: return false
        if (!activity.hasWindowFocus() || activity.isFinishing || !unlocked() || !access() ||
            pending.get() != 0 || epoch.get() != generation || state.value.revision != revision) return false
        return runCatching { action.send(); true }.getOrDefault(false)
    }
}
