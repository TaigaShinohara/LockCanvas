package com.lockcanvas.app

import android.app.Activity
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
        enableEdgeToEdge()
        setContent {
            LockCanvasTheme {
                LockCanvasApp()
            }
        }
    }
}

@Composable
fun LockCanvasApp(
    viewModel: LockCanvasViewModel = viewModel(),
) {
    val route by viewModel.route.collectAsStateWithLifecycle()
    val restoredIds by viewModel.restoredIds.collectAsStateWithLifecycle()
    val previousWallpaperId by viewModel.previousWallpaperId.collectAsStateWithLifecycle()
    val restorableIds by viewModel.restorableIds.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val homeActive by viewModel.homeActive.collectAsStateWithLifecycle()
    val pendingId by viewModel.pendingWallpaperId.collectAsStateWithLifecycle()
    val designs by viewModel.designs.collectAsStateWithLifecycle()
    val activeDesignId by viewModel.activeDesignId.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val liveSnapshot by viewModel.liveSnapshot.collectAsStateWithLifecycle()
    val isWallpaperActive by viewModel.isWallpaperActive.collectAsStateWithLifecycle()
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
        viewModel.refreshWallpaperStatus()
    }

    if (!ready || designs.isEmpty()) return

    when (val screen = route) {
        ScreenRoute.Home, is ScreenRoute.Preview -> HomeScreen(
            preview = (screen as? ScreenRoute.Preview)?.design,
            onPreview = viewModel::preview,
            restorableIds = restorableIds,
            restoredIds = restoredIds,
            loadPreviousVersion = viewModel::previousVersion,
            previousWallpaperId = previousWallpaperId,
            onUndoWallpaperSwitch = viewModel::undoWallpaperSwitch,
            onRestore = viewModel::restorePrevious,
            onBack = viewModel::openHome,
            onUse = { viewModel.applyPreview(it, launchWallpaperPicker) },
            homeActive = homeActive,
            pendingId = pendingId,
            saving = saving,
            designs = designs,
            activeDesignId = activeDesignId,
            snapshot = liveSnapshot,
            chargingAnimationEnabled = chargingAnimation,
            isWallpaperActive = isWallpaperActive,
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
            onApplyWallpaperClick = { viewModel.saveCurrentDesign(launchWallpaperPicker) },
            saving = saving,
            homeActive = homeActive,
            lockActive = isWallpaperActive,
            savedDesign = designs.firstOrNull { it.id == editorState.design.id },
            affectsActiveWallpaper = editorState.design.id == activeDesignId,
            saveAsCopy = (homeActive || isWallpaperActive) && editorState.hasUnsavedChanges &&
                editorState.design.id == activeDesignId,
            onBack = viewModel::leaveEditor,
            onSave = { viewModel.saveCurrentDesign() },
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
            onResetToPresets = { viewModel.resetToPresets() },
            optionalFeatures = optionalFeatures,
            onSetOptionalFeature = viewModel::setOptionalFeature,
            onOpenTodo = viewModel::openTodo,
        )

        ScreenRoute.Todo -> TodoScreen(onBack = { viewModel.openSettingsInfo() })
    }
}
