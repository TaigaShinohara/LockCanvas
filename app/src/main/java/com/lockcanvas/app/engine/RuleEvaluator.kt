package com.lockcanvas.app.engine

import com.lockcanvas.app.model.AnalogClockElement
import com.lockcanvas.app.model.BackgroundMode
import com.lockcanvas.app.model.BatteryGaugeElement
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.CanvasElement
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.ShapeElement
import com.lockcanvas.app.model.ConditionalRule
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.RuleAction
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.TextElement

data class EffectiveDesign(
    val design: CanvasDesign,
    val matchedRuleIds: List<String>,
)

object TemplateFormatter {
    /**
     * Fills `{key}` placeholders. Runs on every text element of every wallpaper
     * frame, so it scans the template once instead of chaining 19 replace calls
     * (each a full copy) and avoids String.format. Unknown keys stay as written.
     */
    fun format(template: String, snapshot: DynamicDataSnapshot): String {
        var open = template.indexOf('{')
        if (open < 0) return template
        val out = StringBuilder(template.length + 16)
        var copied = 0
        while (open >= 0) {
            val close = template.indexOf('}', open + 1)
            if (close < 0) break
            val value = valueFor(template.substring(open + 1, close), snapshot)
            if (value == null) {
                // Not a placeholder: keep the brace and look again just after it.
                open = template.indexOf('{', open + 1)
                continue
            }
            out.append(template, copied, open).append(value)
            copied = close + 1
            open = template.indexOf('{', copied)
        }
        if (copied == 0) return template
        return out.append(template, copied, template.length).toString()
    }

    private fun valueFor(key: String, snapshot: DynamicDataSnapshot): String? = when (key) {
        "time" -> snapshot.timeText
        "date" -> snapshot.dateText
        "weekday" -> snapshot.weekdayText
        "battery" -> "${snapshot.batteryPercent}%"
        "charging_status" -> snapshot.chargingLabel
        "weather_temp" -> snapshot.weatherTempText
        "next_event" -> snapshot.nextEventText
        "countdown" -> formatCountdown(snapshot.minutesToNextEvent)
        "hour" -> twoDigits(snapshot.hourOfDay)
        "minute" -> twoDigits(snapshot.minuteOfHour)
        "second" -> twoDigits(snapshot.secondOfMinute.toInt().coerceIn(0, 59))
        "year" -> snapshot.year.toString()
        "month" -> snapshot.monthOfYear.toString()
        "day" -> snapshot.dayOfMonth.toString()
        "day_progress" -> "${(snapshot.dayProgress * 100f).toInt()}%"
        "year_progress" -> "${(snapshot.yearProgress * 100f).toInt()}%"
        "year_left" -> snapshot.daysLeftInYear.toString()
        "greeting" -> greeting(snapshot.hourOfDay)
        else -> null
    }

    private fun twoDigits(value: Int): String =
        if (value in 0..9) "0$value" else value.toString()

    fun greeting(hourOfDay: Int): String = when (hourOfDay) {
        in 5..9 -> "おはよう"
        in 10..16 -> "こんにちは"
        in 17..21 -> "こんばんは"
        else -> "おやすみなさい"
    }

    fun formatCountdown(minutesToNextEvent: Int): String {
        if (minutesToNextEvent < 0) return ""
        if (minutesToNextEvent < 60) return "あと${minutesToNextEvent}分"
        val hours = minutesToNextEvent / 60
        val rest = minutesToNextEvent % 60
        return if (rest == 0) "あと${hours}時間" else "あと${hours}時間${rest}分"
    }
}

object RuleEvaluator {

