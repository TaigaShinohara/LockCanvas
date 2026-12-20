package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.ui.isFullBackground
import java.text.DateFormat
import java.util.Date
import java.text.NumberFormat

@Composable
internal fun DesignComparison(
    before: CanvasDesign,
    after: CanvasDesign,
    beforeLabel: String,
    afterLabel: String,
    notice: String,
    drawDesign: androidx.compose.ui.graphics.drawscope.DrawScope.(CanvasDesign) -> Unit,
) {
    var showAfter by remember(before, after) { mutableStateOf(true) }
    val active = if (showAfter) after else before
    val captions = remember(before, after) { captionChanges(before, after) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(notice)
        if (before.name != after.name) Text("名前　${before.name} → ${after.name}")
        if (before.elements.filter { it.isFullBackground() } != after.elements.filter { it.isFullBackground() }) {
            Text("背景の写真が変わります")
        }
        if (before.backgroundColorArgb != after.backgroundColorArgb ||
            before.secondaryBackgroundColorArgb != after.secondaryBackgroundColorArgb ||
            before.backgroundMode != after.backgroundMode ||
            before.backgroundGradientEnabled != after.backgroundGradientEnabled
        ) {
            Text("背景色や空の設定が変わります")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showAfter, { showAfter = false }, { Text(beforeLabel) }, modifier = Modifier.weight(1f))
            FilterChip(showAfter, { showAfter = true }, { Text(afterLabel) }, modifier = Modifier.weight(1f))
        }
        val savedAt: @Composable () -> Unit = {
            if (active.updatedAtEpochMs > 0L) {
                val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(active.updatedAtEpochMs))
                Text("保存日時　$time", style = MaterialTheme.typography.bodySmall)
            }
        }
        val details: @Composable () -> Unit = {
            captions.forEach { change -> CaptionChangeDetails(change, showAfter) }
        }
        val compact = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale < 470
        if (compact) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.height(118.dp).aspectRatio(9f / 19.5f).clip(RoundedCornerShape(8.dp))) {
                    drawDesign(active)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    details()
                }
            }
            savedAt()
        } else {
            savedAt()
            if (captions.isNotEmpty()) Text("文字の変更", style = MaterialTheme.typography.labelLarge)
            details()
            Canvas(
                Modifier.align(Alignment.CenterHorizontally).heightIn(min = 220.dp, max = 260.dp)
                    .aspectRatio(9f / 19.5f).clip(RoundedCornerShape(12.dp)),
            ) { drawDesign(active) }
        }
    }
}

@Composable
private fun CaptionChangeDetails(change: CaptionChange, showAfter: Boolean) {
    val before = change.before
    val after = change.after
    val selected = if (showAfter) after else before
    val label = selected?.text?.ifBlank { "空の文字" }
    if (before == null || after == null) {
        val sample = before ?: after ?: return
        Text(
            if (selected != null) "「$label」・${captionArea(sample)}"
            else "「${sample.text.ifBlank { "空の文字" }}」・なし",
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    Text(
        "「$label」・${captionArea(if (showAfter) after else before)}",
        style = MaterialTheme.typography.bodyLarge,
    )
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
        Text("大きさ　${format.format(beforeSize)} → ${format.format(afterSize)}")
    }
    if (before.xFraction != after.xFraction || before.yFraction != after.yFraction) {
        val from = captionArea(before)
        val to = captionArea(after)
        Text(
            if (from == to) "位置　${captionPosition(before)} → ${captionPosition(after)}"
            else "位置　$from → $to",
        )
    }
    if (before.visible != after.visible) {
        Text(if (after.visible) "表示状態　非表示 → 表示" else "表示状態　表示 → 非表示")
    }
    val otherChanges = listOfNotNull(
        "書体".takeIf { before.font != after.font || before.bold != after.bold },
        "文字間隔".takeIf { before.letterSpacing != after.letterSpacing },
        "傾き".takeIf { before.rotationDegrees != after.rotationDegrees },
        "透明度".takeIf { before.alpha != after.alpha },
        "重なり順".takeIf { before.zIndex != after.zIndex },
        "動き・発光".takeIf { before.fx != after.fx || before.glowDp != after.glowDp },
        "文字の自動更新".takeIf { before.dynamicTemplate != after.dynamicTemplate },
    )
    if (otherChanges.isNotEmpty()) Text("${otherChanges.joinToString("・")}が変わります")
}

@Composable
private fun CaptionColorChange(label: String, before: Long?, after: Long?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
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
private fun CaptionColor(color: Long?) {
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
) {
    drawIntoCanvas { canvas ->
        renderer.drawScene(
            canvas = canvas.nativeCanvas, width = size.width.toInt(), height = size.height.toInt(),
            design = design, snapshot = snapshot.withLiveSeconds(), animationTimeSec = 1.2f,
            selectedElementId = null, showSafeAreaGuides = false, showChargingAnimation = false,
        )
    }
}
