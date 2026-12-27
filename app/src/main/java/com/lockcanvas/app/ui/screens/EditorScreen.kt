package com.lockcanvas.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.ChangeHistory
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Hexagon
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.data.WallpaperTargets
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.RuleEvaluator
import com.lockcanvas.app.engine.SceneAnimation
import com.lockcanvas.app.engine.SceneInteraction
import com.lockcanvas.app.engine.TouchPoint
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.BackgroundMode
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.BatteryGaugeStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.CanvasElement
import com.lockcanvas.app.model.ClockFaceStyle
import com.lockcanvas.app.model.ConditionalRule
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ElementFx
import com.lockcanvas.app.model.GaugeSource
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.RuleAction
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.ShapeElement
import com.lockcanvas.app.model.ShapeType
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TextFont
import com.lockcanvas.app.ui.EditorToolTab
import com.lockcanvas.app.ui.EditorUiState
import com.lockcanvas.app.ui.isFullBackground
import com.lockcanvas.app.ui.theme.EditorColorSwatches
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    state: EditorUiState,
    chargingAnimationEnabled: Boolean,
    liveSnapshot: DynamicDataSnapshot,
    snackbarHostState: SnackbarHostState,
    onApplyWallpaperClick: () -> Unit,
    onBack: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    saving: Boolean,
    wallpaperTargets: WallpaperTargets,
    onRecheck: () -> Unit,
    saveAsCopy: Boolean,
    savedDesign: CanvasDesign?,
    onRenameDesign: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleSafeAreaGuides: () -> Unit,
    onSelectElement: (String?) -> Unit,
    onInspect: (String?) -> Unit,
    onSelectToolTab: (EditorToolTab?) -> Unit,
    onBeginGesture: () -> Unit,
    onTransformGesture: (String, Float, Float, Float, Float) -> Unit,
    onEndGesture: () -> Unit,
    onAddText: (String) -> Unit,
    onAddDynamicClock: () -> Unit,
    onAddBatteryBadge: () -> Unit,
    onAddBatteryGauge: (BatteryGaugeStyle) -> Unit,
    onAddShape: (ShapeType) -> Unit,
    onAddAnalogClock: () -> Unit,
    onAddProgressRing: () -> Unit,
    onUpdateDesign: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
    onImportImage: (Uri, String?, Boolean) -> Unit,
    onUseAsBackground: (String) -> Unit,
    onAddInfoText: (String) -> Unit,
    optionalFeatures: Set<OptionalFeature>,
    onUpdateElement: (String, Boolean, (CanvasElement) -> CanvasElement) -> Unit,
    onFinishInspectorEdit: () -> Unit,
    onDuplicateElement: (String) -> Unit,
    onDeleteElement: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onBringForward: (String) -> Unit,
    onSendBackward: (String) -> Unit,
    onUpdateBackground: (Long, Long, Boolean, AnimationStyle) -> Unit,
    onAddRule: (ConditionalRule) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onSetSimulatorEnabled: (Boolean) -> Unit,
    onUpdateSimulatorValues: (Int, Boolean, Int) -> Unit,
) {
    val context = LocalContext.current
    val renderer = remember(context) { CanvasSceneRenderer(context.applicationContext) }
    DisposableEffect(renderer) {
        onDispose { renderer.clearImageCache() }
    }

    val effectiveSnapshot = remember(
        liveSnapshot,
        state.simulatorEnabled,
        state.simulatedBatteryPercent,
        state.simulatedIsCharging,
        state.simulatedHourOfDay,
    ) {
        state.effectiveSnapshot(liveSnapshot)
    }

    val effectiveDesign = remember(state.design, effectiveSnapshot) {
        RuleEvaluator.evaluate(state.design, effectiveSnapshot)
    }
    val matchedRuleIds = effectiveDesign.matchedRuleIds

    // One clock drives every animation. It is read only while drawing, so a
    // new frame repaints the canvas without recomposing the editor.
    val clock = remember { mutableFloatStateOf(0f) }
    val showChargingAnimation = chargingAnimationEnabled && effectiveSnapshot.isCharging
    // How often the design itself needs a new frame: 0 for smooth motion, the
    // seconds interval for designs that only show seconds, null when it is still.
    val ownTickMs: Long? = if (showChargingAnimation) {
        0L
    } else {
        SceneAnimation.frameIntervalMs(effectiveDesign.design)?.let { interval ->
            if (interval >= SceneAnimation.SECONDS_INTERVAL_MS) interval else 0L
        }
    }
    // Entrance replays, preview touches and taps animate for a moment only. The end
    // time is a plain holder, not state: preview touches arrive many times a second
    // and must not recompose the editor. A conflated channel wakes the clock instead.
    val transientUntilSec = remember { floatArrayOf(0f) }
    val clockWake = remember { Channel<Unit>(Channel.CONFLATED) }
    val keepAnimatingFor: (Float) -> Unit = { seconds ->
        transientUntilSec[0] = maxOf(transientUntilSec[0], clock.floatValue + seconds)
        clockWake.trySend(Unit)
    }
    val currentOwnTickMs by rememberUpdatedState(ownTickMs)
    LaunchedEffect(ownTickMs) { clockWake.trySend(Unit) }
    LaunchedEffect(Unit) {
        // The clock only runs while something moves, so a still design is no longer
        // repainted at the display's refresh rate. It resumes where it stopped.
        var lastFrameNanos = -1L
        var lastTickNanos = Long.MIN_VALUE / 2
        var pendingNanos = 0L
        while (true) {
            val ownTick = currentOwnTickMs
            val tickNanos = when {
                clock.floatValue < transientUntilSec[0] -> 0L
                ownTick != null -> ownTick * 1_000_000L
                else -> null
            }
            if (tickNanos == null) {
                clockWake.receive()
                lastFrameNanos = -1L
                continue
            }
            withInfiniteAnimationFrameNanos { frameNanos ->
                if (lastFrameNanos >= 0L) pendingNanos += frameNanos - lastFrameNanos
                lastFrameNanos = frameNanos
                if (frameNanos - lastTickNanos >= tickNanos) {
                    lastTickNanos = frameNanos
                    clock.floatValue += pendingNanos / 1_000_000_000f
                    pendingNanos = 0L
                }
            }
        }
    }

    // "Try it" mode: touches go to the design instead of the editor.
    var previewMode by rememberSaveable { mutableStateOf(false) }
    var wakeStartSec by remember { mutableFloatStateOf(-100_000f) }
    val previewTouches = remember { mutableStateListOf<PreviewTouch>() }
    val previewTaps = remember { mutableStateMapOf<String, Float>() }
    val interactionProvider: () -> SceneInteraction = {
        val now = clock.floatValue
        SceneInteraction(
            wakeElapsedSec = now - wakeStartSec,
            touches = previewTouches.map { TouchPoint(it.xFraction, it.yFraction, now - it.timeSec) },
            elementTapAges = previewTaps.mapValues { now - it.value },
        )
    }
    val addPreviewTouch: (Float, Float, String?) -> Unit = { x, y, hitId ->
        val now = clock.floatValue
        previewTouches.removeAll { now - it.timeSec > SceneAnimation.TOUCH_LIFETIME_SEC }
        previewTouches.add(PreviewTouch(x, y, now))
        if (previewTouches.size > 18) previewTouches.removeAt(0)
        if (hitId != null) previewTaps[hitId] = now
        keepAnimatingFor(maxOf(SceneAnimation.TOUCH_LIFETIME_SEC, ElementFx.TAP_DURATION_SEC) + 0.1f)
    }
    val replayEntrance: () -> Unit = {
        wakeStartSec = clock.floatValue
        keepAnimatingFor(SceneAnimation.entranceEndSec(state.design) + 0.1f)
    }
    val previewTap: (String) -> Unit = { id ->
        previewTaps[id] = clock.floatValue
        keepAnimatingFor(ElementFx.TAP_DURATION_SEC + 0.1f)
    }

    var pendingReplaceImageElementId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingImageAsBackground by rememberSaveable { mutableStateOf(false) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onImportImage(uri, pendingReplaceImageElementId, pendingImageAsBackground)
        }
        pendingReplaceImageElementId = null
        pendingImageAsBackground = false
    }

    val pickBackground: () -> Unit = {
        onFinishInspectorEdit()
        pendingReplaceImageElementId = null
        pendingImageAsBackground = true
        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val example = rememberLockExample()
    var mode by rememberSaveable { mutableStateOf(WallpaperSurface.LOCK) }
    var textDialogOpen by rememberSaveable { mutableStateOf(false) }
    var editedTextId by rememberSaveable { mutableStateOf<String?>(null) }
    var zoomOpen by remember { mutableStateOf(false) }
    var textMenuOpen by remember { mutableStateOf(false) }
    val textElements = state.design.elements.filterIsInstance<TextElement>()
    fun openTextDialog(id: String? = null) {
        onFinishInspectorEdit()
        editedTextId = id
        textDialogOpen = true
    }
    var confirmSave by remember(savedDesign, wallpaperTargets) { mutableStateOf(false) }
    var applyAfterConfirmation by remember(savedDesign, wallpaperTargets) { mutableStateOf(false) }
    var confirmApply by remember(savedDesign, wallpaperTargets) { mutableStateOf(false) }
    val canOverwrite = savedDesign != null && savedDesign.id !in PresetDesigns.ids && state.hasUnsavedChanges
    val requestSave: (Boolean) -> Unit = { apply ->
        onFinishInspectorEdit()
        if (apply && !wallpaperTargets.known) {
            onRecheck()
        } else if (canOverwrite && (apply || !saveAsCopy)) {
            applyAfterConfirmation = apply
            confirmSave = true
        } else if (apply) {
            confirmApply = true
        } else {
            onSave()
        }
    }
    var moreExpanded by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val availableWidth = configuration.screenWidthDp / LocalDensity.current.fontScale
    val compact = availableWidth < 360
    val panelHeight = (configuration.screenHeightDp * 0.44f).dp.coerceIn(140.dp, 300.dp)
    val saveLabel = when {
        saveAsCopy || state.design.id in PresetDesigns.ids -> "コピーを保存"
        canOverwrite -> "上書き保存"
        else -> "作品を保存"
    }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showAddRuleDialog by remember { mutableStateOf(false) }

    val handleBackRequest: () -> Unit = back@{
        if (saving) return@back
        if (previewMode) {
            previewMode = false
        } else if (state.activeTab != null) {
            onSelectToolTab(null)
        } else if (state.hasUnsavedChanges) {
            showUnsavedDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(onBack = handleBackRequest)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = handleBackRequest) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "戻る",
                        )
                    }
                },
                title = {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 48.dp)
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClickLabel = "名前を変更") { showRenameDialog = true }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (availableWidth < 300) {
                            Icon(Icons.Outlined.Edit, contentDescription = "名前を変更", modifier = Modifier.size(20.dp))
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = state.design.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!compact) {
                            Text(
                                text = when {
                                    state.hasUnsavedChanges -> "未保存の変更あり"
                                    state.isNew -> "新規"
                                    state.design.id in PresetDesigns.ids -> "テンプレート"
                                    else -> "保存済み"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (!previewMode || state.canUndo || state.canRedo) {
                        IconButton(onClick = onUndo, enabled = state.canUndo && !saving) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, "元に戻す")
                        }

                        IconButton(onClick = onRedo, enabled = state.canRedo && !saving) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, "やり直す")
                        }
                    }
                    TextButton(onClick = {
                        previewMode = !previewMode
                        if (previewMode) {
                            onSelectToolTab(null)
                            replayEntrance()
                        }
                    }) {
                        Text(if (previewMode) "編集に戻る" else "仕上がり")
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
                modifier = Modifier.navigationBarsPadding(),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        WallpaperLayout(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            artwork = {
                InteractiveCanvasStage(
                    state = state,
                    snapshot = effectiveSnapshot,
                    timeProvider = { clock.floatValue },
                    interactionProvider = interactionProvider,
                    liveSeconds = !state.simulatorEnabled,
                    previewMode = previewMode,
                    example = example,
                    surface = if (previewMode) mode else WallpaperSurface.ORIGINAL,
                    onInspect = onInspect,
                    onPreviewTouch = addPreviewTouch,
                    showChargingAnimation = showChargingAnimation,
                    renderer = renderer,
                    onSelectElement = onSelectElement,
                    onBeginGesture = onBeginGesture,
                    onTransformGesture = onTransformGesture,
                    onEndGesture = onEndGesture,
                )

                FilledTonalButton(
                    onClick = { zoomOpen = true },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) { Text("拡大") }
                if (state.simulatorEnabled) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 4.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    ) {
                        val chargeText = if (state.simulatedIsCharging) "充電中" else "放電中"
                        Text(
                            text = "テスト表示: ${state.simulatedBatteryPercent}%・$chargeText・${state.simulatedHourOfDay}時",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            },
        ) {
            if (state.activeTab == null) {
                if (previewMode) {
                    SurfacePicker(mode) { mode = it }
                    if (mode == WallpaperSurface.LOCK) LockExamplePicker(example)
                    if (mode != WallpaperSurface.ORIGINAL) {
                        PlacementPicker(mode, state.design) { change -> onUpdateDesign(true, change) }
                    }
                }
                val hint = when {
                    previewMode && mode == WallpaperSurface.LOCK && state.design.roomyLockContent &&
                        !state.design.hideOnLockScreen -> "大きな時計や通知と重なる場合は「標準」を選べます"
                    previewMode && mode == WallpaperSurface.LOCK -> "時計と通知の例は壁紙に保存されません"
                    previewMode -> "時計・通知・アイコンの位置は一例です"
                    state.design.elements.isEmpty() -> "写真や文字を追加してみましょう"
                    state.selectedElement != null -> "指で移動・タップで編集・2本指で拡大縮小"
                    state.showSafeAreaGuides -> "タップで編集・指で移動。帯は時計と通知の目安です"
                    else -> "タップで編集・指で移動"
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (wallpaperTargets.home || !wallpaperTargets.known) {
                    Text(
                        if (wallpaperTargets.known) "保存だけなら壁紙は変わりません。設定するとホームにも反映されます。"
                        else "設定先が不明です。作品は保存できます。",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                }
                WallpaperEditorActions(
                    stacked = compact,
                    saveLabel = saveLabel,
                    applyLabel = when {
                        !wallpaperTargets.known -> "設定先を再確認"
                        canOverwrite -> "上書きして壁紙に設定"
                        state.hasUnsavedChanges || state.isNew -> "保存して壁紙に設定"
                        else -> "壁紙に設定"
                    },
                    enabled = !saving,
                    onSave = { requestSave(false) },
                    onApply = { requestSave(true) },
                )
                if (previewMode && mode == WallpaperSurface.LOCK) {
                    LockReviewEntry(
                        state.design, effectiveSnapshot, showChargingAnimation, example, renderer,
                        enabled = !saving, update = onUpdateDesign,
                    ) { manual ->
                        PhotoAdjustments(state.design, onUpdateDesign, onFinishInspectorEdit, manual)
                    }
                } else if (previewMode) PhotoAdjustments(state.design, onUpdateDesign, onFinishInspectorEdit)
            }

            // Expandable Tool Panel above Dock (Progressive Disclosure)
            AnimatedVisibility(
                visible = state.activeTab != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                val tab = state.activeTab ?: return@AnimatedVisibility
                key(tab, state.selectedElementId.takeIf { tab == EditorToolTab.EDIT }) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = panelHeight),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                TextButton(onClick = { onSelectToolTab(null) }) { Text("完了") }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                when (tab) {
                                    EditorToolTab.ADD -> AddElementPanel(
                                        onAddText = { openTextDialog() },
                                        onAddDynamicClock = onAddDynamicClock,
                                        onAddBatteryBadge = onAddBatteryBadge,
                                        onAddBatteryGauge = onAddBatteryGauge,
                                        onAddShape = onAddShape,
                                        onAddAnalogClock = onAddAnalogClock,
                                        onAddProgressRing = onAddProgressRing,
                                        onAddInfoText = onAddInfoText,
                                        optionalFeatures = optionalFeatures,
                                        onPickBackground = pickBackground,
                                        onPickImage = {
                                            pendingReplaceImageElementId = null
                                            pendingImageAsBackground = false
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                ),
                                            )
                                        },
                                    )
                                    EditorToolTab.EDIT -> ElementInspectorPanel(
                                        element = state.selectedElement,
                                        onEditText = { openTextDialog(it) },
                                        onUpdateElement = onUpdateElement,
                                        onFinishInspectorEdit = onFinishInspectorEdit,
                                        onReplaceImage = { elementId ->
                                            pendingReplaceImageElementId = elementId
                                            pendingImageAsBackground = false
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                ),
                                            )
                                        },
                                        onUseAsBackground = onUseAsBackground,
                                        optionalFeatures = optionalFeatures,
                                        onReplayEntrance = replayEntrance,
                                        onPreviewTap = previewTap,
                                        onBringForward = onBringForward,
                                        onSendBackward = onSendBackward,
                                        onDuplicate = onDuplicateElement,
                                        onDelete = onDeleteElement,
                                    )
                                    EditorToolTab.BACKGROUND -> BackgroundAnimationPanel(
                                        onPickBackground = pickBackground,
                                        onDelete = onDeleteElement,
                                        state = state,
                                        onUpdateBackground = onUpdateBackground,
                                        onUpdateDesign = onUpdateDesign,
                                        onFinishEdit = onFinishInspectorEdit,
                                        onPreviewTouch = { addPreviewTouch(0.5f, 0.5f, null) },
                                    )
                                    EditorToolTab.RULES -> ConditionalRulesPanel(
                                        state = state,
                                        matchedRuleIds = matchedRuleIds,
                                        onSetSimulatorEnabled = onSetSimulatorEnabled,
                                        onUpdateSimulatorValues = onUpdateSimulatorValues,
                                        onToggleRule = onToggleRule,
                                        onDeleteRule = onDeleteRule,
                                        onOpenAddRule = { showAddRuleDialog = true },
                                    )
                                    EditorToolTab.LAYERS -> LayersPanel(
                                        elements = state.design.elements,
                                        selectedElementId = state.selectedElementId,
                                        onSelect = onSelectElement,
                                        onToggleVisibility = onToggleVisibility,
                                        onBringForward = onBringForward,
                                        onSendBackward = onSendBackward,
                                        onDelete = onDeleteElement,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!previewMode) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DockTabItem(Icons.Outlined.Image, "写真", false, onClick = pickBackground)
                    DockTabItem(Icons.Outlined.Palette, "背景", state.activeTab == EditorToolTab.BACKGROUND) {
                        onSelectToolTab(EditorToolTab.BACKGROUND)
                    }
                    Box {
                        DockTabItem(Icons.Outlined.TextFields, "文字", false) {
                            if (textElements.isEmpty()) openTextDialog() else textMenuOpen = true
                        }
                        DropdownMenu(expanded = textMenuOpen, onDismissRequest = { textMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("文字を追加") },
                                onClick = {
                                    textMenuOpen = false
                                    openTextDialog()
                                },
                            )
                            captionTargets(textElements).forEach { target ->
                                val element = target.element
                                Row(
                                    Modifier.width(266.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val highlighted = remember(state.design, element.id) {
                                        state.design.copy(elements = state.design.elements.map {
                                            if (it is TextElement && it.id != element.id) it.copy(alpha = it.alpha * .18f) else it
                                        })
                                    }
                                    DesignThumbnail(106.dp, element) {
                                        drawComparisonDesign(renderer, highlighted, effectiveSnapshot, element.id)
                                    }
                                    Column(
                                        Modifier.weight(1f).clickable {
                                            textMenuOpen = false
                                            onInspect(element.id)
                                            openTextDialog(element.id)
                                        }.padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                                    ) {
                                        Text(target.location, style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary)
                                        Text("「${target.label}」を編集", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            CaptionColor(element.colorArgb)
                                            Text(" ・ ${(element.fontSizeSp * element.scale).roundToInt()}",
                                                style = MaterialTheme.typography.bodySmall)
                                            if (!element.visible) Text(" 非表示", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    DockTabItem(Icons.Outlined.AddBox, "パーツ", state.activeTab == EditorToolTab.ADD) {
                        onSelectToolTab(EditorToolTab.ADD)
                    }
                    Box {
                        DockTabItem(
                            icon = Icons.Rounded.MoreVert,
                            label = "その他",
                            selected = state.activeTab == EditorToolTab.RULES || state.activeTab == EditorToolTab.LAYERS,
                            hasIndicator = matchedRuleIds.isNotEmpty() || state.simulatorEnabled,
                        ) { moreExpanded = true }
                        DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                            if (state.selectedElement != null) {
                                DropdownMenuItem(
                                    text = { Text("選んだパーツを編集") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = {
                                        moreExpanded = false
                                        onSelectToolTab(EditorToolTab.EDIT)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (state.showSafeAreaGuides) "ガイドを隠す" else "ガイドを表示") },
                                leadingIcon = { Icon(Icons.Outlined.GridOn, null) },
                                onClick = {
                                    moreExpanded = false
                                    onToggleSafeAreaGuides()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("条件で自動切替") },
                                leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                                onClick = {
                                    moreExpanded = false
                                    onSelectToolTab(EditorToolTab.RULES)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("パーツの重なり順") },
                                leadingIcon = { Icon(Icons.Outlined.Layers, null) },
                                onClick = {
                                    moreExpanded = false
                                    onSelectToolTab(EditorToolTab.LAYERS)
                                },
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }

    if (zoomOpen) {
        PreviewZoom(
            { zoomOpen = false },
            focus = if (previewMode) null else state.selectedElement as? TextElement,
            modifier = if (previewMode) Modifier.surfaceExample(mode, effectiveSnapshot.timeText, example) else Modifier,
        ) {
            drawComparisonDesign(
                renderer, state.design, effectiveSnapshot, if (previewMode) null else state.selectedElementId,
                if (previewMode) mode else WallpaperSurface.ORIGINAL,
                showChargingAnimation = previewMode && showChargingAnimation,
            )
        }
    }
    if (textDialogOpen) {
        val editedText = textElements.firstOrNull { it.id == editedTextId }
        val editing = editedTextId != null
        var input by rememberSaveable(editedTextId) { mutableStateOf(editedText?.text.orEmpty()) }
        val focus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { textDialogOpen = false },
            title = {
                val location = captionTargets(textElements).firstOrNull { it.element.id == editedTextId }?.location
                Text(if (location == null) "文字を追加" else "文字を編集（$location）", style = MaterialTheme.typography.titleMedium)
            },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("好きな言葉を入力") },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    maxLines = 4,
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            },
            confirmButton = {
                TextButton(
                    enabled = if (editing) editedText != null && input != editedText.text else input.isNotBlank(),
                    onClick = {
                        if (editedText != null) {
                            onUpdateElement(editedText.id, true) { element ->
                                if (element is TextElement) element.copy(text = input) else element
                            }
                        } else {
                            onAddText(input)
                        }
                        textDialogOpen = false
                    },
                ) { Text(if (editing) "変更を反映" else "追加") }
            },
            dismissButton = {
                TextButton(onClick = { textDialogOpen = false }) { Text("キャンセル") }
            },
        )
    }

    if (confirmApply) {
        WallpaperConfirmation(
            targets = wallpaperTargets,
            onCancel = { confirmApply = false },
            onContinue = {
                confirmApply = false
                onApplyWallpaperClick()
            },
        )
    }

    if (confirmSave && savedDesign != null) {
        val notice = "「${savedDesign.name}」の直前の保存内容を残します。" +
            if (applyAfterConfirmation) wallpaperTargets.impact else "壁紙は変わりません。"
        ComparisonDialog(
            onDismissRequest = { confirmSave = false },
            title = if (applyAfterConfirmation) "上書きして壁紙に設定" else "上書き保存しますか？",
            confirmLabel = if (applyAfterConfirmation) "上書きして設定" else "上書きする",
            enabled = !saving,
            onConfirm = {
                confirmSave = false
                if (applyAfterConfirmation) onApplyWallpaperClick() else onSave()
            },
        ) {
            val extra = if (applyAfterConfirmation && !wallpaperTargets.inUse) {
                EXTERNAL_WALLPAPER_HINT
            } else ""
            DesignComparison(savedDesign, state.design.copy(updatedAtEpochMs = 0L), "保存済み", "保存後", notice, extra) {
                drawComparisonDesign(renderer, it, effectiveSnapshot)
            }
        }
    }

    if (showRenameDialog) {
        var nameInput by remember(state.design.name) { mutableStateOf(state.design.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("デザイン名を変更") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("デザイン名") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDesign(nameInput)
                        showRenameDialog = false
                    },
                ) {
                    Text("変更")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("キャンセル")
                }
            },
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("変更を保存しますか？") },
            text = {
                Column {
                    Text("下書きのまま残すと次回起動時に再開できます。")
                    TextButton(onClick = { showUnsavedDialog = false; onBack() }) {
                        Text("下書きを残して戻る")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnsavedDialog = false
                        requestSave(false)
                    },
                ) {
                    Text(saveLabel)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showUnsavedDialog = false
                            onDiscard()
                        },
                    ) {
                        Text("破棄", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { showUnsavedDialog = false }) {
                        Text("キャンセル")
                    }
                }
            },
        )
    }

    if (showAddRuleDialog) {
        AddRuleDialog(
            elements = state.design.elements,
            onDismiss = { showAddRuleDialog = false },
            onAddRule = { rule ->
                onAddRule(rule)
                showAddRuleDialog = false
            },
        )
    }
}

@Composable
private fun InteractiveCanvasStage(
    state: EditorUiState,
    snapshot: DynamicDataSnapshot,
    timeProvider: () -> Float,
    interactionProvider: () -> SceneInteraction,
    liveSeconds: Boolean,
    previewMode: Boolean,
    surface: WallpaperSurface,
    example: LockExample,
    onPreviewTouch: (Float, Float, String?) -> Unit,
    showChargingAnimation: Boolean,
    renderer: CanvasSceneRenderer,
    onSelectElement: (String?) -> Unit,
    onInspect: (String?) -> Unit,
    onBeginGesture: () -> Unit,
    onTransformGesture: (String, Float, Float, Float, Float) -> Unit,
    onEndGesture: () -> Unit,
) {
    val latestSurface by rememberUpdatedState(surface)
    val latestPreviewMode by rememberUpdatedState(previewMode)
    val latestState by rememberUpdatedState(state)
    val latestSnapshot by rememberUpdatedState(snapshot)
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .aspectRatio(portraitViewport().aspect),
        shape = MaterialTheme.shapes.large,
        color = Color.Black,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
            modifier = Modifier
                .fillMaxSize()
                .surfaceExample(surface, snapshot.timeText, example)
                .onSizeChanged { stageSize = it }
                .pointerInput(renderer) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val w = stageSize.width
                        val h = stageSize.height
                        if (w <= 0 || h <= 0) return@awaitEachGesture

                        val hit = renderer.hitTestElement(
                            touchX = downPos.x,
                            touchY = downPos.y,
                            width = w,
                            height = h,
                            design = latestState.design,
                            snapshot = latestSnapshot,
                            editing = !latestPreviewMode, surface = latestSurface,
                            selectedId = latestState.selectedElementId,
                        )
                        if (latestPreviewMode) {
                            onPreviewTouch(downPos.x / w, downPos.y / h, hit?.id)
                            var lastTrailMs = down.uptimeMillis
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.pressed } ?: break
                                if (change.uptimeMillis - lastTrailMs >= 70L) {
                                    lastTrailMs = change.uptimeMillis
                                    onPreviewTouch(change.position.x / w, change.position.y / h, null)
                                }
                                change.consume()
                            }
                            return@awaitEachGesture
                        }
                        var activeId = hit?.id ?: latestState.selectedElementId
                        var gestureStarted = false
                        var totalMovement = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 0) break

                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            val rotation = event.calculateRotation()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            totalMovement += pan.getDistance()

                            val hasTransform = pressedCount >= 2 &&
                                (abs(zoom - 1f) > 0.005f || abs(rotation) > 0.3f)
                            val hasDrag = totalMovement > viewConfiguration.touchSlop

                            if (!gestureStarted && (hasDrag || hasTransform)) {
                                if (hit != null) {
                                    activeId = hit.id
                                    onSelectElement(hit.id)
                                }
                                if (activeId != null) {
                                    gestureStarted = true
                                    onBeginGesture()
                                }
                            }

                            if (gestureStarted && activeId != null) {
                                val dxFrac = pan.x / w.toFloat()
                                val dyFrac = pan.y / h.toFloat()
                                val appliedZoom = if (pressedCount >= 2) zoom else 1f
                                val appliedRot = if (pressedCount >= 2) rotation else 0f
                                if (dxFrac != 0f || dyFrac != 0f || appliedZoom != 1f || appliedRot != 0f) {
                                    onTransformGesture(
                                        activeId,
                                        dxFrac,
                                        dyFrac,
                                        appliedZoom,
                                        appliedRot,
                                    )
                                }
                                event.changes.forEach { it.consume() }
                            } else if (centroid != Offset.Unspecified && pressedCount >= 2) {
                                event.changes.forEach { it.consume() }
                            }
                        }

                        if (gestureStarted) {
                            onEndGesture()
                        } else {
                            onInspect(hit?.id)
                        }
                    }
                },
        ) {
            drawIntoCanvas { canvas ->
                renderer.drawScene(
                    canvas = canvas.nativeCanvas,
                    width = size.width.toInt(),
                    height = size.height.toInt(),
                    design = state.design, surface = surface,
                    snapshot = if (liveSeconds) snapshot.withLiveSeconds() else snapshot,
                    animationTimeSec = timeProvider(),
                    selectedElementId = if (previewMode) null else state.selectedElementId,
                    showSafeAreaGuides = state.showSafeAreaGuides && !previewMode,
                    showChargingAnimation = showChargingAnimation,
                    interaction = interactionProvider(),
                )
            }

            // Center Snap Guide Lines
            val snapColor = Color(0xCC64D2FF)
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
            if (state.snapGuideX) {
                drawLine(
                    color = snapColor,
                    start = Offset(size.width * 0.5f, 0f),
                    end = Offset(size.width * 0.5f, size.height),
                    strokeWidth = 2f,
                    pathEffect = dashEffect,
                )
            }
            if (state.snapGuideY) {
                drawLine(
                    color = snapColor,
                    start = Offset(0f, size.height * 0.5f),
                    end = Offset(size.width, size.height * 0.5f),
                    strokeWidth = 2f,
                    pathEffect = dashEffect,
                )
            }
        }

        }
    }
}

