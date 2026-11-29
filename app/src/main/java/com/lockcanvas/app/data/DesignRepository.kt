package com.lockcanvas.app.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.ShapeElement
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.lockCanvasDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lock_canvas_designs",
    produceMigrations = { listOf(PresetCatalogMigration) },
)

val LockCanvasJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

private val DESIGNS_JSON_KEY = stringPreferencesKey("designs_json")
private val DRAFT_JSON_KEY = stringPreferencesKey("editor_draft_json")

internal fun addNewPresets(saved: List<CanvasDesign>): List<CanvasDesign> {
    val savedIds = saved.mapTo(mutableSetOf()) { it.id }
    // The original three always shipped with legacy installs. Later sets can
    // be identified by the other members of the same release.
    val introducedTogether = listOf(
        setOf(PresetDesigns.ID_MONO_TYPE, PresetDesigns.ID_SUNSET_GRADIENT, PresetDesigns.ID_PAPER_INK),
        setOf(PresetDesigns.ID_SORAMOYO, PresetDesigns.ID_NEXT_EVENT),
    )
    val seen = savedIds + setOf(
        PresetDesigns.ID_MINIMAL_CLOCK, PresetDesigns.ID_CYBER_NEON, PresetDesigns.ID_NIGHT_ZEN,
    ) + introducedTogether.filter { group -> group.any(savedIds::contains) }.flatten()
    return saved + PresetDesigns.all().filterNot { it.id in seen }
}

internal fun updateLegacyWeatherFallback(design: CanvasDesign): CanvasDesign {
    if (design.rules.none { it.condition is RuleCondition.WeatherIs }) return design
    val elements = design.elements.map { element ->
        when {
            element !is TextElement -> element
            element.id == "sora_word" && element.text == "くもり" ->
                element.copy(text = PresetDesigns.WEATHER_UNAVAILABLE_TEXT)
            element.id == "sora_line" && element.text == "空は落ち着いている" ->
                element.copy(text = "")
            else -> element
        }
    }
    return if (elements == design.elements) design else design.copy(elements = elements)
}

internal fun updateLegacyClockLayout(design: CanvasDesign): CanvasDesign {
    val clockIds = setOf("min_time", "mono_time", "sunset_time", "ink_time", "koyomi_time", "sora_time", "next_time")
    val clockPositions = mapOf(
        "min_time" to 0.510f, "mono_time" to 0.420f, "sunset_time" to 0.358f,
        "ink_time" to 0.398f, "koyomi_time" to 0.520f, "sora_time" to 0.520f,
        "next_time" to 0.500f,
    )
    val originalPositions = mapOf(
        "min_card" to 0.525f, "min_date" to 0.445f, "min_battery_bar" to 0.583f,
        "min_status" to 0.630f, "mono_date" to 0.292f, "mono_divider" to 0.505f,
        "mono_battery" to 0.548f,
    )
    val newPositions = mapOf(
        "min_card" to 0.795f, "min_date" to 0.758f, "min_battery_bar" to 0.795f,
        "min_status" to 0.834f, "mono_date" to 0.735f, "mono_divider" to 0.775f,
        "mono_battery" to 0.815f,
    )
    val presetId = design.id in setOf(PresetDesigns.ID_MINIMAL_CLOCK, PresetDesigns.ID_MONO_TYPE,
        PresetDesigns.ID_SUNSET_GRADIENT, PresetDesigns.ID_PAPER_INK, PresetDesigns.ID_KOYOMI,
        PresetDesigns.ID_SORAMOYO, PresetDesigns.ID_NEXT_EVENT, PresetDesigns.ID_CYBER_NEON,
        PresetDesigns.ID_NIGHT_ZEN)
    if (!presetId) return design
    // Preserve user-positioned layouts in their entirety.
    val layoutIsOriginal = design.elements.all { element ->
        originalPositions[element.id]?.let { it == element.yFraction } ?: true
    }
    val elements = design.elements.map { original ->
        var element = original
        if (layoutIsOriginal && element.id in originalPositions) {
            element = element.withPosition(element.xFraction, newPositions.getValue(element.id))
            if (element is ShapeElement && element.id == "min_card" && element.heightFraction == 0.295f) {
                element = element.copy(heightFraction = 0.13f)
            }
        }
        if (element is TextElement) {
            element = when {
                element.id in clockIds && element.text == "{time}" &&
                    element.xFraction == 0.5f && element.yFraction == clockPositions[element.id] &&
                    element.scale == 1f && layoutIsOriginal ->
                    element.copy(visible = false)
                element.id == "mono_date" && element.text == "{weekday} · {date}" ->
                    element.copy(text = "{date}")
                element.id == "cyber_status" && element.text == "{time}  |  {charging_status}" ->
                    element.copy(text = "{charging_status}")
                element.id == "zen_meta" && element.text == "{date} · {time}" ->
                    element.copy(text = "{date}")
                else -> element
            }
        }
        element
    }
    return if (elements == design.elements) design else design.copy(elements = elements)
}

