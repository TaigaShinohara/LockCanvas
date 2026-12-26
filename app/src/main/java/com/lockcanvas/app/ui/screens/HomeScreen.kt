package com.lockcanvas.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.data.SavedVersion
import com.lockcanvas.app.data.WallpaperChange
import com.lockcanvas.app.data.WallpaperTargets
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.SceneAnimation
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.PresetDesigns

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    designs: List<CanvasDesign>,
    activeDesignId: String,
    snapshot: DynamicDataSnapshot,
    chargingAnimationEnabled: Boolean,
    snackbarHostState: SnackbarHostState,
    preview: CanvasDesign?,
    onPreview: (CanvasDesign) -> Unit,
    restorableIds: Set<String>,
    restoredIds: Set<String>,
    loadPreviousVersion: suspend (String) -> SavedVersion?,
    wallpaperChange: WallpaperChange?,
    previousWallpaperId: String?,
    wallpaperTargets: WallpaperTargets,
    onRecheck: () -> Unit,
    onUndoWallpaperSwitch: (WallpaperChange) -> Unit,
    onRestore: (SavedVersion) -> Unit,
    onBack: () -> Unit,
    onUse: (CanvasDesign) -> Unit,
    pendingId: String?,
    saving: Boolean,
    pendingDraft: CanvasDesign?,
    onResumeDraft: () -> Unit,
    onDiscardDraft: (() -> Unit) -> Unit,
    onSaveDraft: (() -> Unit) -> Unit,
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

    var pendingEdit by remember(preview?.id) { mutableStateOf<(() -> Unit)?>(null) }
    val requestEdit: () -> Unit = {
        when {
            pendingDraft != null && pendingDraft.id == preview?.id -> onResumeDraft()
            pendingDraft != null -> pendingEdit = if (preview == null) onCreateNewClick else ({ onOpenEditor(preview) })
            preview != null -> onOpenEditor(preview)
            else -> onCreateNewClick()
        }
    }
    pendingEdit?.let { proceed ->
        if (pendingDraft != null) AlertDialog(
            onDismissRequest = { if (!saving) pendingEdit = null },
            title = { Text("「${pendingDraft.name}」の下書きがあります") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("下書きは1件だけ残せます。保存すると別の作品になります。")
                    TextButton(onClick = onResumeDraft, enabled = !saving) { Text("続きに戻る") }
                    TextButton(onClick = { pendingEdit = null; onSaveDraft(proceed) }, enabled = !saving) { Text("保存して進む") }
                    TextButton(onClick = { pendingEdit = null; onDiscardDraft(proceed) }, enabled = !saving) {
                        Text("破棄して進む", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingEdit = null }, enabled = !saving) { Text("キャンセル") }
            },
        )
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
            withInfiniteAnimationFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                if (frameNanos - lastNanos >= 32_000_000L) {
                    lastNanos = frameNanos
                    clock.floatValue = (frameNanos - startNanos) / 1_000_000_000f
                }
            }
        }
    }

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val isWallpaperActive = wallpaperTargets.lock
    val homeActive = wallpaperTargets.home
    val inUse = activeDesignId.takeIf { wallpaperTargets.inUse }
    val sections = remember(designs, inUse) {
        val remaining = designs.filterNot { it.id == inUse }
        listOf(
            "使用中" to designs.filter { it.id == inUse },
            "マイデザイン" to remaining.filterNot { it.id in PresetDesigns.ids }.sortedByDescending { it.updatedAtEpochMs },
            "テンプレート" to remaining.filter { it.id in PresetDesigns.ids },
        ).filter { it.second.isNotEmpty() }
    }
    val recoverable = wallpaperChange?.takeIf { it.selectedId == inUse && it.canUndo(wallpaperTargets) }
    val previousWallpaper = recoverable?.before
    // Old installs saved an id only. Offer the current gallery item for inspection,
    // without presenting it as a verified copy of the previously applied revision.
    val legacyCandidate = if (wallpaperChange == null && inUse != null && previousWallpaperId != inUse) {
        designs.firstOrNull { it.id == previousWallpaperId }
    } else null
    var confirmUndo by remember(recoverable, wallpaperTargets) { mutableStateOf(false) }
    if (confirmUndo && recoverable != null && previousWallpaper != null) {
        val current = designs.firstOrNull { it.id == activeDesignId }
        val editedSinceSwitch = previousWallpaper.id != activeDesignId &&
            designs.firstOrNull { it.id == previousWallpaper.id } != previousWallpaper
        val affected = when {
            homeActive && isWallpaperActive -> "ロック画面とホーム画面"
            homeActive -> "ホーム画面"
            else -> "ロック画面"
        }
        if (current != null) ComparisonDialog(
            onDismissRequest = { confirmUndo = false },
            title = "前の壁紙に戻しますか？",
            confirmLabel = "前の壁紙に戻す",
            enabled = !saving,
            onConfirm = {
                confirmUndo = false
                onUndoWallpaperSwitch(recoverable)
            },
        ) {
            DesignComparison(current, previousWallpaper, "現在", "戻り先",
                "${affected}を「${previousWallpaper.name}」に戻します。" +
                    if (editedSinceSwitch) "その後の編集は残し、前の版をコピーとして復元します。" else "",
            ) { drawComparisonDesign(thumbnailRenderer, it, snapshot) }
        }
    }
    var restoreTarget by remember(wallpaperTargets, activeDesignId) { mutableStateOf<CanvasDesign?>(null) }
    var previousVersion by remember(restoreTarget) { mutableStateOf<SavedVersion?>(null) }
    var versionLoaded by remember(restoreTarget) { mutableStateOf(false) }
    LaunchedEffect(restoreTarget) {
        val id = restoreTarget?.id ?: return@LaunchedEffect
        previousVersion = loadPreviousVersion(id)
        versionLoaded = true
    }
    restoreTarget?.let { target ->
        val effect = if (target.id == activeDesignId && wallpaperTargets.protectActive) {
            when {
                !wallpaperTargets.known -> "設定先を再確認してから復元してください。"
                homeActive && !isWallpaperActive -> "ホーム画面も変わります。"
                else -> wallpaperTargets.impact
            }
        } else ""
        val version = previousVersion
        val undoRestore = version?.undoRestore ?: (target.id in restoredIds)
        ComparisonDialog(
            onDismissRequest = { restoreTarget = null },
            title = if (undoRestore) "復元を取り消しますか？" else "前の保存内容に戻しますか？",
            confirmLabel = if (undoRestore) "復元を取り消す" else "前の保存を復元",
            enabled = !saving && version != null && (target.id != activeDesignId || wallpaperTargets.known),
            onConfirm = {
                version?.let(onRestore)
                restoreTarget = null
            },
        ) {
            if (version != null) {
                DesignComparison(target, version.design, "現在", "戻り先", "「${target.name}」$effect") {
                    drawComparisonDesign(thumbnailRenderer, it, snapshot)
                }
            } else {
                Text(if (versionLoaded) "戻せる保存内容が見つかりません" else "保存内容を読み込み中")
            }
        }
    }
    if (preview != null) {
        BackHandler { if (!saving) onBack() }
        var mode by rememberSaveable(preview.id) { mutableStateOf(WallpaperSurface.LOCK) }
        val example = rememberLockExample()
        var expanded by rememberSaveable(preview.id) { mutableStateOf(false) }
        val drawPreview: DrawScope.() -> Unit = {
            drawIntoCanvas { canvas ->
                thumbnailRenderer.drawScene(
                    canvas = canvas.nativeCanvas, width = size.width.toInt(), height = size.height.toInt(),
                    design = preview, snapshot = snapshot.withLiveSeconds(), surface = mode,
                    animationTimeSec = clock.floatValue + 1.2f, selectedElementId = null,
                    showSafeAreaGuides = false, showChargingAnimation = chargingAnimationEnabled,
                )
            }
        }
        if (expanded) {
            PreviewZoom(
                onClose = { expanded = false },
                modifier = Modifier.surfaceExample(mode, snapshot.timeText, example),
                draw = drawPreview,
            )
            return
        }
        val selected = preview.id == activeDesignId && designs.firstOrNull { it.id == activeDesignId } == preview
        val applied = isWallpaperActive && selected
        val retry = !isWallpaperActive && preview.id == pendingId
        var confirmApply by remember(preview, wallpaperTargets, activeDesignId) { mutableStateOf(false) }
        if (confirmApply) {
            WallpaperConfirmation(
                targets = wallpaperTargets,
                onCancel = { confirmApply = false },
                onContinue = {
                    confirmApply = false
                    onUse(preview)
                },
            )
        }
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
                        TextButton(onClick = { expanded = true }) { Text("全画面") }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack, enabled = !saving) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "一覧に戻る")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            WallpaperLayout(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
                artwork = {
                    Canvas(
                        Modifier.fillMaxHeight().aspectRatio(portraitViewport().aspect).clip(MaterialTheme.shapes.large)
                            .clickable(onClickLabel = "全画面で確認") { expanded = true }
                            .surfaceExample(mode, snapshot.timeText, example),
                        onDraw = drawPreview,
                    )
                    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                },
            ) {
                SurfacePicker(mode) { mode = it }
                if (mode == WallpaperSurface.LOCK) LockExamplePicker(example)
                val status = wallpaperTargets.previewStatus(selected, retry)
                val saved = if (preview.id in PresetDesigns.ids) "" else "作品を保存済み"
                val notApplied = wallpaperTargets.known && !retry && (!selected || !wallpaperTargets.inUse)
                Text(
                    buildList {
                        if (saved.isNotEmpty()) add(saved)
                        if (notApplied) add("壁紙には未適用")
                    }.joinToString("・").let { if (it.isEmpty()) status else "$it\n$status" },
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                Button(
                    onClick = {
                        when {
                            !wallpaperTargets.known -> onRecheck()
                            applied -> onBack()
                            retry && selected -> onUse(preview)
                            else -> confirmApply = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    enabled = !saving,
                ) {
                    Text(
                        when {
                            !wallpaperTargets.known -> "設定先を再確認"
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
                        confirmUndo = true
                    }
                }
                TextButton(onClick = requestEdit, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    Text("自分好みに編集する")
                }
                if (preview.id in restorableIds && (previousWallpaper?.id != preview.id || preview.id in restoredIds)) {
                    TextButton(onClick = { restoreTarget = preview }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                        Text(if (preview.id in restoredIds) "復元を取り消す" else "前の保存に戻す")
                    }
                }
                if (selected && legacyCandidate != null) {
                    LegacyWallpaperButton(legacyCandidate, !saving, onPreview)
                } else if (selected && wallpaperChange?.targetsBefore?.inUse == false && (applied || retry)) {
                    Text(EXTERNAL_WALLPAPER_HINT, style = MaterialTheme.typography.bodySmall)
                } else if (selected && wallpaperTargets.known && wallpaperChange?.before != null && recoverable == null) {
                    Text("端末の設定先が変わったため、前の壁紙には直接戻せません。一覧から選び直してください。",
                        style = MaterialTheme.typography.bodySmall)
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
                            imageVector = Icons.Outlined.Settings,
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
            if (!wallpaperTargets.known) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "recheck_wallpaper") {
                    Column {
                        Text(wallpaperTargets.impact)
                        TextButton(onClick = onRecheck, enabled = !saving) { Text("設定先を再確認") }
                    }
                }
            } else if (!isWallpaperActive && pendingId != null) {
                val pending = designs.firstOrNull { it.id == pendingId }
                if (pending != null) item(span = { GridItemSpan(maxLineSpan) }, key = "resume_wallpaper") {
                    Column {
                        if (homeActive && pending.id == activeDesignId) Text("ホームに反映済み・ロックは未確認")
                        TextButton(onClick = { onPreview(pending) }, enabled = !saving) {
                            Text("「${pending.name}」のロック画面設定を再開")
                        }
                    }
                }
            }
            if (pendingDraft != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "resume_draft") {
                    Button(onClick = onResumeDraft, enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("下書き「${pendingDraft.name}」の続きに戻る")
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "new_design") {
                FilledTonalButton(
                    onClick = requestEdit,
                    enabled = !saving,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("壁紙を新しく作る", Modifier.padding(start = 8.dp))
                }
            }
            if (previousWallpaper != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "undo_wallpaper_switch") {
                    WallpaperUndoButton(previousWallpaper, !saving) {
                        confirmUndo = true
                    }
                }
            }
            if (legacyCandidate != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "previous_wallpaper_candidate") {
                    LegacyWallpaperButton(legacyCandidate, !saving, onPreview)
                }
            }
            sections.forEach { (label, group) ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                }
                items(group, key = { it.id }) { design ->
                    val isActive = design.id == inUse
                    DesignThumbnailCard(
                        design = design,
                        snapshot = snapshot,
                        chargingAnimationEnabled = chargingAnimationEnabled,
                        isActive = isActive,
                        badge = when {
                            isActive && isWallpaperActive && homeActive -> "ロックとホームで使用中"
                            isActive && isWallpaperActive -> "ロックに使用中"
                            isActive -> "ホームで使用中"
                            design.id == pendingId -> "設定を再開"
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
private fun LegacyWallpaperButton(previous: CanvasDesign, enabled: Boolean, onPreview: (CanvasDesign) -> Unit) {
    TextButton(
        onClick = { onPreview(previous) }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text("以前の作品「${previous.name}」を確認", textAlign = TextAlign.Center)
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
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = if (isActive) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 16f)
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp)
                    .clip(MaterialTheme.shapes.small),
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

                if (design.animationStyle != AnimationStyle.NONE) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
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

            if (badge != null) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = design.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (LocalDensity.current.fontScale > 1.3f) 4 else 2,
                    overflow = TextOverflow.Ellipsis,
                )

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
            if (design.description.isNotBlank()) {
                Text(
                    text = design.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                )
            }
        }
    }
}