    fun evaluate(
        design: CanvasDesign,
        snapshot: DynamicDataSnapshot,
    ): EffectiveDesign {
        var effectiveBgColor = design.backgroundColorArgb
        var effectiveGradientEnabled = design.backgroundGradientEnabled
        var tintBackgroundImage = design.tintBackgroundImage
        var backgroundMode = design.backgroundMode
        var animationStyle = design.animationStyle
        val effectiveElements = design.elements.toMutableList()
        val matchedIds = mutableListOf<String>()

        for (rule in design.rules) {
            if (!rule.enabled) continue
            if (!matches(rule.condition, snapshot)) continue

            matchedIds.add(rule.id)
            when (val action = rule.action) {
                is RuleAction.OverrideBackground -> {
                    effectiveBgColor = action.colorArgb
                    effectiveGradientEnabled = false
                    tintBackgroundImage = true
                    backgroundMode = BackgroundMode.STATIC
                }
                is RuleAction.SetAnimation -> animationStyle = action.style
                is RuleAction.OverrideElementColor -> {
                    for (i in effectiveElements.indices) {
                        val el = effectiveElements[i]
                        if (el.id == action.elementId) {
                            effectiveElements[i] = el.withMainColor(action.colorArgb)
                        }
                    }
                }
                is RuleAction.OverrideElementText -> {
                    for (i in effectiveElements.indices) {
                        val el = effectiveElements[i]
                        if (el is TextElement && el.id == action.elementId) {
                            effectiveElements[i] = el.copy(text = action.text)
                        }
                    }
                }
                is RuleAction.ToggleElementVisibility -> {
                    for (i in effectiveElements.indices) {
                        val el = effectiveElements[i]
                        if (el.id == action.elementId) {
                            effectiveElements[i] = el.withVisibility(action.visible)
                        }
                    }
                }
            }
        }

        val effectiveDesign = design.copy(
            backgroundColorArgb = effectiveBgColor,
            backgroundGradientEnabled = effectiveGradientEnabled,
            elements = effectiveElements,
            tintBackgroundImage = tintBackgroundImage,
            backgroundMode = backgroundMode,
            animationStyle = animationStyle,
        )
        return EffectiveDesign(
            design = effectiveDesign,
            matchedRuleIds = matchedIds,
        )
    }

    fun matches(
        condition: RuleCondition,
        snapshot: DynamicDataSnapshot,
    ): Boolean = when (condition) {
        is RuleCondition.BatteryBelow -> snapshot.batteryPercent < condition.thresholdPercent
        is RuleCondition.IsCharging -> snapshot.isCharging
        is RuleCondition.NightTime -> {
            val hour = snapshot.hourOfDay.coerceIn(0, 23)
            val start = condition.startHour.coerceIn(0, 23)
            val end = condition.endHour.coerceIn(0, 23)
            if (start == end) {
                true
            } else if (start < end) {
                hour in start until end
            } else {
                hour >= start || hour < end
            }
        }
        is RuleCondition.DateRange -> {
            val today = snapshot.monthOfYear.coerceIn(1, 12) * 100 +
                snapshot.dayOfMonth.coerceIn(1, 31)
            val start = condition.startMonth.coerceIn(1, 12) * 100 +
                condition.startDay.coerceIn(1, 31)
            val end = condition.endMonth.coerceIn(1, 12) * 100 +
                condition.endDay.coerceIn(1, 31)
            if (start <= end) {
                today in start..end
            } else {
                // Range wraps over the year boundary (e.g. Dec 1 - Feb 28).
                today >= start || today <= end
            }
        }
        is RuleCondition.WeatherIs -> snapshot.weatherKind == condition.kind
        is RuleCondition.EventWithin ->
            snapshot.minutesToNextEvent in 0..condition.minutes
    }

    fun evaluateRule(
        rule: ConditionalRule,
        snapshot: DynamicDataSnapshot,
    ): Boolean = rule.enabled && matches(rule.condition, snapshot)
}

/** The color a user would call "the color" of a part. Images have none. */
fun CanvasElement.withMainColor(colorArgb: Long): CanvasElement = when (this) {
    is TextElement -> copy(colorArgb = colorArgb)
    is ShapeElement -> copy(fillColorArgb = colorArgb)
    is BatteryGaugeElement -> copy(activeColorArgb = colorArgb)
    is AnalogClockElement -> copy(handColorArgb = colorArgb)
    is ImageElement -> this
}
