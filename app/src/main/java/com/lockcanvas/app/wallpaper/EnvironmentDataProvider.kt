package com.lockcanvas.app.wallpaper

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Events
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.lockcanvas.app.R
import com.lockcanvas.app.data.FeatureSettings
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.model.DynamicDataSnapshot
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONException
import org.json.JSONObject

internal object EnvironmentDataProvider {
    const val REFRESH_INTERVAL_MS = 60_000L
    private const val WEATHER_REFRESH_MS = 30L * 60_000
    private const val WEATHER_MAX_AGE_MS = 90L * 60_000
    private const val LOCATION_MAX_AGE_MS = 24L * 60 * 60_000
    private const val LOCATION_FIX_MAX_AGE_MS = 15L * 60_000
    private const val WEATHER_RETRY_MS = 5L * 60_000
    private const val CACHE = "environment_cache"
    private val forecastMutex = Mutex()

    data class Weather(val kind: String, val tempText: String, val fetchedAt: Long = 0L) {
        fun valid(now: Long) = fetchedAt > 0 && now - fetchedAt in 0..WEATHER_MAX_AGE_MS
        fun showTime(now: Long) = valid(now) && now - fetchedAt >= WEATHER_REFRESH_MS
    }
    data class CalendarResult(val event: NextEvent? = null, val failed: Boolean = false)
    data class NextEvent(val timeLabel: String, val title: String?, val startsAt: Long, val allDay: Boolean) {
        fun describe(includeTitle: Boolean): String =
            if (includeTitle && title != null) "$timeLabel $title" else timeLabel
    }

    data class DisplayData(val weather: Weather? = null, val event: NextEvent? = null) {
        fun addTo(
            snapshot: DynamicDataSnapshot,
            enabled: Set<OptionalFeature>,
            context: Context,
            now: Long = System.currentTimeMillis(),
        ): DynamicDataSnapshot {
            val currentWeather = weather.takeIf { OptionalFeature.WALLPAPER_WEATHER in enabled }
            val currentEvent = event?.takeIf {
                it.startsAt > now && OptionalFeature.WALLPAPER_CALENDAR in enabled
            }
            return snapshot.copy(
                weatherKind = currentWeather?.kind ?: DynamicDataSnapshot.WEATHER_UNKNOWN,
                weatherTempText = currentWeather?.tempText.orEmpty(),
                lockEvent = currentEvent?.let {
                    val start = Instant.ofEpochMilli(it.startsAt).atZone(ZoneId.systemDefault())
                    DynamicDataSnapshot.LockEvent(
                        date = "${start.monthValue}/${start.dayOfMonth}",
                        time = if (it.allDay) "終日" else String.format(
                            java.util.Locale.ROOT, "%02d:%02d",
                            start.hour, start.minute,
                        ),
                        title = it.title?.takeIf { OptionalFeature.CALENDAR_TITLES in enabled }.orEmpty(),
                    )
                } ?: DynamicDataSnapshot.LockEvent(
                    date = "",
                    time = if (OptionalFeature.WALLPAPER_CALENDAR in enabled) "予定なし" else "表示オフ",
                    title = "",
                ),
                nextEventText = currentEvent?.describe(OptionalFeature.CALENDAR_TITLES in enabled)
                    ?: context.getString(
                        if (OptionalFeature.WALLPAPER_CALENDAR in enabled) R.string.event_none
                        else R.string.event_disabled,
                    ),
                minutesToNextEvent = if (currentEvent == null || currentEvent.allDay) -1
                    else minutesUntilEvent(currentEvent.startsAt, now),
            )
        }
    }

    fun minutesUntilEvent(start: Long, now: Long): Int =
        if (start <= now) -1 else ((start - now + 59_999L) / 60_000L).toInt()

    fun refreshDelay(event: NextEvent?, now: Long = System.currentTimeMillis()): Long =
        event?.let { (it.startsAt - now).coerceIn(1_000L, REFRESH_INTERVAL_MS) }
            ?: REFRESH_INTERVAL_MS