@Composable
private fun DockTabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    hasIndicator: Boolean = false,
    onClick: () -> Unit,
) {
    val iconTint = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelTint = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .widthIn(min = 56.dp)
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent,
                )
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            if (hasIndicator) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelTint,
            maxLines = 1,
        )
    }
}

@Composable
private fun AddElementPanel(
    onAddText: () -> Unit,
    onAddDynamicClock: () -> Unit,
    onAddBatteryBadge: () -> Unit,
    onAddBatteryGauge: (BatteryGaugeStyle) -> Unit,
    onAddShape: (ShapeType) -> Unit,
    onAddAnalogClock: () -> Unit,
    onAddProgressRing: () -> Unit,
    onPickImage: () -> Unit,
    onPickBackground: () -> Unit,
    onAddInfoText: (String) -> Unit,
    optionalFeatures: Set<OptionalFeature>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "文字・時計・写真",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickAddTile(Icons.Outlined.TextFields, "テキスト", onAddText)
            QuickAddTile(Icons.Outlined.Schedule, "時計・日付", onAddDynamicClock)
            QuickAddTile(Icons.Outlined.AccessTime, "アナログ時計", onAddAnalogClock)
            QuickAddTile(Icons.Outlined.WavingHand, "あいさつ") { onAddInfoText("{greeting}") }
            QuickAddTile(Icons.Outlined.BatteryChargingFull, "電池バッジ", onAddBatteryBadge)
            QuickAddTile(Icons.Outlined.Image, "画像を追加", onPickImage)
            QuickAddTile(Icons.Outlined.Wallpaper, "背景に写真", onPickBackground)
        }

        Text(
            "時計を追加するとスマホの時計と両方表示されます",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "予定と天気",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickAddTile(Icons.Outlined.Schedule, "次の予定") { onAddInfoText("{next_event}") }
            QuickAddTile(Icons.Outlined.Schedule, "予定まで") { onAddInfoText("次の予定 {countdown}") }
            QuickAddTile(Icons.Outlined.AutoAwesome, "気温") { onAddInfoText("気温 {weather_temp}") }
        }
        InfoFeatureHint(
            needsCalendar = OptionalFeature.WALLPAPER_CALENDAR !in optionalFeatures,
            needsWeather = OptionalFeature.WALLPAPER_WEATHER !in optionalFeatures,
        )

        Text(
            text = "電池のバーと図形",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickAddTile(Icons.Outlined.BatteryChargingFull, "電池バー") {
                onAddBatteryGauge(BatteryGaugeStyle.BAR)
            }
            QuickAddTile(Icons.Outlined.AutoAwesome, "円形ゲージ") {
                onAddBatteryGauge(BatteryGaugeStyle.CIRCULAR)
            }
            QuickAddTile(Icons.Outlined.DonutLarge, "今日の進み", onAddProgressRing)
            QuickAddTile(Icons.Outlined.StarBorder, "星") { onAddShape(ShapeType.STAR) }
            QuickAddTile(Icons.Outlined.FavoriteBorder, "ハート") { onAddShape(ShapeType.HEART) }
            QuickAddTile(Icons.Outlined.AddBox, "角丸四角") {
                onAddShape(ShapeType.RECTANGLE)
            }
            QuickAddTile(Icons.Outlined.AddBox, "円") {
                onAddShape(ShapeType.CIRCLE)
            }
            QuickAddTile(Icons.Outlined.AddBox, "カプセル形") {
                onAddShape(ShapeType.PILL)
            }
            QuickAddTile(Icons.Outlined.ChangeHistory, "三角") { onAddShape(ShapeType.TRIANGLE) }
            QuickAddTile(Icons.Outlined.Hexagon, "六角形") { onAddShape(ShapeType.HEXAGON) }
            QuickAddTile(Icons.Outlined.Diamond, "ひし形") { onAddShape(ShapeType.DIAMOND) }
        }
    }
}

