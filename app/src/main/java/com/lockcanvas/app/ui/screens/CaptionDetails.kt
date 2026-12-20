package com.lockcanvas.app.ui.screens

import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.TextElement
import kotlin.math.roundToInt

internal data class CaptionTarget(val element: TextElement, val label: String, val location: String)

internal fun captionTargets(elements: List<TextElement>): List<CaptionTarget> {
    val targets = elements.map { element ->
        val text = element.text.lineSequence().joinToString(" ").trim().ifEmpty { "空の文字" }
        val label = if (text.length > 20) text.take(19) + "…" else text
        CaptionTarget(element, label, captionArea(element))
    }
    val groups = targets.groupBy { it.label to it.location }
    return targets.map { target ->
        val group = groups.getValue(target.label to target.location)
        if (group.size == 1) target else target.copy(
            location = "${target.location}・${group.indexOf(target) + 1}件目",
        )
    }
}

internal data class CaptionChange(val before: TextElement?, val after: TextElement?)

internal fun captionChanges(before: CanvasDesign, after: CanvasDesign): List<CaptionChange> {
    val original = before.elements.filterIsInstance<TextElement>().associateBy { it.id }
    val replacement = after.elements.filterIsInstance<TextElement>().associateBy { it.id }
    return (original.keys + replacement.keys).mapNotNull { id ->
        val old = original[id]
        val new = replacement[id]
        if (old == new) null else CaptionChange(old, new)
    }
}

internal fun captionArea(element: TextElement): String {
    val row = when {
        element.yFraction < .43f -> "上"
        element.yFraction > .57f -> "下"
        else -> ""
    }
    val column = when {
        element.xFraction < .38f -> "左"
        element.xFraction > .62f -> "右"
        else -> ""
    }
    return (row + column).ifEmpty { "中央" }
}

internal fun captionPosition(element: TextElement): String =
    "${captionArea(element)}（左から${(element.xFraction * 100).roundToInt()}%、上から${(element.yFraction * 100).roundToInt()}%）"

internal fun captionColorName(argb: Long): String = when (argb) {
    0xFFFFFFFF, 0xFFF8FAFC -> "白"
    0xFFCBD5E1 -> "薄い灰色"
    0xFF64D2FF -> "水色"
    0xFF00F5D4 -> "ミント色"
    0xFF34D399 -> "緑"
    0xFFA5B4FC -> "青紫"
    0xFFC084FC -> "紫"
    0xFFF472B6 -> "ピンク"
    0xFFFBBF24 -> "黄"
    0xFFF87171 -> "赤"
    0xFF000000, 0xFF0F172A -> "黒に近い色"
    else -> "指定色"
}
