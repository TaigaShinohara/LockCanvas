package com.lockcanvas.app.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import com.lockcanvas.app.model.PresetDesigns
import com.lockcanvas.app.model.ShowcasePresets
import com.lockcanvas.app.model.RuleCondition
import com.lockcanvas.app.model.TextElement
import com.lockcanvas.app.model.ShapeElement
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val Context.lockCanvasDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lock_canvas_designs",
    produceMigrations = { listOf(PresetCatalogMigration, RefreshInkPhrases, ProtectTemplates, RefreshAurora) },
)

val LockCanvasJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

private val DESIGNS_JSON_KEY = stringPreferencesKey("designs_json")
private val ACTIVE_DESIGN_ID_KEY = stringPreferencesKey("active_design_id")
private val PENDING_WALLPAPER_ID = stringPreferencesKey("pending_wallpaper_id")
private val DRAFT_JSON_KEY = stringPreferencesKey("editor_draft_json")
private val PREVIOUS_WALLPAPER_ID = stringPreferencesKey("previous_wallpaper_id")
private const val RESTORED_PREFIX = "restored_design_"
private fun restoredKey(id: String) = booleanPreferencesKey(RESTORED_PREFIX + id)

data class SavedVersion(val design: CanvasDesign, val undoRestore: Boolean, val currentGeneration: Long = 0L)

internal class WallpaperChangedException : IOException()

private val WALLPAPER_CHANGE = stringPreferencesKey("wallpaper_change")
private const val GENERATION_PREFIX = "design_generation_"
private fun generationKey(id: String) = longPreferencesKey(GENERATION_PREFIX + id)
private fun Preferences.generation(id: String) = this[generationKey(id)] ?: 0L
private fun MutablePreferences.advanceGeneration(id: String) {
    this[generationKey(id)] = generation(id) + 1L
}

private fun decodeWallpaperChange(raw: String?): WallpaperChange? = raw?.let {
    runCatching { LockCanvasJson.decodeFromString<WallpaperChange>(it) }.getOrNull()
}

private fun MutablePreferences.forgetSwitch() {
    remove(PREVIOUS_WALLPAPER_ID)
    remove(WALLPAPER_CHANGE)
    remove(PENDING_WALLPAPER_ID)
}

private const val PREVIOUS_PREFIX = "previous_design_"
private fun previousKey(id: String) = stringPreferencesKey(PREVIOUS_PREFIX + id)
private const val BACKUP_KEY_PREFIX = "unreadable_backup_"
private val IMAGE_URI_PATTERN = Regex("""file:[^"\\]*img_[^"\\]+""")

/**
 * Stored designs split into what this build can read and what it cannot.
 * Unreadable data is carried through every write instead of being replaced.
 */
internal data class StoredDesigns(
    val designs: List<CanvasDesign>,
    val unreadable: List<JsonElement> = emptyList(),
    val corrupt: Boolean = false,
)

internal fun decodeStoredDesigns(rawJson: String?): StoredDesigns {
    if (rawJson.isNullOrBlank()) return StoredDesigns(PresetDesigns.all())
    val entries = runCatching { LockCanvasJson.parseToJsonElement(rawJson) as JsonArray }.getOrNull()
        ?: return StoredDesigns(PresetDesigns.all(), corrupt = true)
    val designs = mutableListOf<CanvasDesign>()
    val unreadable = mutableListOf<JsonElement>()
    for (entry in entries) {
        runCatching { LockCanvasJson.decodeFromJsonElement<CanvasDesign>(entry) }
            .onSuccess { designs += it }
            .onFailure { unreadable += entry }
    }
    if (designs.isNotEmpty()) return StoredDesigns(designs, unreadable)
    // A stand-in must never reuse the id of an entry we are preserving.
    val reserved = unreadable.mapNotNull {
        runCatching { it.jsonObject["id"]?.jsonPrimitive?.content }.getOrNull()
    }.toSet()
    val fallback = PresetDesigns.all().filterNot { it.id in reserved }
        .ifEmpty { listOf(PresetDesigns.defaultDesign().copy(id = "preset_fallback")) }
    return StoredDesigns(fallback, unreadable)
}

