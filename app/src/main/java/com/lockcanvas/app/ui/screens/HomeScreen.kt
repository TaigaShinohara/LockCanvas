package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.saveable.rememberSaveable
import com.lockcanvas.app.model.PresetDesigns
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilledTonalButton
import com.lockcanvas.app.data.SavedVersion
import androidx.compose.material3.Button
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.SceneAnimation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    designs: List<CanvasDesign>,
    activeDesignId: String,
    snapshot: DynamicDataSnapshot,
    chargingAnimationEnabled: Boolean,
    isWallpaperActive: Boolean,
    snackbarHostState: SnackbarHostState,
    preview: CanvasDesign?,
    onPreview: (CanvasDesign) -> Unit,
    restorableIds: Set<String>,
    restoredIds: Set<String>,
    loadPreviousVersion: suspend (String) -> SavedVersion?,
    previousWallpaperId: String?,
    onUndoWallpaperSwitch: (String, String) -> Unit,
    onRestore: (SavedVersion) -> Unit,
    onBack: () -> Unit,
    onUse: (CanvasDesign) -> Unit,
    homeActive: Boolean,
    pendingId: String?,
    saving: Boolean,
    onCreateNewClick: () -> Unit,
    onOpenEditor: (CanvasDesign) -> Unit,
    onDuplicateDesign: (String) -> Unit,
    onDeleteDesign: (String) -> Unit,
    onExportDesign: (CanvasDesign) -> Unit,
    onImportDesign: () -> Unit,
    onOpenSettingsInfo: () -> Unit,
) {
    val context = LocalContext.current
    val thumbnailRenderer = remember(context) { CanvasSceneRenderer(context.applicationContext) }
    DisposableEffect(thumbnailRenderer) {
        onDispose { thumbnailRenderer.clearImageCache() }
    }

    var pendingDeleteDesign by remember { mutableStateOf<CanvasDesign?>(null) }

    // Shared clock for the moving thumbnails, read only while drawing and
    // advanced at about 30 fps so the gallery stays light. With no moving
    // design in the list it does not run at all.
    val clock = remember { mutableFloatStateOf(0f) }
    val grid = rememberLazyGridState()
    val anyAnimated = remember(designs, preview) {
        (preview?.let { listOf(it) } ?: designs).any { SceneAnimation.frameIntervalMs(it) != null }
    }
    LaunchedEffect(anyAnimated) {
        if (!anyAnimated) return@LaunchedEffect
        var startNanos = -1L
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                if (frameNanos - lastNanos >= 32_000_000L) {
                    lastNanos = frameNanos
                    clock.floatValue = (frameNanos - startNanos) / 1_000_000_000f
                }
            }
        }
    }

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val inUse = activeDesignId.takeIf { isWallpaperActive || homeActive }
    val sections = remember(designs, inUse) {
        val remaining = designs.filterNot { it.id == inUse }
        listOf(
            "使用中" to designs.filter { it.id == inUse },
            "マイデザイン" to remaining.filterNot { it.id in PresetDesigns.ids }.sortedByDescending { it.updatedAtEpochMs },
            "テンプレート" to remaining.filter { it.id in PresetDesigns.ids },
        ).filter { it.second.isNotEmpty() }
    }
    val previousWallpaper = designs.firstOrNull { it.id == previousWallpaperId }
        ?.takeIf { inUse != null && it.id != inUse }
    var restoreTarget by remember { mutableStateOf<CanvasDesign?>(null) }
    var previousVersion by remember(restoreTarget) { mutableStateOf<SavedVersion?>(null) }
    var versionLoaded by remember(restoreTarget) { mutableStateOf(false) }
    LaunchedEffect(restoreTarget) {
        val id = restoreTarget?.id ?: return@LaunchedEffect
        previousVersion = loadPreviousVersion(id)
        versionLoaded = true
    }
    restoreTarget?.let { target ->
        val effect = if (target.id == inUse) {
            if (homeActive && isWallpaperActive) "ホームとロック画面も変わります。"
            else if (homeActive) "ホーム画面も変わります。" else "ロック画面も変わります。"
        } else ""
        val version = previousVersion
        val undoRestore = version?.undoRestore ?: (target.id in restoredIds)
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(if (undoRestore) "復元を取り消しますか？" else "前の保存内容に戻しますか？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (version != null) {
                        val design = version.design
                        Text("戻り先　${design.name}")
                        if (design.updatedAtEpochMs > 0L) {
                            val savedAt = java.text.DateFormat.getDateTimeInstance(
                                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT,
                            ).format(java.util.Date(design.updatedAtEpochMs))
                            Text("保存日時　$savedAt", style = MaterialTheme.typography.bodySmall)
                        }
                        Canvas(Modifier.height(152.dp).aspectRatio(9f / 19.5f)
                            .align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp))) {
                            drawIntoCanvas { canvas ->
                                thumbnailRenderer.drawScene(
                                    canvas = canvas.nativeCanvas, width = size.width.toInt(), height = size.height.toInt(),
                                    design = design, snapshot = snapshot.withLiveSeconds(), animationTimeSec = 1.2f,
                                    selectedElementId = null, showSafeAreaGuides = false,
                                    showChargingAnimation = false,
                                )
                            }
                        }
                        if (effect.isNotEmpty()) Text(effect)
                    } else {
                        Text(if (versionLoaded) "戻せる保存内容が見つかりません" else "保存内容を読み込み中")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    version?.let(onRestore)
                    restoreTarget = null
                }, enabled = !saving && version != null) {
                    Text(if (undoRestore) "復元を取り消す" else "この内容に戻す")
                }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text("キャンセル") } },
        )
    }
    if (preview != null) {
        BackHandler { if (!saving) onBack() }
        var showClock by rememberSaveable(preview.id) { mutableStateOf(true) }
        val applied = isWallpaperActive && preview.id == activeDesignId
        val retry = !isWallpaperActive && preview.id == pendingId
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            preview.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        if (preview.id in restorableIds) {
                            TextButton(onClick = { restoreTarget = preview }, enabled = !saving) {
                                Text(if (preview.id in restoredIds) "復元を取り消す" else "前の保存に戻す")
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack, enabled = !saving) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "一覧に戻る")
                        }
                    },
                )
            },
        ) { padding ->
            WallpaperLayout(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
                artwork = {
                    Canvas(
                        Modifier.fillMaxHeight().aspectRatio(9f / 19.5f).clip(RoundedCornerShape(24.dp))
                            .lockScreenExample(showClock, snapshot.timeText),
                    ) {
                        drawIntoCanvas { canvas ->
                            thumbnailRenderer.drawScene(
                                canvas = canvas.nativeCanvas, width = size.width.toInt(), height = size.height.toInt(),
                                design = preview, snapshot = snapshot.withLiveSeconds(),
                                animationTimeSec = clock.floatValue + 1.2f, selectedElementId = null,
                                showSafeAreaGuides = false, showChargingAnimation = chargingAnimationEnabled,
                            )
                        }
                    }
                    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                },
            ) {
                ClockExampleToggle(showClock) { showClock = !showClock }
                Text(
                    if (applied) "ロック画面に設定済み" else wallpaperHint(homeActive, isWallpaperActive),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                )
                Button(
                    onClick = { if (applied) onBack() else onUse(preview) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    enabled = !saving,
                ) {
                    Text(
                        when {
                            applied -> "一覧に戻る"
                            retry -> "ロック画面の設定を再開"
                            isWallpaperActive -> "このデザインに切り替える"
                            else -> "このデザインを使う"
                        },
                        textAlign = TextAlign.Center,
                    )
                }
                if (previousWallpaper != null && preview.id == inUse) {
                    WallpaperUndoButton(previousWallpaper, !saving) {
                        onUndoWallpaperSwitch(activeDesignId, previousWallpaper.id)
                    }
                }
                TextButton(onClick = { onOpenEditor(preview) }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    Text("自分好みに編集する")
                }
            }
        }
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("壁紙を選ぶ", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = onImportDesign) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = "デザインを読み込む",
                        )
                    }
                    IconButton(onClick = onOpenSettingsInfo) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "設定とアプリについて",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = navBarBottomPadding),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(136.dp),
            state = grid,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = navBarBottomPadding + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "new_design") {
                FilledTonalButton(
                    onClick = onCreateNewClick,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("壁紙を新しく作る", Modifier.padding(start = 8.dp))
                }
            }
            if (previousWallpaper != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "undo_wallpaper_switch") {
                    WallpaperUndoButton(previousWallpaper, !saving) {
                        onUndoWallpaperSwitch(activeDesignId, previousWallpaper.id)
                    }
                }
            }
            sections.forEach { (label, group) ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
                items(group, key = { it.id }) { design ->
                    val isActive = design.id == inUse
                    DesignThumbnailCard(
                        design = design,
                        snapshot = snapshot,
                        chargingAnimationEnabled = chargingAnimationEnabled,
                        isActive = isActive,
                        badge = when {
                            isActive && isWallpaperActive -> "設定済み"
                            design.id == pendingId -> "設定を再開"
                            isActive -> "ホームで使用中"
                            else -> null
                        },
                        undoRestore = design.id in restoredIds,
                        onRestore = if (design.id in restorableIds) ({ restoreTarget = design }) else null,
                        renderer = thumbnailRenderer,
                        timeProvider = { clock.floatValue },
                        onClick = { onPreview(design) },
                        onDuplicate = { onDuplicateDesign(design.id) },
                        onExport = { onExportDesign(design) },
                        onDelete = { pendingDeleteDesign = design },
                    )
                }
            }
        }
    }

    pendingDeleteDesign?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDesign = null },
            title = { Text("デザインを削除") },
            text = { Text("「${target.name}」を削除しますか？この操作は取り消せません。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDesign(target.id)
                        pendingDeleteDesign = null
                    },
                ) {
                    Text("削除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDesign = null }) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
private fun WallpaperUndoButton(previous: CanvasDesign, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text("前の壁紙に戻す\n${previous.name}", textAlign = TextAlign.Center)
    }
}

@Composable
private fun DesignThumbnailCard(
    design: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    chargingAnimationEnabled: Boolean,
    isActive: Boolean,
    badge: String?,
    undoRestore: Boolean,
    onRestore: (() -> Unit)?,
    renderer: CanvasSceneRenderer,
    timeProvider: () -> Float,
    onClick: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isAnimated = remember(design) { SceneAnimation.frameIntervalMs(design) != null }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(9f / 16f)
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp)
                        .clip(RoundedCornerShape(12.dp)),
                ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        renderer.drawScene(
                            canvas = canvas.nativeCanvas,
                            width = size.width.toInt(),
                            height = size.height.toInt(),
                            design = design,
                            snapshot = if (isAnimated) snapshot.withLiveSeconds() else snapshot,
                            animationTimeSec = if (isAnimated) timeProvider() + 1.2f else 1.2f,
                            selectedElementId = null,
                            showSafeAreaGuides = false,
                            showChargingAnimation = chargingAnimationEnabled,
                        )
                    }
                }

                if (badge != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                        shape = RoundedCornerShape(99.dp),
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (design.animationStyle != AnimationStyle.NONE) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "アニメーションあり",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(5.dp)
                                .size(12.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = design.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (design.description.isNotBlank()) {
                        Text(
                            text = design.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "メニュー",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        if (onRestore != null) {
                            DropdownMenuItem(
                                text = { Text(if (undoRestore) "復元を取り消す" else "前の保存内容に戻す") },
                                onClick = { menuExpanded = false; onRestore() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("書き出し") },
                            leadingIcon = {
                                Icon(Icons.Outlined.FileUpload, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onExport()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("複製") },
                            leadingIcon = {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            },
                        )
                        if (design.id !in PresetDesigns.ids && !isActive) {
                            DropdownMenuItem(
                                text = {
                                    Text("削除", color = MaterialTheme.colorScheme.error)
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
