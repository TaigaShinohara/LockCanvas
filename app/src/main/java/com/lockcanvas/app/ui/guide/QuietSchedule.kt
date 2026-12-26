package com.lockcanvas.app.ui.guide

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.ZonedDateTime
import android.os.Build
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lockcanvas.app.modes.ScheduleRule
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

internal data class QuietSchedule(val start: LocalTime, val end: LocalTime) {
    val valid get() = start != end
    val overnight get() = end < start
    fun includes(time: LocalTime): Boolean = if (overnight) time >= start || time < end
        else time >= start && time < end

    fun nextChange(now: ZonedDateTime): ZonedDateTime {
        require(valid)
        return listOf(start, end).minOf { time ->
            val today = now.toLocalDate().atTime(time).atZone(now.zone)
            if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
        }
    }

    fun preview(now: LocalTime): String = when {
        !valid -> "開始と終了には異なる時刻を選んでください。"
        includes(now) -> "この設定なら、今は静かにする時間帯です。"
        else -> "この設定なら、次は${if (now >= start) "明日" else "今日"}${start.format(DateTimeFormatter.ofPattern("HH:mm"))}から静かになります。"
    }

    fun description(): String {
        val f = DateTimeFormatter.ofPattern("HH:mm")
        return start.format(f) + " 〜 " + (if (overnight) "翌日 " else "") + end.format(f)
    }
}

@Composable
internal fun SchedulePreview() {
    val app = LocalContext.current
    val existing = remember {
        if (historyEnabled && Build.VERSION.SDK_INT >= 35) ScheduleRule(app).saved else null
    }
    var registered by remember { mutableStateOf(existing) }
    var expanded by rememberSaveable { mutableStateOf(existing != null) }
    OutlinedButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "時間帯の確認を閉じる" else "時間帯を試す")
    }
    if (!expanded) return
    val context = LocalContext.current
    var start by rememberSaveable { mutableIntStateOf(existing?.start?.toSecondOfDay()?.div(60) ?: 22 * 60) }
    var end by rememberSaveable { mutableIntStateOf(existing?.end?.toSecondOfDay()?.div(60) ?: 7 * 60) }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay((60 - now.second) * 1000L)
        }
    }
    fun pick(value: Int, update: (Int) -> Unit) {
        TimePickerDialog(context, { _, hour, minute -> update(hour * 60 + minute) },
            value / 60, value % 60, true).show()
    }
    val schedule = QuietSchedule(LocalTime.ofSecondOfDay(start * 60L), LocalTime.ofSecondOfDay(end * 60L))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (registered == schedule) "登録済みの時間帯" else "プレビュー・未適用",
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("毎日　" + schedule.description(), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { pick(start) { start = it } }) { Text("開始を変更") }
                TextButton(onClick = { pick(end) { end = it } }) { Text("終了を変更") }
            }
            Text(schedule.preview(now))
            Text("ここで時刻を変えても端末の音は変わりません。", style = MaterialTheme.typography.bodyMedium)
            if (historyEnabled && Build.VERSION.SDK_INT >= 35) RuleChoice(schedule, registered) { registered = it }
        }
    }
}

@androidx.annotation.RequiresApi(35)
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RuleChoice(schedule: QuietSchedule, current: QuietSchedule?, onSaved: (QuietSchedule?) -> Unit) {
    val context = LocalContext.current
    val rule = remember(context) { ScheduleRule(context) }
    var details by rememberSaveable { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var disabled by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        runCatching {
            granted = rule.granted
            if (granted && rule.saved != null) disabled = !rule.enabled()
            onSaved(rule.saved)
        }.onFailure { error = true }
    }
    HorizontalDivider()
    if (current == null && !requested) {
        Text("標準モードは曜日を選べます。LockCanvas は毎日同じ時刻に切り替えます（試験機能・要許可）。",
            style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { requested = true }) { Text("LockCanvas で管理する方法") }
    } else {
        val actions = remember { BringIntoViewRequester() }
        LaunchedEffect(requested, details) {
            if (requested) {
                withFrameNanos { }
                actions.bringIntoView()
            }
        }
        if (current != null && current != schedule) Text("登録中　" + current.description())
        Text("端末全体で優先通知のみを許可します。着信・アラームは端末の例外設定に従い、開始や終了が遅れることがあります。")
        if (!granted) Text("管理の許可だけでは登録されません。", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { details = !details }) { Text(if (details) "詳細を閉じる" else "他のモードへの影響と解除方法") }
        if (details) Text("ほかのモードは変更しません。登録したルールはここで削除できます。端末のモードからも停止できます。省電力中は切り替えが遅れる場合があります。")
        Column(Modifier.bringIntoViewRequester(actions)) {
            if (!granted) {
                OutlinedButton(onClick = {
                    error = runCatching {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    }.isFailure
                }) { Text("モードの管理権限を確認") }
            } else {
                if (current != null && current != schedule) Text("登録時刻を変えるには今のルールを削除してから登録してください。")
                if (current != null && disabled) Text("端末で停止中です。モードの設定を確認してください。")
                Button(onClick = { confirm = true }, enabled = current != null || schedule.valid) {
                    Text(if (current == null) "この時間帯で登録" else "このルールを削除")
                }
            }
            if (current == null) TextButton(onClick = { requested = false; details = false }) { Text("標準モードの案内に戻る") }
        }
    }
    if (error) Text("操作できませんでした。端末のモードで LockCanvas の状態を確認してください。")
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (current == null) "毎日 " + schedule.description() + " に静かにしますか？" else "LockCanvas のルールを削除しますか？") },
        text = { Text(if (current == null) "時間帯の内側なら今すぐ有効になります。優先通知以外は抑制されます。" else "ほかのモードが有効なら、その設定は続きます。") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            error = runCatching {
                if (current == null) rule.install(schedule) else rule.remove()
            }.isFailure
            onSaved(rule.saved)
            requested = false
            disabled = false
        }) { Text(if (current == null) "登録する" else "削除する") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("キャンセル") } },
    )
}
