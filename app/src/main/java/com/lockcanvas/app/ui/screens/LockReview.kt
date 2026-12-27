package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.LockCondition
import com.lockcanvas.app.engine.LockPart
import com.lockcanvas.app.engine.LockReport
import com.lockcanvas.app.engine.TextReading
import com.lockcanvas.app.engine.RuleEvaluator
import com.lockcanvas.app.engine.TemplateFormatter
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.engine.inspectLock
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.GaugeSource
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.isFullBackground
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Compare the same frozen scene across all six overlays, including the ones
 * the user is not currently looking at. A different part hidden by the same
 * notification is still a new collision. */
internal fun LockReport.changesFrom(before: LockReport): Pair<List<String>, List<String>> {
    fun differences(from: LockReport, to: LockReport) = buildList {
        val added = LockCondition.all.associateWith { condition ->
            (to.collisions[condition].orEmpty() - from.collisions[condition].orEmpty()).map { it.second }
        }.filterValues { it.isNotEmpty() }
        if (added.isNotEmpty()) {
            val parts = added.values.flatten().distinct().joinToString("・") { it.label }
            add("${added.size}通りで${parts}との重なり")
        }
        if (!from.clipped && to.clipped) add("画面端での切れ")
        val shared = from.readings.map { it.id }.intersect(to.readings.map { it.id }.toSet())
        fun newlyAffected(test: (TextReading) -> Boolean): Boolean {
            val previous = from.readings.filter(test).mapTo(mutableSetOf()) { it.id }
            return to.readings.any { it.id in shared && it.id !in previous && test(it) }
        }
        if (newlyAffected { it.small }) add("小さすぎる文字")
        if (newlyAffected { it.faint }) add("背景に紛れる文字")
        if (to.clockContrast.any { (large, value) ->
                value != null && value < 4.5 && (from.clockContrast[large] ?: 0.0) >= 4.5
            }) add("背景に紛れる時計")
        if (to.songContrast?.let { it < 4.5 } == true && (from.songContrast ?: 0.0) >= 4.5) add("背景に紛れる曲名")
        if (LockCondition.all.any { (to.tight[it].orEmpty() - from.tight[it].orEmpty() - from.overlaps[it].orEmpty()).isNotEmpty() }) {
            add("余白の狭さ")
        }
    }
    return differences(this, before) to differences(before, this)
}

internal data class ReviewOption(val label: String, val design: CanvasDesign)

internal fun CanvasDesign.withPhoto(photo: ImageElement) = copy(elements = elements.map {
    if (it is ImageElement && it.id == photo.id) photo else it
})

