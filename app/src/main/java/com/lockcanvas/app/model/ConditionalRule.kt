package com.lockcanvas.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ConditionalRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val condition: RuleCondition,
    val action: RuleAction,
)

@Serializable
sealed class RuleCondition {
    @Serializable
    @SerialName("battery_below")
    data class BatteryBelow(
        val thresholdPercent: Int = 20,
    ) : RuleCondition()

    @Serializable
    @SerialName("is_charging")
    data object IsCharging : RuleCondition()

    @Serializable
    @SerialName("night_time")
    data class NightTime(
        val startHour: Int = 20,
        val endHour: Int = 6,
    ) : RuleCondition()

    @Serializable
    @SerialName("date_range")
    data class DateRange(
        val startMonth: Int,
        val startDay: Int,
        val endMonth: Int,
        val endDay: Int,
    ) : RuleCondition()

    @Serializable
    @SerialName("weather_is")
    data class WeatherIs(
        val kind: String,
    ) : RuleCondition()

    @Serializable
    @SerialName("event_within")
    data class EventWithin(
        val minutes: Int,
    ) : RuleCondition()
}

@Serializable
sealed class RuleAction {
    @Serializable
    @SerialName("override_background")
    data class OverrideBackground(
        val colorArgb: Long,
    ) : RuleAction()

    @Serializable
    @SerialName("override_element_text")
    data class OverrideElementText(
        val elementId: String,
        val text: String,
    ) : RuleAction()

    @Serializable
    @SerialName("toggle_element_visibility")
    data class ToggleElementVisibility(
        val elementId: String,
        val visible: Boolean,
    ) : RuleAction()

    /** Swaps the scene effect, e.g. rain on the screen while it rains outside. */
    @Serializable
    @SerialName("set_animation")
    data class SetAnimation(
        val style: AnimationStyle,
    ) : RuleAction()

    /** Recolors a text, shape, gauge or clock part. */
    @Serializable
    @SerialName("override_element_color")
    data class OverrideElementColor(
        val elementId: String,
        val colorArgb: Long,
    ) : RuleAction()
}