    fun weatherEnabled(settings: Set<OptionalFeature>): Boolean =
        OptionalFeature.WALLPAPER_WEATHER in settings || OptionalFeature.WIDGET_WEATHER in settings

    fun hasCalendarPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun captureLocationInForeground(context: Context) {
        if (!hasLocationPermission(context)) return
        val manager = context.getSystemService(LocationManager::class.java) ?: return
        val fix = withTimeoutOrNull(7_000L) { recentLocation(context, manager) } ?: return
        if (!weatherEnabled(FeatureSettings.getInstance(context).enabled.value) ||
            !hasLocationPermission(context)) return

        // Store only an approximate fix. Weather can refresh while the wall is
        // displayed without requesting background access to the location sensor.
        val latitude = (fix.latitude * 100).roundToInt() / 100f
        val longitude = (fix.longitude * 100).roundToInt() / 100f
        val cache = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
        forecastMutex.withLock {
            if (!weatherEnabled(FeatureSettings.getInstance(context).enabled.value)) return
            val editor = cache.edit()
            if (cache.getFloat("latitude", Float.NaN) != latitude ||
                cache.getFloat("longitude", Float.NaN) != longitude) {
                editor.remove("weather_at").remove("attempt_at")
            }
            editor.putFloat("latitude", latitude).putFloat("longitude", longitude)
                .putLong("location_at", System.currentTimeMillis()).apply()
        }
    }

