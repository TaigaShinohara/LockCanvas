package com.lockcanvas.app.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lockcanvas.app.data.CanvasImageStore
import com.lockcanvas.app.data.SavedVersion
import com.lockcanvas.app.data.WallpaperChange
import com.lockcanvas.app.data.WallpaperChangedException
import com.lockcanvas.app.data.WallpaperTargets
import com.lockcanvas.app.data.DesignRepository
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.quick.QuickNotifications
import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.BatteryGaugeStyle
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.CanvasElement
import com.lockcanvas.app.model.ConditionalRule
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.GaugeSource
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.ShapeElement
import com.lockcanvas.app.model.ShapeType
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.wallpaper.EnvironmentDataProvider
import com.lockcanvas.app.wallpaper.WallpaperLauncher
import com.lockcanvas.app.widget.LockCanvasWidgetProvider
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Quiet time after the last edit before the editor draft is written. */
private const val DRAFT_SAVE_DELAY_MS = 500L

data class SnackbarEvent(
    val message: String,
    val actionLabel: String? = null,
    val undoOnAction: Boolean = false,
)

class LockCanvasViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = DesignRepository.getInstance(application)

    val designs: StateFlow<List<CanvasDesign>> = repository.designsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val activeDesignId: StateFlow<String> = repository.activeDesignIdFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = "",
        )

    private val _route = MutableStateFlow<ScreenRoute>(ScreenRoute.Home)
    val route: StateFlow<ScreenRoute> = _route.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private val _wallpaperTargets = MutableStateFlow(WallpaperLauncher.targets(application))
    val wallpaperTargets = _wallpaperTargets.asStateFlow()
    val restorableIds = repository.restorableIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val restoredIds = repository.restoredIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val wallpaperChange = repository.wallpaperChange
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val previousWallpaperId = repository.previousWallpaperId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    suspend fun previousVersion(id: String) = repository.previousVersion(id)

    fun undoWallpaperSwitch(change: WallpaperChange) = saveOnce {
        val before = change.before ?: return@saveOnce
        if (change.selectedId == before.id && _editorState.value.draft()?.id == before.id) {
            _snackbarMessages.tryEmit(SnackbarEvent("先に下書きを保存するか破棄してください"))
            return@saveOnce
        }
        if (missingPhotos(before)) return@saveOnce
        val restored = repository.undoWallpaperSwitch(change, refreshWallpaperStatus())
        if (restored != null) {
            preview(restored)
            _snackbarMessages.tryEmit(SnackbarEvent("「${restored.name}」に戻しました"))
        } else {
            _snackbarMessages.tryEmit(SnackbarEvent("前の壁紙に戻せませんでした。一覧をご確認ください"))
        }
    }

    val pendingWallpaperId = repository.pendingWallpaperIdFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _saving = MutableStateFlow(false)
    val saving = _saving.asStateFlow()

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val settings = FeatureSettings.getInstance(application)
    val optionalFeatures = settings.enabled
    private var previewEnvironment = EnvironmentDataProvider.DisplayData()

    private val _liveSnapshot = MutableStateFlow(readSystemSnapshot())
    val liveSnapshot: StateFlow<DynamicDataSnapshot> = _liveSnapshot.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<SnackbarEvent>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<SnackbarEvent> = _snackbarMessages.asSharedFlow()

    private val fileOperations = Mutex()
    private var editorSession = 0
    private var inspectorStart: CanvasDesign? = null

    private var gestureStartDesign: CanvasDesign? = null
    private var gestureElementId: String? = null
    private var gestureRawX: Float? = null
    private var gestureRawY: Float? = null

    private val systemStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            _liveSnapshot.value = readSystemSnapshot()
        }
    }
    private var receiverRegistered = false

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                getApplication(),
                systemStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
        viewModelScope.launch {
            val catalog = designs.first { it.isNotEmpty() }
            activeDesignId.first { it.isNotEmpty() }
            repository.readDraft()?.let { draft ->
                val saved = catalog.firstOrNull { it.id == draft.id }
                openEditor(draft, isNew = saved == null)
                val baseline = saved ?: CanvasDesign(id = draft.id, name = draft.name)
                editorStart = baseline
                _editorState.update {
                    it.copy(
                        hasUnsavedChanges = saved == null || draft != baseline,
                        undoStack = listOf(baseline).filterNot { previous -> previous == draft },
                    )
                }
            }
            // Recover only an interrupted trip to Android settings. Already reviewed
            // attempts remain available from the gallery without taking over startup.
            val change = repository.wallpaperChange.first()
            val pending = repository.pendingWallpaperIdFlow.first()
            if (_route.value == ScreenRoute.Home && pending != null &&
                change?.selectedId == pending && change.targetsAfter == null) {
                catalog.firstOrNull { it.id == pending }?.let { preview(it) }
            }
            _ready.value = true
            reconcileWallpaper()
            _editorState.map { it.draft() }
                .distinctUntilChanged().collectLatest { draft ->
                    if (draft != null) delay(DRAFT_SAVE_DELAY_MS)
                    persistCurrentDraft()
                }
        }
        collectUnusedImages()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            viewModelScope.launch { WallpaperLauncher.legacyEngines.collect { reconcileWallpaper() } }
        }
        viewModelScope.launch {
            while (isActive) {
                _liveSnapshot.value = readSystemSnapshot()
                delay(30_000L)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (receiverRegistered) {
            runCatching { getApplication<Application>().unregisterReceiver(systemStateReceiver) }
            receiverRegistered = false
        }
    }

    fun setOptionalFeature(feature: OptionalFeature, enabled: Boolean) {
        val context = getApplication<Application>()
        settings.setEnabled(feature, enabled)
        if (feature == OptionalFeature.QUICK_NOTIFICATION || feature == OptionalFeature.QUICK_TODO_ON_LOCKSCREEN) {
            QuickNotifications.sync(context)
        }
        viewModelScope.launch {
            EnvironmentDataProvider.clearLocationIfDisabled(context)
            // The quick-actions notification shows the cached weather; re-post it so turning
            // weather off removes it now instead of at the service's next 30 min refresh.
            QuickNotifications.notifyMain(context)
        }
        if (!enabled) {
            if (feature == OptionalFeature.CALENDAR_TITLES || feature == OptionalFeature.WALLPAPER_CALENDAR) {
                previewEnvironment = previewEnvironment.copy(event = null)
            }
            _liveSnapshot.value = readSystemSnapshot()
        }
        LockCanvasWidgetProvider.refreshWidgets(context, clearEvent = true)
    }

    suspend fun refreshWhileForeground() = coroutineScope {
        val context = getApplication<Application>()
        launch {
            EnvironmentDataProvider.clearLocationIfDisabled(context)
            optionalFeatures.collectLatest { features ->
                if (!EnvironmentDataProvider.weatherEnabled(features)) return@collectLatest
                while (isActive) {
                    EnvironmentDataProvider.captureLocationInForeground(context)
                    val weather = EnvironmentDataProvider.refreshWeather(context)
                    previewEnvironment = previewEnvironment.copy(weather = weather)
                    _liveSnapshot.value = readSystemSnapshot()
                    LockCanvasWidgetProvider.refreshWidgets(context)
                    // Show freshly fetched weather in the quick-actions notification right away.
                    QuickNotifications.notifyMain(context)
                    delay(30L * 60_000)
                }
            }
        }
        launch {
            optionalFeatures.collectLatest { features ->
                LockCanvasWidgetProvider.refreshWidgets(context)
                if (OptionalFeature.WALLPAPER_CALENDAR !in features) return@collectLatest
                while (isActive) {
                    val event = EnvironmentDataProvider.nextEvent(
                        context, OptionalFeature.CALENDAR_TITLES in features,
                    )
                    previewEnvironment = previewEnvironment.copy(event = event)
                    _liveSnapshot.value = readSystemSnapshot()
                    delay(EnvironmentDataProvider.refreshDelay(event))
                }
            }
        }
    }

    private fun refreshWallpaperStatus(): WallpaperTargets {
        val current = WallpaperLauncher.targets(getApplication())
        _wallpaperTargets.value = current
        _liveSnapshot.value = readSystemSnapshot()
        return current
    }

    private fun recheckTargets(expected: WallpaperTargets): WallpaperTargets {
        val current = refreshWallpaperStatus()
        if (!current.known || current != expected) throw WallpaperChangedException()
        return current
    }

    private fun missingPhotos(design: CanvasDesign): Boolean {
        if (CanvasImageStore.missingImageCount(design) == 0) return false
        _snackbarMessages.tryEmit(SnackbarEvent("写真が見つかりません。編集で写真を選び直してから設定してください"))
        return true
    }

    fun reconcileWallpaper() {
        refreshWallpaperStatus()
        if (!_ready.value) return
        viewModelScope.launch {
            try {
                if (repository.pendingWallpaperIdFlow.first() == null) return@launch
                val change = repository.wallpaperChange.first()
                repository.observeWallpaper(refreshWallpaperStatus(), change)
            } catch (_: IOException) {
                _snackbarMessages.tryEmit(SnackbarEvent("壁紙の設定状態を保存できませんでした。再確認してください"))
            }
        }
    }

    fun wallpaperPickerFinished(accepted: Boolean) {
        reconcileWallpaper()
        val targets = wallpaperTargets.value
        val message = when {
            targets.lock -> return
            targets.home -> "ホームに反映済みです。ロック画面の設定は再開できます"
            !targets.known || accepted -> "ロックへの適用を確認できません。端末で設定先を確認してください"
            else -> "設定を中断しました。保存した作品から再開できます"
        }
        _snackbarMessages.tryEmit(SnackbarEvent(message))
    }

    fun wallpaperPickerUnavailable() {
        reconcileWallpaper()
        val impact = if (wallpaperTargets.value.home) "ホームに反映済みです。" else ""
        _snackbarMessages.tryEmit(SnackbarEvent("${impact}端末の「壁紙とスタイル」から設定してください"))
    }

    fun openHome() = requestNavigation(ScreenRoute.Home)

    private fun requestNavigation(destination: ScreenRoute) {
        if (_route.value == ScreenRoute.Editor) leaveEditorTo(destination)
        else navigateTo(destination)
    }

    private fun navigateTo(destination: ScreenRoute) {
        val leavingEditor = _route.value == ScreenRoute.Editor
        editorOrigin = null
        editorSession++
        inspectorStart = null
        _route.value = destination
        refreshWallpaperStatus()
        if (leavingEditor) collectUnusedImages()
    }

    fun openSettingsInfo() = requestNavigation(ScreenRoute.SettingsInfo)

    fun openTodo() = requestNavigation(ScreenRoute.Todo)

    fun preview(design: CanvasDesign) = requestNavigation(ScreenRoute.Preview(design))

    private var editorOrigin: ScreenRoute.Preview? = null

    // All writes use the same lock as photo imports. Re-read the current state
    // *after* acquiring it so queued callbacks cannot resurrect a closed draft.
    private suspend fun persistCurrentDraft() = withContext(NonCancellable) {
        try {
            fileOperations.withLock {
                if (_route.value == ScreenRoute.Editor) repository.saveDraft(_editorState.value.draft())
            }
        } catch (_: IOException) {
            _snackbarMessages.tryEmit(SnackbarEvent("下書きを保存できませんでした。保存を再試行してください"))
        }
    }

    fun flushDraft() {
        if (_route.value == ScreenRoute.Editor) viewModelScope.launch { persistCurrentDraft() }
    }

    fun leaveEditor() = leaveEditorTo(editorOrigin ?: ScreenRoute.Home)

    private fun leaveEditorTo(destination: ScreenRoute) = saveOnce {
        fileOperations.withLock {
            val state = _editorState.value
            repository.saveDraft(state.draft())
            if (state.design == _editorState.value.design) navigateTo(destination)
        }
    }

    fun resumeDraft() {
        if (_editorState.value.hasUnsavedChanges) {
            editorOrigin = _route.value as? ScreenRoute.Preview
            editorSession++
            _route.value = ScreenRoute.Editor
        }
    }

    fun discardEditor() = discardEditor { navigateTo(editorOrigin ?: ScreenRoute.Home) }

    fun discardEditor(continueEditing: () -> Unit) = resolveDraft(false, continueEditing)

    fun saveDraftCopy(continueEditing: () -> Unit) = resolveDraft(true, continueEditing)

    private fun resolveDraft(saveCopy: Boolean, continueEditing: () -> Unit) = saveOnce {
        val origin = _route.value
        fileOperations.withLock {
            val draft = _editorState.value.draft() ?: return@withLock
            if (saveCopy) {
                val saved = repository.saveDesign(draft.asDraftCopy(), draftId = draft.id)
                _snackbarMessages.tryEmit(SnackbarEvent("「${saved.name}」を保存しました"))
            } else {
                repository.saveDraft(null)
            }
            if (_editorState.value.design != draft) return@withLock
            _editorState.value = EditorUiState()
            if (_route.value == origin) continueEditing()
            collectUnusedImages()
        }
    }

    private var editorStart: CanvasDesign? = null

    fun openEditor(design: CanvasDesign, isNew: Boolean = false) {
        if (_editorState.value.hasUnsavedChanges) {
            resumeDraft()
            return
        }
        editorStart = design
        editorOrigin = _route.value as? ScreenRoute.Preview
        editorSession++
        inspectorStart = null
        _editorState.value = EditorUiState(
            design = design,
            isNew = isNew,
            selectedElementId = null,
            showSafeAreaGuides = true,
            activeTab = null,
            undoStack = emptyList(),
            redoStack = emptyList(),
            hasUnsavedChanges = false,
        )
        _route.value = ScreenRoute.Editor
        if (com.lockcanvas.app.data.CanvasImageStore.missingImageCount(design) > 0) {
            _snackbarMessages.tryEmit(
                SnackbarEvent("見つからない写真があります。バックアップの復元などで失われた可能性があります。写真を選び直してください"),
            )
        }
    }

    fun createNewDesignAndEdit() {
        openEditor(emptyDesign(designs.value), isNew = true)
    }

    fun restorePrevious(version: SavedVersion, expectedTargets: WallpaperTargets, activeId: String) = saveOnce {
        if (_editorState.value.draft()?.id == version.design.id) {
            _snackbarMessages.tryEmit(SnackbarEvent("先に下書きを保存するか破棄してください"))
            return@saveOnce
        }
        if (missingPhotos(version.design)) return@saveOnce
        val targets = if (activeId == version.design.id) recheckTargets(expectedTargets) else expectedTargets
        val restored = repository.restorePrevious(version.design.id, version, targets, activeId)
        if (restored == null) {
            _snackbarMessages.tryEmit(SnackbarEvent("前の保存内容が見つかりません"))
        } else {
            preview(restored)
            _snackbarMessages.tryEmit(SnackbarEvent(if (version.undoRestore) "復元を取り消しました" else "前の保存内容に戻しました"))
        }
    }

    fun applyPreview(design: CanvasDesign, targets: WallpaperTargets, activeId: String, launch: () -> Unit) {
        if (_route.value != ScreenRoute.Preview(design)) return
        saveOnce {
            if (missingPhotos(design)) return@saveOnce
            if (!repository.selectWallpaper(
                    design.id, targets = recheckTargets(targets), expectedDesign = design, expectedActiveId = activeId,
                )) {
                openHome()
                _snackbarMessages.tryEmit(SnackbarEvent("作品が変わりました。一覧から選び直してください"))
                return@saveOnce
            }
            if (_route.value == ScreenRoute.Preview(design)) finishApply(launch)
        }
    }

    private fun finishApply(launch: () -> Unit) {
        val targets = refreshWallpaperStatus()
        when {
            targets.lock -> reconcileWallpaper()
            targets.known -> launch()
            else -> _snackbarMessages.tryEmit(SnackbarEvent("作品を保存しました。端末で設定先を確認してください"))
        }
    }

    fun duplicateSavedDesign(designId: String) {
        viewModelScope.launch {
            val copy = repository.duplicateDesign(designId)
            if (copy != null) {
                _snackbarMessages.tryEmit(SnackbarEvent("「${copy.name}」を複製しました"))
            }
        }
    }

    fun exportDesign(designId: String, target: Uri) {
        val design = designs.value.firstOrNull { it.id == designId } ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = com.lockcanvas.app.data.DesignBundle.encode(design, requireAll = true, readImage = CanvasImageStore::readBytes)
                    getApplication<Application>().contentResolver.openOutputStream(target, "wt")?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            _snackbarMessages.tryEmit(
                SnackbarEvent(if (ok) "「${design.name}」を書き出しました" else "書き出しに失敗しました"),
            )
        }
    }

    fun importDesign(source: Uri) {
        viewModelScope.launch {
            fileOperations.withLock {
                val app = getApplication<Application>()
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        app.contentResolver.openInputStream(source)?.use { stream ->
                            val limit = com.lockcanvas.app.data.DesignBundle.MAX_FILE_CHARS
                            // readNBytes needs Android 13; read in chunks and stop at the cap instead.
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(64 * 1024)
                            var total = 0
                            while (true) {
                                val n = stream.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > limit) return@use null
                                out.write(buffer, 0, n)
                            }
                            String(out.toByteArray(), Charsets.UTF_8)
                        }
                    }.getOrNull()?.let { com.lockcanvas.app.data.DesignBundle.decode(it) }
                }
                when (decoded) {
                    is com.lockcanvas.app.data.DesignBundle.Decoded.Ok -> {
                        val design = withContext(Dispatchers.IO) {
                            com.lockcanvas.app.data.DesignBundle.importComplete(
                                decoded,
                                saveImage = { CanvasImageStore.importBytes(app, it) },
                            )
                        }
                        if (design == null || CanvasImageStore.missingImageCount(design) > 0) {
                            collectUnusedImages()
                            _snackbarMessages.tryEmit(SnackbarEvent("写真を読み込めません。写真を含むファイルを選び直してください"))
                            return@withLock
                        }
                        try {
                            repository.saveDesign(design)
                            _snackbarMessages.tryEmit(SnackbarEvent("「${design.name}」を読み込みました"))
                        } catch (_: IOException) {
                            collectUnusedImages()
                            _snackbarMessages.tryEmit(SnackbarEvent("保存できません。空き容量を確認して再度読み込んでください"))
                        }
                    }
                    com.lockcanvas.app.data.DesignBundle.Decoded.TooNew -> _snackbarMessages.tryEmit(
                        SnackbarEvent("新しいバージョンのアプリで作られたファイルです。アプリを更新してください"),
                    )
                    else -> _snackbarMessages.tryEmit(
                        SnackbarEvent("読み込めませんでした。LockCanvasで書き出したファイルを選んでください"),
                    )
                }
            }
        }
    }

    fun deleteSavedDesign(designId: String) {
        if (_editorState.value.draft()?.id == designId) {
            _snackbarMessages.tryEmit(SnackbarEvent("先に下書きを保存するか破棄してください"))
            return
        }
        saveOnce {
            if (activeDesignId.value == designId && refreshWallpaperStatus().protectActive) {
                _snackbarMessages.tryEmit(SnackbarEvent("使用中の可能性があります。壁紙を確認してください"))
                return@saveOnce
            }
            repository.deleteDesign(designId)
            collectUnusedImages()
            _snackbarMessages.tryEmit(SnackbarEvent("デザインを削除しました"))
        }
    }

    fun resetToPresets(expected: WallpaperTargets) {
        saveOnce {
            if (_editorState.value.hasUnsavedChanges) {
                _snackbarMessages.tryEmit(SnackbarEvent("先に壁紙の下書きを保存するか破棄してください"))
                return@saveOnce
            }
            fileOperations.withLock {
                recheckTargets(expected)
                repository.resetToPresets()
            }
            collectUnusedImages()
            _snackbarMessages.tryEmit(SnackbarEvent("初期プリセットに戻しました"))
        }
    }

    private fun saveOnce(block: suspend () -> Unit) {
        if (!_saving.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                block()
            } catch (_: WallpaperChangedException) {
                _snackbarMessages.tryEmit(SnackbarEvent("作品または設定先が変わりました。確認してからやり直してください"))
            } catch (_: IOException) {
                _snackbarMessages.tryEmit(SnackbarEvent("保存できませんでした。もう一度お試しください"))
            } finally {
                _saving.value = false
            }
        }
    }

    fun saveCurrentDesign(
        launchPicker: (() -> Unit)? = null,
        expectedTargets: WallpaperTargets = wallpaperTargets.value,
        activeId: String = activeDesignId.value,
    ) {
        finishInspectorEdit()
        val state = _editorState.value
        val session = editorSession
        saveOnce {
            val apply = launchPicker != null
            if (apply && missingPhotos(state.design)) return@saveOnce
            val saved = fileOperations.withLock {
                if (session != editorSession || _editorState.value.design != state.design) return@saveOnce
                val targets = if (apply) recheckTargets(expectedTargets) else refreshWallpaperStatus()
                val result = if (!state.hasUnsavedChanges && !state.isNew && apply) {
                    if (!repository.selectWallpaper(
                            state.design.id, targets = targets, expectedDesign = state.design, expectedActiveId = activeId,
                            finishEditor = true,
                        )) throw WallpaperChangedException()
                    state.design
                } else {
                    val target = state.saveTarget(
                        activeId, expectedTargets.protectActive || targets.protectActive ||
                            state.design.id == pendingWallpaperId.value, apply,
                    )
                    repository.saveDesign(
                        target, activate = apply, draftId = state.design.id, targets = targets,
                        expectedActiveId = activeId,
                        expectedOriginal = editorStart.takeIf { !state.isNew && target.id == state.design.id },
                    )
                }
                if (session != editorSession) return@saveOnce
                if (_editorState.value.design != state.design) {
                    repository.saveDraft(_editorState.value.draft())
                    return@saveOnce
                }
                _editorState.update { it.copy(design = result, hasUnsavedChanges = false) }
                navigateTo(ScreenRoute.Preview(result))
                result
            }
            if (launchPicker != null) finishApply(launchPicker)
            else _snackbarMessages.tryEmit(SnackbarEvent("「${saved.name}」を保存しました。壁紙は変わりません"))
        }
    }

    // --- Editor State Controls ---

    fun selectElement(elementId: String?) {
        finishInspectorEdit()
        _editorState.update { current ->
            val nextTab = when {
                elementId == null && current.activeTab == EditorToolTab.EDIT -> null
                elementId != null && current.activeTab == EditorToolTab.ADD -> EditorToolTab.EDIT
                else -> current.activeTab
            }
            current.copy(
                selectedElementId = elementId,
                activeTab = nextTab,
            )
        }
    }

    fun inspectElement(id: String?) {
        selectElement(id)
        val selected = _editorState.value.selectedElement ?: return
        _editorState.update {
            it.copy(activeTab = if (selected.isFullBackground()) EditorToolTab.BACKGROUND else EditorToolTab.EDIT)
        }
    }

    fun selectToolTab(tab: EditorToolTab?) {
        finishInspectorEdit()
        _editorState.update { current ->
            val resolved = if (current.activeTab == tab) null else tab
            current.copy(activeTab = resolved)
        }
    }

    fun toggleSafeAreaGuides() {
        _editorState.update { it.copy(showSafeAreaGuides = !it.showSafeAreaGuides) }
    }

    fun renameDesign(newName: String) {
        val trimmed = newName.trim().ifEmpty { "無題のデザイン" }
        _editorState.update { state ->
            EditorReducer.pushDesignChange(state, state.design.copy(name = trimmed))
        }
    }

    private fun EditorUiState.afterHistoryChange() = copy(
        hasUnsavedChanges = design != editorStart,
        activeTab = if (activeTab == EditorToolTab.EDIT && selectedElement == null) null else activeTab,
    )

    fun undo() {
        finishInspectorEdit()
        _editorState.update { EditorReducer.undo(it).afterHistoryChange() }
    }

    fun redo() {
        finishInspectorEdit()
        _editorState.update { EditorReducer.redo(it).afterHistoryChange() }
    }

    // --- Gesture Transforms (drag / pinch / rotate) ---

    fun beginGestureTransform() {
        finishInspectorEdit()
        gestureStartDesign = _editorState.value.design
        gestureElementId = null
        gestureRawX = null
        gestureRawY = null
    }

    fun dragElementByFraction(elementId: String, dxFraction: Float, dyFraction: Float) {
        _editorState.update { state ->
            val target = state.design.elements.firstOrNull { it.id == elementId } ?: return@update state
            if (gestureElementId != elementId || gestureRawX == null || gestureRawY == null) {
                gestureElementId = elementId
                gestureRawX = target.xFraction
                gestureRawY = target.yFraction
            }
            val rawX = ((gestureRawX ?: target.xFraction) + dxFraction).coerceIn(0.02f, 0.98f)
            val rawY = ((gestureRawY ?: target.yFraction) + dyFraction).coerceIn(0.02f, 0.98f)
            gestureRawX = rawX
            gestureRawY = rawY
            val snapped = EditorReducer.snapToCenter(rawX, rawY)
            val updatedState = EditorReducer.updateElement(
                state = state,
                elementId = elementId,
                recordHistory = false,
            ) { el ->
                el.withPosition(snapped.xFraction, snapped.yFraction)
            }
            updatedState.copy(
                snapGuideX = snapped.snappedX,
                snapGuideY = snapped.snappedY,
            )
        }
    }

    fun transformElementGesture(
        elementId: String,
        dxFraction: Float,
        dyFraction: Float,
        zoomFactor: Float,
        rotationDeltaDegrees: Float,
    ) {
        _editorState.update { state ->
            val target = state.design.elements.firstOrNull { it.id == elementId } ?: return@update state
            if (gestureElementId != elementId || gestureRawX == null || gestureRawY == null) {
                gestureElementId = elementId
                gestureRawX = target.xFraction
                gestureRawY = target.yFraction
            }
            val rawX = ((gestureRawX ?: target.xFraction) + dxFraction).coerceIn(0.02f, 0.98f)
            val rawY = ((gestureRawY ?: target.yFraction) + dyFraction).coerceIn(0.02f, 0.98f)
            gestureRawX = rawX
            gestureRawY = rawY
            val snapped = EditorReducer.snapToCenter(rawX, rawY)
            val nextScale = (target.scale * zoomFactor).coerceIn(0.35f, 3.0f)
            val nextRotation = normalizeDegrees(target.rotationDegrees + rotationDeltaDegrees)
            val updatedState = EditorReducer.updateElement(
                state = state,
                elementId = elementId,
                recordHistory = false,
            ) { el ->
                el.withPosition(snapped.xFraction, snapped.yFraction)
                    .withTransform(scale = nextScale, rotationDegrees = nextRotation)
            }
            updatedState.copy(
                snapGuideX = snapped.snappedX,
                snapGuideY = snapped.snappedY,
            )
        }
    }

    fun endGestureTransform() {
        val before = gestureStartDesign ?: return
        gestureStartDesign = null
        gestureElementId = null
        gestureRawX = null
        gestureRawY = null
        _editorState.update { EditorReducer.commitGestureSnapshot(it, before) }
    }

    // --- Element Creation ---

    fun addTextElement(text: String) {
        if (text.isBlank()) return
        finishInspectorEdit()
        val el = TextElement(
            id = newElementId(),
            xFraction = 0.5f,
            yFraction = _editorState.value.design.newTextY(),
            text = text,
            colorArgb = 0xFFF8FAFC,
            fontSizeSp = 24f,
            bold = true,
            dynamicTemplate = true,
        )
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addDynamicClockElement() {
        val el = TextElement(
            id = newElementId(),
            xFraction = 0.5f,
            yFraction = 0.46f,
            text = "{time}\n{date}",
            colorArgb = 0xFFF8FAFC,
            fontSizeSp = 32f,
            bold = true,
            dynamicTemplate = true,
        )
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addBatteryBadgeElement() {
        val el = TextElement(
            id = newElementId(),
            xFraction = 0.5f,
            yFraction = 0.62f,
            text = "🔋 {battery} · {charging_status}",
            colorArgb = 0xFF64D2FF,
            fontSizeSp = 15f,
            bold = true,
            dynamicTemplate = true,
        )
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addBatteryGaugeElement(style: BatteryGaugeStyle) {
        val el = when (style) {
            BatteryGaugeStyle.BAR -> BatteryGaugeElement(
                id = newElementId(),
                xFraction = 0.5f,
                yFraction = 0.58f,
                style = BatteryGaugeStyle.BAR,
                widthFraction = 0.60f,
                heightFraction = 0.04f,
                activeColorArgb = 0xFF34D399,
            )
            BatteryGaugeStyle.CIRCULAR -> BatteryGaugeElement(
                id = newElementId(),
                xFraction = 0.5f,
                yFraction = 0.52f,
                style = BatteryGaugeStyle.CIRCULAR,
                widthFraction = 0.40f,
                heightFraction = 0.20f,
                activeColorArgb = 0xFF64D2FF,
            )
        }
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addShapeElement(shapeType: ShapeType) {
        val el = when (shapeType) {
            ShapeType.RECTANGLE -> ShapeElement(
                id = newElementId(),
                xFraction = 0.5f,
                yFraction = 0.52f,
                shapeType = ShapeType.RECTANGLE,
                widthFraction = 0.72f,
                heightFraction = 0.16f,
                fillColorArgb = 0x22FFFFFF,
                strokeColorArgb = 0x5564D2FF,
                cornerRadiusDp = 24f,
            )
            ShapeType.CIRCLE -> ShapeElement(
                id = newElementId(),
                xFraction = 0.5f,
                yFraction = 0.52f,
                shapeType = ShapeType.CIRCLE,
                widthFraction = 0.46f,
                heightFraction = 0.22f,
                fillColorArgb = 0x2264D2FF,
                strokeColorArgb = 0x6664D2FF,
            )
            ShapeType.PILL -> ShapeElement(
                id = newElementId(),
                xFraction = 0.5f,
                yFraction = 0.64f,
                shapeType = ShapeType.PILL,
                widthFraction = 0.60f,
                heightFraction = 0.055f,
                fillColorArgb = 0x22A855F7,
                strokeColorArgb = 0x88C084FC,
            )
            ShapeType.STAR, ShapeType.HEART, ShapeType.TRIANGLE, ShapeType.HEXAGON, ShapeType.DIAMOND ->
                ShapeElement(
                    id = newElementId(),
                    xFraction = 0.5f,
                    yFraction = 0.52f,
                    shapeType = shapeType,
                    // Roughly square on a tall screen.
                    widthFraction = 0.30f,
                    heightFraction = 0.14f,
                    fillColorArgb = if (shapeType == ShapeType.HEART) 0xFFFB7185 else 0xFFFBBF24,
                    strokeColorArgb = 0x00000000,
                    strokeWidthDp = 0f,
                )
        }
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addProgressRingElement() {
        val el = BatteryGaugeElement(
            id = newElementId(),
            xFraction = 0.5f,
            yFraction = 0.52f,
            style = BatteryGaugeStyle.CIRCULAR,
            widthFraction = 0.40f,
            heightFraction = 0.20f,
            activeColorArgb = 0xFFFBBF24,
            source = GaugeSource.DAY_PROGRESS,
        )
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun addAnalogClockElement() {
        val el = AnalogClockElement(id = newElementId(), xFraction = 0.5f, yFraction = 0.52f)
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun importImageFromUri(
        sourceUri: Uri,
        replaceElementId: String? = null,
        asBackground: Boolean = false,
    ) {
        val session = editorSession
        saveOnce {
            fileOperations.withLock {
                val savedFileUri = withContext(Dispatchers.IO) {
                    CanvasImageStore.importImage(getApplication(), sourceUri)
                }
                if (savedFileUri == null) {
                    _snackbarMessages.tryEmit(SnackbarEvent("画像の読み込みに失敗しました"))
                    return@withLock
                }
                if (session == editorSession && _route.value == ScreenRoute.Editor) {
                    if (replaceElementId != null) {
                        updateSelectedElement(replaceElementId) { el ->
                            if (el is ImageElement) el.copy(uriString = savedFileUri) else el
                        }
                    } else {
                        val image = ImageElement(
                            id = newElementId(),
                            uriString = savedFileUri,
                            widthFraction = 0.44f,
                            heightFraction = 0.24f,
                            cornerRadiusDp = 20f,
                        )
                        _editorState.update {
                            val next = if (asBackground) {
                                EditorReducer.setBackgroundImage(it, image)
                            } else {
                                EditorReducer.addElement(it, image)
                            }
                            if (asBackground) next.copy(activeTab = null, selectedElementId = null)
                            else next.copy(activeTab = EditorToolTab.EDIT)
                        }
                    }
                    // Persist file references before allowing a second operation.
                    repository.saveDraft(_editorState.value.draft())
                }
            }
            collectUnusedImages()
        }
    }

    fun updateSelectedElement(
        elementId: String,
        recordHistory: Boolean = true,
        transform: (CanvasElement) -> CanvasElement,
    ) {
        if (recordHistory) finishInspectorEdit()
        val before = _editorState.value
        val after = EditorReducer.updateElement(before, elementId, recordHistory, transform)
        if (!recordHistory && before.design != after.design && inspectorStart == null) {
            inspectorStart = before.design
        }
        _editorState.value = after
        if (recordHistory && before.design != after.design &&
            after.design.elements.any { it.id == elementId && it is ImageElement }) flushDraft()
    }

    fun finishInspectorEdit() {
        val before = inspectorStart ?: return
        inspectorStart = null
        _editorState.update { EditorReducer.commitGestureSnapshot(it, before) }
        if (_editorState.value.design.elements.any { it is ImageElement }) flushDraft()
    }

    fun useImageAsBackground(elementId: String) {
        finishInspectorEdit()
        _editorState.update { state ->
            val image = state.design.elements.firstOrNull { it.id == elementId } as? ImageElement
                ?: return@update state
            EditorReducer.setBackgroundImage(state, image)
        }
        flushDraft()
    }

    // --- Information parts ---

    fun addInfoTextElement(template: String) {
        val el = TextElement(
            id = newElementId(),
            xFraction = 0.5f,
            yFraction = 0.66f,
            text = template,
            colorArgb = 0xFFF8FAFC,
            fontSizeSp = 15f,
            bold = true,
            dynamicTemplate = true,
        )
        _editorState.update {
            EditorReducer.addElement(it, el).copy(activeTab = EditorToolTab.EDIT)
        }
    }

    fun duplicateElement(elementId: String) {
        _editorState.update { EditorReducer.duplicateElement(it, elementId) }
    }

    fun deleteElement(elementId: String) {
        val existed = _editorState.value.design.elements.any { it.id == elementId }
        _editorState.update { EditorReducer.deleteElement(it, elementId) }
        if (existed) {
            _snackbarMessages.tryEmit(
                SnackbarEvent(
                    message = "パーツを削除しました",
                    actionLabel = "元に戻す",
                    undoOnAction = true,
                ),
            )
        }
    }

    fun toggleElementVisibility(elementId: String) {
        _editorState.update { EditorReducer.toggleVisibility(it, elementId) }
    }

    fun bringForward(elementId: String) {
        _editorState.update { EditorReducer.bringForward(it, elementId) }
    }

    fun sendBackward(elementId: String) {
        _editorState.update { EditorReducer.sendBackward(it, elementId) }
    }

    // --- Background & Animation ---

    fun updateBackground(
        primaryColorArgb: Long = _editorState.value.design.backgroundColorArgb,
        secondaryColorArgb: Long = _editorState.value.design.secondaryBackgroundColorArgb,
        gradientEnabled: Boolean = _editorState.value.design.backgroundGradientEnabled,
        animationStyle: AnimationStyle = _editorState.value.design.animationStyle,
    ) {
        _editorState.update { state ->
            val updated = state.design.copy(
                backgroundColorArgb = primaryColorArgb,
                secondaryBackgroundColorArgb = secondaryColorArgb,
                backgroundGradientEnabled = gradientEnabled,
                animationStyle = animationStyle,
                tintBackgroundImage = state.design.tintBackgroundImage ||
                    primaryColorArgb != state.design.backgroundColorArgb ||
                    secondaryColorArgb != state.design.secondaryBackgroundColorArgb ||
                    gradientEnabled != state.design.backgroundGradientEnabled,
            )
            EditorReducer.pushDesignChange(state, updated)
        }
    }

    /** Design-wide changes (scene effect, touch effect, sky). Sliders pass recordHistory = false. */
    fun updateDesign(recordHistory: Boolean = true, transform: (CanvasDesign) -> CanvasDesign) {
        if (recordHistory) finishInspectorEdit()
        val before = _editorState.value
        val after = EditorReducer.updateDesign(before, recordHistory, transform)
        if (!recordHistory && before.design != after.design && inspectorStart == null) {
            inspectorStart = before.design
        }
        _editorState.value = after
        // A chosen composition is a commit point, not a slider intermediate.
        if (recordHistory && before.design.elements.filterIsInstance<ImageElement>() !=
            after.design.elements.filterIsInstance<ImageElement>()) flushDraft()
    }

    // --- Conditional Rules & Simulator ---

    fun addRule(rule: ConditionalRule) {
        _editorState.update { EditorReducer.addRule(it, rule) }
    }

    fun toggleRule(ruleId: String) {
        _editorState.update { EditorReducer.toggleRule(it, ruleId) }
    }

    fun deleteRule(ruleId: String) {
        _editorState.update { EditorReducer.deleteRule(it, ruleId) }
    }

    fun setSimulatorEnabled(enabled: Boolean) {
        _editorState.update { it.copy(simulatorEnabled = enabled) }
    }

    fun updateSimulatorValues(
        batteryPercent: Int = _editorState.value.simulatedBatteryPercent,
        isCharging: Boolean = _editorState.value.simulatedIsCharging,
        hourOfDay: Int = _editorState.value.simulatedHourOfDay,
    ) {
        _editorState.update {
            it.copy(
                simulatedBatteryPercent = batteryPercent.coerceIn(0, 100),
                simulatedIsCharging = isCharging,
                simulatedHourOfDay = hourOfDay.coerceIn(0, 23),
            )
        }
    }

    // --- Helpers ---

    private fun collectUnusedImages() {
        viewModelScope.launch {
            fileOperations.withLock {
                val stored = runCatching { repository.imageReferences() }.getOrNull() ?: return@withLock
                val editor = _editorState.value
                val openDesigns = if (_route.value == ScreenRoute.Editor || editor.hasUnsavedChanges) {
                    editor.undoStack + editor.redoStack + editor.design +
                        listOfNotNull(gestureStartDesign, inspectorStart)
                } else {
                    emptyList()
                }
                val editing = openDesigns.flatMap { it.elements }
                    .filterIsInstance<ImageElement>().map { it.uriString }
                withContext(Dispatchers.IO) {
                    CanvasImageStore.removeUnreferenced(getApplication(), stored + editing)
                }
            }
        }
    }

    private fun readSystemSnapshot(): DynamicDataSnapshot {
        val ctx = getApplication<Application>()
        val intent = runCatching {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            82
        }
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return previewEnvironment.addTo(
            DynamicDataSnapshot.fromSystem(
                batteryPercent = percent,
                isCharging = charging,
                use24Hour = android.text.format.DateFormat.is24HourFormat(ctx),
            ),
            optionalFeatures.value,
            ctx,
        )
    }

    private fun newElementId(): String = "el_${UUID.randomUUID().toString().take(8)}"

    private fun normalizeDegrees(deg: Float): Float {
        var result = deg % 360f
        if (result > 180f) result -= 360f
        if (result < -180f) result += 360f
        return result
    }
}
