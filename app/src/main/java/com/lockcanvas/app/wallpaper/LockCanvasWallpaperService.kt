package com.lockcanvas.app.wallpaper

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.lockcanvas.app.notifications.LaterMark
import com.lockcanvas.app.notifications.CaptureStore
import com.lockcanvas.app.notifications.CaptureService
import com.lockcanvas.app.ui.guide.historyEnabled
import com.lockcanvas.app.data.DesignRepository
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.engine.CanvasSceneRenderer
import com.lockcanvas.app.engine.RuleEvaluator
import com.lockcanvas.app.engine.SceneAnimation
import com.lockcanvas.app.engine.SceneInteraction
import com.lockcanvas.app.engine.TouchPoint
import com.lockcanvas.app.engine.WallpaperSurface
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.DynamicDataSnapshot
import com.lockcanvas.app.model.ElementFx
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.TapReaction
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.TouchEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LockCanvasWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LockCanvasEngine()

    inner class LockCanvasEngine : Engine() {

        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val keyguard = getSystemService(KeyguardManager::class.java)
        private var markUntil = 0L
        private var marked = false
        private val markPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var surfaceMode = WallpaperSurface.LOCK
        private var unlockCheck: Job? = null
        private fun updateSurfaceMode() {
            surfaceMode = if (isPreview || (!homeOnly && keyguard?.isKeyguardLocked == true)) WallpaperSurface.LOCK else WallpaperSurface.HOME
            // A shared engine can remain visible through unlock. USER_PRESENT may
            // arrive before KeyguardManager updates or be absent on swipe unlock.
            if (engineVisible && !isPreview && surfaceMode == WallpaperSurface.LOCK && unlockCheck?.isActive != true) {
                unlockCheck = engineScope.launch {
                    while (engineVisible && isInteractive && surfaceMode == WallpaperSurface.LOCK) {
                        delay(500)
                        if (keyguard?.isKeyguardLocked == false) {
                            updateSurfaceMode()
                            drawFrame(currentAnimationTimeSec())
                            break
                        }
                    }
                }
            }
        }

        private fun verifyMarkAccess() {
            if (!historyEnabled || isPreview || Build.VERSION.SDK_INT < 34 ||
                !LaterMark.enabled(applicationContext)) return
            // Do not reuse a previous unlock's permission after screen-off. Only
            // check at surface transitions, never per animation frame.
            val allowed = runCatching {
                getSystemService(android.app.NotificationManager::class.java)
                    ?.isNotificationListenerAccessGranted(
                        android.content.ComponentName(applicationContext, CaptureService::class.java)
                    ) == true
            }.getOrDefault(false)
            if (!allowed) {
                markUntil = 0L
                LaterMark.invalidate()
            }
            CaptureStore.get(applicationContext).refresh()
        }

        private val renderer = CanvasSceneRenderer(applicationContext)
        private val repository: DesignRepository by lazy {
            DesignRepository.getInstance(applicationContext)
        }

        private var activeDesign: CanvasDesign = PresetDesigns.defaultDesign()
        private var batteryState: BatteryState = BatteryState(
            percent = BatteryStateParser.DEFAULT_BATTERY_PERCENT,
            isCharging = false,
        )

        private var isSurfaceValid: Boolean = false
        private var surfaceWidth: Int = 0
        private var surfaceHeight: Int = 0
        private var engineVisible: Boolean = false
        /** True only when the system says this engine is the home screen's (Android 14+). */
        private var homeOnly: Boolean = false
        private var registeredLegacyEngine = false
        private var receiversRegistered: Boolean = false

        private var animationJob: Job? = null
        private var animationStartNanos: Long = System.nanoTime()
        private var lastColorSignature: ColorSignature? = null

        // Interaction state: when the screen last woke (for entrance
        // animations) and what was touched recently. Both only keep the
        // frame loop alive for a moment, then the wallpaper rests again.
        private var wakeStartNanos: Long = System.nanoTime()
        private var transientUntilNanos: Long = 0L
        private val recentTouches = ArrayDeque<RecordedTouch>()
        private val elementTapNanos = HashMap<String, Long>()
        private var lastTrailNanos: Long = 0L

        /** Read from system settings only on wake and time-setting changes, not every frame. */
        private var use24Hour: Boolean = true
        private val featureSettings by lazy { FeatureSettings.getInstance(applicationContext) }
        private var environmentData = EnvironmentDataProvider.DisplayData()
        private var calendarJob: Job? = null
        private var weatherJob: Job? = null

        private val powerManager by lazy { getSystemService(PowerManager::class.java) }
        private val isInteractive: Boolean get() = powerManager?.isInteractive != false
        private val chargingAnimation: Boolean
            get() = batteryState.isCharging && OptionalFeature.CHARGING_ANIMATION in featureSettings.enabled.value

        // Gyro parallax state. Smoothed tilt in -1..1; redraws happen only
        // while the tilt is actually changing, so a still phone costs nothing.
        private var parallaxX: Float = 0f
        private var parallaxY: Float = 0f
        private var tiltRegistered: Boolean = false
        private var lastParallaxDrawMs: Long = 0L

        private val tiltListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
                // Upright portrait hold reads about (0, 9.81, 0): roll comes
                // from X, pitch from Z, both near zero at the neutral pose.
                val targetX = (-event.values[0] / 9.81f).coerceIn(-1f, 1f)
                val targetY = (event.values[2] / 9.81f).coerceIn(-1f, 1f)
                val prevX = parallaxX
                val prevY = parallaxY
                parallaxX += (targetX - parallaxX) * 0.12f
                parallaxY += (targetY - parallaxY) * 0.12f
                val moved = kotlin.math.abs(parallaxX - prevX) +
                    kotlin.math.abs(parallaxY - prevY)
                val now = SystemClock.elapsedRealtime()
                if (engineVisible && animationJob?.isActive != true && moved > 0.004f &&
                    now - lastParallaxDrawMs >= 33L
                ) {
                    lastParallaxDrawMs = now
                    drawFrame(currentAnimationTimeSec())
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        private val systemStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                updateSurfaceMode()
                when (action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        batteryState = BatteryStateParser.parseIntent(intent, fallback = batteryState)
                    }
                    Intent.ACTION_POWER_CONNECTED -> {
                        batteryState = batteryState.copy(isCharging = true)
                        refreshStickyBatteryState()
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        batteryState = batteryState.copy(isCharging = false)
                        refreshStickyBatteryState()
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF -> {
                        if (action == Intent.ACTION_SCREEN_ON) {
                            verifyMarkAccess()
                            markWake()
                        } else unlockCheck?.cancel()
                        syncTilt()
                        restartEnvironmentUpdates()
                    }
                    Intent.ACTION_TIME_CHANGED -> {
                        // Also sent when the user switches between 12- and 24-hour time.
                        refreshTimeFormat()
                    }
                    Intent.ACTION_TIME_TICK,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    -> {
                        // Snapshot time/date is computed from current system clock during render.
                    }
                }
                maybeNotifyColorsChanged()
                val startedLoop = syncAnimationLoop()
                if (engineVisible && !startedLoop) {
                    drawFrame(currentAnimationTimeSec())
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            if (!isPreview && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                WallpaperLauncher.onLegacyEngineConnected()
                registeredLegacyEngine = true
            }
            setTouchEventsEnabled(true)
            // Decode photos off the drawing thread; draw again once they are in memory.
            renderer.onImagesReady = {
                if (engineVisible && animationJob?.isActive != true) drawFrame(currentAnimationTimeSec())
            }
            refreshTimeFormat()
            refreshStickyBatteryState()
            observeActiveDesign()
            if (historyEnabled && !isPreview && Build.VERSION.SDK_INT >= 34) {
                engineScope.launch {
                    LaterMark.changes.collect {
                        markUntil = it
                        if (engineVisible) drawFrame(currentAnimationTimeSec())
                    }
                }
            }
            engineScope.launch {
                featureSettings.enabled.collect {
                    syncTilt()
                    restartEnvironmentUpdates()
                    if (!syncAnimationLoop()) drawFrame(currentAnimationTimeSec())
                }
            }
        }

        override fun onWallpaperFlagsChanged(which: Int) {
            super.onWallpaperFlagsChanged(which)
            val updated = !isPreview &&
                which and WallpaperManager.FLAG_LOCK == 0 &&
                which and WallpaperManager.FLAG_SYSTEM != 0
            // A lock-only engine can become shared without changing homeOnly.
            homeOnly = updated
            updateSurfaceMode()
            if (engineVisible) drawFrame(currentAnimationTimeSec())
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            isSurfaceValid = holder.surface?.isValid == true
            val frame = holder.surfaceFrame
            if (frame != null && frame.width() > 0 && frame.height() > 0) {
                surfaceWidth = frame.width()
                surfaceHeight = frame.height()
            }
            val startedLoop = syncAnimationLoop()
            if (engineVisible && !startedLoop) {
                drawFrame(currentAnimationTimeSec())
            }
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            isSurfaceValid = holder.surface?.isValid == true
            val startedLoop = syncAnimationLoop()
            if (engineVisible && !startedLoop) {
                drawFrame(currentAnimationTimeSec())
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            isSurfaceValid = false
            stopAnimationLoop()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            engineVisible = visible
            if (!visible) unlockCheck?.cancel()
            if (visible) {
                verifyMarkAccess()
                updateSurfaceMode()
                markWake()
                registerReceiversIfNeeded()
                syncTilt()
                refreshTimeFormat()
                refreshStickyBatteryState()
                restartEnvironmentUpdates()
                maybeNotifyColorsChanged()
                val startedLoop = syncAnimationLoop()
                if (!startedLoop) {
                    drawFrame(currentAnimationTimeSec())
                }
            } else {
                stopAnimationLoop()
                unregisterReceiversSafely()
                unregisterTiltSafely()
                stopEnvironmentUpdates()
            }
        }

        /** Restarts entrance animations; called whenever the lock screen comes into view. */
        private fun markWake() {
            val now = System.nanoTime()
            wakeStartNanos = now
            recentTouches.clear()
            elementTapNanos.clear()
            val entranceEnd = SceneAnimation.entranceEndSec(activeDesign)
            if (entranceEnd > 0f) keepAnimatingFor(entranceEnd + 0.1f, now)
        }

        private fun keepAnimatingFor(seconds: Float, now: Long = System.nanoTime()) {
            transientUntilNanos = maxOf(transientUntilNanos, now + (seconds * 1_000_000_000L).toLong())
        }

        private val transientActive: Boolean get() = System.nanoTime() < transientUntilNanos

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            if (!engineVisible || surfaceWidth <= 0 || surfaceHeight <= 0) return
            val design = activeDesign
            if (!SceneAnimation.reactsToTouch(design)) return
            val now = System.nanoTime()
            val x = event.x / surfaceWidth
            val y = event.y / surfaceHeight
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    recordTouch(x, y, now)
                    if (design.elements.any { it.fx.tap != TapReaction.NONE }) {
                        val hit = renderer.hitTestElement(
                            surface = surfaceMode,
                            touchX = event.x,
                            touchY = event.y,
                            width = surfaceWidth,
                            height = surfaceHeight,
                            design = design,
                            snapshot = currentSnapshot(),
                        )
                        if (hit != null && hit.fx.tap != TapReaction.NONE) elementTapNanos[hit.id] = now
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    // A dragged finger leaves a trail, sampled sparsely.
                    if (design.touchEffect == TouchEffect.NONE || now - lastTrailNanos < 70_000_000L) return
                    recordTouch(x, y, now)
                }
                else -> return
            }
            keepAnimatingFor(maxOf(SceneAnimation.TOUCH_LIFETIME_SEC, ElementFx.TAP_DURATION_SEC) + 0.1f, now)
            syncAnimationLoop()
        }

        private fun recordTouch(x: Float, y: Float, now: Long) {
            lastTrailNanos = now
            recentTouches.addLast(RecordedTouch(x, y, now))
            while (recentTouches.size > MAX_TOUCHES) recentTouches.removeFirst()
        }

        private fun currentInteraction(): SceneInteraction {
            val now = System.nanoTime()
            while (recentTouches.isNotEmpty() &&
                (now - recentTouches.first().nanos) / 1e9f >= SceneAnimation.TOUCH_LIFETIME_SEC
            ) {
                recentTouches.removeFirst()
            }
            elementTapNanos.values.removeAll { (now - it) / 1e9f >= ElementFx.TAP_DURATION_SEC }
            val wakeElapsed = (now - wakeStartNanos) / 1e9f
            if (recentTouches.isEmpty() && elementTapNanos.isEmpty() &&
                wakeElapsed >= SceneAnimation.entranceEndSec(activeDesign)
            ) {
                return SceneInteraction.NONE
            }
            return SceneInteraction(
                wakeElapsedSec = wakeElapsed,
                touches = recentTouches.map { TouchPoint(it.x, it.y, (now - it.nanos) / 1e9f) },
                elementTapAges = elementTapNanos.mapValues { (now - it.value) / 1e9f },
            )
        }

        private fun syncTilt() {
            if (engineVisible && isInteractive && OptionalFeature.TILT in featureSettings.enabled.value) {
                registerTiltIfNeeded()
            } else {
                unregisterTiltSafely()
            }
        }

        private fun registerTiltIfNeeded() {
            if (tiltRegistered) return
            val manager = getSystemService(SensorManager::class.java) ?: return
            val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            tiltRegistered = manager.registerListener(
                tiltListener,
                sensor,
                SensorManager.SENSOR_DELAY_UI,
            )
        }

        private fun unregisterTiltSafely() {
            if (!tiltRegistered) return
            runCatching {
                getSystemService(SensorManager::class.java)?.unregisterListener(tiltListener)
            }
            tiltRegistered = false
            parallaxX = 0f
            parallaxY = 0f
        }

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors {
            val effective = resolveEffectiveDesign()
            val primary = Color.valueOf(effective.backgroundColorArgb.toInt())
            val secondary = if (effective.backgroundGradientEnabled) {
                Color.valueOf(effective.secondaryBackgroundColorArgb.toInt())
            } else {
                null
            }
            return WallpaperColors(primary, secondary, null)
        }

        override fun onDestroy() {
            engineVisible = false
            isSurfaceValid = false
            stopAnimationLoop()
            unregisterReceiversSafely()
            unregisterTiltSafely()
            engineScope.cancel()
            if (registeredLegacyEngine) {
                registeredLegacyEngine = false
                WallpaperLauncher.onLegacyEngineDisconnected()
            }
            renderer.onImagesReady = null
            renderer.clearImageCache()
            super.onDestroy()
        }

        private fun observeActiveDesign() {
            engineScope.launch {
                repository.activeDesignFlow.collect { design ->
                    val changed = design.id != activeDesign.id
                    activeDesign = design
                    if (changed) markWake()
                    restartEnvironmentUpdates()
                    maybeNotifyColorsChanged()
                    val startedLoop = syncAnimationLoop()
                    if (engineVisible && !startedLoop) {
                        drawFrame(currentAnimationTimeSec())
                    }
                }
            }
        }

        private fun registerReceiversIfNeeded() {
            if (receiversRegistered) return
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            val registered = runCatching {
                ContextCompat.registerReceiver(
                    applicationContext,
                    systemStateReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                true
            }.getOrDefault(false)
            receiversRegistered = registered
        }

        private fun unregisterReceiversSafely() {
            if (!receiversRegistered) return
            runCatching {
                applicationContext.unregisterReceiver(systemStateReceiver)
            }
            receiversRegistered = false
        }

        private fun refreshStickyBatteryState() {
            val stickyIntent = runCatching {
                ContextCompat.registerReceiver(
                    applicationContext,
                    null,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }.getOrNull()
            if (stickyIntent != null) {
                batteryState = BatteryStateParser.parseIntent(stickyIntent, fallback = batteryState)
            }
        }

        /** Rules can switch the scene effect, so the interval follows the effective design. */
        private fun designFrameIntervalMs(snapshot: DynamicDataSnapshot = currentSnapshot()): Long? =
            SceneAnimation.frameIntervalMs(resolveEffectiveDesign(snapshot))

        private val canAnimate: Boolean
            get() = engineVisible && isInteractive && isSurfaceValid

        /**
         * Delay until the next frame, or null when the scene should rest. Charging and
         * transient animation are checked first so the rules are only evaluated when needed.
         */
        private fun nextFrameIntervalMs(snapshot: DynamicDataSnapshot? = null): Long? = when {
            !canAnimate -> null
            chargingAnimation || transientActive -> SceneAnimation.FRAME_INTERVAL_MS
            else -> designFrameIntervalMs(snapshot ?: currentSnapshot())
        }

        private fun shouldAnimateNow(): Boolean = nextFrameIntervalMs() != null

        private fun syncAnimationLoop(): Boolean {
            if (!shouldAnimateNow()) {
                stopAnimationLoop()
                return false
            }
            if (animationJob?.isActive == true) return false

            animationStartNanos = System.nanoTime()
            animationJob = engineScope.launch {
                // One snapshot per frame serves both the drawing and the next interval;
                // building it (clock formatting, rule evaluation) used to happen three times.
                while (isActive) {
                    val snapshot = currentSnapshot()
                    val intervalMs = nextFrameIntervalMs(snapshot) ?: break
                    drawFrame(currentAnimationTimeSec(), snapshot)
                    delay(intervalMs)
                }
                // Leave the scene at rest, not on the last frame of a fading effect.
                if (isActive) drawFrame(0f)
            }
            return true
        }

        private fun stopAnimationLoop() {
            animationJob?.cancel()
            animationJob = null
        }

        private fun currentAnimationTimeSec(): Float {
            if (animationJob?.isActive != true && !shouldAnimateNow()) return 0f
            return ((System.nanoTime() - animationStartNanos) / 1_000_000_000.0).toFloat()
        }

        private fun currentSnapshot(): DynamicDataSnapshot = environmentData.addTo(
            DynamicDataSnapshot.fromSystem(
                batteryPercent = batteryState.percent,
                isCharging = batteryState.isCharging,
                use24Hour = use24Hour,
            ),
            featureSettings.enabled.value,
            applicationContext,
        )

        private fun stopEnvironmentUpdates() {
            calendarJob?.cancel()
            weatherJob?.cancel()
            environmentData = EnvironmentDataProvider.DisplayData()
        }

        private fun restartEnvironmentUpdates() {
            stopEnvironmentUpdates()
            if (!engineVisible || !isInteractive) return
            val features = featureSettings.enabled.value
            val textTemplates = activeDesign.elements.filterIsInstance<TextElement>()
                .filter { it.dynamicTemplate }.map { it.text }
            val conditions = activeDesign.rules.filter { it.enabled }.map { it.condition }
            if (OptionalFeature.WALLPAPER_CALENDAR in features &&
                (textTemplates.any { "{next_event}" in it || "{countdown}" in it } ||
                    conditions.any { it is RuleCondition.EventWithin })
            ) {
                calendarJob = engineScope.launch {
                    while (isActive) {
                        val event = EnvironmentDataProvider.nextEvent(
                            applicationContext,
                            OptionalFeature.CALENDAR_TITLES in features,
                        )
                        if (event != environmentData.event) {
                            environmentData = environmentData.copy(event = event)
                            redrawEnvironment()
                        }
                        delay(EnvironmentDataProvider.refreshDelay(event))
                    }
                }
            }
            if (OptionalFeature.WALLPAPER_WEATHER in features &&
                (textTemplates.any { "{weather_temp}" in it } || conditions.any { it is RuleCondition.WeatherIs })
            ) {
                environmentData = environmentData.copy(
                    weather = EnvironmentDataProvider.readCachedWeather(applicationContext),
                )
                weatherJob = engineScope.launch {
                    while (isActive) {
                        val weather = EnvironmentDataProvider.refreshWeather(applicationContext)
                        if (weather != environmentData.weather) {
                            environmentData = environmentData.copy(weather = weather)
                            redrawEnvironment()
                        }
                        delay(EnvironmentDataProvider.REFRESH_INTERVAL_MS)
                    }
                }
            }
        }

        private fun redrawEnvironment() {
            maybeNotifyColorsChanged()
            if (animationJob?.isActive != true) drawFrame(currentAnimationTimeSec())
        }

        private fun refreshTimeFormat() {
            use24Hour = android.text.format.DateFormat.is24HourFormat(applicationContext)
        }

        private fun resolveEffectiveDesign(snapshot: DynamicDataSnapshot = currentSnapshot()): CanvasDesign =
            RuleEvaluator.evaluate(activeDesign, snapshot).design

        private fun maybeNotifyColorsChanged() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return
            val effective = resolveEffectiveDesign()
            val signature = ColorSignature(
                primaryArgb = effective.backgroundColorArgb,
                secondaryArgb = effective.secondaryBackgroundColorArgb,
                gradientEnabled = effective.backgroundGradientEnabled,
            )
            if (signature != lastColorSignature) {
                lastColorSignature = signature
                runCatching { notifyColorsChanged() }
            }
        }

        private fun drawFrame(animationTimeSec: Float, snapshot: DynamicDataSnapshot? = null) {
            if (!WallpaperFramePolicy.shouldDrawSingleFrame(
                    isVisible = engineVisible && isInteractive,
                    hasValidSurface = isSurfaceValid,
                    width = surfaceWidth,
                    height = surfaceHeight,
                )
            ) {
                return
            }

            val holder = surfaceHolder ?: return
            if (!holder.surface.isValid) {
                isSurfaceValid = false
                stopAnimationLoop()
                return
            }

            val design = activeDesign
            // A photo still decoding in the background: keep the previous frame rather
            // than flash the design without it. onImagesReady draws again.
            val showMark = markUntil > 0 && Build.VERSION.SDK_INT >= 34 &&
                LaterMark.visible(wallpaperFlags, keyguard?.isKeyguardLocked == true, isPreview,
                    markUntil, System.currentTimeMillis()) && LaterMark.enabled(applicationContext)
            if (!renderer.imagesReady(design, surfaceWidth, surfaceHeight) && !(marked && !showMark)) return

            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Throwable) {
                try {
                    holder.lockCanvas()
                } catch (_: Throwable) {
                    null
                }
            } ?: return

            try {
                renderer.drawScene(
                    surface = surfaceMode,
                    canvas = canvas,
                    width = surfaceWidth,
                    height = surfaceHeight,
                    design = design,
                    snapshot = snapshot ?: currentSnapshot(),
                    animationTimeSec = animationTimeSec,
                    selectedElementId = null,
                    showSafeAreaGuides = false,
                    parallaxX = parallaxX,
                    parallaxY = parallaxY,
                    showChargingAnimation = chargingAnimation,
                    interaction = currentInteraction(),
                    showMissingImagePlaceholder = false,
                )
                marked = showMark
                if (showMark) {
                    val x = surfaceWidth * .5f
                    val y = surfaceHeight * .87f
                    markPaint.color = 0x99000000.toInt()
                    canvas.drawCircle(x, y, surfaceWidth * .016f, markPaint)
                    markPaint.color = android.graphics.Color.WHITE
                    canvas.drawCircle(x, y, surfaceWidth * .009f, markPaint)
                }
            } finally {
                runCatching {
                    holder.unlockCanvasAndPost(canvas)
                }
            }
        }
    }

    private class RecordedTouch(val x: Float, val y: Float, val nanos: Long)

    private companion object {
        const val MAX_TOUCHES = 18
    }

    private data class ColorSignature(
        val primaryArgb: Long,
        val secondaryArgb: Long,
        val gradientEnabled: Boolean,
    )
}
