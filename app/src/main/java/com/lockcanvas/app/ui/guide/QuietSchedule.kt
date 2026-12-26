package com.lockcanvas.app.ui.guide

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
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
            Text("毎日　" + schedule.description(), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { pick(start) { start = it } }) { Text("開始を変更") }
                TextButton(onClick = { pick(end) { end = it } }) { Text("終了を変更") }
            }
            if (!schedule.valid) Text("開始と終了には異なる時刻を選んでください。")
            else Text(if (schedule.includes(now)) "今は静かにする時間帯です。" else "今は時間帯の外です。")
            Text("時刻を試すだけでは音は変わりません。標準モードを使う場合は端末に同じ時刻を入力し、着信とアラームの例外を確認してください。",
                style = MaterialTheme.typography.bodyMedium)
            if (historyEnabled && Build.VERSION.SDK_INT >= 35) RuleChoice(schedule)
        }
    }
}

@androidx.annotation.RequiresApi(35)
@Composable
private fun RuleChoice(schedule: QuietSchedule) {
    val context = LocalContext.current
    val rule = remember(context) { ScheduleRule(context) }
    var saved by remember { mutableStateOf(rule.saved) }
    var granted by remember { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var disabled by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        runCatching {
            granted = rule.granted
            if (granted && rule.saved != null) disabled = !rule.enabled()
            saved = rule.saved
        }.onFailure { error = true }
    }
    val current = saved
    if (current == null && !requested) {
        TextButton(onClick = { requested = true }) { Text("このアプリで時間帯を管理したい") }
    } else {
        HorizontalDivider()
        Text(if (current != null) "登録した時間帯　" + current.description() else "LockCanvas の時間帯ルール（試験機能）",
            style = MaterialTheme.typography.titleMedium)
        Text("端末全体に優先通知のみのモードを追加します。着信やアラームも端末の例外設定に従います。省電力などで開始・終了が遅れる場合があります。ほかのモードは変更しません。")
        if (!granted) {
            Text("モードの管理には別の許可が必要です。許可だけでは新しいルールは登録されません。既存のルールは端末のモードからも確認できます。")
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
        if (current == null) TextButton(onClick = { requested = false }) { Text("標準モードを使う") }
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
            saved = rule.saved
            requested = false
            disabled = false
        }) { Text(if (current == null) "登録する" else "削除する") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("キャンセル") } },
    )
}