internal fun encodeStoredDesigns(designs: List<CanvasDesign>, unreadable: List<JsonElement>): String =
    LockCanvasJson.encodeToString(
        JsonArray(designs.map { LockCanvasJson.encodeToJsonElement(it) } + unreadable),
    )

internal fun imageUrisIn(raw: String): Set<String> =
    IMAGE_URI_PATTERN.findAll(raw).mapTo(mutableSetOf()) { it.value }

private fun isReadableDesign(raw: String): Boolean =
    runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(raw) }.isSuccess

private fun MutablePreferences.backUp(raw: String) {
    this[stringPreferencesKey("$BACKUP_KEY_PREFIX${UUID.randomUUID()}")] = raw
}

private fun MutablePreferences.writeDesigns(designs: List<CanvasDesign>) {
    val previous = this[DESIGNS_JSON_KEY]
    val stored = decodeStoredDesigns(previous)
    if (stored.corrupt && previous != null) backUp(previous)
    this[DESIGNS_JSON_KEY] = encodeStoredDesigns(designs, stored.unreadable)
}

private fun MutablePreferences.writeDraft(raw: String?) {
    this[DRAFT_JSON_KEY]?.let { if (!isReadableDesign(it)) backUp(it) }
    if (raw == null) remove(DRAFT_JSON_KEY) else this[DRAFT_JSON_KEY] = raw
}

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
    return saved + PresetDesigns.all().filterNot { it.id in seen || it.id in ShowcasePresets.ids }
}

/**
 * Showcase templates arrive right after the first design so that people who
 * already use the app notice them; nothing they made is moved or changed.
 */
internal fun addShowcasePresets(saved: List<CanvasDesign>): List<CanvasDesign> {
    val savedIds = saved.mapTo(mutableSetOf()) { it.id }
    val missing = ShowcasePresets.all().filterNot { it.id in savedIds }
    if (missing.isEmpty() || saved.isEmpty()) return saved + missing
    return saved.take(1) + missing + saved.drop(1)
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
    private val showcaseKey = booleanPreferencesKey("preset_showcase_020_migrated")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[catalogKey] != true || currentData[weatherKey] != true ||
            currentData[clockKey] != true || currentData[showcaseKey] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            val addPresets = this[catalogKey] != true
            val updateWeather = this[weatherKey] != true
            val updateClock = this[clockKey] != true
            val addShowcase = this[showcaseKey] != true
            this[DESIGNS_JSON_KEY]?.let { json ->
                val saved = runCatching { LockCanvasJson.decodeFromString<List<CanvasDesign>>(json) }
                    .getOrNull()
                if (saved != null) {
                    val catalog = if (addPresets) addNewPresets(saved) else saved
                    val weather = if (updateWeather) catalog.map(::updateLegacyWeatherFallback) else catalog
                    val clock = if (updateClock) weather.map(::updateLegacyClockLayout) else weather
                    val migrated = if (addShowcase) addShowcasePresets(clock) else clock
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
            this[showcaseKey] = true
        }

    override suspend fun cleanUp() = Unit
}

/** Only the untouched template gains the new times of day. Its look and ID stay, so it also
 * applies while it is the wallpaper. Copies and anything edited keep their own rules. */
internal object RefreshInkPhrases : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[DESIGNS_JSON_KEY]?.contains(PresetDesigns.ID_PAPER_INK) == true &&
            decodeStoredDesigns(currentData[DESIGNS_JSON_KEY]).designs.contains(PresetDesigns.paperInkTwoPhrases())

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!shouldMigrate(currentData)) return currentData
        val old = PresetDesigns.paperInkTwoPhrases()
        val prefs = currentData.toMutablePreferences()
        prefs.writeDesigns(decodeStoredDesigns(currentData[DESIGNS_JSON_KEY]).designs.map {
            if (it == old) PresetDesigns.paperInk() else it
        })
        return prefs
    }

    override suspend fun cleanUp() = Unit
}

/** Split legacy in-place edits from their templates without changing the displayed artwork. */
internal object ProtectTemplates : DataMigration<Preferences> {
    private val done = booleanPreferencesKey("protected_templates_v1")

