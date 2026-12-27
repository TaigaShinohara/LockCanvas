package com.lockcanvas.app.ui.guide

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lockcanvas.app.HistoryActivity
import com.lockcanvas.app.modes.*
import com.lockcanvas.app.notifications.*
import com.lockcanvas.app.quick.QuickNotifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Attention { MODE, SHARED, CAPTURE, WALLPAPER, CONTINUE }

internal fun ModeStatus.needsAttention(): Boolean {
    if (blocked && registration != Registration.EMPTY) return true
    if (saved == null && pending == null && registration in
        setOf(Registration.EMPTY, Registration.NO_ACCESS, Registration.UNREADABLE)) return false
    if (registration == Registration.DISABLED) return false
    return !verified || failure != null || activity == ActivityState.UNKNOWN ||
        (activity == ActivityState.ACTIVE && saved?.includes(checked.toLocalTime()) != true)
}

internal fun attention(
    mode: ModeStatus?, shared: Boolean, capture: CaptureState?, pendingWallpaper: Boolean, resume: Boolean,
) = buildList {
    if (mode?.needsAttention() == true) add(Attention.MODE)
    if (shared && pendingWallpaper) add(Attention.SHARED)
    val gap = capture?.gaps?.firstOrNull { it.untilAt == null }
    if (capture != null && (capture.failed || (capture.targets.isNotEmpty() && gap != null &&
            gap.reason !in setOf(GapReason.MANUAL, GapReason.EMPTY)))) add(Attention.CAPTURE)
    if (pendingWallpaper && !shared) add(Attention.WALLPAPER)
    if (resume) add(Attention.CONTINUE)
}

@Composable
internal fun GuideStatus(
    lock: Boolean, home: Boolean, wallpaperPending: Boolean, onModes: () -> Unit, onGallery: () -> Unit,
    resume: Boolean, continuation: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val capture = if (historyEnabled) CaptureStore.get(context).state.collectAsStateWithLifecycle().value else null
    var mode by remember { mutableStateOf<ModeStatus?>(null) }
    var quick by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        quick = QuickNotifications.isEnabled(context)
        if (historyEnabled && Build.VERSION.SDK_INT >= 35) scope.launch {
            mode = withContext(Dispatchers.IO) {
                runCatching { ScheduleRule(context).run { recoverOnReturn(); inspect() } }.getOrNull()
            }
        }
    }
    val issues = attention(mode, home, capture, wallpaperPending, resume)
    var expanded by remember(issues) { mutableStateOf(false) }
    issues.forEachIndexed { index, issue ->
        if (index == 1) TextButton({ expanded = !expanded }) {
            Text(if (expanded) "確認事項を閉じる" else "ほかの確認事項（${issues.size - 1}）")
        }
        if (index == 0 || expanded) key(issue) {
            if (issue == Attention.CONTINUE) continuation() else {
                val (label, action) = when (issue) {
                    Attention.MODE -> "時間帯の動作を確認できません。モードを確認" to onModes
                    Attention.SHARED -> "ホームにも反映されています。壁紙の適用先を確認" to onGallery
                    Attention.CAPTURE -> "記録の中断" to {
                        context.startActivity(Intent(context, HistoryActivity::class.java).putExtra("settings", true))
                    }
                    else -> "壁紙の適用を確認する" to onGallery
                }
                if (issue == Attention.CAPTURE) {
                    RecordingInterruption(label, action)
                } else FilledTonalButton(onClick = action, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
        }
    }
    val used = buildList {
        if (lock) add("ロックに使用中")
        if (home) add("ホームに使用中")
        if (quick) add("クイック操作の通知がオン")
        if (capture != null && capture.targets.isNotEmpty()) {
            val status = if (capture.recording && !capture.failed) "記録中" else "記録していません"
            add("$status・${capture.targets.size}アプリ")
        }
        mode?.let {
            if (it.needsAttention()) add("時間帯の動作未確認")
            else if (it.registration == Registration.DISABLED) add("時間帯は端末で停止中")
            else if (it.verified) add("時間帯は登録済み・" + when (it.activity) {
                ActivityState.ACTIVE -> "作動中"
                ActivityState.INACTIVE -> "現在は作動していません"
                ActivityState.UNKNOWN -> "動作未確認"
            })
        }
    }
    if (used.isNotEmpty()) {
        var visible by rememberSaveable { mutableStateOf(false) }
        Column {
            TextButton({ visible = !visible }) { Text(if (visible) "使っている機能を閉じる" else "使っている機能") }
            if (visible) used.forEach { Text(it) }
        }
    } else if (issues.isEmpty()) {
        Text("何を整えますか？", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun RecordingInterruption(label: String, onReview: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        FilledTonalButton(onClick = onReview, modifier = Modifier.fillMaxWidth()) {
            Text("再開方法を見る")
        }
    }
}
