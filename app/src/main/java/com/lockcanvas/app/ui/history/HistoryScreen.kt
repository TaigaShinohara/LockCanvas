package com.lockcanvas.app.ui.history

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lockcanvas.app.notifications.*
import kotlinx.coroutines.delay

private class HistorySession(
    val fromSettings: Boolean, openLater: Boolean = false, val fromTrends: Boolean = false,
) {
    var settings by mutableStateOf(fromSettings)
    var trends by mutableStateOf(fromTrends)
    val trendState = TrendState()
    var clockRevision by mutableIntStateOf(0)
    var agreed by mutableStateOf(false)
    var selected by mutableStateOf<Long?>(null)
    var filter by mutableStateOf(HistoryFilter(later = openLater))
    val scroll = LazyListState()
}

@Composable
fun HistoryScreen(
    onBack: () -> Unit, openSettings: Boolean = false, openLater: Boolean = false, openTrends: Boolean = false,
) {
    val activity = checkNotNull(LocalActivity.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val store = remember(activity) { CaptureStore.get(activity) }
    var session by remember(openSettings, openLater, openTrends) {
        mutableStateOf(HistorySession(openSettings, openLater, openTrends))
    }
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(activity, lifecycle, openSettings, openLater, openTrends) {
        val window = activity.window
        val secured = window.attributes.flags and FLAG_SECURE != 0
        window.addFlags(FLAG_SECURE)
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        val power = activity.getSystemService(PowerManager::class.java)
        fun checkVisibility() {
            val locked = power?.isInteractive != true ||
                keyguard?.isKeyguardLocked != false || keyguard.isDeviceLocked
            visible = !locked && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (locked) session = HistorySession(false, fromTrends = openTrends)
            if (visible) store.refresh()
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    visible = false
                    session = HistorySession(false, fromTrends = openTrends)
                } else {
                    if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                        session.clockRevision++
                        if (session.filter.trend != null && intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                            session.selected = null
                            session.filter = HistoryFilter()
                            session.trends = true
                        }
                    }
                    checkVisibility()
                }
            }
        }
        ContextCompat.registerReceiver(activity, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        val observer = LifecycleEventObserver { _, _ -> checkVisibility() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            activity.unregisterReceiver(receiver)
            if (!secured) window.clearFlags(FLAG_SECURE)
        }
    }
    // Search fields and scroll state must never enter savedInstanceState.
    if (visible) CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        key(session) { HistoryContent(store, session, onBack) }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onBack) { Text("履歴を閉じる") }
        }
    }
}

@Composable
private fun HistoryContent(store: CaptureStore, session: HistorySession, onBack: () -> Unit) {
    val state by store.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.revision, session.clockRevision) {
        while (true) {
            now = System.currentTimeMillis()
            val midnight = now.date().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val expiry = minOf(midnight, state.nextExpiry?.takeIf { it > now } ?: Long.MAX_VALUE)
            delay((expiry - now).coerceIn(1L, 30_000L))
        }
    }
    LaunchedEffect(state.counts.total) {
        if (state.counts.total == 0 && state.revision != 0L) {
            session.trendState.selected = null
            session.filter = HistoryFilter()
            session.scroll.requestScrollToItem(0)
        }
    }
    val id = session.selected
    val todo = remember(id) { ManualTodoState() }
    if (id != null && todo.editing) ManualTodoDialog(todo)
    val channelChoice = remember(id) { ChannelChoice() }
    var selectedRow by remember(id, state.contents) { mutableStateOf<HistoryRow?>(null) }
    LaunchedEffect(id, state.contents) {
        if (id != null) {
            selectedRow = store.detail(id)
            if (selectedRow == null && session.selected == id) session.selected = null
        }
    }
    // The lookup can finish between composition and effect execution. Comparing
    // a newly loaded row with a previously null detail would discard the draft.
    val observed = selectedRow
    val detail = observed?.takeIf { it.expiresAt > now }
    LaunchedEffect(id, observed, now) {
        if (detail != null && !detail.held) {
            todo.added = false
            todo.decided = false
        }
        if (observed != null && detail == null && session.selected == id) session.selected = null
    }
    val back: () -> Unit = {
        when {
            session.agreed -> session.agreed = false
            session.settings && session.fromSettings -> onBack()
            session.settings -> session.settings = false
            id != null -> session.selected = null
            session.trends -> onBack()
            session.fromTrends -> {
                session.filter = HistoryFilter()
                session.trends = true
            }
            session.filter != HistoryFilter() -> {
                session.filter = HistoryFilter()
                session.scroll.requestScrollToItem(0)
            }
            else -> onBack()
        }
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "戻る")
            }
            Text(
                when {
                    session.settings -> "記録の設定"
                    session.trends -> "記録の傾向"
                    id != null -> "通知の詳細"
                    else -> "通知"
                },
                Modifier.weight(1f), style = MaterialTheme.typography.titleLarge
            )
            if (!session.settings && id == null && (!session.trends || state.access)) {
                TextButton(onClick = { session.settings = true }) { Text("記録の設定") }
            }
        }
        if (session.settings) {
            RecordingSettings(
                store, state, session.agreed,
                agree = { session.agreed = true },
                cancel = back,
                done = {
                    session.agreed = false
                    session.settings = false
                }
            )
        } else if (session.trends) {
            HistoryTrends(store, state, now, session.trendState,
                settings = { session.settings = true },
                open = {
                    session.filter = it
                    session.scroll.requestScrollToItem(0)
                    session.trends = false
                })
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            var reload by remember { mutableIntStateOf(0) }
            val pages = rememberPages(store, state, session.filter, now, reload, session.scroll)
            val wide = maxWidth >= 780.dp
            Row {
                if (wide || id == null) Box(Modifier.weight(1f)) {
                    HistoryList(
                        store, state, pages, now, session.scroll, session.filter,
                        reload = { reload++; session.scroll.requestScrollToItem(0) },
                        update = {
                            if (session.scroll.firstVisibleItemIndex != 0 || session.scroll.firstVisibleItemScrollOffset != 0) {
                                session.scroll.requestScrollToItem(0)
                            }
                            session.filter = it
                            session.selected = null
                        },
                        select = { session.selected = it },
                        settings = { session.settings = true }
                    )
                }
                if (detail != null) Box(Modifier.weight(1f)) {
                    key(detail.id) { NotificationDetail(store, detail, now, session.filter.query, channelChoice, todo) }
                }
            }
        }
    }
}
