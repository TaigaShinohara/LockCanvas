package com.lockcanvas.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.PresetDesigns

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsInfoScreen(
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onLaunchWallpaperPicker: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onResetToPresets: () -> Unit,
    optionalFeatures: Set<OptionalFeature>,
    onSetOptionalFeature: (OptionalFeature, Boolean) -> Unit,
    onOpenTodo: () -> Unit = {},
) {
    var showResetDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("設定とアプリについて", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "戻る",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    FilledTonalButton(
                        onClick = onLaunchWallpaperPicker,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Wallpaper,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("壁紙の設定画面を開く")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            SpecListItem(
                icon = Icons.Outlined.Wallpaper,
                headline = "壁紙の設定と反映",
                supporting = "エディターの壁紙ボタンで、表示するデザインを選べます。適用中のデザインの編集は、保存すると反映されます",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            SpecListItem(
                icon = Icons.Outlined.Layers,
                headline = "時計や通知と重なる場所",
                supporting = "ロック画面の時計・通知・指紋認証のマークは、スマホ側が手前に表示します。時計の大きさや位置は端末・通知の有無で変わります。壁紙を設定してから実際の表示を確認してください",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            SpecListItem(
                icon = Icons.Outlined.LockClock,
                headline = "画面が暗いとき（いつも表示）",
                supporting = "画面が消えている間は描画を停止します。AODの表示はスマホ側の仕様に従います",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            SpecListItem(
                icon = Icons.Outlined.BatteryChargingFull,
                headline = "電池にやさしい設計",
                supporting = "静止デザインは時刻や電池残量などの更新時に描画します。傾きや充電時の演出は個別に選べます",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            OptionalFeatureSection(optionalFeatures, onSetOptionalFeature)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            QuickActionSection(optionalFeatures, onSetOptionalFeature, onOpenTodo)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            SettingsSectionLabel("ヘルプ", MaterialTheme.colorScheme.primary)
            TextButton(
                onClick = onReplayOnboarding,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(48.dp),
            ) {
                Text("初回ガイドをもう一度見る")
            }
            SettingsSectionLabel("取り消せない操作", MaterialTheme.colorScheme.error)
            TextButton(
                onClick = { showResetDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "デザインを初期状態に戻す",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("初期状態に戻しますか？") },
            text = { Text("保存したデザインはすべて削除され、初期プリセット ${PresetDesigns.all().size} 種類だけが残ります。あなたが作ったデザインもすべて削除されます。この操作は取り消せません。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        onResetToPresets()
                    },
                ) {
                    Text("すべて削除して初期化", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
private fun OptionalFeatureSection(
    enabled: Set<OptionalFeature>,
    setEnabled: (OptionalFeature, Boolean) -> Unit,
) {
    val context = LocalContext.current
    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    var showDeniedGuide by rememberSaveable { mutableStateOf(false) }
    var pendingFeature by rememberSaveable { mutableStateOf<String?>(null) }
    var calendarGranted by remember { mutableStateOf(hasPermission(Manifest.permission.READ_CALENDAR)) }
    var locationGranted by remember { mutableStateOf(hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        calendarGranted = hasPermission(Manifest.permission.READ_CALENDAR)
        locationGranted = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val feature = pendingFeature?.let(OptionalFeature::valueOf)
        pendingFeature = null
        if (feature != null && granted) setEnabled(feature, true)
        if (feature != null && !granted) showDeniedGuide = true
        calendarGranted = hasPermission(Manifest.permission.READ_CALENDAR)
        locationGranted = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    if (showDeniedGuide) {
        AlertDialog(
            onDismissRequest = { showDeniedGuide = false },
            title = { Text("権限が許可されていません") },
            text = {
                Text("この機能には権限が必要です。許可しなくてもアプリのほかの機能は使えます。あとから使いたいときは、アプリの設定で「権限」から許可してください。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeniedGuide = false
                    context.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                }) { Text("アプリの設定を開く") }
            },
            dismissButton = { TextButton(onClick = { showDeniedGuide = false }) { Text("閉じる") } },
        )
    }

    fun change(feature: OptionalFeature, on: Boolean, permission: String) {
        if (!on || hasPermission(permission)) {
            setEnabled(feature, on)
        } else {
            pendingFeature = feature.name
            launcher.launch(permission)
        }
    }

    SpecListItem(
        icon = Icons.Outlined.Event,
        headline = "予定と天気の表示",
        supporting = "壁紙とウィジェットそれぞれに表示する情報を選べます。ロック解除前にも表示されます",
    )
    FeatureSwitch(
        label = "壁紙に次の予定を表示",
        checked = calendarGranted && OptionalFeature.WALLPAPER_CALENDAR in enabled,
    ) { change(OptionalFeature.WALLPAPER_CALENDAR, it, Manifest.permission.READ_CALENDAR) }
    FeatureSwitch(
        label = "ウィジェットに次の予定を表示",
        checked = calendarGranted && OptionalFeature.WIDGET_CALENDAR in enabled,
    ) { change(OptionalFeature.WIDGET_CALENDAR, it, Manifest.permission.READ_CALENDAR) }
    FeatureSwitch(
        label = "予定のタイトルも表示",
        description = "オフのときは日時のみ表示します",
        checked = OptionalFeature.CALENDAR_TITLES in enabled,
    ) { setEnabled(OptionalFeature.CALENDAR_TITLES, it) }

    Text(
        text = "天気をオンにすると、アプリ使用中に取得した概算位置を Open-Meteo に送ります。" +
            "最後に取得した位置は最長24時間、壁紙やウィジェットの天気更新に使います。",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
    FeatureSwitch(
        label = "壁紙に天気を表示",
        checked = locationGranted && OptionalFeature.WALLPAPER_WEATHER in enabled,
    ) { change(OptionalFeature.WALLPAPER_WEATHER, it, Manifest.permission.ACCESS_COARSE_LOCATION) }
    FeatureSwitch(
        label = "ウィジェットに天気を表示",
        checked = locationGranted && OptionalFeature.WIDGET_WEATHER in enabled,
    ) { change(OptionalFeature.WIDGET_WEATHER, it, Manifest.permission.ACCESS_COARSE_LOCATION) }

    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
    FeatureSwitch("傾きに合わせて壁紙を動かす", OptionalFeature.TILT in enabled) {
        setEnabled(OptionalFeature.TILT, it)
    }
    FeatureSwitch("充電中にアニメーションを表示", OptionalFeature.CHARGING_ANIMATION in enabled) {
        setEnabled(OptionalFeature.CHARGING_ANIMATION, it)
    }
}

@Composable
internal fun FeatureSwitch(
    label: String,
    checked: Boolean,
    description: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = label },
            )
        },
    )
}

@Composable
internal fun SpecListItem(
    icon: ImageVector,
    headline: String,
    supporting: String,
) {
    ListItem(
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        },
        headlineContent = {
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SettingsSectionLabel(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = color,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}
