package com.lockcanvas.app

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.lockcanvas.app.ui.guide.*
import com.lockcanvas.app.ui.history.HistoryScreen
import com.lockcanvas.app.notifications.CaptureStore
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.ui.LockCanvasViewModel
import com.lockcanvas.app.ui.ScreenRoute
import com.lockcanvas.app.ui.screens.EditorScreen
import com.lockcanvas.app.ui.screens.HomeScreen
import com.lockcanvas.app.ui.screens.SettingsInfoScreen
import com.lockcanvas.app.ui.screens.TodoScreen
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import com.lockcanvas.app.wallpaper.WallpaperLauncher

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val start = StartPage.load(this)
        if (historyEnabled) CaptureStore.get(this).refresh()
        enableEdgeToEdge()
        setContent {
            LockCanvasTheme {
                LockCanvasApp(start = start)
            }
        }
    }
}

@Composable
internal fun LockCanvasApp(
    start: StartPage,
    viewModel: LockCanvasViewModel = viewModel(),
) {
    val route by viewModel.route.collectAsStateWithLifecycle()
    val restoredIds by viewModel.restoredIds.collectAsStateWithLifecycle()
    val wallpaperChange by viewModel.wallpaperChange.collectAsStateWithLifecycle()
    val previousWallpaperId by viewModel.previousWallpaperId.collectAsStateWithLifecycle()
    val restorableIds by viewModel.restorableIds.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val wallpaperTargets by viewModel.wallpaperTargets.collectAsStateWithLifecycle()
    val homeActive = wallpaperTargets.home
    val pendingId by viewModel.pendingWallpaperId.collectAsStateWithLifecycle()
    val designs by viewModel.designs.collectAsStateWithLifecycle()
    val activeDesignId by viewModel.activeDesignId.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val liveSnapshot by viewModel.liveSnapshot.collectAsStateWithLifecycle()
    val isWallpaperActive = wallpaperTargets.lock
    val optionalFeatures by viewModel.optionalFeatures.collectAsStateWithLifecycle()
    val chargingAnimation = OptionalFeature.CHARGING_ANIMATION in optionalFeatures
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.refreshWhileForeground()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    val context = LocalContext.current
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.wallpaperPickerFinished(it.resultCode == Activity.RESULT_OK)
    }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val id = pendingExport
        pendingExport = null
        if (uri != null && id != null) viewModel.exportDesign(id, uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importDesign(uri) }

    val launchWallpaperPicker: () -> Unit = {
        if (!WallpaperLauncher.launchLiveWallpaperPicker(context) { wallpaperPicker.launch(it) }) {
            viewModel.wallpaperPickerUnavailable()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = event.actionLabel,
                duration = if (event.actionLabel != null) {
                    SnackbarDuration.Long
                } else {
                    SnackbarDuration.Short
                },
            )
            if (result == SnackbarResult.ActionPerformed && event.undoOnAction) {
                viewModel.undo()
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.reconcileWallpaper()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.flushDraft() }
    if (!ready || designs.isEmpty()) return

    var tab by rememberSaveable { mutableStateOf(if (route == ScreenRoute.Editor) StartPage.Wallpaper else start) }
    var origin by rememberSaveable { mutableStateOf<StartPage?>(null) }
    var todoFromSettings by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    val top = route == ScreenRoute.Home
    fun select(page: StartPage) {
        if (page != tab) {
            origin = if (page == start) null else start
            tab = page
        }
    }
    fun back() {
        val previous = origin
        if (previous == null) (context as Activity).finish()
        else { tab = previous; origin = null }
    }
    BackHandler(enabled = top && origin != null) { back() }
    val screens: @Composable () -> Unit = {
        when (val screen = route) {
            ScreenRoute.Home, is ScreenRoute.Preview -> HomeScreen(
                pendingDraft = editorState.design.takeIf { editorState.hasUnsavedChanges },
                onResumeDraft = viewModel::resumeDraft,
                onDiscardDraft = viewModel::discardEditor,
                onSaveDraft = viewModel::saveDraftCopy,
                preview = (screen as? ScreenRoute.Preview)?.design,
                onPreview = viewModel::preview,
                restorableIds = restorableIds,
                restoredIds = restoredIds,
                loadPreviousVersion = viewModel::previousVersion,
                wallpaperChange = wallpaperChange,
                previousWallpaperId = previousWallpaperId,
                wallpaperTargets = wallpaperTargets,
                onRecheck = viewModel::reconcileWallpaper,
                onUndoWallpaperSwitch = viewModel::undoWallpaperSwitch,
                onRestore = { viewModel.restorePrevious(it, wallpaperTargets, activeDesignId) },
                onBack = viewModel::openHome,
                onUse = { viewModel.applyPreview(it, wallpaperTargets, activeDesignId, launchWallpaperPicker) },
                pendingId = pendingId,
                saving = saving,
                designs = designs,
                activeDesignId = activeDesignId,
                snapshot = liveSnapshot,
                chargingAnimationEnabled = chargingAnimation,
                snackbarHostState = snackbarHostState,
                onCreateNewClick = { viewModel.createNewDesignAndEdit() },
                onOpenEditor = { design -> viewModel.openEditor(design) },
                onDuplicateDesign = { id -> viewModel.duplicateSavedDesign(id) },
                onDeleteDesign = { id -> viewModel.deleteSavedDesign(id) },
                onExportDesign = { design ->
                    pendingExport = design.id
                    val safeName = design.name.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(40)
                        .ifBlank { "design" }
                    exportLauncher.launch("$safeName.lockcanvas.json")
                },
                onImportDesign = { importLauncher.launch(arrayOf("*/*")) },
                onOpenSettingsInfo = { viewModel.openSettingsInfo() },
            )

            ScreenRoute.Editor -> EditorScreen(
                state = editorState,
                chargingAnimationEnabled = chargingAnimation,
                liveSnapshot = liveSnapshot,
                snackbarHostState = snackbarHostState,
                onApplyWallpaperClick = { viewModel.saveCurrentDesign(launchWallpaperPicker, wallpaperTargets, activeDesignId) },
                wallpaperTargets = wallpaperTargets,
                onRecheck = viewModel::reconcileWallpaper,
                saving = saving,
                savedDesign = designs.firstOrNull { it.id == editorState.design.id },
                saveAsCopy = (wallpaperTargets.protectActive || pendingId == activeDesignId) && editorState.hasUnsavedChanges &&
                    editorState.design.id == activeDesignId,
                onBack = viewModel::leaveEditor,
                onDiscard = viewModel::discardEditor,
                onSave = { viewModel.saveCurrentDesign(expectedTargets = wallpaperTargets, activeId = activeDesignId) },
                onRenameDesign = { name -> viewModel.renameDesign(name) },
                onUndo = { viewModel.undo() },
                onRedo = { viewModel.redo() },
                onToggleSafeAreaGuides = { viewModel.toggleSafeAreaGuides() },
                onSelectElement = { id -> viewModel.selectElement(id) },
                onSelectToolTab = { tab -> viewModel.selectToolTab(tab) },
                onBeginGesture = { viewModel.beginGestureTransform() },
                onTransformGesture = { id, dx, dy, zoom, rot ->
                    viewModel.transformElementGesture(id, dx, dy, zoom, rot)
                },
                onEndGesture = { viewModel.endGestureTransform() },
                onAddText = viewModel::addTextElement,
                onInspect = viewModel::inspectElement,
                onAddDynamicClock = { viewModel.addDynamicClockElement() },
                onAddBatteryBadge = { viewModel.addBatteryBadgeElement() },
                onAddBatteryGauge = { style -> viewModel.addBatteryGaugeElement(style) },
                onAddShape = { shapeType -> viewModel.addShapeElement(shapeType) },
                onAddAnalogClock = { viewModel.addAnalogClockElement() },
                onAddProgressRing = { viewModel.addProgressRingElement() },
                onUpdateDesign = { recordHistory, transform -> viewModel.updateDesign(recordHistory, transform) },
                onImportImage = { uri, replaceId, asBackground ->
                    viewModel.importImageFromUri(uri, replaceId, asBackground)
                },
                onUseAsBackground = viewModel::useImageAsBackground,
                onAddInfoText = viewModel::addInfoTextElement,
                optionalFeatures = optionalFeatures,
                onUpdateElement = { id, recordHistory, transform ->
                    viewModel.updateSelectedElement(id, recordHistory, transform)
                },
                onFinishInspectorEdit = viewModel::finishInspectorEdit,
                onDuplicateElement = { id -> viewModel.duplicateElement(id) },
                onDeleteElement = { id -> viewModel.deleteElement(id) },
                onToggleVisibility = { id -> viewModel.toggleElementVisibility(id) },
                onBringForward = { id -> viewModel.bringForward(id) },
                onSendBackward = { id -> viewModel.sendBackward(id) },
                onUpdateBackground = { primary, secondary, gradient, anim ->
                    viewModel.updateBackground(primary, secondary, gradient, anim)
                },
                onAddRule = { rule -> viewModel.addRule(rule) },
                onToggleRule = { id -> viewModel.toggleRule(id) },
                onDeleteRule = { id -> viewModel.deleteRule(id) },
                onSetSimulatorEnabled = { enabled -> viewModel.setSimulatorEnabled(enabled) },
                onUpdateSimulatorValues = { battery, charging, hour ->
                    viewModel.updateSimulatorValues(battery, charging, hour)
                },
            )

            ScreenRoute.SettingsInfo -> SettingsInfoScreen(
                snackbarHostState = snackbarHostState,
                onBack = { viewModel.openHome() },
                wallpaperTargets = wallpaperTargets,
                onResetToPresets = viewModel::resetToPresets,
                optionalFeatures = optionalFeatures,
                onSetOptionalFeature = viewModel::setOptionalFeature,
                onOpenTodo = { todoFromSettings = true; viewModel.openTodo() },
                onHistorySettings = {
                    context.startActivity(Intent(context, HistoryActivity::class.java).putExtra("settings", true))
                },
            )

            ScreenRoute.Todo -> TodoScreen(onBack = {
                if (todoFromSettings) viewModel.openSettingsInfo() else viewModel.openHome()
            })
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    top && tab == StartPage.Guide -> pages.SaveableStateProvider("guide") {
                        GuideScreen(
                            wallpaperPending = pendingId != null,
                            lockActive = isWallpaperActive, homeActive = homeActive,
                            snapshot = liveSnapshot,
                            onSettings = viewModel::openSettingsInfo,
                            onHistory = { select(StartPage.History) },
                            onTodo = { todoFromSettings = false; viewModel.openTodo() },
                            onGallery = { select(StartPage.Wallpaper) },
                            onPreview = { design ->
                                val chosen = designs.firstOrNull { it.id == design.id }
                                if (chosen == null) select(StartPage.Wallpaper) else viewModel.preview(chosen)
                            },
                        )
                    }
                    top && tab == StartPage.History -> HistoryScreen(onBack = { back() })
                    else -> pages.SaveableStateProvider("wall") { screens() }
                }
            }
            if (top) NavigationBar {
                StartPage.available.forEach { page ->
                    NavigationBarItem(
                        selected = tab == page,
                        onClick = { select(page) },
                        icon = {
                            val image = when (page) {
                                StartPage.Guide -> Icons.Outlined.Tune
                                StartPage.History -> Icons.Outlined.Notifications
                                StartPage.Wallpaper -> Icons.Outlined.Wallpaper
                            }
                            Icon(image, null)
                        },
                        label = { Text(page.label) },
                    )
                }
            }
        }
    }
}
