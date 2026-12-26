@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
import com.lockcanvas.app.modes.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

internal data class QuietSchedule(val start: LocalTime, val end: LocalTime) {
    val valid get() = start != end
    val overnight get() = end < start
    fun includes(time: LocalTime): Boolean = if (overnight) time >= start || time < end
        else time >= start && time < end

    fun nextChange(now: ZonedDateTime): ZonedDateTime {
        require(valid)
        // A missing wall time maps to the transition, not one hour after it.
        // Use the first occurrence of a repeated boundary, once per local date.
        val date = now.toLocalDate()
        return (0L..2L).flatMap { day ->
            listOf(start, end).map { time -> boundary(date.plusDays(day), time, now.zone) }
        }.filter { it.isAfter(now) }.minOrNull()!!
    }

    fun boundary(date: java.time.LocalDate, time: LocalTime, zone: java.time.ZoneId): ZonedDateTime {
        val wall = date.atTime(time)
        val transition = zone.rules.getTransition(wall)
        return if (transition?.isGap == true) transition.instant.atZone(zone)
            else wall.atZone(zone).withEarlierOffsetAtOverlap()
    }

    fun preview(now: LocalTime): String = when {
        !valid -> "開始と終了には異なる時刻を選んでください。"
        includes(now) -> "この設定なら、今は静かにする時間帯です。"
        else -> "この設定なら、次は${if (now >= start) "明日" else "今日"}${start.format(DateTimeFormatter.ofPattern("HH:mm"))}から静かにする時間帯です。"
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
        if (historyEnabled && Build.VERSION.SDK_INT >= 35) ScheduleRule(app).let { it.saved ?: it.inspect().pending } else null
    }
    var status by remember { mutableStateOf<ModeStatus?>(null) }
    val registered = status?.takeIf { it.verified }?.saved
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { pick(start) { start = it } }) { Text("開始を変更") }
                TextButton(onClick = { pick(end) { end = it } }) { Text("終了を変更") }
            }
            if (registered != null && registered != schedule) {
                TextButton(onClick = {
                    start = registered.start.toSecondOfDay() / 60
                    end = registered.end.toSecondOfDay() / 60
                }) { Text("登録値に戻す") }
            }
            Text(schedule.preview(now))
            Text("ここで時刻を変えても端末の音は変わりません。", style = MaterialTheme.typography.bodyMedium)
            if (historyEnabled && Build.VERSION.SDK_INT >= 35) RuleChoice(schedule, now) { status = it }
        }
    }
}

private enum class ModeAction(val label: String, val confirm: String) {
    ADD("この時間帯で登録", "登録する"),
    EDIT("登録時刻を変更", "変更する"),
    ADOPT("端末のルールを確認して引き継ぐ", "引き継ぐ"),
    RESUME("登録時刻で再開", "再開する"),
    REMOVE("このルールを削除", "削除する"),
}