private object PresetCatalogMigration : DataMigration<Preferences> {
    private val catalogKey = booleanPreferencesKey("preset_catalog_018_migrated")
    private val weatherKey = booleanPreferencesKey("preset_weather_fallback_migrated")
    private val clockKey = booleanPreferencesKey("preset_clock_layout_migrated")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[catalogKey] != true || currentData[weatherKey] != true || currentData[clockKey] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            val addPresets = this[catalogKey] != true
            val updateWeather = this[weatherKey] != true
            val updateClock = this[clockKey] != true
            this[DESIGNS_JSON_KEY]?.let { json ->
                val saved = runCatching { LockCanvasJson.decodeFromString<List<CanvasDesign>>(json) }
                    .getOrNull()
                if (saved != null) {
                    val catalog = if (addPresets) addNewPresets(saved) else saved
                    val weather = if (updateWeather) catalog.map(::updateLegacyWeatherFallback) else catalog
                    val migrated = if (updateClock) weather.map(::updateLegacyClockLayout) else weather
                    if (migrated != saved) this[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(migrated)
                }
            }
            if (updateWeather || updateClock) {
                this[DRAFT_JSON_KEY]?.let { json ->
                    val draft = runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(json) }.getOrNull()
                    if (draft != null) {
                        val weather = if (updateWeather) updateLegacyWeatherFallback(draft) else draft
                        val migrated = if (updateClock) updateLegacyClockLayout(weather) else weather
                        if (migrated != draft) this[DRAFT_JSON_KEY] = LockCanvasJson.encodeToString(migrated)
                    }
                }
            }
            this[catalogKey] = true
            this[weatherKey] = true
            this[clockKey] = true
        }

    override suspend fun cleanUp() = Unit
}

class DesignRepository(context: Context) {

    private val dataStore: DataStore<Preferences> = context.applicationContext.lockCanvasDataStore

    private val safePreferencesFlow: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    val designsFlow: Flow<List<CanvasDesign>> = safePreferencesFlow
        .map { prefs -> decodeDesigns(prefs[DESIGNS_JSON_KEY]) }
        .distinctUntilChanged()

    val activeDesignIdFlow: Flow<String> = safePreferencesFlow
        .map { prefs -> prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id }
        .distinctUntilChanged()

