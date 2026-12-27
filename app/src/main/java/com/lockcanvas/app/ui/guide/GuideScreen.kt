@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lockcanvas.app.ui.guide

import android.content.Context
import android.content.Intent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.lockcanvas.app.HistoryActivity
import com.lockcanvas.app.quick.QuickNotifications
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ShowcasePresets

private enum class Guide(val title: String, val icon: ImageVector) {
    Sound("音や振動を減らす", Icons.Outlined.NotificationsOff),
    First("一通目から静かにする", Icons.AutoMirrored.Outlined.VolumeOff),
    Burst("連続するときだけ抑える", Icons.Outlined.NotificationsPaused),
    Modes("時間帯で切り替える", Icons.Outlined.Bedtime),
    Display("時計や通知を見やすくする", Icons.Outlined.LockClock),
    Shortcuts("よく使う操作を置く", Icons.Outlined.Bolt),
    Light("ロック中にライト", Icons.Outlined.FlashlightOn),
    Camera("カメラ", Icons.Outlined.PhotoCamera),
    Pay("支払い", Icons.Outlined.Wallet),
    Clear("通知欄を空けたい", Icons.Outlined.NotificationsOff),
    Write("すぐメモ", Icons.Outlined.Edit),
    Search("通知を探す", Icons.Outlined.Search),
    Past("消した通知を探す", Icons.Outlined.History);

    val parent get() = when (this) {
        First, Burst, Modes -> Sound
        Light, Camera, Pay, Write, Search, Clear -> Shortcuts
        else -> null
    }
}

