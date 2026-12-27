package com.lockcanvas.app.engine

import com.lockcanvas.app.model.*
import com.lockcanvas.app.model.PresetDesigns as Classic
import com.lockcanvas.app.model.ShowcasePresets as Showcase

/** Keep the original artwork. Two short captions flank the sensor below the notification shelf. */
internal object CatalogLock {
    const val PANEL = 100

    fun shade(source: String) = when (source) {
        Classic.ID_MONO_TYPE, Showcase.ID_ORBIT_CLOCK, Classic.ID_CYBER_NEON -> 0
        Showcase.ID_NEON_PULSE, Showcase.ID_LIQUID_BATTERY -> 0x44000000
        else -> 0xA6000000.toInt()
    }

    private val originals by lazy { Classic.all().filterNot { it.id == Classic.ID_MINIMAL_CLOCK } }

    // Saving a standard design gives it a new ID. Never interpret edited layers as catalog data.
    fun source(design: CanvasDesign): String? = originals.firstOrNull {
        it.elements == design.elements && it.rules == design.rules
    }?.id

    fun arrange(
        source: String, scene: CanvasDesign, data: DynamicDataSnapshot,
        aspect: Float, fit: (TextElement) -> TextElement,
    ): CanvasDesign {
        val layers = scene.elements.filterTo(mutableListOf()) {
            it is ImageElement || it is ShapeElement && it.id.startsWithAny(
                "sky_cloud", "orbit_planet", "orbit_path", "petal_heart", "globe_", "neon_hex",
                "koyomi_motif", "koyomi_moon", "sora_sun", "sora_cloud", "sora_rain", "sora_snow",
            )
        }
        val left = .21f
        val right = .79f
        val y = .741f
        val line = minOf(.029f, 24f / (390f * aspect))
        val size = minOf(20f, 10.5f * aspect)
        fun value(id: String) = scene.elements.filterIsInstance<TextElement>()
            .firstOrNull { it.id == id && it.visible }?.text.orEmpty()
        fun card(
            x: Float, id: String, label: String, color: Long, ink: Long = 0xFFFFFFFF,
            second: String = "", secondId: String = id, radius: Float = 15f,
        ) {
            layers += ShapeElement(
                "panel_$id", x, y, zIndex = PANEL, widthFraction = .332f, heightFraction = .064f,
                fillColorArgb = color, strokeWidthDp = 0f, cornerRadiusDp = radius,
            )
            fun caption(key: String, text: String, center: Float, points: Float) {
                val original = scene.elements.firstOrNull { it.id == key } as? TextElement
                layers += fit(TextElement(
                    key, x, center, zIndex = PANEL + 1, text = text, dynamicTemplate = false,
                    font = original?.font ?: TextFont.SANS, fontSizeSp = points,
                    bold = true, colorArgb = ink, contrastShadow = true,
                ))
            }
            if (second.isBlank()) caption(id, label, y, if (label.length <= 4 && label.all { it.code < 128 }) 26f else 19f)
            else {
                caption(id, label, y - line / 2, size)
                caption(secondId, second, y + line / 2, size)
            }
        }
        val date = TemplateFormatter.format("{month}月{day}日", data)
        val battery = "${data.batteryPercent}%"
        val power = if (data.isCharging) "充電中" else "電池"
        val remaining = "あと${data.daysLeftInYear}日"
        when (source) {
            Showcase.ID_LIVING_SKY -> {
                card(left, "sky_date", date, 0xF5123550)
                card(right, "sky_day_text", "今日の経過", 0xF5123550, 0xFFCBF5FF, TemplateFormatter.format("{day_progress}", data))
            }
            Showcase.ID_LIQUID_BATTERY -> {
                card(left, "liquid_date", date, 0xF508243B)
                card(right, "liquid_status", power, 0xF508243B, 0xFF81FFF4, battery, "liquid_percent")
            }
            Showcase.ID_ORBIT_CLOCK -> {
                val clock = scene.elements.filterIsInstance<AnalogClockElement>().first()
                layers += clock.copy(xFraction = left, yFraction = y, sizeFraction = minOf(.13f, .059f * aspect),
                    zIndex = PANEL + 1, faceColorArgb = 0xFF101632, fx = ElementFx.NONE)
                card(right, "orbit_date", date, 0xF51A2044, 0xFFE5DCFF, radius = 30f)
            }
            Showcase.ID_FIREFLY_GARDEN -> {
                card(left, "firefly_greeting", TemplateFormatter.greeting(data.hourOfDay).removeSuffix("なさい"), 0xF506302B, 0xFFEEFFA5)
                card(right, "firefly_date", date, 0xF506302B)
            }
            Showcase.ID_NEON_PULSE -> {
                card(left, "neon_seconds", TemplateFormatter.format("{second}", data) + " 秒", 0xFA241335, 0xFFFFA6EB, radius = 6f)
                card(right, "neon_status", battery, 0xFA0C2134, 0xFF65FAFF, radius = 6f)
            }
            Showcase.ID_PETAL_LETTER -> {
                card(left, "petal_weekday", data.weekdayText, 0xFFFFEEF4, 0xFF69273E, radius = 28f)
                card(right, "petal_line", "今年も", 0xFFFFEEF4, 0xFF69273E, remaining)
            }
            Showcase.ID_SNOW_GLOBE -> card(right, "globe_text", "今年も", 0xF5112549, 0xFFD8F5FF, remaining)
            Classic.ID_MONO_TYPE -> {
                card(left, "mono_date", date, 0xFF111111, radius = 0f)
                card(right, "mono_battery", battery, 0xFFFFFFFF, 0xFF111111, radius = 0f)
            }
            Classic.ID_SUNSET_GRADIENT -> {
                card(left, "sunset_date", date, 0xF5461939)
                card(right, "sunset_battery", battery, 0xF5461939, 0xFFFFDBAC)
            }
            Classic.ID_CYBER_NEON -> {
                card(left, "cyber_status", power, 0xFF091D29, 0xFF5FFBFF, radius = 4f)
                card(right, "cyber_gauge", battery, 0xFF091D29, 0xFF99FFD8, radius = 4f)
            }
            Classic.ID_NIGHT_ZEN -> {
                val quote = value("zen_quote")
                card(left, "zen_quote", quote.substringBefore(' '), 0xF51B2136, 0xFFFFEBBE, quote.substringAfter(' ', ""))
                card(right, "zen_meta", date, 0xF51B2136, second = battery, secondId = "zen_battery")
            }
            Classic.ID_PAPER_INK -> {
                card(left, "ink_quote", value("ink_quote"), 0xFFFFF5DD, 0xFF842D21, radius = 3f)
                card(right, "ink_date", date, 0xFFFFF5DD, 0xFF262119, battery, "ink_battery", 3f)
            }
            Classic.ID_KOYOMI -> {
                card(left, "koyomi_date", date, 0xFFFFF7E4, 0xFF362619, radius = 6f)
                val key = if (value("koyomi_special").isBlank()) "koyomi_sekki" else "koyomi_special"
                card(right, key, value(key), 0xFF552C29, 0xFFFFE9B8, radius = 6f)
            }
            Classic.ID_SORAMOYO -> {
                card(left, "sora_date", date, 0xF5113149)
                val temp = data.weatherTempText
                card(right, "sora_word", if (temp.isBlank()) "天気" else value("sora_word"),
                    0xF5113149, 0xFFE2FBFF, temp.ifBlank { "未取得" }, "sora_temp")
            }
            Classic.ID_NEXT_EVENT -> {
                val minutes = data.minutesToNextEvent
                val event = data.lockEvent
                val until = when {
                    minutes < 0 -> ""
                    minutes < 60 -> "あと${minutes}分"
                    minutes >= 600 -> ""
                    minutes % 60 == 0 -> "あと${minutes / 60}時間"
                    else -> "%d時間%02d分".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
                }
                val label = data.nextEventText
                val time = event?.time ?: label.substringBefore(' ').ifBlank { "予定未取得" }
                val title = event?.title ?: label.substringAfter(' ', "")
                card(left, "next_label", event?.date?.ifBlank { date } ?: if (minutes < 0) date else "開始まで",
                    0xF51D2440, 0xFFAAEDFF, until, "next_countdown")
                card(right, "next_event", time, 0xF51D2440, second = title)
            }
        }
        return scene.copy(elements = layers)
    }

    private fun String.startsWithAny(vararg prefixes: String) = prefixes.any { startsWith(it) }
}
