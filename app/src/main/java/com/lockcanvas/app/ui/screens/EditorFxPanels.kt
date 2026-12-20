package com.lockcanvas.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lockcanvas.app.model.AnimationStyle
import com.lockcanvas.app.model.BackgroundMode
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.CanvasElement
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.EntranceType
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.MotionType
import com.lockcanvas.app.model.TapReaction
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TouchEffect
import kotlin.math.roundToInt

/** One choice in a picker row: a pictogram and a short everyday-language label. */
internal class FxOption<T>(val value: T, val emoji: String, val label: String)

internal val motionOptions = listOf(
    FxOption(MotionType.NONE, "⏸", "なし"),
    FxOption(MotionType.FLOAT, "🎈", "ふわふわ"),
    FxOption(MotionType.PULSE, "💓", "どきどき"),
    FxOption(MotionType.SPIN, "🌀", "くるくる"),
    FxOption(MotionType.SWING, "🎐", "ゆらゆら"),
    FxOption(MotionType.BLINK, "✨", "ぴかぴか"),
    FxOption(MotionType.ORBIT, "🪐", "ぐるっと回る"),
    FxOption(MotionType.DRIFT, "☁️", "横に流れる"),
    FxOption(MotionType.GLITCH, "⚡", "ノイズ"),
    FxOption(MotionType.RAINBOW, "🌈", "にじいろ"),
)

internal val entranceOptions = listOf(
    FxOption(EntranceType.NONE, "⏸", "なし"),
    FxOption(EntranceType.FADE, "🌫", "ふわっと"),
    FxOption(EntranceType.RISE, "⬆️", "下から"),
    FxOption(EntranceType.DROP, "⬇️", "落ちてくる"),
    FxOption(EntranceType.ZOOM, "🔍", "ズーム"),
    FxOption(EntranceType.SPIN_IN, "🌪", "回って登場"),
    FxOption(EntranceType.TYPEWRITER, "⌨️", "1文字ずつ"),
)

internal val tapOptions = listOf(
    FxOption(TapReaction.NONE, "⏸", "なし"),
    FxOption(TapReaction.BOUNCE, "🫧", "ぽよん"),
    FxOption(TapReaction.SPIN, "🔄", "一回転"),
    FxOption(TapReaction.SHAKE, "📳", "ぶるぶる"),
    FxOption(TapReaction.FLASH, "💡", "ぴかっ"),
    FxOption(TapReaction.POP, "🎉", "ふくらむ"),
)

internal val sceneEffectOptions = listOf(
    FxOption(AnimationStyle.NONE, "⏸", "なし"),
    FxOption(AnimationStyle.SNOW, "❄️", "雪"),
    FxOption(AnimationStyle.RAIN, "🌧", "雨"),
    FxOption(AnimationStyle.STARS, "🌠", "星空"),
    FxOption(AnimationStyle.FIREFLIES, "🌿", "ホタル"),
    FxOption(AnimationStyle.PETALS, "🌸", "花びら"),
    FxOption(AnimationStyle.BUBBLES, "🫧", "泡"),
    FxOption(AnimationStyle.AURORA, "🌌", "オーロラ"),
    FxOption(AnimationStyle.LIQUID, "🌊", "電池の水位"),
    FxOption(AnimationStyle.DIGITAL_RAIN, "🔢", "デジタル雨"),
    FxOption(AnimationStyle.FLOATING_PARTICLES, "🔮", "光のつぶ"),
    FxOption(AnimationStyle.PULSE_GLOW, "🔆", "ひかりの鼓動"),
)

internal val touchEffectOptions = listOf(
    FxOption(TouchEffect.NONE, "⏸", "なし"),
    FxOption(TouchEffect.RIPPLE, "💧", "波紋"),
    FxOption(TouchEffect.SPARKLE, "✨", "きらきら"),
    FxOption(TouchEffect.HEARTS, "💗", "ハート"),
)

internal fun sceneEffectLabel(style: AnimationStyle): String =
    sceneEffectOptions.firstOrNull { it.value == style }?.label ?: "なし"