@Composable
private fun Choice(title: String, icon: ImageVector, modifier: Modifier = Modifier, click: () -> Unit) {
    Row(
        modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = click)
            .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideScreen(
    wallpaperPending: Boolean, lockActive: Boolean, homeActive: Boolean,
    snapshot: DynamicDataSnapshot,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onTodo: () -> Unit,
    onGallery: () -> Unit,
    onPreview: (CanvasDesign) -> Unit,
) {
    val context = LocalContext.current
    var purpose by remember { mutableStateOf(context.pendingGuide()) }
    val pending = Guide.entries.find { it.name == purpose }
    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("navigation", Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "pending") purpose = context.pendingGuide()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var page by rememberSaveable { mutableStateOf<Guide?>(null) }
    val current = page
    var returnTo by remember { mutableStateOf<Guide?>(null) }
    fun close() { returnTo = page; page = page?.parent }
    @Composable
    fun entry(item: Guide) {
        val focus = remember(item) { FocusRequester() }
        Choice(item.title, item.icon, Modifier.focusRequester(focus)) {
            if (item == Guide.Past && historyEnabled) onHistory() else page = item
        }
        if (returnTo == item) LaunchedEffect(item) {
            withFrameNanos { }
            focus.requestFocus()
            returnTo = null
        }
    }
    fun track(value: Guide?) {
        purpose = value?.name
        context.trackGuide(purpose)
    }
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
    BackHandler(current != null) { close() }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    if (current == null || !large) Text(
                        current?.title ?: "整える", style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    if (current != null) IconButton(onClick = { close() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "戻る")
                    }
                },
                actions = {
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "設定") }
                },
            )
        }
    ) { padding ->
        val scroll = rememberScrollState()
        key(current) {
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .verticalScroll(if (current == null) scroll else rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (current != null && large) {
                    Text(current.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                }
                if (current == null) {
                    GuideStatus(lockActive, homeActive, wallpaperPending, { page = Guide.Modes }, onGallery,
                        pending != null || (historyEnabled && purpose == HISTORY_SOUND)) {
                        Text("設定の続き", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        if (purpose == HISTORY_SOUND) {
                            Text("音と振動の確認を続ける")
                            TextButton(onHistory) { Text("通知を選び直す") }
                            SoundCheck { track(null) }
                        } else if (pending != null) {
                            FlowRow {
                                TextButton({ page = pending }) { Text(pending.title) }
                                TextButton({ track(null) }) { Text("取り消す") }
                            }
                        }
                    }
                    Column(Modifier.clip(MaterialTheme.shapes.large)) {
                        listOf(Guide.Sound, Guide.Past, Guide.Display, Guide.Shortcuts).forEach { entry(it) }
                        Choice("写真を飾る", Icons.Outlined.Photo, click = onGallery)
                    }
                    FlowRow {
                        TextButton(onClick = onTodo) { Text("ToDo") }
                        var show by rememberSaveable { mutableStateOf(false) }
                        TextButton(onClick = { show = !show }) { Text(if (show) "見本を閉じる" else "壁紙の見本を見る") }
                        if (show) Templates(snapshot, onPreview)
                    }
                } else if (current == Guide.Sound || current == Guide.Shortcuts) {
                    Column(Modifier.clip(MaterialTheme.shapes.large)) {
                        Guide.entries.filter { it.parent == current && (historyEnabled || it != Guide.Search) }.forEach { item ->
                            entry(item)
                        }
                    }
                    if (current == Guide.Sound) {
                        var failed by remember { mutableStateOf(false) }
                        Text("音が気になるアプリが分かるなら、通知の種類を選んで「サイレント」に。配達も同じ種類なら一緒に静かになります。戻すときのために今の設定を確認してください。",
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = {
                            failed = !openSettings(context, Guide.First)
                            if (!failed) track(Guide.First)
                        }) { Text("アプリ別の通知設定を開く") }
                        if (failed) Text("端末の設定で「アプリの通知」を検索してください。")
                        if (historyEnabled) OutlinedButton(onClick = {
                            context.startActivity(Intent(context, HistoryActivity::class.java).putExtra("trends", true))
                        }) { Text("記録の傾向から見直す") }
                        if (pending == Guide.First) SoundCheck { track(null) }
                    }
                    if (current == Guide.Shortcuts) {
                        Text("同じ操作をいくつも置くと通知欄が狭くなります。まずは今あるボタンを確認しましょう。")
                    }
                } else {
                    Instructions(current, pending == current, { track(current) }, {
                        track(null)
                        page = null
                    }, onHistory, onSettings, onGallery)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.Instructions(
    page: Guide, pending: Boolean, start: () -> Unit, finish: () -> Unit,
    history: () -> Unit, settings: () -> Unit, gallery: () -> Unit,
) {
    val context = LocalContext.current
    var fallback by rememberSaveable { mutableStateOf(false) }
    if (page == Guide.Clear) {
        if (QuickNotifications.isEnabled(context)) {
            Text("設定で「クイック操作の通知を表示」をオフにします。カメラ・支払いの選択は残ります。")
            OutlinedButton(settings) { Text("クイック操作を設定する") }
        } else Text("クイック操作の通知はすでにオフです。ライトやメモはクイック設定のタイルから使えます。")
        return
    }
    val directions = when (page) {
        Guide.First -> "通知を長押しして、静かにしたい種類を「サイレント」にします。戻すときは同じ場所で元の設定を選びます。"
        Guide.Burst -> "端末の設定で「通知のクールダウン」を検索し、オンにします。最初の音やアラーム、着信などは残る場合があります。"
        Guide.Modes -> "端末の標準モードなら、曜日・時刻と着信やアラームの例外を設定できます。解除は端末のモードから。"
        Guide.Display -> "Pixel ではホームの空白を長押しし「壁紙とスタイル」→「ロック画面」から時計を小さくしたり、通知をコンパクトにできます。戻すときも同じ場所を使います。"
        Guide.Past -> "端末の設定で「通知履歴」を探してください。Pixel では、あらかじめ有効にした後の直近24時間の消去通知を確認できます。"
        Guide.Camera, Guide.Light, Guide.Pay -> "Pixel では「壁紙とスタイル」→「ロック画面」→「ショートカット」で左右のボタンを選べます。戻すには同じ場所で以前の機能を選びます。"
        Guide.Write, Guide.Search -> "画面上部から2回下にスワイプし、クイック設定の編集から「" +
            (if (page == Guide.Search) "通知を探す" else context.getString(com.lockcanvas.app.R.string.tile_todo_label)) +
            "」を追加します。外す場合も同じ編集画面を使います。ロック中は解除が必要です。"
        else -> return
    }
    if (page == Guide.Search) {
        Button(onClick = history, modifier = Modifier.fillMaxWidth()) { Text("通知を開く") }
        Text("消した通知を探すには、事前に記録が必要です。", style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider()
        Text("次からすぐに開く", style = MaterialTheme.typography.titleMedium)
        SearchEntries(directions)
        return
    }
    Text(directions, style = MaterialTheme.typography.bodyLarge)
    val effect = when (page) {
        Guide.First -> "同じ種類すべてに影響します。広告と配達が同じ種類なら配信元の設定も確認してください。通知自体をオフにすると、履歴にも残らない場合があります。"
        Guide.Display -> "コンパクト表示では詳細を見る操作が増えます。サイレント通知を隠すと、静かに残したい通知も見えなくなります。"
        Guide.Pay -> "標準の候補は端末によって異なります。別の決済アプリを使う場合は、クイック操作の設定から選べます。"
        else -> null
    }
    if (effect != null) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Text(effect, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
    val sound = page.parent == Guide.Sound
    if (sound) Text("戻すときのために今の設定を確認してください。")
    if (page == Guide.Modes) SchedulePreview()
    if (page !in listOf(Guide.Write, Guide.Search)) {
        Button(onClick = {
            fallback = !openSettings(context, page)
            if (!fallback) start()
        }) { Text(if (page == Guide.Modes) "端末の標準モードを開く" else "端末の設定を開く") }
        if (fallback) Text("該当画面を直接開けません。端末の設定で上の項目を探してください。")
    }
    when (page) {
        Guide.Display -> OutlinedButton(gallery) { Text("壁紙で重なりを確認する") }
        Guide.First -> if (historyEnabled) OutlinedButton(history) { Text("記録した通知から設定する") }
        Guide.Camera, Guide.Pay, Guide.Light, Guide.Write -> {
            var more by rememberSaveable { mutableStateOf(false) }
            TextButton({ more = !more }) { Text(if (more) "閉じる" else "ほかの方法") }
            if (more) {
                Text("クイック操作の通知を使うと通知欄にボタンが残ります。")
                OutlinedButton(settings) { Text("クイック操作を設定する") }
            }
        }
        else -> Unit
    }
    if (pending && sound) when (page) {
        Guide.Modes -> SoundCheck(
            "指定した時間帯に静かになり、終了後に音と振動が戻ったか確認してください。",
            "開始・終了時刻と曜日、着信やアラームの例外を確認してください。音が戻らないときは他のモードも確認しましょう。",
            finish,
        )
        Guide.Burst -> SoundCheck(
            "通知が続いたとき、2通目以降の音や振動が弱まるか確認してください。",
            "最初の通知は鳴る場合があります。端末の通知のクールダウンを確認してください。",
            finish,
        )
        else -> SoundCheck(finish = finish)
    } else if (pending) {
        Text("変更が反映されたか端末で確認してください。")
        TextButton(finish) { Text("確認を終える") }
    }
}

private fun openSettings(context: Context, guide: Guide): Boolean {
    val destinations = when (guide) {
        Guide.Modes -> listOf("android.settings.ZEN_MODE_SETTINGS")
        Guide.First -> listOf("android.settings.ALL_APPS_NOTIFICATION_SETTINGS", "android.settings.NOTIFICATION_SETTINGS")
        Guide.Display, Guide.Light, Guide.Camera, Guide.Pay -> listOf("android.settings.WALLPAPER_SETTINGS")
        Guide.Past -> listOf("android.settings.NOTIFICATION_HISTORY", "android.settings.NOTIFICATION_SETTINGS")
        else -> listOf("android.settings.NOTIFICATION_SETTINGS")
    }
    return destinations.any { action -> runCatching { context.startActivity(Intent(action)) }.isSuccess }
}

@Composable
private fun Templates(snapshot: DynamicDataSnapshot, onPreview: (CanvasDesign) -> Unit) {
    val context = LocalContext.current
    val renderer = remember { CanvasSceneRenderer(context.applicationContext) }
    DisposableEffect(renderer) { onDispose { renderer.clearImageCache() } }
    val designs = remember { listOf(ShowcasePresets.livingSky(), ShowcasePresets.liquidBattery(), ShowcasePresets.petalLetter()) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (design in designs) {
            Column(Modifier.weight(1f).clickable(role = Role.Button) { onPreview(design) }) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(0.56f).clip(MaterialTheme.shapes.medium)) {
                    renderer.drawScene(drawContext.canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), design, snapshot, 1.4f)
                }
                Text(design.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
