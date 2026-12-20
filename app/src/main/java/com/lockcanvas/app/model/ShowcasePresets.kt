package com.lockcanvas.app.model

/**
 * Templates that show what motion, touch and live data can do. Each one is an
 * ordinary design: everything in it can be changed in the editor.
 *
 * Layout note: the top 28% of the screen belongs to the system clock and the
 * bottom 20% to the unlock controls, so the content sits in between.
 */
object ShowcasePresets {
    const val ID_LIVING_SKY = "preset_living_sky"
    const val ID_LIQUID_BATTERY = "preset_liquid_battery"
    const val ID_ORBIT_CLOCK = "preset_orbit_clock"
    const val ID_FIREFLY_GARDEN = "preset_firefly_garden"
    const val ID_NEON_PULSE = "preset_neon_pulse"
    const val ID_PETAL_LETTER = "preset_petal_letter"
    const val ID_SNOW_GLOBE = "preset_snow_globe"

    private const val UPDATED_AT = 1_780_000_000_000L

    fun all(): List<CanvasDesign> = listOf(
        livingSky(),
        liquidBattery(),
        orbitClock(),
        fireflyGarden(),
        neonPulse(),
        petalLetter(),
        snowGlobe(),
    )

    val ids: Set<String> get() = all().mapTo(mutableSetOf()) { it.id }