@Composable
internal fun PanelSectionLabel(text: String, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A swipeable row of large one-tap choices. The result shows on the canvas right away. */
@Composable
internal fun <T> FxOptionRow(
    options: List<FxOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected
            Surface(
                onClick = { onSelect(option.value) },
                modifier = Modifier.semantics {
                    this.selected = isSelected
                    contentDescription = option.label
                },
                shape = MaterialTheme.shapes.medium,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .width(76.dp)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(text = option.emoji, fontSize = 22.sp)
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Collapsed by default: fine-tuning stays out of the way until someone wants it. */
@Composable
internal fun AdvancedSection(
    title: String = "こまかく調整",
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "閉じる" else "開く",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        }
    }
}

@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        )
    }
}

private fun speedText(value: Float): String = when {
    value < 0.7f -> "ゆっくり"
    value > 1.4f -> "はやい"
    else -> "ふつう"
}

private fun amountText(value: Float): String = when {
    value < 0.7f -> "ひかえめ"
    value > 1.4f -> "おおきく"
    else -> "ふつう"
}

/** The "動き" page of the part editor: looping motion, entrance and tap reaction. */
@Composable
internal fun ElementMotionSection(
    element: CanvasElement,
    tiltEnabled: Boolean,
    onUpdateElement: (String, Boolean, (CanvasElement) -> CanvasElement) -> Unit,
    onFinishInspectorEdit: () -> Unit,
    onReplayEntrance: () -> Unit,
    onPreviewTap: (String) -> Unit,
) {
    val fx = element.fx

    PanelSectionLabel("ずっと動かす", "選ぶと上の画面ですぐ動きます")
    FxOptionRow(motionOptions, fx.motion) { motion ->
        onUpdateElement(element.id, true) { it.withFx(it.fx.copy(motion = motion)) }
    }

    PanelSectionLabel("画面がついたとき", "ロック画面を表示するたびに1回再生します")
    FxOptionRow(
        options = if (element is TextElement) entranceOptions else entranceOptions.filter { it.value != EntranceType.TYPEWRITER },
        selected = fx.entrance,
    ) { entrance ->
        onUpdateElement(element.id, true) { it.withFx(it.fx.copy(entrance = entrance)) }
        onReplayEntrance()
    }

    PanelSectionLabel("このパーツをタップしたとき")
    FxOptionRow(tapOptions, fx.tap) { tap ->
        onUpdateElement(element.id, true) { it.withFx(it.fx.copy(tap = tap)) }
        onPreviewTap(element.id)
    }

    AdvancedSection {
        if (fx.motion != MotionType.NONE) {
            LabeledSlider(
                label = "動きの速さ",
                valueText = speedText(fx.speed),
                value = fx.speed,
                valueRange = 0.25f..3f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { v -> onUpdateElement(element.id, false) { it.withFx(it.fx.copy(speed = v)) } },
            )
            LabeledSlider(
                label = "動きの大きさ",
                valueText = amountText(fx.amount),
                value = fx.amount,
                valueRange = 0.25f..3f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { v -> onUpdateElement(element.id, false) { it.withFx(it.fx.copy(amount = v)) } },
            )
            LabeledSlider(
                label = "タイミングをずらす",
                valueText = "${(fx.phase * 100).roundToInt()}%",
                value = fx.phase,
                valueRange = 0f..1f,
                onValueChangeFinished = onFinishInspectorEdit,
                onValueChange = { v -> onUpdateElement(element.id, false) { it.withFx(it.fx.copy(phase = v)) } },
            )
        }
        if (fx.entrance != EntranceType.NONE) {
            LabeledSlider(
                label = "登場を遅らせる",
                valueText = "%.1f秒".format(fx.entranceDelaySec),
                value = fx.entranceDelaySec,
                valueRange = 0f..2f,
                onValueChangeFinished = {
                    onFinishInspectorEdit()
                    onReplayEntrance()
                },
                onValueChange = { v ->
                    onUpdateElement(element.id, false) { it.withFx(it.fx.copy(entranceDelaySec = v)) }
                },
            )
        }
        LabeledSlider(
            label = "スマホを傾けたときの動き",
            valueText = when {
                fx.tiltDepth > 0.05f -> "手前に ${(fx.tiltDepth * 100).roundToInt()}"
                fx.tiltDepth < -0.05f -> "奥に ${(-fx.tiltDepth * 100).roundToInt()}"
                else -> "なし"
            },
            value = fx.tiltDepth,
            valueRange = -1f..1f,
            onValueChangeFinished = onFinishInspectorEdit,
            onValueChange = { v ->
                val snapped = if (v in -0.05f..0.05f) 0f else v
                onUpdateElement(element.id, false) { it.withFx(it.fx.copy(tiltDepth = snapped)) }
            },
        )
        if (!tiltEnabled) {
            Text(
                text = "傾きの動きは、設定で「傾きで奥行き」をオンにすると実機のロック画面で動きます",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Scene-wide effects: what fills the screen and what a touch leaves behind. */
@Composable
internal fun SceneFxSection(
    design: CanvasDesign,
    onUpdateDesign: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
    onFinishEdit: () -> Unit,
    onPreviewTouch: () -> Unit,
) {
    PanelSectionLabel("画面全体の演出", "ロック画面を表示している間だけ動きます")
    FxOptionRow(sceneEffectOptions, design.animationStyle) { style ->
        onUpdateDesign(true) { it.copy(animationStyle = style) }
    }

    PanelSectionLabel("画面にさわったとき")
    FxOptionRow(touchEffectOptions, design.touchEffect) { effect ->
        onUpdateDesign(true) { it.copy(touchEffect = effect) }
        if (effect != TouchEffect.NONE) onPreviewTouch()
    }
    if (design.touchEffect != TouchEffect.NONE) {
        Text(
            text = "タッチの反応は、機種やロック画面の仕様によって出ない場合があります",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (design.elements.any { it is ImageElement && it.widthFraction >= 1f && it.heightFraction >= 1f }) {
        LabeledSlider(
            label = "背景写真の暗さ",
            valueText = "${(design.backgroundDim * 100).toInt()}%",
            value = design.backgroundDim,
            valueRange = 0f..0.7f,
            onValueChangeFinished = onFinishEdit,
            onValueChange = { v -> onUpdateDesign(false) { it.copy(backgroundDim = v) } },
        )
        Text(
            text = "文字が読みにくいときは、写真を少し暗くします",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HomeScreenRow(design, onUpdateDesign)

    if (design.animationStyle != AnimationStyle.NONE || design.touchEffect != TouchEffect.NONE) {
        AdvancedSection {
            if (design.animationStyle != AnimationStyle.NONE) {
                LabeledSlider(
                    label = "演出の量",
                    valueText = amountText(design.effectIntensity),
                    value = design.effectIntensity,
                    valueRange = 0.3f..2f,
                    onValueChangeFinished = onFinishEdit,
                    onValueChange = { v -> onUpdateDesign(false) { it.copy(effectIntensity = v) } },
                )
                LabeledSlider(
                    label = "演出の速さ",
                    valueText = speedText(design.effectSpeed),
                    value = design.effectSpeed,
                    valueRange = 0.3f..2.5f,
                    onValueChangeFinished = onFinishEdit,
                    onValueChange = { v -> onUpdateDesign(false) { it.copy(effectSpeed = v) } },
                )
            }
            FreeColorRow(
                label = "演出の色",
                colors = effectColors,
                selectedArgb = design.effectColorArgb,
                autoLabel = "おまかせ",
                onSelect = { argb -> onUpdateDesign(true) { it.copy(effectColorArgb = argb) } },
            )
        }
    }
}

@Composable
internal fun HomeScreenRow(
    design: CanvasDesign,
    onUpdateDesign: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("ホーム画面では背景だけにする", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "写真や背景色を残して、ホーム画面の文字や時計を隠します",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = design.hideOnHomeScreen,
            onCheckedChange = { on -> onUpdateDesign(true) { it.copy(hideOnHomeScreen = on) } },
        )
    }
}

@Composable
internal fun SkyModeRow(
    design: CanvasDesign,
    onUpdateDesign: (Boolean, (CanvasDesign) -> CanvasDesign) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("時刻で変わる空", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "朝焼け・青空・夕焼け・星空に、実際の時刻で変わります",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = design.backgroundMode == BackgroundMode.TIME_OF_DAY,
            onCheckedChange = { on ->
                onUpdateDesign(true) {
                    it.copy(backgroundMode = if (on) BackgroundMode.TIME_OF_DAY else BackgroundMode.STATIC)
                }
            },
        )
    }
}

internal val effectColors: List<Long> = listOf(
    0xFFFFFFFF, 0xFF64D2FF, 0xFF34D399, 0xFFFBBF24, 0xFFF472B6, 0xFFC084FC, 0xFFF87171,
)

/**
 * Preset swatches plus a "+" that opens a full color picker, so beginners can
 * tap a swatch and everyone else can have any color at all. [autoLabel] adds a
 * leading choice that stores 0, meaning "let the app decide".
 */
@Composable
internal fun FreeColorRow(
    label: String,
    colors: List<Long>,
    selectedArgb: Long,
    onSelect: (Long) -> Unit,
    autoLabel: String? = null,
    allowAlpha: Boolean = false,
) {
    var showPicker by remember { mutableStateOf(false) }
    val isCustom = selectedArgb != 0L && selectedArgb !in colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (autoLabel != null) {
                val isAuto = selectedArgb == 0L
                Surface(
                    onClick = { onSelect(0L) },
                    shape = CircleShape,
                    color = if (isAuto) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        if (isAuto) 2.dp else 1.dp,
                        if (isAuto) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
                    modifier = Modifier.semantics { selected = isAuto },
                ) {
                    Box(modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(autoLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            // "+" comes first so the way to any color is never scrolled out of view.
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (isCustom) {
                            Brush.linearGradient(listOf(Color(selectedArgb.toInt()), Color(selectedArgb.toInt())))
                        } else {
                            Brush.sweepGradient(
                                listOf(
                                    Color(0xFFF87171), Color(0xFFFBBF24), Color(0xFF34D399),
                                    Color(0xFF64D2FF), Color(0xFFC084FC), Color(0xFFF87171),
                                ),
                            )
                        },
                    )
                    .border(
                        width = if (isCustom) 2.5.dp else 1.dp,
                        color = if (isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable(role = Role.Button) { showPicker = true }
                    .semantics { contentDescription = "好きな色を作る" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(22.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape),
                )
            }
            colors.forEach { argb ->
                val isSelected = argb == selectedArgb
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(argb.toInt()))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .clickable(role = Role.RadioButton) { onSelect(argb) }
                        .semantics {
                            selected = isSelected
                            contentDescription = "${captionColorName(argb)} #%08X".format(argb.toInt())
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(18.dp)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), CircleShape),
                        )
                    }
                }
            }
        }
    }
    if (showPicker) {
        ColorPickerDialog(
            initialArgb = if (selectedArgb != 0L) selectedArgb else 0xFF64D2FF,
            allowAlpha = allowAlpha,
            onDismiss = { showPicker = false },
            onConfirm = { argb ->
                showPicker = false
                onSelect(argb)
            },
        )
    }
}

@Composable
internal fun ColorPickerDialog(
    initialArgb: Long,
    allowAlpha: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val initialHsv = remember(initialArgb) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initialArgb.toInt(), it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    var alpha by remember {
        mutableFloatStateOf(if (allowAlpha) ((initialArgb shr 24) and 0xFF) / 255f else 1f)
    }
    val argbInt = android.graphics.Color.HSVToColor(
        (alpha * 255).roundToInt().coerceIn(0, 255),
        floatArrayOf(hue, saturation, brightness),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("好きな色を作る") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(Color(0xFF808080))
                        .background(Color(argbInt))
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "#%08X".format(argbInt),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (Color(argbInt).compositeOver(Color(0xFF808080)).luminance() > 0.179f) Color.Black else Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
                PickerSlider("色合い", hue, 0f..360f) { hue = it }
                PickerSlider("あざやかさ", saturation, 0f..1f) { saturation = it }
                PickerSlider("明るさ", brightness, 0f..1f) { brightness = it }
                if (allowAlpha) PickerSlider("透けぐあい", alpha, 0f..1f) { alpha = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(argbInt.toLong() and 0xFFFFFFFFL) }) { Text("この色にする") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("キャンセル") }
        },
    )
}

@Composable
private fun PickerSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        )
    }
}

/** Seconds tick between the snapshots the screen receives, so they are read at draw time. */
internal fun DynamicDataSnapshot.withLiveSeconds(): DynamicDataSnapshot =
    copy(secondOfMinute = (System.currentTimeMillis() % 60_000L) / 1000f)

@Composable
internal fun InspectorPageTabs(
    page: Int,
    hasFx: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf("見た目", if (hasFx) "動き・タッチ ●" else "動き・タッチ").forEachIndexed { index, label ->
            val isSelected = page == index
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics { selected = isSelected },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}
