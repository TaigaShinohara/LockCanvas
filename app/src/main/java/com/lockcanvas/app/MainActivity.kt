package com.lockcanvas.app

import android.app.Activity
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.lockcanvas.app.ui.onboarding.OnboardingScreen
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
    val onboardingChecked by viewModel.onboardingChecked.collectAsStateWithLifecycle()
    val onboardingGoal by viewModel.onboardingGoal.collectAsStateWithLifecycle()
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
    var showWallpaperGuideDialog by remember { mutableStateOf(false) }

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
    val requestWallpaperPicker: () -> Unit = {
        if (isWallpaperActive) launchWallpaperPicker() else showWallpaperGuideDialog = true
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
            if (result == SnackbarResult.ActionPerformed && event.openWallpaperPickerOnAction) {
                requestWallpaperPicker()
            }
            if (result == SnackbarResult.ActionPerformed && event.undoOnAction) {
                viewModel.undo()
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshWallpaperStatus()
    }

    if (!onboardingChecked) return

    when (route) {
        ScreenRoute.Onboarding -> OnboardingScreen(
            initialGoal = onboardingGoal,
            liveSnapshot = liveSnapshot,
            onCompleteToWallpaper = { goal ->
                viewModel.completeOnboardingToWallpaper(goal, requestWallpaperPicker)
            },
            onTryLater = { goal ->
                viewModel.completeOnboardingLater(goal, isSkip = false)
            },
            onSkip = { goal ->
                viewModel.completeOnboardingLater(goal, isSkip = true)
            },
        )

        ScreenRoute.Home -> HomeScreen(
            designs = designs,
            activeDesignId = activeDesignId,
            snapshot = liveSnapshot,
            chargingAnimationEnabled = chargingAnimation,
            isWallpaperActive = isWallpaperActive,
            snackbarHostState = snackbarHostState,
            onApplyWallpaperClick = requestWallpaperPicker,
            onCreateNewClick = { viewModel.createNewDesignAndEdit() },
            onOpenEditor = { design -> viewModel.openEditor(design) },
            onSetActiveDesign = { id -> viewModel.applyDesign(id) },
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
            onApplyWallpaperClick = { viewModel.applyCurrentDesign(requestWallpaperPicker) },
            onBack = { viewModel.openHome() },
            onSave = { viewModel.saveCurrentDesign() },
            onSaveAndExit = { viewModel.saveCurrentDesign(exitEditor = true) },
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
            onAddText = { viewModel.addTextElement() },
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
            onLaunchWallpaperPicker = requestWallpaperPicker,
            onReplayOnboarding = { viewModel.openOnboardingReplay() },
            onResetToPresets = { viewModel.resetToPresets() },
            optionalFeatures = optionalFeatures,
            onSetOptionalFeature = viewModel::setOptionalFeature,
            onOpenTodo = viewModel::openTodo,
        )

        ScreenRoute.Todo -> TodoScreen(onBack = { viewModel.openSettingsInfo() })
    }

    if (showWallpaperGuideDialog) {
        AlertDialog(
            onDismissRequest = { showWallpaperGuideDialog = false },
            title = { Text("ロック画面への設定方法") },
            text = {
                Text("次の画面で「壁紙に設定」を押し、「ロック画面」（または「ホームとロック画面」）を選ぶと反映されます。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWallpaperGuideDialog = false
                        launchWallpaperPicker()
                    },
                ) {
                    Text("設定画面を開く")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWallpaperGuideDialog = false }) {
                    Text("あとで")
                }
            },
        )
    }
}
