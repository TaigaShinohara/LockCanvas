package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.isFullBackground
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun ComparisonDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmLabel: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit,
) {
    WallpaperDialog(onDismissRequest, fullScreen = false) {
        Surface(Modifier.wrapContentWidth().safeDrawingPadding().padding(bottom = 24.dp).widthIn(max = 520.dp).fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Box(Modifier.weight(1f, fill = false).padding(vertical = 4.dp)) { content() }
                val narrow = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 350
                val cancel: @Composable () -> Unit = {
                    TextButton(onClick = onDismissRequest) { Text("キャンセル") }
                }
                val confirm: @Composable () -> Unit = {
                    androidx.compose.material3.Button(
                        onClick = onConfirm, enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) { Text(confirmLabel) }
                }
                if (narrow) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        confirm()
                        cancel()
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        cancel()
                        confirm()
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesignComparison(
    before: CanvasDesign,
    after: CanvasDesign,
    beforeLabel: String,
    afterLabel: String,
    notice: String,
    extraNotice: String = "",
    drawDesign: androidx.compose.ui.graphics.drawscope.DrawScope.(CanvasDesign) -> Unit,
) {
    var showAfter by remember(before, after) { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(false) }
    val active = if (showAfter) after else before
    val captions = remember(before, after) { captionChanges(before, after) }
    val original = remember(before) { captionTargets(before.elements.filterIsInstance<TextElement>()).associateBy { it.element.id } }
    val replacement = remember(after) { captionTargets(after.elements.filterIsInstance<TextElement>()).associateBy { it.element.id } }
    val summary = buildList {
        if (captions.isNotEmpty()) {
            add("文字${captions.size}件（${captions.flatMap { it.kinds() }.distinct().joinToString("・")}）")
        }
        if (before.name != after.name) add("名前")
        if (before.hideOnHomeScreen != after.hideOnHomeScreen || before.raiseHomeContent != after.raiseHomeContent)
            add("ホーム画面 → " + if (after.hideOnHomeScreen) "背景のみ" else if (after.raiseHomeContent) "上に寄せる" else "標準")
        if (before.hideOnLockScreen != after.hideOnLockScreen || before.roomyLockContent != after.roomyLockContent)
            add("ロック画面 → " + if (after.hideOnLockScreen) "背景のみ" else if (after.roomyLockContent) "広く使う" else "標準")
        if (before.elements.filter { it.isFullBackground() } != after.elements.filter { it.isFullBackground() }) add("背景写真")
        if (before.backgroundColorArgb != after.backgroundColorArgb ||
            before.secondaryBackgroundColorArgb != after.secondaryBackgroundColorArgb ||
            before.backgroundMode != after.backgroundMode ||
            before.backgroundGradientEnabled != after.backgroundGradientEnabled
        ) add("背景色・空")
        if (before.elements.filterNot { it is TextElement || it.isFullBackground() } !=
            after.elements.filterNot { it is TextElement || it.isFullBackground() }
        ) add("パーツ")
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (summary.isNotEmpty()) {
            Text(summary.joinToString("、"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Text(notice, style = MaterialTheme.typography.bodySmall)
        if (before.name != after.name) Text("名前　${before.name} → ${after.name}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showAfter, { showAfter = false }, { Text(beforeLabel) }, modifier = Modifier.weight(1f))
            FilterChip(showAfter, { showAfter = true }, { Text(afterLabel) }, modifier = Modifier.weight(1f))
        }
        if (active.id in PresetDesigns.ids) {
            Text("標準テンプレート", style = MaterialTheme.typography.bodySmall)
        } else if (active.updatedAtEpochMs > 0L) {
            val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(active.updatedAtEpochMs))
            Text("保存日時　$time", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                DesignThumbnail(if (captions.isEmpty()) 212.dp else 126.dp) { drawDesign(active) }
                TextButton(onClick = { expanded = true }) { Text("拡大") }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val order = (original.keys + replacement.keys).withIndex().associate { it.value to it.index }
                captions.sortedBy { order[it.before?.id ?: it.after?.id] }.forEach { change ->
                    val old = original[change.before?.id]
                    val new = replacement[change.after?.id]
                    val target = if (showAfter) new ?: old else old ?: new
                    if (target != null) {
                        Text("「${target.label}」・${target.location}", style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CaptionChangeDetails(change, old?.location, new?.location)
                    }
                }
            }
        }
        if (extraNotice.isNotEmpty()) Text(extraNotice, style = MaterialTheme.typography.bodySmall)
    }
    if (expanded) PreviewZoom({ expanded = false }) { drawDesign(active) }
}

@Composable
private fun CaptionChangeDetails(change: CaptionChange, fromLocation: String?, toLocation: String?) {
    val before = change.before
    val after = change.after
    if (before == null || after == null) {
        Text(if (before == null) "追加" else "削除")
        return
    }
    if (before.text != after.text) Text("「${before.text}」→「${after.text}」")
    if (before.colorArgb != after.colorArgb) {
        CaptionColorChange("文字色", before.colorArgb, after.colorArgb)
    }
    if (before.gradientColorArgb != after.gradientColorArgb) {
        CaptionColorChange(
            "グラデーション",
            before.gradientColorArgb.takeUnless { it == 0L },
            after.gradientColorArgb.takeUnless { it == 0L },
        )
    }
    val beforeSize = before.fontSizeSp * before.scale
    val afterSize = after.fontSizeSp * after.scale
    if (beforeSize != afterSize) {
        val format = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
        Text("大きさ　${format.format(beforeSize)} → ${format.format(afterSize)}", style = MaterialTheme.typography.bodySmall)
    }
    if (before.xFraction != after.xFraction || before.yFraction != after.yFraction) {
        val from = fromLocation ?: captionArea(before)
        val to = toLocation ?: captionArea(after)
        Text(
            if (from == to) "位置　${captionPosition(before)} → ${captionPosition(after)}"
            else "位置　$from → $to",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (before.visible != after.visible) {
        Text(if (after.visible) "表示状態　非表示 → 表示" else "表示状態　表示 → 非表示")
    }
    val otherChanges = change.otherChanges()
    if (otherChanges.isNotEmpty()) Text("${otherChanges.joinToString("・")}が変わります")
}

@Composable
private fun CaptionColorChange(label: String, before: Long?, after: Long?) {
    Column {
        if (label != "文字色") Text(label, style = MaterialTheme.typography.labelLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CaptionColor(before)
            Text("→")
            CaptionColor(after)
        }
    }
}

@Composable
internal fun CaptionColor(color: Long?) {
    if (color != null) {
        val shape = RoundedCornerShape(3.dp)
        Box(Modifier.size(14.dp).background(Color(color), shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape))
    }
    Text(color?.let(::captionColorName) ?: "なし", style = MaterialTheme.typography.bodySmall)
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawComparisonDesign(
    renderer: CanvasSceneRenderer,
    design: CanvasDesign,
    snapshot: DynamicDataSnapshot,
    selectedId: String? = null,
    surface: WallpaperSurface = WallpaperSurface.ORIGINAL,
    showChargingAnimation: Boolean = false,
) {
    drawIntoCanvas { canvas ->
        renderer.drawScene(
            canvas = canvas.nativeCanvas, width = size.width.toInt(), height = size.height.toInt(),
            design = design, snapshot = snapshot.withLiveSeconds(), animationTimeSec = 1.2f,
            selectedElementId = selectedId, surface = surface, showSafeAreaGuides = false, showChargingAnimation = showChargingAnimation,
        )
    }
}
