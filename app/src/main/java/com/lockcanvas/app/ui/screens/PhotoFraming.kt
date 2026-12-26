package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.engine.ContentArea
import com.lockcanvas.app.engine.LockCondition
import com.lockcanvas.app.engine.LockRegions
import com.lockcanvas.app.engine.centerX
import com.lockcanvas.app.engine.centerY
import com.lockcanvas.app.engine.conflicts
import com.lockcanvas.app.engine.coverProjection
import com.lockcanvas.app.engine.cutOff
import com.lockcanvas.app.engine.height
import com.lockcanvas.app.engine.photoOptions
import com.lockcanvas.app.engine.width
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** EditorReducer normalizes full backgrounds on import. Do not claim a precise
 * projection for an older manually rotated or animated layer. */
internal fun ImageElement.supportsFraming() =
    xFraction == .5f && yFraction == .5f && widthFraction == 1f && heightFraction == 1f &&
        scale == 1f && rotationDegrees == 0f && !fx.isAnimated && alpha > 0f &&
        cropX in 0f..1f && cropY in 0f..1f && cropZoom in 1f..3f

internal class FramingState(
    private val original: CanvasDesign,
    private val photo: ImageElement,
    private val imageAspect: Float,
    private val screenAspect: Float,
    val regions: LockRegions,
) {
    private val projection = coverProjection(imageAspect, screenAspect, photo.cropZoom)
    private val initial = listOf(ReviewOption("現在の構図", original))
    var options by mutableStateOf(initial)
        private set
    // Intentionally neither rememberSaveable nor part of EditorUiState.
    var subject by mutableStateOf<ContentArea?>(null)
        private set
    var searching by mutableStateOf(false)
        private set

    fun shown(index: Int): ContentArea? {
        val source = subject ?: return null
        val selected = options.getOrNull(index)?.design?.elements?.firstOrNull { it.id == photo.id } as? ImageElement
            ?: photo
        return coverProjection(imageAspect, screenAspect, selected.cropZoom).project(source, selected)
    }

    fun select(x: Float, y: Float) = change(projection.select(photo, x, y, subject))

    fun adjust(dx: Float, dy: Float, factor: Float = 1f) {
        val current = subject ?: return
        val frame = projection.project(current, photo)
        val moved = projection.select(
            photo, (frame.centerX + dx).coerceIn(0f, 1f), (frame.centerY + dy).coerceIn(0f, 1f), current,
        )
        change(if (factor == 1f) moved else projection.resize(moved, factor))
    }

    private fun change(next: ContentArea) {
        if (next == subject) return
        options = initial
        searching = true
        subject = next
    }

    suspend fun compare() {
        val source = subject ?: return
        delay(100) // Wait until dragging or pinching pauses.
        val candidates = withContext(Dispatchers.Default) {
            photoOptions(photo, imageAspect, screenAspect, source, regions)
        }
        if (source != subject) return
        options = initial + candidates.drop(1).map { option ->
            val label = if (option.cropZoom == photo.cropZoom) "移動だけ"
                else "移動と拡大（${(option.cropZoom * 100f).roundToInt()}%）"
            ReviewOption(label, original.withPhoto(option))
        }
        searching = false
    }
}

@Composable
internal fun rememberFraming(
    original: CanvasDesign, photo: ImageElement, imageAspect: Float,
    screenAspect: Float, regions: LockRegions,
): FramingState {
    val state = remember(original, photo, imageAspect, screenAspect, regions) {
        FramingState(original, photo, imageAspect, screenAspect, regions)
    }
    LaunchedEffect(state, state.subject) { state.compare() }
    return state
}

internal fun Modifier.subjectFrame(state: FramingState?, chosen: Int): Modifier {
    if (state == null) return this
    val gestures = if (chosen != 0) Modifier else Modifier
        .pointerInput(state) {
            detectTapGestures { point -> state.select(point.x / size.width, point.y / size.height) }
        }
        .pointerInput(state) {
            detectTransformGestures { _, pan, zoom, _ ->
                state.adjust(pan.x / size.width, pan.y / size.height, zoom)
            }
        }
    return then(gestures).drawWithContent {
        drawContent()
        val frame = state.shown(chosen) ?: return@drawWithContent
        val top = Offset(frame.left * size.width, frame.top * size.height)
        val extent = Size(frame.width * size.width, frame.height * size.height)
        drawRect(Color.Black, top, extent, style = Stroke(4.dp.toPx()))
        drawRect(Color.White, top, extent, style = Stroke(2.dp.toPx()))
    }
}

private val LockCondition.name get() =
    (if (large) "時計大" else "時計小") + when (count) {
        0 -> "・通知なし"
        1 -> "・通知1件"
        else -> "・通知多数"
    }

@Composable
internal fun FramingControls(
    state: FramingState,
    chosen: Int,
    condition: LockCondition,
    reset: () -> Unit,
) {
    val frame = state.shown(chosen)
    if (frame == null) {
        Text("写真の残したいところをタップしてください。枠は保存されません。")
        OutlinedButton(
            onClick = { state.select(.5f, .5f) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("中央に枠を置く") }
        return
    }
    val position = "枠の中心は左から${(frame.centerX * 100).roundToInt()}%、上から${(frame.centerY * 100).roundToInt()}%。幅は画面の${(frame.width * 100).roundToInt()}%"
    val conflicts = frame.conflicts(state.regions)
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(position, style = MaterialTheme.typography.bodyMedium)
        if (frame.cutOff) Text("枠が画面の端で切れます。")
        val current = conflicts[condition].orEmpty()
        if (current.isNotEmpty()) Text("この見本で${current.distinct().joinToString("・") { it.label }}と重なります。")
        if (conflicts.isNotEmpty()) {
            val affected = if (conflicts.size == LockCondition.all.size) "全6条件" else conflicts.keys.joinToString("、") { it.name }
            Text("重なる見本　$affected", style = MaterialTheme.typography.bodySmall)
        } else if (!frame.cutOff) {
            Text("6つの見本で時計や通知、認証の目安から離れています。実際の位置は実機で確認してください。")
        }
        if (state.searching) Text("構図を確認中…")
        else if (chosen == 0 && state.options.size == 1 && (conflicts.isNotEmpty() || frame.cutOff)) {
            Text("重なりや切れを減らせる案がありません。枠を変えるか、手動で構図を調整できます。")
        }
    }
    if (chosen == 0) {
        Text("枠を指で動かし、2本指で大きさを変えられます。", style = MaterialTheme.typography.bodySmall)
        val adjustments = listOf<Pair<String, () -> Unit>>(
            "左へ" to { state.adjust(-.01f, 0f) }, "右へ" to { state.adjust(.01f, 0f) },
            "上へ" to { state.adjust(0f, -.01f) }, "下へ" to { state.adjust(0f, .01f) },
            "枠を小さく" to { state.adjust(0f, 0f, .9f) }, "枠を大きく" to { state.adjust(0f, 0f, 1.1f) },
        )
        adjustments.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, action) ->
                    OutlinedButton(
                        onClick = action, contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { stateDescription = position },
                    ) { Text(label) }
                }
            }
        }
    } else TextButton(
        onClick = reset, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text("元の構図で枠を調整") }
}