    val activeDesignFlow: Flow<CanvasDesign> = safePreferencesFlow
        .map { prefs ->
            val designs = decodeDesigns(prefs[DESIGNS_JSON_KEY])
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY]
            designs.firstOrNull { it.id == activeId } ?: designs.first()
        }
        .distinctUntilChanged()

    val onboardingCompletedVersionFlow: Flow<Int> = safePreferencesFlow
        .map { prefs -> prefs[ONBOARDING_COMPLETED_VERSION_KEY] ?: 0 }
        .distinctUntilChanged()

    val onboardingGoalKeyFlow: Flow<String?> = safePreferencesFlow
        .map { prefs -> prefs[ONBOARDING_GOAL_KEY] }
        .distinctUntilChanged()

    val firstSuccessAchievedFlow: Flow<Boolean> = safePreferencesFlow
        .map { prefs -> prefs[FIRST_SUCCESS_ACHIEVED_KEY] ?: false }
        .distinctUntilChanged()

    suspend fun saveOnboardingCompleted(
        version: Int,
        goalKey: String,
        firstSuccessAchieved: Boolean,
    ) {
        dataStore.edit { prefs ->
            prefs[ONBOARDING_COMPLETED_VERSION_KEY] = version
            prefs[ONBOARDING_GOAL_KEY] = goalKey
            if (firstSuccessAchieved) {
                prefs[FIRST_SUCCESS_ACHIEVED_KEY] = true
            }
        }
    }

    suspend fun markFirstSuccessAchieved() {
        dataStore.edit { prefs ->
            prefs[FIRST_SUCCESS_ACHIEVED_KEY] = true
        }
    }

    suspend fun readDraft(): CanvasDesign? = safePreferencesFlow.first()[DRAFT_JSON_KEY]?.let {
        runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(it) }.getOrNull()
    }

    suspend fun saveDraft(design: CanvasDesign?) {
        dataStore.edit { prefs ->
            if (design == null) prefs.remove(DRAFT_JSON_KEY)
            else prefs[DRAFT_JSON_KEY] = LockCanvasJson.encodeToString(design)
        }
    }

    /** A failed read must never make assets of existing designs look unreferenced. */
    suspend fun imageReferences(): Set<String> {
        val prefs = dataStore.data.first()
        val saved = prefs[DESIGNS_JSON_KEY]?.let { LockCanvasJson.decodeFromString<List<CanvasDesign>>(it) }
            ?: PresetDesigns.all()
        val draft = prefs[DRAFT_JSON_KEY]?.let { LockCanvasJson.decodeFromString<CanvasDesign>(it) }
        return (saved + listOfNotNull(draft)).flatMap { it.elements }
            .filterIsInstance<ImageElement>().mapTo(mutableSetOf()) { it.uriString }
    }

    suspend fun saveDesign(design: CanvasDesign, activate: Boolean = false) {
        val stamped = design.copy(updatedAtEpochMs = System.currentTimeMillis())
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val idx = current.indexOfFirst { it.id == stamped.id }
            if (idx >= 0) {
                current[idx] = stamped
            } else {
                current.add(0, stamped)
            }
            prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(current)
            if (activate) {
                prefs[ACTIVE_DESIGN_ID_KEY] = stamped.id
            } else if (prefs[ACTIVE_DESIGN_ID_KEY].isNullOrBlank()) {
                prefs[ACTIVE_DESIGN_ID_KEY] = PresetDesigns.defaultDesign().id
            }
            val draft = prefs[DRAFT_JSON_KEY]?.let {
                runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(it) }.getOrNull()
            }
            if (draft == design) prefs.remove(DRAFT_JSON_KEY)
        }
    }

    suspend fun deleteDesign(id: String) {
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val updated = current.filterNot { it.id == id }
            val nonEmpty = updated.ifEmpty { listOf(PresetDesigns.defaultDesign()) }
            prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(nonEmpty)
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY]
            if (activeId == id || nonEmpty.none { it.id == activeId }) {
                prefs[ACTIVE_DESIGN_ID_KEY] = nonEmpty.first().id
            }
        }
    }

    suspend fun setActiveDesign(id: String) {
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY])
            if (prefs[DESIGNS_JSON_KEY] == null) {
                prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(current)
            }
            val resolvedId = if (current.any { it.id == id }) id else current.first().id
            prefs[ACTIVE_DESIGN_ID_KEY] = resolvedId
        }
    }

    suspend fun duplicateDesign(id: String): CanvasDesign? {
        var duplicated: CanvasDesign? = null
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val source = current.firstOrNull { it.id == id } ?: return@edit
            val copy = source.copy(
                id = "design_${UUID.randomUUID().toString().take(8)}",
                name = "${source.name} Copy",
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            val sourceIdx = current.indexOfFirst { it.id == id }
            current.add(sourceIdx + 1, copy)
            prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(current)
            duplicated = copy
        }
        return duplicated
    }

    suspend fun resetToPresets() {
        val presets = PresetDesigns.all()
        dataStore.edit { prefs ->
            prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(presets)
            prefs[ACTIVE_DESIGN_ID_KEY] = presets.first().id
            prefs.remove(DRAFT_JSON_KEY)
        }
    }

    private fun decodeDesigns(rawJson: String?): List<CanvasDesign> {
        if (rawJson.isNullOrBlank()) return PresetDesigns.all()
        return runCatching {
            val parsed = LockCanvasJson.decodeFromString<List<CanvasDesign>>(rawJson)
            parsed.ifEmpty { PresetDesigns.all() }
        }.getOrElse {
            PresetDesigns.all()
        }
    }

    companion object {
        private val ACTIVE_DESIGN_ID_KEY = stringPreferencesKey("active_design_id")
        private val ONBOARDING_COMPLETED_VERSION_KEY = intPreferencesKey("onboarding_completed_version")
        private val ONBOARDING_GOAL_KEY = stringPreferencesKey("onboarding_goal_key")
        private val FIRST_SUCCESS_ACHIEVED_KEY = booleanPreferencesKey("first_success_achieved")

        @Volatile
        private var instance: DesignRepository? = null

        fun getInstance(context: Context): DesignRepository =
            instance ?: synchronized(this) {
                instance ?: DesignRepository(context.applicationContext).also { instance = it }
            }
    }
}