@Composable
private fun InfoFeatureHint(needsCalendar: Boolean, needsWeather: Boolean) {
    val names = listOfNotNull("予定".takeIf { needsCalendar }, "天気".takeIf { needsWeather })
    if (names.isEmpty()) return
    Text(
        text = "ロック画面に出すには、設定で「壁紙に${names.joinToString("・")}」の表示をオンにしてください",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun QuickAddTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 86.dp)
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ElementInspectorPanel(
    element: CanvasElement?,
    onEditText: (String) -> Unit,
    onUpdateElement: (String, Boolean, (CanvasElement) -> CanvasElement) -> Unit,
    onFinishInspectorEdit: () -> Unit,
    onReplaceImage: (String) -> Unit,
    onUseAsBackground: (String) -> Unit,
    optionalFeatures: Set<OptionalFeature>,
    onReplayEntrance: () -> Unit,
    onPreviewTap: (String) -> Unit,
    onBringForward: (String) -> Unit,
    onSendBackward: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (element == null) {
        Text(
            text = "上の画面でパーツをタップして選ぶと、ここで見た目と動きを変えられます。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }

    if (element is TextElement) {
        Text(element.text.ifBlank { "空の文字" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
        OutlinedButton(onClick = { onEditText(element.id) }, modifier = Modifier.fillMaxWidth()) {
            Text("文字を編集")
        }

        ColorSwatchRow(
            label = "文字色",
            colors = EditorColorSwatches.foregroundColors,
            selectedArgb = element.colorArgb,
            onSelect = { argb ->
                onUpdateElement(element.id, true) { el ->
                    if (el is TextElement) el.copy(colorArgb = argb) else el
                }
            },
        )

        LabeledSlider(
            label = "文字サイズ",
            valueText = "${element.fontSizeSp.roundToInt()}",
            value = element.fontSizeSp,
            valueRange = 10f..140f,
            onValueChangeFinished = onFinishInspectorEdit,
            onValueChange = { sp ->
                onUpdateElement(element.id, false) { el ->
                    if (el is TextElement) el.copy(fontSizeSp = sp) else el
                }
            },
        )

        var detailed by rememberSaveable(element.id) { mutableStateOf(false) }
        OutlinedButton(onClick = { detailed = !detailed }, modifier = Modifier.fillMaxWidth()) {
            Text(if (detailed) "詳しい設定を閉じる" else "詳しく設定する")
        }
        if (!detailed) return
    }

    // Quick Action Strip
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SmallActionChip(Icons.Rounded.ArrowUpward, "前面へ") { onBringForward(element.id) }
        SmallActionChip(Icons.Rounded.ArrowDownward, "背面へ") { onSendBackward(element.id) }
        SmallActionChip(Icons.Outlined.ContentCopy, "複製") { onDuplicate(element.id) }
        SmallActionChip(
            icon = Icons.Outlined.DeleteOutline,
            label = "削除",
            tint = MaterialTheme.colorScheme.error,
        ) { onDelete(element.id) }
    }

    // Two pages keep each one short: how it looks, and how it moves.
    var page by rememberSaveable { mutableIntStateOf(0) }
    InspectorPageTabs(
        page = page,
        hasFx = !element.fx.isDefault,
        onSelect = { page = it },
    )
    if (page == 1) {
        ElementMotionSection(
            element = element,
            tiltEnabled = OptionalFeature.TILT in optionalFeatures,
            onUpdateElement = onUpdateElement,
            onFinishInspectorEdit = onFinishInspectorEdit,
            onReplayEntrance = onReplayEntrance,
            onPreviewTap = onPreviewTap,
        )
        return
    }

    // Type-specific properties
    when (element) {
        is TextElement -> {
            // Dynamic Token Insert Chips (display names in plain words; the token is inserted)
            Text(
                text = "下のボタンを押すと、ロック画面で自動的に変わる文字を入れられます。上の欄に {battery} のような記号が見えたら、それが自動で置き換わる合図です",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "{time}" to "今の時刻",
                    "{date}" to "今日の日付",
                    "{weekday}" to "曜日",
                    "{battery}" to "電池残量（%）",
                    "{charging_status}" to "充電中かどうか",
                    "{next_event}" to "次の予定",
                    "{countdown}" to "予定までの時間",
                    "{weather_temp}" to "気温",
                    "{greeting}" to "あいさつ",
                    "{second}" to "秒",
                    "{day_progress}" to "今日の経過（%）",
                    "{year_left}" to "今年の残り日数",
                ).forEach { (token, displayName) ->
                    FilterChip(
                        selected = element.text.contains(token),
                        onClick = {
                            onUpdateElement(element.id, true) { el ->
                                if (el is TextElement) {
                                    val nextText = if (el.text.isBlank()) token else "${el.text} $token"
                                    el.copy(text = nextText, dynamicTemplate = true)
                                } else {
                                    el
                                }
                            }
                        },
                        label = { Text(displayName, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            InfoFeatureHint(
                needsCalendar = OptionalFeature.WALLPAPER_CALENDAR !in optionalFeatures &&
                    ("{next_event}" in element.text || "{countdown}" in element.text),
                needsWeather = OptionalFeature.WALLPAPER_WEATHER !in optionalFeatures &&
                    "{weather_temp}" in element.text,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.FormatBold, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("太字", style = MaterialTheme.typography.bodyMedium)
                }
                Switch(
                    checked = element.bold,
                    onCheckedChange = { bold ->
                        onUpdateElement(element.id, true) { el ->
                            if (el is TextElement) el.copy(bold = bold) else el
                        }
                    },
                )
            }

            Text("書体", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    TextFont.SANS to "ゴシック",
                    TextFont.SERIF to "明朝",
                    TextFont.LIGHT to "ほそい",
                    TextFont.CONDENSED to "スリム",
                    TextFont.MONO to "等幅",
                    TextFont.CURSIVE to "手書き風",
                ).forEach { (font, label) ->
                    FilterChip(
                        selected = element.font == font,
                        onClick = {
                            onUpdateElement(element.id, true) { el ->
                                if (el is TextElement) el.copy(font = font) else el
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }

            AdvancedSection(title = "もっと飾る（光・間隔・グラデーション）") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(element.contrastShadow, role = Role.Switch) { checked ->
                            onUpdateElement(element.id, true) { el ->
                                if (el is TextElement) el.copy(contrastShadow = checked) else el
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("文字の影を強くする", Modifier.weight(1f))
                    Switch(checked = element.contrastShadow, onCheckedChange = null)
                }
                if (element.contrastShadow) Text(
                    "ネオンを調整すると通常の影に戻ります", style = MaterialTheme.typography.bodySmall,
                )
                LabeledSlider(
                    label = "ネオンのように光らせる",
                    valueText = if (element.glowDp <= 0f) "なし" else "${element.glowDp.roundToInt()}",
                    value = element.glowDp,
                    valueRange = 0f..24f,
                    onValueChangeFinished = onFinishInspectorEdit,
                    onValueChange = { v ->
                        onUpdateElement(element.id, false) { el ->
                            if (el is TextElement) el.copy(glowDp = if (v < 1f) 0f else v, contrastShadow = false) else el
                        }
                    },
                )
                LabeledSlider(
                    label = "文字の間隔",
                    valueText = "${(element.letterSpacing * 100).roundToInt()}",
                    value = element.letterSpacing,
                    valueRange = 0f..0.5f,
                    onValueChangeFinished = onFinishInspectorEdit,
                    onValueChange = { v ->
                        onUpdateElement(element.id, false) { el ->
                            if (el is TextElement) el.copy(letterSpacing = v) else el
                        }
                    },
                )
                FreeColorRow(
                    label = "グラデーション（下側の色）",
                    colors = EditorColorSwatches.foregroundColors,
                    selectedArgb = element.gradientColorArgb,
                    autoLabel = "なし",
                    onSelect = { argb ->
                        onUpdateElement(element.id, true) { el ->
                            if (el is TextElement) el.copy(gradientColorArgb = argb) else el
                        }
                    },
                )
            }
        }

        is BatteryGaugeElement -> {
            Text("何を表すゲージ？", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    GaugeSource.BATTERY to "電池残量",
                    GaugeSource.DAY_PROGRESS to "今日の進み",
                    GaugeSource.YEAR_PROGRESS to "今年の進み",
                    GaugeSource.HOUR_PROGRESS to "この1時間",
                    GaugeSource.MINUTE_PROGRESS to "この1分",
                ).forEach { (source, label) ->
                    FilterChip(
                        selected = element.source == source,
                        onClick = {
                            onUpdateElement(element.id, true) { el ->
                                if (el is BatteryGaugeElement) el.copy(source = source) else el
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = element.style == BatteryGaugeStyle.BAR,
                    onClick = {
                        onUpdateElement(element.id, true) { el ->
                            if (el is BatteryGaugeElement) {
                                el.copy(
                                    style = BatteryGaugeStyle.BAR,
                                    widthFraction = 0.60f,
                                    heightFraction = 0.04f,
                                )
                            } else el
                        }
                    },
                    label = { Text("バー型") },
                )
                FilterChip(
                    selected = element.style == BatteryGaugeStyle.CIRCULAR,
                    onClick = {
                        onUpdateElement(element.id, true) { el ->
                            if (el is BatteryGaugeElement) {
                                el.copy(
                                    style = BatteryGaugeStyle.CIRCULAR,
                                    widthFraction = 0.40f,
                                    heightFraction = 0.20f,
                                )
                            } else el
                        }
                    },
                    label = { Text("円形ゲージ") },
                )
                FilterChip(
                    selected = element.showLabel,
                    onClick = {
                        onUpdateElement(element.id, true) { el ->
                            if (el is BatteryGaugeElement) el.copy(showLabel = !el.showLabel) else el
                        }
                    },
                    label = { Text("%表示") },
                )
            }

            ColorSwatchRow(
                label = "ゲージ色",
                colors = EditorColorSwatches.foregroundColors,
                selectedArgb = element.activeColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is BatteryGaugeElement) el.copy(activeColorArgb = argb) else el
                    }
                },
            )
        }

        is ShapeElement -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    ShapeType.RECTANGLE to "四角",
                    ShapeType.CIRCLE to "円",
                    ShapeType.PILL to "ピル",
                    ShapeType.STAR to "星",
                    ShapeType.HEART to "ハート",
                    ShapeType.TRIANGLE to "三角",
                    ShapeType.HEXAGON to "六角形",
                    ShapeType.DIAMOND to "ひし形",
                ).forEach { (shapeType, label) ->
                    FilterChip(
                        selected = element.shapeType == shapeType,
                        onClick = {
                            onUpdateElement(element.id, true) { el ->
                                if (el is ShapeElement) el.copy(shapeType = shapeType) else el
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }

            LabeledSlider(
                label = "幅",
                valueText = "${(element.widthFraction * 100).roundToInt()}%",
                value = element.widthFraction,
                valueRange = 0.12f..0.95f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { w ->
                    onUpdateElement(element.id, false) { el ->
                        if (el is ShapeElement) el.copy(widthFraction = w) else el
                    }
                },
            )
            LabeledSlider(
                label = "高さ",
                valueText = "${(element.heightFraction * 100).roundToInt()}%",
                value = element.heightFraction,
                valueRange = 0.03f..0.60f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { h ->
                    onUpdateElement(element.id, false) { el ->
                        if (el is ShapeElement) el.copy(heightFraction = h) else el
                    }
                },
            )
            ColorSwatchRow(
                label = "塗りつぶし",
                allowAlpha = true,
                colors = EditorColorSwatches.shapeFillColors,
                selectedArgb = element.fillColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is ShapeElement) el.copy(fillColorArgb = argb) else el
                    }
                },
            )
            ColorSwatchRow(
                label = "枠線色",
                colors = EditorColorSwatches.foregroundColors,
                selectedArgb = element.strokeColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is ShapeElement) el.copy(strokeColorArgb = argb) else el
                    }
                },
            )
            AdvancedSection(title = "もっと飾る（光・グラデーション）") {
                LabeledSlider(
                    label = "まわりを光らせる",
                    valueText = if (element.glowDp <= 0f) "なし" else "${element.glowDp.roundToInt()}",
                    value = element.glowDp,
                    valueRange = 0f..32f,
                    onValueChangeFinished = onFinishInspectorEdit,
                    onValueChange = { v ->
                        onUpdateElement(element.id, false) { el ->
                            if (el is ShapeElement) el.copy(glowDp = if (v < 1f) 0f else v) else el
                        }
                    },
                )
                FreeColorRow(
                    label = "グラデーション（下側の色）",
                    colors = EditorColorSwatches.foregroundColors,
                    selectedArgb = element.fillColor2Argb,
                    autoLabel = "なし",
                    allowAlpha = true,
                    onSelect = { argb ->
                        onUpdateElement(element.id, true) { el ->
                            if (el is ShapeElement) el.copy(fillColor2Argb = argb) else el
                        }
                    },
                )
            }
        }

        is AnalogClockElement -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    ClockFaceStyle.MINIMAL to "針だけ",
                    ClockFaceStyle.TICKS to "目盛り",
                    ClockFaceStyle.NUMERALS to "数字",
                ).forEach { (face, label) ->
                    FilterChip(
                        selected = element.faceStyle == face,
                        onClick = {
                            onUpdateElement(element.id, true) { el ->
                                if (el is AnalogClockElement) el.copy(faceStyle = face) else el
                            }
                        },
                        label = { Text(label) },
                    )
                }
                FilterChip(
                    selected = element.showSeconds,
                    onClick = {
                        onUpdateElement(element.id, true) { el ->
                            if (el is AnalogClockElement) el.copy(showSeconds = !el.showSeconds) else el
                        }
                    },
                    label = { Text("秒針") },
                )
            }
            LabeledSlider(
                label = "大きさ",
                valueText = "${(element.sizeFraction * 100).roundToInt()}%",
                value = element.sizeFraction,
                valueRange = 0.2f..0.95f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { v ->
                    onUpdateElement(element.id, false) { el ->
                        if (el is AnalogClockElement) el.copy(sizeFraction = v) else el
                    }
                },
            )
            ColorSwatchRow(
                label = "針の色",
                colors = EditorColorSwatches.foregroundColors,
                selectedArgb = element.handColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is AnalogClockElement) el.copy(handColorArgb = argb) else el
                    }
                },
            )
            ColorSwatchRow(
                label = "秒針の色",
                colors = EditorColorSwatches.foregroundColors,
                selectedArgb = element.accentColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is AnalogClockElement) el.copy(accentColorArgb = argb) else el
                    }
                },
            )
            ColorSwatchRow(
                label = "文字盤の色",
                allowAlpha = true,
                colors = EditorColorSwatches.shapeFillColors,
                selectedArgb = element.faceColorArgb,
                onSelect = { argb ->
                    onUpdateElement(element.id, true) { el ->
                        if (el is AnalogClockElement) el.copy(faceColorArgb = argb) else el
                    }
                },
            )
        }

        is ImageElement -> {
            OutlinedButton(
                onClick = { onReplaceImage(element.id) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("別の画像を選ぶ")
            }
            if (!element.isFullBackground()) {
                OutlinedButton(
                    onClick = { onUseAsBackground(element.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Outlined.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("画面全体の背景にする")
                }
            }
            LabeledSlider(
                label = "角丸",
                valueText = "${element.cornerRadiusDp.roundToInt()}dp",
                value = element.cornerRadiusDp,
                valueRange = 0f..48f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { r ->
                    onUpdateElement(element.id, false) { el ->
                        if (el is ImageElement) el.copy(cornerRadiusDp = r) else el
                    }
                },
            )
        }
    }

    // Common Transform Controls
    LabeledSlider(
        label = "スケール",
        valueText = "${(element.scale * 100).roundToInt()}%",
        value = element.scale,
        valueRange = 0.4f..2.5f,
        onValueChangeFinished = onFinishInspectorEdit,
        onValueChange = { sc ->
            onUpdateElement(element.id, false) { it.withTransform(scale = sc) }
        },
    )
    LabeledSlider(
        label = "回転",
        valueText = "${element.rotationDegrees.roundToInt()}°",
        value = element.rotationDegrees,
        valueRange = -180f..180f,
        onValueChangeFinished = onFinishInspectorEdit,
        onValueChange = { rot ->
            onUpdateElement(element.id, false) { it.withTransform(rotationDegrees = rot) }
        },
    )
    LabeledSlider(
        label = "不透明度",
        valueText = "${(element.alpha * 100).roundToInt()}%",
        value = element.alpha,
        valueRange = 0.1f..1.0f,
        onValueChangeFinished = onFinishInspectorEdit,
        onValueChange = { a ->
            onUpdateElement(element.id, false) { it.withTransform(alpha = a) }
        },
    )
}

@Composable
private fun PhotoAdjustments(
    design: CanvasDesign,
    update: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
    finish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val photo = design.elements.firstOrNull { it.isFullBackground() } as? ImageElement ?: return
    fun change(record: Boolean, edit: (ImageElement) -> ImageElement) {
        update(record) { current ->
            current.copy(elements = current.elements.map {
                if (it is ImageElement && it.id == photo.id) edit(it) else it
            })
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text("写真の構図", modifier = modifier, style = MaterialTheme.typography.titleSmall)
        Text("写真が枠からはみ出す方向に動かせます。動かないときは拡大してください。", style = MaterialTheme.typography.bodySmall)
        LabeledSlider("写真の拡大", "${(photo.cropZoom * 100).roundToInt()}%", photo.cropZoom, 1f..3f,
            { value -> change(false) { it.copy(cropZoom = value) } }, finish)
        LabeledSlider("左右の位置", "${(photo.cropX * 100).roundToInt()}%", photo.cropX, 0f..1f,
            { value -> change(false) { it.copy(cropX = value) } }, finish)
        LabeledSlider("上下の位置", "${(photo.cropY * 100).roundToInt()}%", photo.cropY, 0f..1f,
            { value -> change(false) { it.copy(cropY = value) } }, finish)
        LabeledSlider("時計の下の陰影", "${(photo.topShade * 100).roundToInt()}%", photo.topShade, 0f..0.9f,
            { value -> change(false) { it.copy(topShade = value) } }, finish)
        TextButton(onClick = { change(true) { it.copy(cropZoom = 1f, cropX = .5f, cropY = .5f, topShade = 0f) } }) {
            Text("写真の位置と陰影をリセット")
        }
    }
}

@Composable
private fun BackgroundAnimationPanel(
    onDelete: (String) -> Unit,
    onPickBackground: () -> Unit,
    state: EditorUiState,
    onUpdateBackground: (Long, Long, Boolean, AnimationStyle) -> Unit,
    onUpdateDesign: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
    onFinishEdit: () -> Unit,
    onPreviewTouch: () -> Unit,
) {
    val design = state.design
    OutlinedButton(onClick = onPickBackground, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Image, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(if (design.elements.any { it.isFullBackground() }) "背景の写真を変更" else "写真を背景にする")
    }
    design.elements.firstOrNull { it.isFullBackground() }?.let { photo ->
        PhotoAdjustments(design, onUpdateDesign, onFinishEdit)
        TextButton(onClick = { onDelete(photo.id) }, modifier = Modifier.fillMaxWidth()) {
            Text("背景の写真を外す")
        }
    }
    if (design.backgroundMode != BackgroundMode.TIME_OF_DAY) {
        BackgroundColors(design, onUpdateBackground)
    }
    SkyModeRow(design = design, onUpdateDesign = onUpdateDesign)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    SceneFxSection(
        design = design,
        onUpdateDesign = onUpdateDesign,
        onFinishEdit = onFinishEdit,
        onPreviewTouch = onPreviewTouch,
    )
}

@Composable
private fun BackgroundColors(
    design: CanvasDesign,
    onUpdateBackground: (Long, Long, Boolean, AnimationStyle) -> Unit,
) {
    ColorSwatchRow(
        label = if (design.backgroundGradientEnabled) "上部カラー" else "背景カラー",
        colors = EditorColorSwatches.backgroundColors,
        selectedArgb = design.backgroundColorArgb,
        onSelect = { argb ->
            onUpdateBackground(
                argb,
                design.secondaryBackgroundColorArgb,
                design.backgroundGradientEnabled,
                design.animationStyle,
            )
        },
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("グラデーション背景", style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = design.backgroundGradientEnabled,
            onCheckedChange = { enabled ->
                onUpdateBackground(
                    design.backgroundColorArgb,
                    design.secondaryBackgroundColorArgb,
                    enabled,
                    design.animationStyle,
                )
            },
        )
    }

    if (design.backgroundGradientEnabled) {
        ColorSwatchRow(
            label = "下部カラー",
            colors = EditorColorSwatches.backgroundColors,
            selectedArgb = design.secondaryBackgroundColorArgb,
            onSelect = { argb ->
                onUpdateBackground(
                    design.backgroundColorArgb,
                    argb,
                    true,
                    design.animationStyle,
                )
            },
        )
    }
}

@Composable
private fun ConditionalRulesPanel(
    state: EditorUiState,
    matchedRuleIds: List<String>,
    onSetSimulatorEnabled: (Boolean) -> Unit,
    onUpdateSimulatorValues: (Int, Boolean, Int) -> Unit,
    onToggleRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onOpenAddRule: () -> Unit,
) {
    // Live Preview Simulator Card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("条件のテスト表示", style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = state.simulatorEnabled,
                    onCheckedChange = onSetSimulatorEnabled,
                )
            }

            if (state.simulatorEnabled) {
                LabeledSlider(
                    label = "バッテリー残量",
                    valueText = "${state.simulatedBatteryPercent}%",
                    value = state.simulatedBatteryPercent.toFloat(),
                    valueRange = 0f..100f,
                    onValueChange = { v ->
                        onUpdateSimulatorValues(
                            v.roundToInt(),
                            state.simulatedIsCharging,
                            state.simulatedHourOfDay,
                        )
                    },
                )
                LabeledSlider(
                    label = "時間帯",
                    valueText = "${state.simulatedHourOfDay}時",
                    value = state.simulatedHourOfDay.toFloat(),
                    valueRange = 0f..23f,
                    onValueChange = { v ->
                        onUpdateSimulatorValues(
                            state.simulatedBatteryPercent,
                            state.simulatedIsCharging,
                            v.roundToInt(),
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("充電中としてプレビュー", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = state.simulatedIsCharging,
                        onCheckedChange = { charging ->
                            onUpdateSimulatorValues(
                                state.simulatedBatteryPercent,
                                charging,
                                state.simulatedHourOfDay,
                            )
                        },
                    )
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "自動切替のルール (${state.design.rules.size})",
            style = MaterialTheme.typography.titleSmall,
        )
        TextButton(onClick = onOpenAddRule) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("ルールを追加")
        }
    }

    if (state.design.rules.size > 1) {
        Text(
            text = "複数のルールが当てはまるときは上から順に重ねます。同じ場所を変えるルールは、下にあるものが優先されます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (state.design.rules.isEmpty()) {
        Text(
            text = "ルールがありません。「ルールを追加」からバッテリー低下や夜間の自動切り替えを設定できます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        state.design.rules.forEach { rule ->
            val matched = matchedRuleIds.contains(rule.id)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (matched) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                } else {
                    null
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(rule.name, style = MaterialTheme.typography.titleSmall)
                            if (matched) {
                                Text(
                                    text = "一致中",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Text(
                            text = "${describeCondition(rule.condition)} → ${describeAction(rule.action, state.design.elements)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = { onToggleRule(rule.id) },
                    )
                    IconButton(
                        onClick = { onDeleteRule(rule.id) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "ルールを削除",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LayersPanel(
    elements: List<CanvasElement>,
    selectedElementId: String?,
    onSelect: (String?) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onBringForward: (String) -> Unit,
    onSendBackward: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (elements.isEmpty()) {
        Text(
            text = "パーツがありません。「パーツ」タブからパーツを追加してください。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val topFirst = remember(elements) { elements.sortedByDescending { it.zIndex } }
    topFirst.forEach { el ->
        val isSelected = el.id == selectedElementId
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelect(el.id) },
            shape = MaterialTheme.shapes.small,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = if (isSelected) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { onToggleVisibility(el.id) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (el.visible) {
                            Icons.Outlined.Visibility
                        } else {
                            Icons.Outlined.VisibilityOff
                        },
                        contentDescription = if (el.visible) "非表示にする" else "表示する",
                        modifier = Modifier.size(18.dp),
                        tint = if (el.visible) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Text(
                    text = describeElement(el),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )

                IconButton(
                    onClick = { onBringForward(el.id) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "上へ", modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = { onSendBackward(el.id) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "下へ", modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = { onDelete(el.id) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "削除",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AddRuleDialog(
    elements: List<CanvasElement>,
    onDismiss: () -> Unit,
    onAddRule: (ConditionalRule) -> Unit,
) {
    var conditionType by remember { mutableIntStateOf(0) } // 0: BatteryBelow, 1: IsCharging, 2: NightTime
    var actionType by remember { mutableIntStateOf(0) } // 0: OverrideBg, 1: OverrideText, 2: ToggleVis
    var threshold by remember { mutableIntStateOf(20) }
    var bgColor by remember { mutableStateOf(0xFF2B0E17L) }
    val textElements = remember(elements) { elements.filterIsInstance<TextElement>() }
    var targetElementId by remember(elements) { mutableStateOf(defaultRuleTarget(elements)) }
    var overrideText by remember { mutableStateOf("電池わずか · {battery}") }
    var targetVisible by remember { mutableStateOf(true) }
    var ruleAnimation by remember { mutableStateOf(AnimationStyle.RAIN) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自動切替ルールを追加") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("どんなとき", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = conditionType == 0,
                        onClick = { conditionType = 0 },
                        label = { Text("電池低下") },
                    )
                    FilterChip(
                        selected = conditionType == 1,
                        onClick = { conditionType = 1 },
                        label = { Text("充電中") },
                    )
                    FilterChip(
                        selected = conditionType == 2,
                        onClick = { conditionType = 2 },
                        label = { Text("夜間") },
                    )
                    FilterChip(
                        selected = conditionType == 3,
                        onClick = {
                            conditionType = 3
                            actionType = 3
                            ruleAnimation = AnimationStyle.RAIN
                        },
                        label = { Text("雨の日") },
                    )
                    FilterChip(
                        selected = conditionType == 4,
                        onClick = {
                            conditionType = 4
                            actionType = 3
                            ruleAnimation = AnimationStyle.SNOW
                        },
                        label = { Text("雪の日") },
                    )
                }
                if (conditionType >= 3) {
                    Text(
                        text = "設定で「壁紙に天気」の表示をオンにすると働きます",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (conditionType == 0) {
                    LabeledSlider(
                        label = "しきい値",
                        valueText = "${threshold}%未満",
                        value = threshold.toFloat(),
                        valueRange = 5f..50f,
                        onValueChange = { threshold = it.roundToInt() },
                    )
                }

                Text("どうする", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = actionType == 0,
                        onClick = { actionType = 0 },
                        label = { Text("背景色を変更") },
                    )
                    FilterChip(
                        selected = actionType == 3,
                        onClick = { actionType = 3 },
                        label = { Text("演出を変える") },
                    )
                    if (textElements.isNotEmpty()) {
                        FilterChip(
                            selected = actionType == 1,
                            onClick = {
                                actionType = 1
                                targetElementId = defaultRuleTarget(textElements)
                            },
                            label = { Text("文字を変更") },
                        )
                    }
                    if (elements.isNotEmpty()) {
                        FilterChip(
                            selected = actionType == 2,
                            onClick = {
                                actionType = 2
                                targetElementId = defaultRuleTarget(elements)
                            },
                            label = { Text("表示切替") },
                        )
                    }
                }

                if (actionType == 1 || actionType == 2) {
                    Text("対象のパーツ", style = MaterialTheme.typography.labelMedium)
                    (if (actionType == 1) textElements else elements)
                        .sortedByDescending { it.zIndex }
                        .forEach { target ->
                            FilterChip(
                                selected = targetElementId == target.id,
                                onClick = { targetElementId = target.id },
                                label = {
                                    Text(
                                        text = describeElement(target) + if (target.visible) "" else "（非表示）",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                }

                when (actionType) {
                    0 -> ColorSwatchRow(
                        label = "変更後の背景色",
                        colors = EditorColorSwatches.backgroundColors,
                        selectedArgb = bgColor,
                        onSelect = { bgColor = it },
                    )
                    1 -> {
                        OutlinedTextField(
                            value = overrideText,
                            onValueChange = { overrideText = it },
                            label = { Text("置き換えるテキスト") },
                            supportingText = { Text("{battery} は電池残量に自動で置き換わります") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    2 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("条件一致時に表示する", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = targetVisible, onCheckedChange = { targetVisible = it })
                        }
                    }
                    3 -> FxOptionRow(sceneEffectOptions, ruleAnimation) { ruleAnimation = it }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val condition = when (conditionType) {
                        0 -> RuleCondition.BatteryBelow(threshold)
                        1 -> RuleCondition.IsCharging
                        3 -> RuleCondition.WeatherIs(DynamicDataSnapshot.WEATHER_RAIN)
                        4 -> RuleCondition.WeatherIs(DynamicDataSnapshot.WEATHER_SNOW)
                        else -> RuleCondition.NightTime(startHour = 21, endHour = 6)
                    }
                    val action = when (actionType) {
                        1 -> RuleAction.OverrideElementText(
                            elementId = targetElementId,
                            text = overrideText,
                        )
                        2 -> RuleAction.ToggleElementVisibility(
                            elementId = targetElementId,
                            visible = targetVisible,
                        )
                        3 -> RuleAction.SetAnimation(ruleAnimation)
                        else -> RuleAction.OverrideBackground(bgColor)
                    }
                    val ruleName = when (conditionType) {
                        0 -> "バッテリー${threshold}%未満"
                        1 -> "充電中モード"
                        3 -> "雨の日"
                        4 -> "雪の日"
                        else -> "夜間モード (21:00-06:00)"
                    }
                    onAddRule(
                        ConditionalRule(
                            id = "rule_${UUID.randomUUID().toString().take(8)}",
                            name = ruleName,
                            enabled = true,
                            condition = condition,
                            action = action,
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text("追加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("キャンセル")
            }
        },
    )
}

@Composable
private fun SmallActionChip(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
        }
    }
}

@Composable
private fun ColorSwatchRow(
    label: String,
    colors: List<Long>,
    selectedArgb: Long,
    onSelect: (Long) -> Unit,
    allowAlpha: Boolean = false,
) {
    FreeColorRow(
        label = label,
        colors = colors,
        selectedArgb = selectedArgb,
        onSelect = onSelect,
        allowAlpha = allowAlpha,
    )
}

/** A touch made in "try it" mode, timed on the editor's animation clock. */
private class PreviewTouch(val xFraction: Float, val yFraction: Float, val timeSec: Float)

/** Frontmost visible part that is not the background; the user can change it. */
internal fun defaultRuleTarget(elements: List<CanvasElement>): String =
    (elements.filter { it.visible && !it.isFullBackground() }.maxByOrNull { it.zIndex }
        ?: elements.firstOrNull())?.id.orEmpty()

private fun describeElement(element: CanvasElement): String = when (element) {
    is TextElement -> "テキスト: ${element.text.replace('\n', ' ').take(18)}"
    is BatteryGaugeElement -> when (element.style) {
        BatteryGaugeStyle.BAR -> if (element.source == GaugeSource.BATTERY) "バッテリーバー" else "進みぐあいバー"
        BatteryGaugeStyle.CIRCULAR -> if (element.source == GaugeSource.BATTERY) "円形バッテリーゲージ" else "進みぐあいリング"
    }
    is ShapeElement -> when (element.shapeType) {
        ShapeType.RECTANGLE -> "図形（四角）"
        ShapeType.CIRCLE -> "図形（円）"
        ShapeType.PILL -> "図形（ピル）"
        ShapeType.STAR -> "図形（星）"
        ShapeType.HEART -> "図形（ハート）"
        ShapeType.TRIANGLE -> "図形（三角）"
        ShapeType.HEXAGON -> "図形（六角形）"
        ShapeType.DIAMOND -> "図形（ひし形）"
    }
    is ImageElement -> if (element.isFullBackground()) "背景画像" else "画像パーツ"
    is AnalogClockElement -> "アナログ時計"
}

private fun describeCondition(condition: RuleCondition): String = when (condition) {
    is RuleCondition.BatteryBelow -> "電池${condition.thresholdPercent}%未満"
    is RuleCondition.IsCharging -> "充電中"
    is RuleCondition.NightTime ->
        "${if (condition.startHour < condition.endHour) "時間帯" else "夜間"}(${condition.startHour}時-${condition.endHour}時)"
    is RuleCondition.DateRange ->
        "期間(${condition.startMonth}/${condition.startDay}-${condition.endMonth}/${condition.endDay})"
    is RuleCondition.WeatherIs -> when (condition.kind) {
        DynamicDataSnapshot.WEATHER_RAIN -> "雨の日"
        DynamicDataSnapshot.WEATHER_SNOW -> "雪の日"
        DynamicDataSnapshot.WEATHER_CLEAR -> "晴れの日"
        DynamicDataSnapshot.WEATHER_CLOUDY -> "くもりの日"
        else -> "天気：${condition.kind}"
    }
    is RuleCondition.EventWithin -> "次の予定まで${condition.minutes}分以内"
}

private fun describeAction(action: RuleAction, elements: List<CanvasElement>): String {
    fun target(id: String) = elements.firstOrNull { it.id == id }?.let(::describeElement) ?: "パーツ"
    return when (action) {
        is RuleAction.OverrideBackground -> "背景色を変更"
        is RuleAction.OverrideElementText -> "${target(action.elementId)}の文字を変更"
        is RuleAction.ToggleElementVisibility ->
            "${target(action.elementId)}を" + if (action.visible) "表示" else "非表示"
        is RuleAction.SetAnimation -> "演出を「${sceneEffectLabel(action.style)}」に"
        is RuleAction.OverrideElementColor -> "${target(action.elementId)}の色を変更"
    }
}
