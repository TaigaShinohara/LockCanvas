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
    fun format(template: String, snapshot: DynamicDataSnapshot): String {
        if (!template.contains('{')) return template
        return template
            .replace("{time}", snapshot.timeText)
            .replace("{date}", snapshot.dateText)
            .replace("{weekday}", snapshot.weekdayText)
            .replace("{battery}", "${snapshot.batteryPercent}%")
            .replace("{charging_status}", snapshot.chargingLabel)
            .replace("{weather_temp}", snapshot.weatherTempText)
            .replace("{next_event}", snapshot.nextEventText)
            .replace("{countdown}", formatCountdown(snapshot.minutesToNextEvent))
            .replace("{hour}", "%02d".format(snapshot.hourOfDay))
            .replace("{minute}", "%02d".format(snapshot.minuteOfHour))
            .replace("{second}", "%02d".format(snapshot.secondOfMinute.toInt().coerceIn(0, 59)))
            .replace("{year}", snapshot.year.toString())
            .replace("{month}", snapshot.monthOfYear.toString())
            .replace("{day}", snapshot.dayOfMonth.toString())
            .replace("{day_progress}", "${(snapshot.dayProgress * 100f).toInt()}%")
            .replace("{year_progress}", "${(snapshot.yearProgress * 100f).toInt()}%")
            .replace("{year_left}", snapshot.daysLeftInYear.toString())
            .replace("{greeting}", greeting(snapshot.hourOfDay))
    }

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