@androidx.annotation.RequiresApi(35)
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RuleChoice(schedule: QuietSchedule, now: LocalTime, onStatus: (ModeStatus) -> Unit) {
    val context = LocalContext.current
    val rule = remember(context) { ScheduleRule(context) }
    var status by remember { mutableStateOf(rule.inspect()) }
    var details by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<ModeAction, ModeStatus>?>(null) }
    var error by remember { mutableStateOf(false) }
    fun inspect() {
        status = rule.inspect()
        onStatus(status)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rule.recoverOnReturn(); inspect() }
    LaunchedEffect(now) { inspect() }
    val current = status.saved
    val registration = status.registration
    val existing = current != null || status.pending != null || registration !in
        setOf(Registration.EMPTY, Registration.NO_ACCESS)
    HorizontalDivider()
    if (status.blocked) Text("解除を確認できなかったため、新しい登録と自動開始を停止しました。端末の標準モードを使ってください。")
    if (!existing && status.blocked) return
    if (!existing && !requested) {
        Text("標準モードは曜日や例外も選べます。LockCanvas は毎日同じ時刻の試験機能です（要許可）。",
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
        fun ask(action: ModeAction) { confirm = action to status }
        if (existing) {
            ModeReadout(status)
            OutlinedButton(onClick = {
                error = runCatching { context.startActivity(Intent("android.settings.ZEN_MODE_SETTINGS")) }.isFailure
            }) { Text("端末のモードで確認・一時停止") }
            TextButton(onClick = { error = false; inspect() }) { Text("状態を再確認") }
        }
        Text("端末全体で優先通知のみを許可します。着信・アラームは端末の例外設定に従い、開始や終了が遅れることがあります。")
        if (registration == Registration.NO_ACCESS) Text("管理の許可だけでは登録されません。")
        TextButton(onClick = { details = !details }) { Text(if (details) "詳細を閉じる" else "他のモードへの影響と解除方法") }
        if (details) Text("ほかのモードは変更しません。登録したルールはここで削除できます。端末のモードからも停止できます。省電力中は切り替えが遅れる場合があります。")
        Column(Modifier.bringIntoViewRequester(actions)) {
            if (registration == Registration.NO_ACCESS && !existing) Text("プレビュー・未適用。許可後も登録には確認が必要です。")
            when {
                registration == Registration.NO_ACCESS -> OutlinedButton(onClick = {
                    error = runCatching {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    }.isFailure
                }) { Text("モードの管理権限を確認") }
                registration == Registration.EMPTY -> Button(onClick = { ask(ModeAction.ADD) }, enabled = schedule.valid) {
                    Text(ModeAction.ADD.label)
                }
                status.recoverable -> OutlinedButton(onClick = { ask(ModeAction.ADOPT) }) {
                    Text(ModeAction.ADOPT.label)
                }
                status.verified -> {
                    if (registration == Registration.ENABLED && !status.blocked) {
                        if (current != schedule) Button(onClick = { ask(ModeAction.EDIT) }, enabled = schedule.valid) {
                            Text(ModeAction.EDIT.label)
                        } else if (status.failure != null || (schedule.includes(now) && status.activity != ActivityState.ACTIVE)) {
                            OutlinedButton(onClick = { ask(ModeAction.RESUME) }) { Text(ModeAction.RESUME.label) }
                        }
                    }
                    TextButton(onClick = { ask(ModeAction.REMOVE) }) { Text(ModeAction.REMOVE.label) }
                }
            }
            if (!existing) TextButton(onClick = { requested = false; details = false }) { Text("標準モードの案内に戻る") }
        }
    }
    if (error) Text("操作できませんでした。端末の設定で「モード」を探し、LockCanvas の状態を確認してください。")
    confirm?.let { (action, expected) ->
        val target = if (action == ModeAction.ADOPT) expected.matchingSchedule else schedule
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(action.label + "？") },
            text = { Text(when (action) {
                ModeAction.REMOVE -> "毎日 ${expected.saved?.description()} のルールを削除します。ほかのモードは続きます。"
                ModeAction.ADOPT -> "端末で確認した毎日 ${target?.description()} のルールを紐付けます。次の開始から優先通知以外を抑えます。時間外なら解除を試みます。"
                else -> "毎日 ${target?.description()}。時間内なら今すぐ優先通知以外を抑えます。開始や終了が遅れることがあります。"
            }) },
            confirmButton = { TextButton(onClick = {
                confirm = null
                error = runCatching {
                    when (action) {
                        ModeAction.REMOVE -> rule.remove(expected)
                        ModeAction.ADOPT -> rule.adopt(expected)
                        ModeAction.RESUME -> rule.refresh(expected = expected)
                        ModeAction.ADD, ModeAction.EDIT -> rule.install(schedule, expected)
                    }
                }.isFailure
                inspect()
                requested = false
            }) { Text(action.confirm) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("キャンセル") } },
        )
    }
}

@androidx.annotation.RequiresApi(35)
@Composable
private fun ModeReadout(status: ModeStatus) {
    Text(when (status.registration) {
        Registration.NO_ACCESS -> "権限なし・登録を確認できません"
        Registration.UNREADABLE -> "端末から登録を読み取れません"
        Registration.MISSING -> "登録を確認できません・候補なし"
        Registration.MULTIPLE -> "登録を確認できません・複数の候補があります"
        Registration.OTHER_ID -> "登録を確認できません・登録IDが異なります"
        Registration.LEGACY -> "旧版のルール・引き継ぎ待ち"
        Registration.PENDING -> "登録・変更の途中です。端末で確認してください"
        Registration.CHANGED -> "端末のルールと保存内容を照合できません"
        Registration.ENABLED -> "登録済み"
        Registration.DISABLED -> "端末で無効"
        Registration.EMPTY -> "未登録"
    }, style = MaterialTheme.typography.titleMedium)
    status.saved?.let { Text((if (status.verified) "登録中　" else "保存時刻　") + it.description()) }
    status.pending?.let { Text("予定時刻　" + it.description()) }
    val state = when (status.activity) {
        ActivityState.ACTIVE -> "作動中"
        ActivityState.INACTIVE -> "非作動"
        ActivityState.UNKNOWN -> "不明"
    }
    Text("自分のルール　$state（${status.checked.format(DateTimeFormatter.ofPattern("HH:mm:ss"))} 確認）")
    status.matchingSchedule?.let {
        val inside = it.includes(status.checked.toLocalTime())
        Text(if (inside) "計算上は時間内" else "計算上は時間外")
        if (status.activity != ActivityState.UNKNOWN && inside != (status.activity == ActivityState.ACTIVE)) {
            Text("切替待ち・手動停止・切替失敗の可能性があります。端末で確認してください。")
        }
    }
    status.failure?.let { Text("前回の切替確認　$it") }
    Text("非作動でも、ほかのモードなどで音が鳴らないことがあります。")
}