    /** The sky follows the real time of day, and real rain or snow falls on the screen. */
    fun livingSky(): CanvasDesign = CanvasDesign(
        id = ID_LIVING_SKY,
        name = "生きている空",
        description = "時刻で空の色が変わり、雨や雪の日は画面にも降ります",
        backgroundMode = BackgroundMode.TIME_OF_DAY,
        backgroundColorArgb = 0xFF2F7FD8,
        secondaryBackgroundColorArgb = 0xFFC4E6FB,
        touchEffect = TouchEffect.RIPPLE,
        elements = listOf(
            cloud("sky_cloud_a", y = 0.335f, width = 0.34f, phase = 0.10f, speed = 0.5f),
            cloud("sky_cloud_b", y = 0.360f, width = 0.20f, phase = 0.14f, speed = 0.5f),
            cloud("sky_cloud_c", y = 0.585f, width = 0.26f, phase = 0.62f, speed = 0.32f),
            TextElement(
                id = "sky_greeting",
                yFraction = 0.435f,
                text = "{greeting}",
                fontSizeSp = 38f,
                font = TextFont.LIGHT,
                bold = true,
                letterSpacing = 0.08f,
                zIndex = 10,
                fx = ElementFx(entrance = EntranceType.RISE, tap = TapReaction.BOUNCE),
            ),
            TextElement(
                id = "sky_date",
                yFraction = 0.492f,
                text = "{date}",
                fontSizeSp = 15f,
                colorArgb = 0xE6FFFFFF,
                letterSpacing = 0.12f,
                zIndex = 11,
                fx = ElementFx(entrance = EntranceType.RISE, entranceDelaySec = 0.15f),
            ),
            BatteryGaugeElement(
                id = "sky_day_bar",
                yFraction = 0.705f,
                style = BatteryGaugeStyle.BAR,
                source = GaugeSource.DAY_PROGRESS,
                widthFraction = 0.56f,
                heightFraction = 0.008f,
                activeColorArgb = 0xFFFFFFFF,
                trackColorArgb = 0x40FFFFFF,
                showLabel = false,
                zIndex = 12,
                fx = ElementFx(entrance = EntranceType.FADE, entranceDelaySec = 0.3f),
            ),
            TextElement(
                id = "sky_day_text",
                yFraction = 0.735f,
                text = "今日は {day_progress} すぎました",
                fontSizeSp = 12f,
                colorArgb = 0xD9FFFFFF,
                zIndex = 13,
                fx = ElementFx(entrance = EntranceType.FADE, entranceDelaySec = 0.3f),
            ),
        ),
        rules = listOf(
            ConditionalRule(
                id = "sky_rule_rain",
                name = "雨の日は雨を降らせる",
                condition = RuleCondition.WeatherIs(DynamicDataSnapshot.WEATHER_RAIN),
                action = RuleAction.SetAnimation(AnimationStyle.RAIN),
            ),
            ConditionalRule(
                id = "sky_rule_snow",
                name = "雪の日は雪を降らせる",
                condition = RuleCondition.WeatherIs(DynamicDataSnapshot.WEATHER_SNOW),
                action = RuleAction.SetAnimation(AnimationStyle.SNOW),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    private fun cloud(id: String, y: Float, width: Float, phase: Float, speed: Float) = ShapeElement(
        id = id,
        xFraction = 0.1f,
        yFraction = y,
        shapeType = ShapeType.PILL,
        widthFraction = width,
        heightFraction = width * 0.13f,
        fillColorArgb = 0x38FFFFFF,
        strokeColorArgb = 0x00000000,
        strokeWidthDp = 0f,
        zIndex = 1,
        fx = ElementFx(motion = MotionType.DRIFT, speed = speed, phase = phase, tiltDepth = -0.5f),
    )

    /** The whole screen is the battery: liquid fills it to the charge level and sloshes with tilt. */
    fun liquidBattery(): CanvasDesign = CanvasDesign(
        id = ID_LIQUID_BATTERY,
        name = "満ちる電池",
        description = "電池残量が水位に。スマホを傾けると水面がゆれます",
        backgroundColorArgb = 0xFF020617,
        secondaryBackgroundColorArgb = 0xFF0B1B3A,
        animationStyle = AnimationStyle.LIQUID,
        touchEffect = TouchEffect.RIPPLE,
        elements = listOf(
            TextElement(
                id = "liquid_percent",
                yFraction = 0.50f,
                text = "{battery}",
                fontSizeSp = 92f,
                font = TextFont.LIGHT,
                bold = true,
                zIndex = 10,
                fx = ElementFx(
                    motion = MotionType.FLOAT,
                    speed = 0.6f,
                    entrance = EntranceType.ZOOM,
                    tap = TapReaction.BOUNCE,
                    tiltDepth = 0.6f,
                ),
            ),
            TextElement(
                id = "liquid_status",
                yFraction = 0.585f,
                text = "{charging_status}",
                fontSizeSp = 14f,
                colorArgb = 0xE6E0F2FE,
                letterSpacing = 0.3f,
                zIndex = 11,
                fx = ElementFx(entrance = EntranceType.FADE, entranceDelaySec = 0.25f, tiltDepth = 0.3f),
            ),
            TextElement(
                id = "liquid_date",
                yFraction = 0.335f,
                text = "{date}",
                fontSizeSp = 15f,
                colorArgb = 0xCCFFFFFF,
                letterSpacing = 0.1f,
                zIndex = 12,
            ),
        ),
        rules = listOf(
            ConditionalRule(
                id = "liquid_rule_charging",
                name = "充電中は泡を増やして知らせる",
                condition = RuleCondition.IsCharging,
                action = RuleAction.OverrideElementColor("liquid_status", 0xFFBBF7D0),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    /** An analog clock with a sweeping second hand, circled by planets that react to tilt. */
    fun orbitClock(): CanvasDesign = CanvasDesign(
        id = ID_ORBIT_CLOCK,
        name = "軌道時計",
        description = "秒針がなめらかに進み、惑星が時計のまわりを回ります",
        backgroundColorArgb = 0xFF05060F,
        secondaryBackgroundColorArgb = 0xFF14173A,
        animationStyle = AnimationStyle.STARS,
        effectIntensity = 0.8f,
        touchEffect = TouchEffect.SPARKLE,
        elements = listOf(
            ShapeElement(
                id = "orbit_path",
                yFraction = 0.52f,
                shapeType = ShapeType.CIRCLE,
                widthFraction = 0.80f,
                heightFraction = 0.70f,
                fillColorArgb = 0x00000000,
                strokeColorArgb = 0x33A5B4FC,
                strokeWidthDp = 1f,
                zIndex = 1,
                fx = ElementFx(entrance = EntranceType.FADE),
            ),
            AnalogClockElement(
                id = "orbit_clock",
                yFraction = 0.52f,
                sizeFraction = 0.56f,
                faceStyle = ClockFaceStyle.TICKS,
                faceColorArgb = 0x1AFFFFFF,
                handColorArgb = 0xFFF8FAFC,
                accentColorArgb = 0xFFFBBF24,
                zIndex = 5,
                fx = ElementFx(entrance = EntranceType.ZOOM, tap = TapReaction.SPIN),
            ),
            planet("orbit_planet_a", 0xFF7DD3FC, size = 0.050f, speed = 0.55f, phase = 0.0f, depth = 0.7f),
            planet("orbit_planet_b", 0xFFFBBF24, size = 0.034f, speed = 0.9f, phase = 0.4f, depth = 1f),
            planet("orbit_planet_c", 0xFFF472B6, size = 0.024f, speed = 1.4f, phase = 0.75f, depth = 0.4f),
            TextElement(
                id = "orbit_date",
                yFraction = 0.765f,
                text = "{date}",
                fontSizeSp = 14f,
                colorArgb = 0xFFC7D2FE,
                letterSpacing = 0.2f,
                zIndex = 12,
                fx = ElementFx(entrance = EntranceType.FADE, entranceDelaySec = 0.4f),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    // Orbit radius is 42 x amount on a 390-wide screen; 3.71 lands on the path ring.
    private fun planet(id: String, color: Long, size: Float, speed: Float, phase: Float, depth: Float) =
        ShapeElement(
            id = id,
            yFraction = 0.52f,
            shapeType = ShapeType.CIRCLE,
            widthFraction = size,
            heightFraction = 0.2f,
            fillColorArgb = color,
            strokeColorArgb = 0x00000000,
            strokeWidthDp = 0f,
            glowDp = 10f,
            zIndex = 8,
            fx = ElementFx(
                motion = MotionType.ORBIT,
                amount = 3.71f,
                speed = speed,
                phase = phase,
                tiltDepth = depth * 0.4f,
                tap = TapReaction.POP,
            ),
        )

    /** Fireflies wander through the dark and gather wherever the screen is touched. */
    fun fireflyGarden(): CanvasDesign = CanvasDesign(
        id = ID_FIREFLY_GARDEN,
        name = "ホタルの庭",
        description = "画面にふれると、指のまわりにホタルが集まります",
        backgroundColorArgb = 0xFF020D0A,
        secondaryBackgroundColorArgb = 0xFF0B2E22,
        animationStyle = AnimationStyle.FIREFLIES,
        effectIntensity = 1.2f,
        elements = listOf(
            TextElement(
                id = "firefly_greeting",
                yFraction = 0.43f,
                text = "{greeting}",
                fontSizeSp = 32f,
                font = TextFont.SERIF,
                colorArgb = 0xFFF7FEE7,
                letterSpacing = 0.14f,
                glowDp = 14f,
                zIndex = 10,
                fx = ElementFx(entrance = EntranceType.TYPEWRITER, tap = TapReaction.FLASH),
            ),
            TextElement(
                id = "firefly_date",
                yFraction = 0.49f,
                text = "{date}",
                fontSizeSp = 14f,
                font = TextFont.SERIF,
                colorArgb = 0xCCD9F99D,
                letterSpacing = 0.2f,
                zIndex = 11,
                fx = ElementFx(entrance = EntranceType.FADE, entranceDelaySec = 1.2f),
            ),
            TextElement(
                id = "firefly_hint",
                yFraction = 0.74f,
                text = "ふれると ホタルが集まります",
                fontSizeSp = 12f,
                colorArgb = 0xB3D9F99D,
                letterSpacing = 0.1f,
                dynamicTemplate = false,
                zIndex = 12,
                fx = ElementFx(motion = MotionType.BLINK, speed = 0.4f, amount = 0.8f),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    /** A ticking seconds counter in neon, inside a slowly turning hexagon, over falling glyphs. */
    fun neonPulse(): CanvasDesign = CanvasDesign(
        id = ID_NEON_PULSE,
        name = "ネオン秒針",
        description = "秒を刻むネオンと、流れ落ちる文字。タップで火花が散ります",
        backgroundColorArgb = 0xFF030108,
        secondaryBackgroundColorArgb = 0xFF14022E,
        animationStyle = AnimationStyle.DIGITAL_RAIN,
        effectColorArgb = 0xFF7C3AED,
        effectIntensity = 0.9f,
        effectSpeed = 0.8f,
        touchEffect = TouchEffect.SPARKLE,
        elements = listOf(
            ShapeElement(
                id = "neon_hex",
                yFraction = 0.50f,
                shapeType = ShapeType.HEXAGON,
                widthFraction = 0.66f,
                heightFraction = 0.305f,
                fillColorArgb = 0xB3030108,
                strokeColorArgb = 0xFF22D3EE,
                strokeWidthDp = 2f,
                glowDp = 18f,
                zIndex = 2,
                fx = ElementFx(motion = MotionType.SPIN, speed = 0.12f, entrance = EntranceType.SPIN_IN),
            ),
            TextElement(
                id = "neon_seconds",
                yFraction = 0.49f,
                text = "{second}",
                fontSizeSp = 84f,
                font = TextFont.MONO,
                bold = true,
                colorArgb = 0xFFF0ABFC,
                gradientColorArgb = 0xFF22D3EE,
                glowDp = 20f,
                zIndex = 10,
                fx = ElementFx(
                    motion = MotionType.GLITCH,
                    entrance = EntranceType.ZOOM,
                    entranceDelaySec = 0.2f,
                    tap = TapReaction.SHAKE,
                    tiltDepth = 0.5f,
                ),
            ),
            TextElement(
                id = "neon_label",
                yFraction = 0.565f,
                text = "SECONDS",
                fontSizeSp = 11f,
                font = TextFont.MONO,
                colorArgb = 0xFF67E8F9,
                letterSpacing = 0.5f,
                dynamicTemplate = false,
                zIndex = 11,
                fx = ElementFx(motion = MotionType.BLINK, speed = 0.6f, tiltDepth = 0.5f),
            ),
            BatteryGaugeElement(
                id = "neon_battery",
                yFraction = 0.735f,
                style = BatteryGaugeStyle.BAR,
                widthFraction = 0.5f,
                heightFraction = 0.007f,
                activeColorArgb = 0xFFF0ABFC,
                trackColorArgb = 0x33F0ABFC,
                showLabel = false,
                zIndex = 12,
            ),
            TextElement(
                id = "neon_status",
                yFraction = 0.762f,
                text = "PWR {battery}",
                fontSizeSp = 11f,
                font = TextFont.MONO,
                colorArgb = 0xFFF0ABFC,
                letterSpacing = 0.3f,
                zIndex = 13,
            ),
        ),
        rules = listOf(
            ConditionalRule(
                id = "neon_rule_low",
                name = "電池が少ないとき赤く警告",
                condition = RuleCondition.BatteryBelow(thresholdPercent = 20),
                action = RuleAction.OverrideElementColor("neon_seconds", 0xFFF87171),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    /** Petals fall over paper while the day's line types itself out on every wake. */
    fun petalLetter(): CanvasDesign = CanvasDesign(
        id = ID_PETAL_LETTER,
        name = "花だより",
        description = "画面をつけるたび文字が1文字ずつ現れ、花びらが舞います",
        backgroundColorArgb = 0xFFFDF2F8,
        secondaryBackgroundColorArgb = 0xFFFCE7F3,
        animationStyle = AnimationStyle.PETALS,
        effectColorArgb = 0xFFF472B6,
        touchEffect = TouchEffect.HEARTS,
        elements = listOf(
            ImageElement(
                id = "petal_bg",
                uriString = "android.resource://${com.lockcanvas.app.BuildConfig.APPLICATION_ID}/drawable/bg_washi",
                widthFraction = 1f,
                heightFraction = 1f,
                cornerRadiusDp = 0f,
                zIndex = -10,
            ),
            TextElement(
                id = "petal_weekday",
                yFraction = 0.42f,
                text = "{weekday}",
                fontSizeSp = 34f,
                font = TextFont.SERIF,
                colorArgb = 0xFF4A2B3A,
                letterSpacing = 0.18f,
                zIndex = 10,
                fx = ElementFx(entrance = EntranceType.TYPEWRITER),
            ),
            TextElement(
                id = "petal_line",
                yFraction = 0.485f,
                text = "{greeting}。今年はあと{year_left}日",
                fontSizeSp = 14f,
                font = TextFont.SERIF,
                colorArgb = 0xFF7A4B60,
                letterSpacing = 0.08f,
                zIndex = 11,
                fx = ElementFx(entrance = EntranceType.TYPEWRITER, entranceDelaySec = 0.9f),
            ),
            ShapeElement(
                id = "petal_heart",
                yFraction = 0.645f,
                shapeType = ShapeType.HEART,
                widthFraction = 0.13f,
                heightFraction = 0.058f,
                fillColorArgb = 0xFFF472B6,
                fillColor2Argb = 0xFFFB7185,
                strokeColorArgb = 0x00000000,
                strokeWidthDp = 0f,
                zIndex = 12,
                fx = ElementFx(
                    motion = MotionType.PULSE,
                    amount = 1.6f,
                    entrance = EntranceType.DROP,
                    entranceDelaySec = 0.5f,
                    tap = TapReaction.POP,
                ),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    /** A snow globe: tilt the phone and the snow drifts, tap the tree and it shakes. */
    fun snowGlobe(): CanvasDesign = CanvasDesign(
        id = ID_SNOW_GLOBE,
        name = "スノードーム",
        description = "スマホを傾けると雪が流れ、ツリーをタップするとゆれます",
        backgroundColorArgb = 0xFF07122B,
        secondaryBackgroundColorArgb = 0xFF1E3A5F,
        animationStyle = AnimationStyle.SNOW,
        effectIntensity = 1.4f,
        touchEffect = TouchEffect.SPARKLE,
        elements = listOf(
            ShapeElement(
                id = "globe_glass",
                yFraction = 0.50f,
                shapeType = ShapeType.CIRCLE,
                widthFraction = 0.70f,
                heightFraction = 0.60f,
                fillColorArgb = 0x14FFFFFF,
                fillColor2Argb = 0x30BAE6FD,
                strokeColorArgb = 0x99E0F2FE,
                strokeWidthDp = 1.5f,
                glowDp = 14f,
                zIndex = 1,
                fx = ElementFx(entrance = EntranceType.ZOOM, tiltDepth = -0.2f),
            ),
            treeTier("globe_tree_1", y = 0.455f, width = 0.16f, height = 0.058f),
            treeTier("globe_tree_2", y = 0.492f, width = 0.23f, height = 0.066f),
            treeTier("globe_tree_3", y = 0.534f, width = 0.30f, height = 0.074f),
            ShapeElement(
                id = "globe_star",
                yFraction = 0.418f,
                shapeType = ShapeType.STAR,
                widthFraction = 0.085f,
                heightFraction = 0.039f,
                fillColorArgb = 0xFFFDE68A,
                strokeColorArgb = 0x00000000,
                strokeWidthDp = 0f,
                glowDp = 16f,
                zIndex = 9,
                fx = ElementFx(motion = MotionType.BLINK, speed = 0.8f, amount = 0.7f, tap = TapReaction.SPIN, tiltDepth = 0.25f),
            ),
            TextElement(
                id = "globe_text",
                yFraction = 0.735f,
                text = "今年もあと {year_left} 日",
                fontSizeSp = 15f,
                font = TextFont.SERIF,
                colorArgb = 0xFFE0F2FE,
                letterSpacing = 0.16f,
                zIndex = 12,
                fx = ElementFx(entrance = EntranceType.RISE, entranceDelaySec = 0.4f),
            ),
        ),
        updatedAtEpochMs = UPDATED_AT,
    )

    private fun treeTier(id: String, y: Float, width: Float, height: Float) = ShapeElement(
        id = id,
        yFraction = y,
        shapeType = ShapeType.TRIANGLE,
        widthFraction = width,
        heightFraction = height,
        fillColorArgb = 0xFF34D399,
        fillColor2Argb = 0xFF047857,
        strokeColorArgb = 0x00000000,
        strokeWidthDp = 0f,
        zIndex = 5,
        fx = ElementFx(tap = TapReaction.SHAKE, entrance = EntranceType.DROP, entranceDelaySec = 0.2f, tiltDepth = 0.25f),
    )
}
