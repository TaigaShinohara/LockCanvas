package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.ui.isFullBackground
import java.text.DateFormat
import java.util.Date

internal data class CaptionChange(val before: String?, val after: String?)

internal fun captionChanges(before: CanvasDesign, after: CanvasDesign): List<CaptionChange> {
    val original = before.elements.filterIsInstance<TextElement>().associate { it.id to it.text }
    val replacement = after.elements.filterIsInstance<TextElement>().associate { it.id to it.text }
    return (original.keys + replacement.keys).mapNotNull { id ->
        val old = original[id]
        val new = replacement[id]
        if (old == new) null else CaptionChange(old, new)
    }
}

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
        val details: @Composable () -> Unit = {
            if (active.updatedAtEpochMs > 0L) {
                val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(active.updatedAtEpochMs))
                Text("保存日時　$time", style = MaterialTheme.typography.bodySmall)
            }
            if (captions.isNotEmpty()) {
                Text("文字の変更", style = MaterialTheme.typography.labelLarge)
                captions.forEach { change ->
                    val value = if (showAfter) change.after else change.before
                    Text(value?.let { "「$it」" } ?: "（なし）", style = MaterialTheme.typography.bodyLarge)
                }
            }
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
        } else {
            details()
            Canvas(
                Modifier.align(Alignment.CenterHorizontally).heightIn(min = 220.dp, max = 260.dp)
                    .aspectRatio(9f / 19.5f).clip(RoundedCornerShape(12.dp)),
            ) { drawDesign(active) }
        }
    }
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
