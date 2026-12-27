package com.lockcanvas.app.ui.screens

import com.lockcanvas.app.engine.RuleEvaluator
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.TextElement
import kotlin.math.roundToInt

internal data class CaptionTarget(val element: TextElement, val label: String, val location: String)

private val fieldNames = mapOf(
    "time" to "時刻", "date" to "日付", "weekday" to "曜日", "battery" to "電池残量",
    "charging_status" to "充電状態", "weather_temp" to "気温", "next_event" to "次の予定",
    "countdown" to "予定までの時間", "hour" to "時", "minute" to "分", "second" to "秒",
    "year" to "年", "month" to "月", "day" to "日", "day_progress" to "今日の進み具合",
    "year_progress" to "今年の進み具合", "year_left" to "今年の残り日数", "greeting" to "あいさつ",
)
private val fieldPattern = Regex("""[{]([a-z_]+)[}]""")

internal fun captionName(element: TextElement): String {
    if (!element.dynamicTemplate) return element.text
    val names = fieldPattern.findAll(element.text).mapNotNull { fieldNames[it.groupValues[1]] }.distinct().toList()
    return when {
        names.isEmpty() -> element.text
        element.text == "{month}月{day}日" -> "日付"
        else -> names.joinToString("・")
    }
}

internal fun captionTargets(elements: List<TextElement>): List<CaptionTarget> {
    // The renderer paints higher layers (and later elements on ties) in front.
    val targets = elements.asReversed().sortedWith(
        compareBy<TextElement> { it.yFraction }.thenBy { it.xFraction }.thenByDescending { it.zIndex },
    ).map { element ->
        val text = captionName(element).lineSequence().joinToString(" ").trim().ifEmpty { "空の文字" }
        val label = if (text.length > 20) text.take(19) + "…" else text
        CaptionTarget(element, label, captionArea(element))
    }
    val groups = targets.groupBy { it.label to it.location }
    return targets.map { target ->
        val group = groups.getValue(target.label to target.location)
        if (group.size == 1) return@map target
        val element = target.element
        val rows = group.map { it.element.yFraction }.distinct()
        val row = group.filter { it.element.yFraction == element.yFraction }
        val columns = row.map { it.element.xFraction }.distinct()
        val stack = row.filter { it.element.xFraction == element.xFraction }
        val hints = listOfNotNull(
            when (rows.size) {
                1 -> null
                2 -> if (element.yFraction == rows.first()) "上側" else "下側"
                else -> "上から${rows.indexOf(element.yFraction) + 1}段目"
            },
            when (columns.size) {
                1 -> null
                2 -> if (element.xFraction == columns.first()) "左側" else "右側"
                else -> "左から${columns.indexOf(element.xFraction) + 1}番目"
            },
            when (stack.size) {
                1 -> null
                2 -> if (target == stack.first()) "手前" else "奥"
                else -> "手前から${stack.indexOf(target) + 1}番目"
            },
        )
        target.copy(location = target.location + "の" + hints.joinToString("・"))
    }
}

/** Names each caption by the words on screen now, after time and other rules have been applied. */
internal fun shownCaptions(design: CanvasDesign, snapshot: DynamicDataSnapshot): List<CaptionTarget> =
    captionTargets(RuleEvaluator.evaluate(design, snapshot).design.elements.filterIsInstance<TextElement>())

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

internal fun CaptionChange.kinds(): List<String> {
    if (before == null) return listOf("追加")
    if (after == null) return listOf("削除")
    return buildList {
        if (before.text != after.text) add("文章")
        if (before.colorArgb != after.colorArgb || before.gradientColorArgb != after.gradientColorArgb) add("色")
        if (before.fontSizeSp * before.scale != after.fontSizeSp * after.scale) add("大きさ")
        if (before.xFraction != after.xFraction || before.yFraction != after.yFraction) add("位置")
        if (before.visible != after.visible) add("表示状態")
        if (otherChanges().isNotEmpty() || isEmpty()) add("書式など")
    }
}

internal fun CaptionChange.otherChanges(): List<String> {
    if (before == null || after == null) return emptyList()
    return listOfNotNull(
        "書体".takeIf { before.font != after.font || before.bold != after.bold },
        "文字間隔".takeIf { before.letterSpacing != after.letterSpacing },
        "傾き".takeIf { before.rotationDegrees != after.rotationDegrees },
        "透明度".takeIf { before.alpha != after.alpha },
        "重なり順".takeIf { before.zIndex != after.zIndex },
        "文字の影".takeIf { before.contrastShadow != after.contrastShadow },
        "動き・発光".takeIf { before.fx != after.fx || before.glowDp != after.glowDp },
        "文字の自動更新".takeIf { before.dynamicTemplate != after.dynamicTemplate },
    )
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
    return (column + row).ifEmpty { "中央" }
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