    private suspend fun recentLocation(context: Context, manager: LocationManager): Location? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED) return null
        val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { it in manager.allProviders }
        return try {
            val cached = providers.mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.elapsedRealtimeNanos }
            if (cached != null) {
                val age = SystemClock.elapsedRealtime() - cached.elapsedRealtimeNanos / 1_000_000L
                if (age in 0..LOCATION_FIX_MAX_AGE_MS) return cached
            }
            val provider = providers.firstOrNull { manager.isProviderEnabled(it) } ?: return null
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(
                        manager, provider, signal, ContextCompat.getMainExecutor(context),
                    ) { location -> continuation.resume(location) }
                } catch (_: SecurityException) {
                    continuation.resume(null)
                } catch (_: IllegalArgumentException) {
                    continuation.resume(null)
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun clearLocationIfDisabled(context: Context) {
        forecastMutex.withLock {
            if (!weatherEnabled(FeatureSettings.getInstance(context).enabled.value) ||
                !hasLocationPermission(context)) {
                clearWeatherCache(context)
            }
        }
    }

    private fun clearWeatherCache(context: Context) {
        context.getSharedPreferences(CACHE, Context.MODE_PRIVATE).edit().clear().apply()
    }

    suspend fun refreshWeather(context: Context): Weather? = withContext(Dispatchers.IO) {
        forecastMutex.withLock {
            val cache = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            val enabled = FeatureSettings.getInstance(context).enabled
            if (!weatherEnabled(enabled.value) || !hasLocationPermission(context)) {
                clearWeatherCache(context)
                return@withLock null
            }
            val now = System.currentTimeMillis()
            if (now - cache.getLong("location_at", 0) !in 0..LOCATION_MAX_AGE_MS) return@withLock null
            if (now - cache.getLong("weather_at", 0) !in 0..WEATHER_REFRESH_MS &&
                now - cache.getLong("attempt_at", 0) !in 0..WEATHER_RETRY_MS) {
                val latitude = cache.getFloat("latitude", Float.NaN)
                val longitude = cache.getFloat("longitude", Float.NaN)
                if (!latitude.isFinite() || !longitude.isFinite()) return@withLock null
                cache.edit().putLong("attempt_at", now).apply()
                val result = fetchWeather(latitude, longitude)
                if (!weatherEnabled(enabled.value) || !hasLocationPermission(context)) return@withLock null
                if (result != null) {
                    cache.edit().putString("weather_kind", result.kind)
                        .putString("temperature", result.tempText)
                        .putLong("weather_at", System.currentTimeMillis()).apply()
                }
            }
            readCachedWeather(context)
        }
    }

    fun readCachedWeather(context: Context): Weather? {
        if (!hasLocationPermission(context)) return null
        val cache = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val fetchedAt = cache.getLong("weather_at", 0)
        if (now - fetchedAt !in 0..WEATHER_MAX_AGE_MS ||
            now - cache.getLong("location_at", 0) !in 0..LOCATION_MAX_AGE_MS) return null
        val kind = cache.getString("weather_kind", null) ?: return null
        return Weather(kind, cache.getString("temperature", "").orEmpty(), fetchedAt)
    }

    private fun fetchWeather(latitude: Float, longitude: Float): Weather? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(
                "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                    "&current=temperature_2m,weather_code",
            ).openConnection() as HttpURLConnection
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val current = JSONObject(body).getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            Weather(weatherKind(current.getInt("weather_code")), "${temp.roundToInt()}℃")
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun weatherKind(code: Int): String = when (code) {
        0, 1 -> DynamicDataSnapshot.WEATHER_CLEAR
        2, 3, 45, 48 -> DynamicDataSnapshot.WEATHER_CLOUDY
        71, 73, 75, 77, 85, 86 -> DynamicDataSnapshot.WEATHER_SNOW
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99 ->
            DynamicDataSnapshot.WEATHER_RAIN
        else -> DynamicDataSnapshot.WEATHER_UNKNOWN
    }

    suspend fun nextEvent(context: Context, includeTitle: Boolean): NextEvent? =
        calendar(context, includeTitle).event

    suspend fun calendar(context: Context, includeTitle: Boolean): CalendarResult = withContext(Dispatchers.IO) {
        val unavailable = CalendarResult(failed = true)
        if (!hasCalendarPermission(context)) return@withContext unavailable
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60 * 60 * 1000
        val windowStart = now - dayMs
        val windowEnd = now + 7 * dayMs
        val uri = Instances.CONTENT_URI.buildUpon().appendPath(windowStart.toString())
            .appendPath((windowEnd + dayMs).toString()).build()
        val projection = if (includeTitle) arrayOf(Instances.BEGIN, Instances.ALL_DAY, Instances.TITLE)
            else arrayOf(Instances.BEGIN, Instances.ALL_DAY)
        try {
            context.contentResolver.query(
                uri,
                projection,
                "${Instances.BEGIN} > ? AND ${Instances.VISIBLE} = 1 AND " +
                    "(${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ?)",
                arrayOf(windowStart.toString(), Events.STATUS_CANCELED.toString()),
                null,
            )?.use { cursor ->
                val localZone = ZoneId.systemDefault()
                var nextStart = windowEnd + 1
                var nextPosition = -1
                while (cursor.moveToNext()) {
                    val begin = cursor.getLong(0)
                    val start = if (cursor.getInt(1) == 1) {
                        localAllDayStart(begin, localZone)
                    } else begin
                    if (start > now && start < nextStart) {
                        nextStart = start
                        nextPosition = cursor.position
                    }
                }
                if (nextPosition < 0) return@use CalendarResult()
                if (!cursor.moveToPosition(nextPosition)) return@use unavailable

                val allDay = cursor.getInt(1) == 1
                val title = if (includeTitle) cursor.getString(2)?.replace('\n', ' ')?.trim()
                    ?.takeIf(String::isNotEmpty)?.let(::shortenTitle)
                    else null
                val date = Date(nextStart)
                val label = if (allDay) {
                    context.getString(R.string.event_all_day, DateFormat.getDateInstance(DateFormat.SHORT).format(date))
                } else {
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(date)
                }
                CalendarResult(NextEvent(label, title, nextStart, allDay))
            } ?: unavailable
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            // Providers can disappear or reject a query after the permission check.
            unavailable
        }
    }

    internal fun localAllDayStart(utcMidnight: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(utcMidnight).atOffset(ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()

    private fun shortenTitle(title: String): String =
        if (title.codePointCount(0, title.length) > 16) {
            title.substring(0, title.offsetByCodePoints(0, 16)) + "…"
        } else title

}
