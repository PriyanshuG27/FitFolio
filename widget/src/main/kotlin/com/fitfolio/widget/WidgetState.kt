package com.fitfolio.widget

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.WeatherContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * Lightweight, privacy-safe summary of a garment rendered inside the Glance widget.
 * Never persists absolute filesystem paths or facial traits.
 */
@Serializable
data class WidgetGarmentSummary(
    val id: String,
    val name: String,
    val slot: GarmentSlot,
    val colorName: String,
    val cutoutFileName: String = "",
) {
    companion object {
        fun fromGarment(garment: Garment): WidgetGarmentSummary = WidgetGarmentSummary(
            id = sanitizeToken(garment.id, maxLen = 128),
            name = sanitizeLabel(garment.name, maxLen = 48),
            slot = garment.slot,
            colorName = garment.primaryColor.name,
            cutoutFileName = sanitizeCutoutFileName(garment.imageCutoutPath),
        )
    }
}

/**
 * Lightweight, privacy-safe summary of a scored outfit pick cached in widget DataStore.
 */
@Serializable
data class WidgetOutfitSummary(
    val top: WidgetGarmentSummary? = null,
    val bottom: WidgetGarmentSummary? = null,
    val footwear: WidgetGarmentSummary,
    val layer: WidgetGarmentSummary? = null,
    val onePiece: WidgetGarmentSummary? = null,
    val accessory: WidgetGarmentSummary? = null,
    val lane: OccasionLane,
    val scoreRounded: Int,
    val tempCRounded: Int,
    val isRainy: Boolean,
) {
    fun distinctGarmentIds(): List<String> =
        listOfNotNull(top?.id, bottom?.id, onePiece?.id, footwear.id, layer?.id, accessory?.id)

    fun hasValidDistinctIds(): Boolean {
        val hasTwoPiece = onePiece == null && top != null && bottom != null
        val hasOnePiece = onePiece != null && top == null && bottom == null
        if (!hasTwoPiece && !hasOnePiece) return false
        val ids = distinctGarmentIds()
        if (ids.any { !isValidWidgetGarmentId(it) }) return false
        return ids.distinct().size == ids.size
    }

    fun pieces(): List<WidgetGarmentSummary> = if (onePiece != null) {
        listOfNotNull(onePiece, layer, footwear, accessory)
    } else {
        listOfNotNull(top, layer, bottom, footwear, accessory)
    }

    companion object {
        fun fromCandidate(
            candidate: OutfitCandidate,
            lane: OccasionLane,
            weather: WeatherContext,
        ): WidgetOutfitSummary = WidgetOutfitSummary(
            top = candidate.top?.let { WidgetGarmentSummary.fromGarment(it) },
            bottom = candidate.bottom?.let { WidgetGarmentSummary.fromGarment(it) },
            footwear = WidgetGarmentSummary.fromGarment(candidate.footwear),
            layer = candidate.layer?.let { WidgetGarmentSummary.fromGarment(it) },
            onePiece = candidate.onePiece?.let { WidgetGarmentSummary.fromGarment(it) },
            accessory = candidate.accessory?.let { WidgetGarmentSummary.fromGarment(it) },
            lane = lane,
            scoreRounded = candidate.score.roundToInt().coerceIn(0, 100),
            tempCRounded = weather.tempC.roundToInt().coerceIn(-30, 55),
            isRainy = weather.precipProb > 50.0,
        )
    }
}

/**
 * Serialized DataStore payload stored under [PreferencesGlanceStateDefinition].
 */
@Serializable
data class WidgetStatePayload(
    val picks: List<WidgetOutfitSummary> = emptyList(),
    val selectedIndex: Int = 0,
    val statusBanner: String? = null,
    val tempCRounded: Int = 21,
    val isRainy: Boolean = false,
    val lane: OccasionLane = OccasionLane.COLLEGE,
    val updatedAtEpochMs: Long = 0L,
) {
    fun activeOutfit(): WidgetOutfitSummary? {
        if (picks.isEmpty()) return null
        val safeIdx = selectedIndex.coerceIn(0, picks.lastIndex)
        return picks[safeIdx]
    }

    fun normalizedIndex(): Int =
        if (picks.isEmpty()) 0 else selectedIndex.coerceIn(0, picks.lastIndex)
}

internal object WidgetStateCodec {
    val KEY_STATE_JSON: Preferences.Key<String> = stringPreferencesKey("fitfolio_widget_state_v1")
    const val MAX_CACHED_PICKS = 8
    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9._:-]{1,128}$")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun read(prefs: Preferences): WidgetStatePayload {
        val raw = prefs[KEY_STATE_JSON] ?: return WidgetStatePayload()
        if (raw.length > 64_000) return WidgetStatePayload()
        val parsed = runCatching { json.decodeFromString<WidgetStatePayload>(raw) }.getOrNull()
            ?: return WidgetStatePayload()
        val validPicks = parsed.picks
            .filter { it.hasValidDistinctIds() }
            .take(MAX_CACHED_PICKS)
        val safeIdx = if (validPicks.isEmpty()) 0 else parsed.selectedIndex.coerceIn(0, validPicks.lastIndex)
        return parsed.copy(
            picks = validPicks,
            selectedIndex = safeIdx,
            statusBanner = parsed.statusBanner?.let { sanitizeLabel(it, maxLen = 64) }?.takeIf { it.isNotBlank() },
        )
    }

    fun write(prefs: MutablePreferences, payload: WidgetStatePayload) {
        val bounded = payload.copy(
            picks = payload.picks.filter { it.hasValidDistinctIds() }.take(MAX_CACHED_PICKS),
            statusBanner = payload.statusBanner?.let { sanitizeLabel(it, maxLen = 64) }?.takeIf { it.isNotBlank() },
        ).let { p ->
            p.copy(selectedIndex = if (p.picks.isEmpty()) 0 else p.selectedIndex.coerceIn(0, p.picks.lastIndex))
        }
        prefs[KEY_STATE_JSON] = json.encodeToString(bounded)
    }

    fun cycleNext(payload: WidgetStatePayload): WidgetStatePayload {
        if (payload.picks.isEmpty()) return payload.copy(selectedIndex = 0)
        val nextIdx = (payload.normalizedIndex() + 1) % payload.picks.size
        return payload.copy(
            selectedIndex = nextIdx,
            statusBanner = null,
        )
    }

    fun isValidId(id: String?): Boolean =
        id != null && SAFE_ID_REGEX.matches(id)
}

internal fun isValidWidgetGarmentId(id: String?): Boolean =
    WidgetStateCodec.isValidId(id)

internal fun sanitizeCutoutFileName(rawPath: String): String {
    if (rawPath.isBlank()) return ""
    return runCatching {
        CutoutPathValidator.validateRelativeCutoutName(rawPath, allowEmpty = true)
    }.getOrDefault("")
}

internal fun sanitizeToken(raw: String, maxLen: Int): String =
    raw.filterNot { it.isISOControl() || it == '/' || it == '\\' }.trim().take(maxLen)

internal fun sanitizeLabel(raw: String, maxLen: Int): String =
    raw.filterNot { it.isISOControl() }.trim().take(maxLen)