    override suspend fun shouldMigrate(currentData: Preferences) = currentData[done] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!shouldMigrate(currentData)) return currentData
        val prefs = currentData.toMutablePreferences()
        val stored = decodeStoredDesigns(prefs[DESIGNS_JSON_KEY])
        if (stored.corrupt) return currentData
        val originals = PresetDesigns.all().associateBy { it.id }
        val result = mutableListOf<CanvasDesign>()
        val draft = prefs[DRAFT_JSON_KEY]?.let { raw ->
            runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(raw) }.getOrNull()
        }
        val active = prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id
        for (design in stored.designs) {
            val original = if (design == PresetDesigns.originalAurora()) design else originals[design.id]
            if (original == null) {
                result += design
            } else if (design.copy(updatedAtEpochMs = original.updatedAtEpochMs) != original) {
                val id = "design_${UUID.randomUUID()}"
                val name = if (design.name == original.name) "${design.name}（編集済み）" else design.name
                result += design.copy(id = id, name = name)
                if (active == design.id) prefs[ACTIVE_DESIGN_ID_KEY] = id
                if (prefs[PENDING_WALLPAPER_ID] == design.id) prefs[PENDING_WALLPAPER_ID] = id
                if (draft?.id == design.id) prefs.writeDraft(LockCanvasJson.encodeToString(draft.copy(id = id)))
            }
        }
        // Never reuse an ID belonging to an entry this version cannot decode.
        val reserved = stored.unreadable.mapNotNull {
            runCatching { it.jsonObject["id"]?.jsonPrimitive?.content }.getOrNull()
        }.toSet()
        result += originals.values.filterNot { it.id in reserved }
        if (prefs[DESIGNS_JSON_KEY] != null && result != stored.designs) prefs.writeDesigns(result)
        prefs[done] = true
        return prefs
    }

    override suspend fun cleanUp() = Unit
}

/** Replace only the shipped template. Keep an explicitly selected or pending
 * version intact, so updating the app does not silently restyle that wallpaper. */
internal object RefreshAurora : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[DESIGNS_JSON_KEY]?.contains(PresetDesigns.ID_MINIMAL_CLOCK) == true &&
            decodeStoredDesigns(currentData[DESIGNS_JSON_KEY]).designs.contains(PresetDesigns.originalAurora())

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!shouldMigrate(currentData)) return currentData
        val old = PresetDesigns.originalAurora()
        val prefs = currentData.toMutablePreferences()
        val stored = decodeStoredDesigns(currentData[DESIGNS_JSON_KEY])
        val designs = stored.designs.map { if (it == old) PresetDesigns.defaultDesign() else it }.toMutableList()
        val references = listOf(ACTIVE_DESIGN_ID_KEY, PENDING_WALLPAPER_ID, PREVIOUS_WALLPAPER_ID)
            .filter { prefs[it] == old.id }
        if (references.isNotEmpty()) {
            val copy = old.copy(id = "design_${UUID.randomUUID()}", name = "${old.name}（以前の配置）")
            designs.add(0, copy)
            references.forEach { prefs[it] = copy.id }
        }
        prefs.writeDesigns(designs)
        return prefs
    }

    override suspend fun cleanUp() = Unit
}