internal fun readabilityOptions(
    original: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    images: Set<String>,
): List<ReviewOption> = buildList {
    add(ReviewOption("原案", original))
    val visible = RuleEvaluator.evaluate(original, snapshot).design.elements.filter { it.visible }
    val photo = visible.firstOrNull { it.isFullBackground() } as? ImageElement
    val captions = visible.filterIsInstance<TextElement>().filter {
        !it.contrastShadow && it.alpha > 0f &&
            (if (it.dynamicTemplate) TemplateFormatter.format(it.text, snapshot) else it.text).isNotBlank()
    }.map { it.id }.toSet()
    if (!original.hideOnLockScreen && captions.isNotEmpty()) {
        add(ReviewOption("文字に影", original.copy(elements = original.elements.map {
            if (it is TextElement && it.id in captions) it.copy(contrastShadow = true) else it
        })))
    }
    if (photo != null && photo.id in images && photo.topShade < .9f) {
        val source = original.elements.filterIsInstance<ImageElement>().first { it.id == photo.id }
        add(ReviewOption("上部を暗く", original.withPhoto(source.copy(topShade = (source.topShade + .45f).coerceAtMost(.9f)))))
    }
    if (!original.hideOnLockScreen && visible.any { !it.isFullBackground() }) {
        if (!original.roomyLockContent) add(ReviewOption("配置を広げる", original.copy(roomyLockContent = true)))
        else add(ReviewOption("標準の配置に戻す", original.copy(roomyLockContent = false)))
        add(ReviewOption("表示項目を減らす（背景のみ）", original.copy(hideOnLockScreen = true)))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LockReviewEntry(
    design: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    charging: Boolean,
    example: LockExample,
    renderer: CanvasSceneRenderer,
    enabled: Boolean,
    update: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
    manual: @Composable (Modifier) -> Unit,
) {
    val readingFocus = remember { FocusRequester() }
    val photoFocus = remember { FocusRequester() }
    val manualTarget = remember { BringIntoViewRequester() }
    var open by remember(design.id) { mutableStateOf(false) }
    var framing by remember(design.id) { mutableStateOf(false) }
    var restoreFocus by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    if (!open && restoreFocus) LaunchedEffect(Unit) {
        withFrameNanos { }
        if (showManual) manualTarget.bringIntoView()
        else if (framing) photoFocus.requestFocus() else readingFocus.requestFocus()
        restoreFocus = false
        showManual = false
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        FilledTonalButton(
            onClick = { framing = false; open = true }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(readingFocus),
        ) { Text("読みやすさを確認") }
        if (design.elements.any { it.isFullBackground() }) {
            OutlinedButton(
                onClick = { framing = true; open = true }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(photoFocus),
            ) { Text("写真の主役を指定") }
        }
    }
    manual(Modifier.bringIntoViewRequester(manualTarget))
    if (open) key(design) {
        // Freeze the data while comparing, so a minute change or a different
        // rule cannot be mistaken for the result of adopting an option.
        val frozen = remember { snapshot }
        val chargingNow = remember { charging }
        LockReviewDialog(
            original = design, snapshot = frozen, charging = chargingNow,
            renderer = renderer, example = example, framing = framing,
            onClose = { result, manualEdit ->
                if (result != null && enabled) {
                    update(true) { current -> if (current == design) result else current }
                }
                showManual = manualEdit
                open = false
                restoreFocus = true
            },
        )
    }
}

@Composable
private fun rememberReport(
    design: CanvasDesign, snapshot: DynamicDataSnapshot, charging: Boolean, viewport: PortraitViewport,
): State<Result<LockReport>?> {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    return key(design, snapshot, charging, viewport, density) {
        produceState<Result<LockReport>?>(null) {
            value = withContext(Dispatchers.Default) {
                val renderer = CanvasSceneRenderer(context)
                try {
                    // Bound memory on high-resolution displays. Unit conversion uses
                    // the real screen width and Android's current font scaling.
                    val width = viewport.width.coerceAtMost(720)
                    val height = (width / viewport.aspect).toInt().coerceAtLeast(1)
                    Result.success(inspectLock(
                        renderer, design, snapshot, width, height, charging,
                        noticeText = noticeText(density, viewport),
                    ) {
                        with(density) { (it * viewport.width).toSp().value }
                    })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                } finally {
                    renderer.clearImageCache()
                }
            }
        }
    }
}

@Composable
internal fun LockReviewDialog(
    original: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    charging: Boolean,
    renderer: CanvasSceneRenderer,
    example: LockExample,
    framing: Boolean,
    onClose: (CanvasDesign?, Boolean) -> Unit,
) {
    val viewport = portraitViewport()
    val base by rememberReport(original, snapshot, charging, viewport)
    val report = base?.getOrNull()
    var full by remember { mutableStateOf(false) }
    val photo = original.elements.firstOrNull { it.isFullBackground() } as? ImageElement
    val aspect = photo?.let { report?.images?.get(it.id) }
    val frame = if (framing && report != null && photo != null && aspect != null && photo.supportsFraming()) {
        rememberFraming(original, photo, aspect, viewport.aspect, report.regions)
    } else null
    val proposals = if (framing) frame?.options.orEmpty() else remember(original, snapshot, report) {
        readabilityOptions(original, snapshot, report?.images?.keys.orEmpty())
    }
    val layout = proposals.firstOrNull { it.design.roomyLockContent != original.roomyLockContent }
    val layoutResult = layout?.let { rememberReport(it.design, snapshot, charging, viewport).value }
    val layoutChanges = if (report != null) layoutResult?.getOrNull()?.changesFrom(report) else null
    val excluded = layoutChanges?.second.orEmpty()
    val options = proposals.filter { it != layout || (layoutChanges != null && excluded.isEmpty()) }
    // Loading image metadata may add another option. Keep the user's pick.
    var selection by remember(original) { mutableStateOf<CanvasDesign?>(null) }
    val chosen = options.indexOfFirst { it.design == selection }.coerceAtLeast(0)
    val candidate = options.getOrNull(chosen)?.design ?: original
    val activeReport = when (candidate) {
        original -> base
        layout?.design -> layoutResult
        else -> rememberReport(candidate, snapshot, charging, viewport).value
    }
    val changes = if (report != null && candidate != original)
        activeReport?.getOrNull()?.changesFrom(report) else null
    val scene: DrawScope.() -> Unit = {
        val native = drawContext.canvas.nativeCanvas
        val checkpoint = native.save()
        try {
            // Paint at the same logical resolution even in the small preview.
            native.scale(size.width / viewport.width, size.height / viewport.height)
            renderer.drawScene(
                native, viewport.width, viewport.height, candidate, snapshot,
                animationTimeSec = 1.2f, surface = WallpaperSurface.LOCK,
                showChargingAnimation = charging, showMissingImagePlaceholder = false,
            )
        } finally {
            native.restoreToCount(checkpoint)
        }
    }
    WallpaperDialog(onClose = { onClose(null, false) }) {
        Surface(Modifier.fillMaxSize()) {
            WallpaperLayout(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 4.dp),
                controlsMaxFraction = .60f,
                artwork = {
                    Canvas(
                        Modifier.aspectRatio(viewport.aspect).clipToBounds()
                            .subjectFrame(frame, chosen)
                            .surfaceExample(WallpaperSurface.LOCK, snapshot.timeText, example),
                        onDraw = scene,
                    )
                },
            ) {
                Text(
                    if (framing) "写真の主役を指定" else "読みやすさを確認",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(
                    onClick = { full = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("全画面で確認") }
                if (framing && frame != null) {
                    FramingControls(frame, chosen, example.condition) { selection = null }
                } else if (framing && base != null) {
                    Text("写真の向きや位置を測れません。構図は手動で調整して実機で確認してください。")
                }
                if (activeReport == null) {
                    Text("見本を確認中…", style = MaterialTheme.typography.bodyMedium)
                } else if (activeReport.isFailure) {
                    Text("読みやすさを測れません。全画面や実機で確認してください。")
                } else if (!framing) {
                    ReadingSummary(activeReport.getOrThrow(), example.condition, candidate, snapshot)
                }
                LockExamplePicker(example)
                if (excluded.isNotEmpty()) {
                    Text("「${layout?.label}」は候補から外しました。6通りを比べると、${excluded.joinToString("、")}が増えます。")
                }
                if (options.size > 1) {
                    Text("比べる", style = MaterialTheme.typography.titleSmall)
                    Column(Modifier.fillMaxWidth().selectableGroup()) {
                        options.forEachIndexed { index, option ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .selectable(chosen == index, onClick = { selection = option.design }, role = Role.RadioButton)
                                    .heightIn(min = 48.dp).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(chosen == index, null)
                                Text(option.label, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                    if (changes != null) {
                        val (better, worse) = changes
                        if (better.isNotEmpty()) Text("改善する点　" + better.joinToString("、"))
                        if (worse.isNotEmpty()) Text("悪化する点　" + worse.joinToString("、") + "。別の案を選んでください。")
                        if (worse.isEmpty() && better.isEmpty()) Text("6通りの見本で警告の増減はありません。")
                    }
                    Text(
                        when {
                            candidate.hideOnLockScreen && !original.hideOnLockScreen ->
                                "ロック画面では文字やゲージがすべて非表示になります。"
                            candidate.elements != original.elements ->
                                "影や写真の変更はホームと共通です。採用後も「元に戻す」1回で戻せます。"
                            else -> "採用するまで作品は変わりません。採用後も「元に戻す」1回で戻せます。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { onClose(candidate, false) },
                        enabled = changes != null && changes.second.isEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("この案を採用") }
                }
                if (photo != null) TextButton(
                    onClick = { onClose(null, true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("採用せず写真を手動で調整") }
                TextButton(
                    onClick = { onClose(null, false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("変更せず閉じる") }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
    if (full) PreviewZoom(
        { full = false },
        modifier = Modifier.surfaceExample(WallpaperSurface.LOCK, snapshot.timeText, example),
        draw = scene,
    )
}

internal val LockPart.label get() = when (this) {
    LockPart.CLOCK -> "時計"
    LockPart.NOTIFICATIONS -> "通知"
    LockPart.AUTH -> "認証"
    LockPart.SONG -> "曲名検索"
    LockPart.CONTROLS -> "画面下の操作"
    LockPart.DESIGN -> "作品の文字や時計"
}

@Composable
private fun ReadingSummary(
    report: LockReport, condition: LockCondition, design: CanvasDesign, snapshot: DynamicDataSnapshot,
) {
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }
    val overlaps = report.overlaps[condition].orEmpty()
    val clock = report.clockContrast[condition.large]
    val tight = report.tight[condition].orEmpty() - overlaps
    val songFaint = report.songContrast?.let { it < 4.5 } == true
    val warnings = buildList {
        if (overlaps.isNotEmpty()) add("作品が${overlaps.joinToString("・") { it.label }}と重なる可能性")
        if (tight.isNotEmpty()) add("作品と${tight.joinToString("・") { it.label }}の間が狭い可能性")
        if (report.clipped) add("画面や表示枠の端で切れる可能性")
        if (clock != null && clock < 4.5) add("白い時計の例が背景に紛れる可能性")
        if (songFaint) add("白い曲名の例が背景に紛れる可能性")
    }
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (warnings.isNotEmpty()) Text(warnings.joinToString("。"), style = MaterialTheme.typography.titleSmall)
        if (report.incomplete || clock == null) Text("一部を測れません。実機で確認してください。")
        if (warnings.isEmpty() && report.readings.none { it.small || it.faint } && !report.incomplete && clock != null) Text("この見本では目安を下回る文字や重なりは見つかりませんでした。")
        val captions = remember(design, snapshot) { shownCaptions(design, snapshot).associateBy { it.element.id } }
        val groups = report.readings.groupBy { it.id }
        val gauges = design.elements.filterIsInstance<BatteryGaugeElement>().associateBy { it.id }
        fun label(id: String) = captions[id]?.let { "${it.label}（${it.location}）" } ?: when (gauges[id]?.source) {
            GaugeSource.BATTERY -> "電池残量のゲージ"
            GaugeSource.DAY_PROGRESS -> "今日の進み具合のゲージ"
            GaugeSource.YEAR_PROGRESS -> "今年の進み具合のゲージ"
            GaugeSource.HOUR_PROGRESS -> "1時間の進み具合のゲージ"
            GaugeSource.MINUTE_PROGRESS -> "1分の進み具合のゲージ"
            null -> "文字"
        }
        groups.forEach { (id, lines) ->
            val small = lines.any { it.small }
            val faint = lines.any { it.faint }
            val action = when {
                small && faint -> "文字が小さく、背景に紛れています。文字を大きくし、背景と違う明るさの色を選んでください。"
                small -> "文字が小さいため、文字を大きくするか表示項目を減らしてください。"
                faint -> "背景に紛れています。文字の色か背景の明るさを変えてください。"
                else -> return@forEach
            }
            Text("${label(id)}　$action")
        }
        var details by remember { mutableStateOf(false) }
        if (groups.isNotEmpty()) TextButton(onClick = { details = !details }) {
            Text(if (details) "数値を閉じる" else "文字サイズと明暗比を見る")
        }
        if (details) Text("目安は文字サイズ14sp以上、背景との明暗比4.5以上です。")
        if (details) groups.forEach { (id, lines) ->
            val label = label(id)
            val minSize = format.format(lines.minOf { it.sizeSp })
            val ratio = lines.mapNotNull { it.contrast }.minOrNull()?.let { format.format(it) } ?: "不明"
            Text("$label　最小${minSize}sp・明暗比 $ratio", style = MaterialTheme.typography.bodyMedium)
        }
        if (details) report.songContrast?.let {
            Text("曲名の例　明暗比 ${format.format(it)}", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "配置後の文字と背面を${report.frames}場面で比較した目安です。影は除いています。時計や曲名の色と実際の位置は実機で確認してください。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