class DesignRepository internal constructor(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.lockCanvasDataStore)

    private val safePreferencesFlow: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    // Every write (the editor's draft, wallpaper status) emits new preferences.
    // Decode the designs only when their stored JSON actually changed, and do it
    // off the main thread: the wallpaper engine collects on Main.
    val designsFlow: Flow<List<CanvasDesign>> = safePreferencesFlow
        .map { prefs -> prefs[DESIGNS_JSON_KEY] }
        .distinctUntilChanged()
        .map { raw -> decodeDesigns(raw) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    val activeDesignIdFlow: Flow<String> = safePreferencesFlow
        .map { prefs -> prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id }
        .distinctUntilChanged()

    val activeDesignFlow: Flow<CanvasDesign> = safePreferencesFlow
        .map { prefs -> prefs[DESIGNS_JSON_KEY] to prefs[ACTIVE_DESIGN_ID_KEY] }
        .distinctUntilChanged()
        .map { (raw, activeId) ->
            val designs = decodeDesigns(raw)
            designs.firstOrNull { it.id == activeId } ?: designs.first()
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    val pendingWallpaperIdFlow = safePreferencesFlow
        .map { it[PENDING_WALLPAPER_ID] }
        .distinctUntilChanged()

    val restorableIds = safePreferencesFlow
        .map { prefs -> prefs.asMap().keys.map { it.name }.filter { it.startsWith(PREVIOUS_PREFIX) }
            .mapTo(mutableSetOf()) { it.removePrefix(PREVIOUS_PREFIX) } }
        .distinctUntilChanged()

    val previousWallpaperId = safePreferencesFlow
        .map { it[PREVIOUS_WALLPAPER_ID] }
        .distinctUntilChanged()

    val wallpaperChange = safePreferencesFlow
        .map { it[WALLPAPER_CHANGE] }
        .distinctUntilChanged()
        .map(::decodeWallpaperChange)
        .flowOn(Dispatchers.Default)

    suspend fun previousVersion(id: String): SavedVersion? {
        val prefs = safePreferencesFlow.first()
        return prefs.savedVersion(id)
    }

    private fun Preferences.savedVersion(id: String): SavedVersion? {
        val raw = this[previousKey(id)] ?: return null
        val design = runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(raw) }
            .getOrNull()?.takeIf { it.id == id } ?: return null
        return SavedVersion(design, this[restoredKey(id)] == true, generation(id))
    }

    val restoredIds = safePreferencesFlow.map { prefs ->
        prefs.asMap().filter { (key, value) -> key.name.startsWith(RESTORED_PREFIX) && value == true }
            .keys.mapTo(mutableSetOf()) { it.name.removePrefix(RESTORED_PREFIX) }
    }.distinctUntilChanged()

    // Executed within the same DataStore transaction as the catalog and draft write.
    private fun MutablePreferences.rememberWallpaperSwitch(
        before: CanvasDesign,
        generationBefore: Long,
        id: String,
        targets: WallpaperTargets,
    ) {
        if (!targets.known) throw WallpaperChangedException()
        val existing = decodeWallpaperChange(this[WALLPAPER_CHANGE])
        val retry = existing?.takeIf {
            before.id == id && generationBefore == generation(id) &&
                it.selectedId == id && it.selectedGeneration == generation(id) &&
                (it.targetsAfter ?: it.targetsBefore) == targets
        }
        val token = UUID.randomUUID().toString()
        if (retry != null) {
            // The new trip to Android may have a new outcome. Never reuse its callback token.
            this[WALLPAPER_CHANGE] = LockCanvasJson.encodeToString(retry.copy(token = token, targetsAfter = null))
        } else {
            val change = WallpaperChange(
                token = token,
                beforeId = before.id,
                beforeGeneration = generationBefore,
                before = before.takeIf { targets.inUse && (before.id != id || generationBefore != generation(id)) },
                targetsBefore = targets,
                selectedId = id,
                selectedGeneration = generation(id),
            )
            this[WALLPAPER_CHANGE] = LockCanvasJson.encodeToString(change)
            if (change.before != null) this[PREVIOUS_WALLPAPER_ID] = before.id
            else remove(PREVIOUS_WALLPAPER_ID)
        }
        this[ACTIVE_DESIGN_ID_KEY] = id
        this[PENDING_WALLPAPER_ID] = id
    }

    suspend fun undoWallpaperSwitch(expected: WallpaperChange, targets: WallpaperTargets): CanvasDesign? {
        if (!expected.canUndo(targets)) return null
        val before = expected.before ?: return null
        var restored: CanvasDesign? = null
        dataStore.edit { prefs ->
            if (prefs[ACTIVE_DESIGN_ID_KEY] != expected.selectedId ||
                prefs.generation(expected.selectedId) != expected.selectedGeneration ||
                decodeWallpaperChange(prefs[WALLPAPER_CHANGE]) != expected) return@edit
            val catalog = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val index = catalog.indexOfFirst { it.id == before.id }
            if (index < 0 || catalog.none { it.id == expected.selectedId }) return@edit
            val result = when {
                expected.selectedId == before.id -> {
                    // Keep the replaced revision in editor history, including its photos.
                    prefs[previousKey(before.id)] = LockCanvasJson.encodeToString(catalog[index])
                    prefs[restoredKey(before.id)] = true
                    catalog[index] = before
                    prefs.advanceGeneration(before.id)
                    prefs.writeDesigns(catalog)
                    before
                }
                catalog[index] == before && prefs.generation(before.id) == expected.beforeGeneration -> before
                else -> {
                    // The old gallery item has since been edited. Never overwrite that work.
                    val copy = before.copy(id = "design_${UUID.randomUUID()}", name = "${before.name}（復元）")
                    catalog.add(0, copy)
                    prefs.advanceGeneration(copy.id)
                    prefs.writeDesigns(catalog)
                    copy
                }
            }
            restored = result
            prefs[ACTIVE_DESIGN_ID_KEY] = result.id
            prefs.forgetSwitch()
        }
        return restored
    }

    internal suspend fun undoWallpaperSwitch(expectedCurrentId: String, previousId: String): CanvasDesign? {
        if (expectedCurrentId == previousId) return null
        val expected = wallpaperChange.first() ?: return null
        if (expected.selectedId != expectedCurrentId || expected.beforeId != previousId) return null
        return undoWallpaperSwitch(expected, expected.targetsAfter ?: expected.targetsBefore)
    }

    /** Swapping makes a mistaken restore reversible too. */
    suspend fun restorePrevious(
        id: String,
        expected: SavedVersion? = null,
        targets: WallpaperTargets = WallpaperTargets(),
        expectedActiveId: String? = null,
    ): CanvasDesign? {
        if (id in PresetDesigns.ids) return null
        var restored: CanvasDesign? = null
        dataStore.edit { prefs ->
            val version = prefs.savedVersion(id) ?: return@edit
            if (expected != null && version != expected) return@edit
            val previous = version.design
            val designs = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val index = designs.indexOfFirst { it.id == id }
            if (index < 0) return@edit
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id
            if (expectedActiveId != null && expectedActiveId != activeId) return@edit
            val before = designs[index]
            val generation = prefs.generation(id)
            prefs.advanceGeneration(id)
            if (id == activeId) {
                if (targets.protectActive) {
                    val wasPending = prefs[PENDING_WALLPAPER_ID] == id
                    prefs.rememberWallpaperSwitch(before, generation, id, targets)
                    if (!wasPending || targets.lock) prefs.remove(PENDING_WALLPAPER_ID)
                } else {
                    prefs.forgetSwitch()
                }
            }
            prefs[previousKey(id)] = LockCanvasJson.encodeToString(before)
            prefs[restoredKey(id)] = !version.undoRestore
            designs[index] = previous
            prefs.writeDesigns(designs)
            restored = designs[index]
        }
        return restored
    }

    /** Activity result codes are not evidence that the requested slot was changed. */
    suspend fun observeWallpaper(targets: WallpaperTargets, expected: WallpaperChange?) {
        if (!targets.known) return
        dataStore.edit { prefs ->
            val pending = prefs[PENDING_WALLPAPER_ID] ?: return@edit
            if (pending != prefs[ACTIVE_DESIGN_ID_KEY]) return@edit
            val change = decodeWallpaperChange(prefs[WALLPAPER_CHANGE])
            if (change != expected) return@edit
            if (change != null) {
                if (change.selectedId != pending || prefs.generation(pending) != change.selectedGeneration) return@edit
                // An unrelated later OS change must not make a stale undo valid again.
                if (change.targetsAfter == null) {
                    prefs[WALLPAPER_CHANGE] = LockCanvasJson.encodeToString(change.copy(targetsAfter = targets))
                }
            }
            if (targets.lock) prefs.remove(PENDING_WALLPAPER_ID)
        }
    }

    internal suspend fun confirmWallpaper() = observeWallpaper(WallpaperTargets(lock = true), wallpaperChange.first())

    suspend fun readDraft(): CanvasDesign? = safePreferencesFlow.first()[DRAFT_JSON_KEY]?.let {
        runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(it) }.getOrNull()
    }

    suspend fun saveDraft(design: CanvasDesign?) {
        dataStore.edit { prefs ->
            prefs.writeDraft(design?.let { LockCanvasJson.encodeToString(it) })
        }
    }

    /** A failed read must never make assets of existing designs look unreferenced. */
    suspend fun imageReferences(): Set<String> {
        val prefs = dataStore.data.first()
        val stored = decodeStoredDesigns(prefs[DESIGNS_JSON_KEY])
        val draftRaw = prefs[DRAFT_JSON_KEY]
        val draft = draftRaw?.let {
            runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(it) }.getOrNull()
        }
        val history = mutableListOf<CanvasDesign>()
        val unreadableRaw = buildList {
            prefs[WALLPAPER_CHANGE]?.let { raw ->
                val change = decodeWallpaperChange(raw)
                if (change == null) add(raw) else change.before?.let(history::add)
            }
            stored.unreadable.forEach { add(it.toString()) }
            if (stored.corrupt) prefs[DESIGNS_JSON_KEY]?.let(::add)
            if (draft == null) draftRaw?.let(::add)
            prefs.asMap().forEach { (key, value) ->
                if (key.name.startsWith(BACKUP_KEY_PREFIX)) add(value.toString())
                if (key.name.startsWith(PREVIOUS_PREFIX)) {
                    runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(value.toString()) }
                        .onSuccess { history.add(it) }
                        .onFailure { add(value.toString()) }
                }
            }
        }
        val readable = (stored.designs + history + listOfNotNull(draft)).flatMap { it.elements }
            .filterIsInstance<ImageElement>().map { it.uriString }
        return (readable + unreadableRaw.flatMap(::imageUrisIn)).toSet()
    }

    suspend fun saveDesign(
        design: CanvasDesign,
        activate: Boolean = false,
        draftId: String? = null,
        wallpaperInUse: Boolean = false,
        targets: WallpaperTargets = WallpaperTargets(lock = wallpaperInUse),
        expectedActiveId: String? = null,
        expectedOriginal: CanvasDesign? = null,
    ): CanvasDesign {
        val personal = if (design.id in PresetDesigns.ids) {
            val original = PresetDesigns.all().first { it.id == design.id }
            design.copy(
                id = "design_${UUID.randomUUID()}",
                name = if (original.name == design.name) "${design.name}（コピー）" else design.name,
            )
        } else design
        var stamped = personal
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id
            val before = current.firstOrNull { it.id == activeId } ?: current.first()
            val generationBefore = prefs.generation(before.id)
            if ((activate && expectedActiveId != null && expectedActiveId != before.id) ||
                (expectedOriginal != null && current.firstOrNull { it.id == expectedOriginal.id } != expectedOriginal)) {
                throw WallpaperChangedException()
            }
            // Recheck inside the transaction, even if the editor already offered a copy.
            val copyActive = !activate && before.id == personal.id &&
                (targets.protectActive || prefs[PENDING_WALLPAPER_ID] == personal.id) &&
                personal.copy(updatedAtEpochMs = before.updatedAtEpochMs) != before
            val target = if (copyActive) {
                personal.copy(id = "design_${UUID.randomUUID()}", name = "${personal.name}（コピー）")
            } else personal
            stamped = target.copy(updatedAtEpochMs = System.currentTimeMillis())
            val idx = current.indexOfFirst { it.id == stamped.id }
            if (idx >= 0) {
                val old = current[idx]
                if (old.copy(updatedAtEpochMs = stamped.updatedAtEpochMs) != stamped) {
                    prefs[previousKey(old.id)] = LockCanvasJson.encodeToString(old)
                    prefs.remove(restoredKey(old.id))
                    prefs.advanceGeneration(old.id)
                    current[idx] = stamped
                } else {
                    stamped = old
                }
            } else {
                prefs.advanceGeneration(stamped.id)
                val names = current.mapTo(hashSetOf()) { it.name }
                if (target.name in names) {
                    val unique = generateSequence(2) { it + 1 }.map { "${target.name} $it" }.first { it !in names }
                    stamped = stamped.copy(name = unique)
                }
                current.add(0, stamped)
            }
            prefs.writeDesigns(current)
            if (activate) {
                prefs.rememberWallpaperSwitch(before, generationBefore, stamped.id, targets)
            } else if (before.id == stamped.id && generationBefore != prefs.generation(stamped.id)) {
                prefs.forgetSwitch()
            } else if (prefs[ACTIVE_DESIGN_ID_KEY].isNullOrBlank()) {
                prefs[ACTIVE_DESIGN_ID_KEY] = PresetDesigns.defaultDesign().id
            }
            val draft = prefs[DRAFT_JSON_KEY]?.let {
                runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(it) }.getOrNull()
            }
            if (draft == design || (draftId != null && draft?.id == draftId)) prefs.remove(DRAFT_JSON_KEY)
        }
        return stamped
    }

    suspend fun deleteDesign(id: String) {
        if (id in PresetDesigns.ids) return
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val updated = current.filterNot { it.id == id }
            val nonEmpty = updated.ifEmpty { listOf(PresetDesigns.defaultDesign()) }
            prefs.writeDesigns(nonEmpty)
            prefs.remove(previousKey(id))
            prefs.remove(restoredKey(id))
            prefs.remove(generationKey(id))
            if (prefs[ACTIVE_DESIGN_ID_KEY] == id) prefs.forgetSwitch()
            if (prefs[PREVIOUS_WALLPAPER_ID] == id) {
                prefs.remove(PREVIOUS_WALLPAPER_ID)
                prefs.remove(WALLPAPER_CHANGE)
            }
            if (prefs[PENDING_WALLPAPER_ID] == id) prefs.remove(PENDING_WALLPAPER_ID)
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY]
            if (activeId == id || nonEmpty.none { it.id == activeId }) {
                prefs[ACTIVE_DESIGN_ID_KEY] = nonEmpty.first().id
            }
        }
    }

    suspend fun selectWallpaper(
        id: String,
        wallpaperInUse: Boolean = false,
        targets: WallpaperTargets = WallpaperTargets(lock = wallpaperInUse),
        expectedDesign: CanvasDesign? = null,
        expectedActiveId: String? = null,
        finishEditor: Boolean = false,
    ): Boolean {
        var found = false
        dataStore.edit { prefs ->
            val designs = decodeDesigns(prefs[DESIGNS_JSON_KEY])
            val selected = designs.firstOrNull { it.id == id } ?: return@edit
            val activeId = prefs[ACTIVE_DESIGN_ID_KEY] ?: PresetDesigns.defaultDesign().id
            val before = designs.firstOrNull { it.id == activeId } ?: designs.first()
            if (expectedDesign != null && selected != expectedDesign ||
                expectedActiveId != null && expectedActiveId != before.id) return@edit
            if (prefs[DESIGNS_JSON_KEY] == null) prefs.writeDesigns(designs)
            prefs.rememberWallpaperSwitch(before, prefs.generation(before.id), id, targets)
            if (finishEditor) {
                val draft = prefs[DRAFT_JSON_KEY]?.let { raw ->
                    runCatching { LockCanvasJson.decodeFromString<CanvasDesign>(raw) }.getOrNull()
                }
                if (draft?.id == id) prefs.remove(DRAFT_JSON_KEY)
            }
            found = true
        }
        return found
    }

    suspend fun duplicateDesign(id: String): CanvasDesign? {
        var duplicated: CanvasDesign? = null
        dataStore.edit { prefs ->
            val current = decodeDesigns(prefs[DESIGNS_JSON_KEY]).toMutableList()
            val source = current.firstOrNull { it.id == id } ?: return@edit
            val copy = source.copy(
                id = "design_${UUID.randomUUID().toString().take(8)}",
                name = "${source.name}（コピー）",
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            val sourceIdx = current.indexOfFirst { it.id == id }
            current.add(sourceIdx + 1, copy)
            prefs.writeDesigns(current)
            duplicated = copy
        }
        return duplicated
    }

    suspend fun resetToPresets() {
        val presets = PresetDesigns.all()
        dataStore.edit { prefs ->
            prefs[DESIGNS_JSON_KEY] = LockCanvasJson.encodeToString(presets)
            prefs[ACTIVE_DESIGN_ID_KEY] = presets.first().id
            prefs.forgetSwitch()
            prefs.remove(DRAFT_JSON_KEY)
            // An explicit reset is the one place preserved data is discarded.
            prefs.asMap().keys.filter { it.name.startsWith(BACKUP_KEY_PREFIX) || it.name.startsWith(PREVIOUS_PREFIX) ||
                it.name.startsWith(GENERATION_PREFIX) || it.name.startsWith(RESTORED_PREFIX) }
                .forEach { prefs.remove(it) }
        }
    }

    private fun decodeDesigns(rawJson: String?): List<CanvasDesign> =
        decodeStoredDesigns(rawJson).designs

    companion object {

        @Volatile
        private var instance: DesignRepository? = null

        fun getInstance(context: Context): DesignRepository =
            instance ?: synchronized(this) {
                instance ?: DesignRepository(context.applicationContext).also { instance = it }
            }
    }
}
