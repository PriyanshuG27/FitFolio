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
    val isPlanned: Boolean = false,
    val title: String = "",
    val rationale: String = "",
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

    fun tupleKey(): String = listOf(
        onePiece?.id.orEmpty(),
        top?.id.orEmpty(),
        bottom?.id.orEmpty(),
        footwear.id,
        layer?.id.orEmpty(),
        accessory?.id.orEmpty(),
    ).joinToString("|")

    fun displayTitle(): String {
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) return cleanTitle
        return if (onePiece != null) {
            onePiece.name
        } else {
            listOfNotNull(top?.name, bottom?.name).joinToString(" + ").ifBlank { footwear.name }
        }
    }

    fun piecesSummary(): String = pieces().joinToString(" · ") { it.name }

    fun displayRationale(): String {
        val clean = rationale.trim()
        if (clean.isNotEmpty()) return clean
        return if (isPlanned) {
            "Planned for ${lane.displayName} · ${scoreRounded}% match"
        } else {
            "${scoreRounded}% match · ${lane.displayName}"
        }
    }

    internal fun sanitized(): WidgetOutfitSummary = copy(
        title = sanitizeLabel(title, maxLen = 64),
        rationale = sanitizeLabel(rationale, maxLen = 120),
    )

    companion object {
        fun fromCandidate(
            candidate: OutfitCandidate,
            lane: OccasionLane,
            weather: WeatherContext,
            isPlanned: Boolean = false,
            plannedNotes: String? = null,
        ): WidgetOutfitSummary {
            val scoreRounded = candidate.score.roundToInt().coerceIn(0, 100)
            val tempCRounded = weather.tempC.roundToInt().coerceIn(-30, 55)
            val isRainy = weather.precipProb > 50.0
            val defaultTitle = if (candidate.onePiece != null) {
                candidate.onePiece!!.name
            } else {
                listOfNotNull(candidate.top?.name, candidate.bottom?.name).joinToString(" + ")
            }
            val cleanPlannedNotes = plannedNotes?.let { sanitizeLabel(it, maxLen = 120) }?.takeIf { it.isNotBlank() }
            val computedRationale = cleanPlannedNotes ?: buildRationale(
                candidate = candidate,
                lane = lane,
                tempCRounded = tempCRounded,
                isRainy = isRainy,
                scoreRounded = scoreRounded,
                isPlanned = isPlanned,
            )
            return WidgetOutfitSummary(
                top = candidate.top?.let { WidgetGarmentSummary.fromGarment(it) },
                bottom = candidate.bottom?.let { WidgetGarmentSummary.fromGarment(it) },
                footwear = WidgetGarmentSummary.fromGarment(candidate.footwear),
                layer = candidate.layer?.let { WidgetGarmentSummary.fromGarment(it) },
                onePiece = candidate.onePiece?.let { WidgetGarmentSummary.fromGarment(it) },
                accessory = candidate.accessory?.let { WidgetGarmentSummary.fromGarment(it) },
                lane = lane,
                scoreRounded = scoreRounded,
                tempCRounded = tempCRounded,
                isRainy = isRainy,
                isPlanned = isPlanned,
                title = sanitizeLabel(defaultTitle, maxLen = 64),
                rationale = sanitizeLabel(computedRationale, maxLen = 120),
            )
        }

        private fun buildRationale(
            candidate: OutfitCandidate,
            lane: OccasionLane,
            tempCRounded: Int,
            isRainy: Boolean,
            scoreRounded: Int,
            isPlanned: Boolean,
        ): String {
            if (isPlanned) {
                return "Scheduled for today (${lane.displayName}) · ${scoreRounded}% match"
            }
            val weatherCue = when {
                isRainy -> "Rain-ready"
                tempCRounded <= 14 -> "Layered for ${tempCRounded}°C"
                else -> "${tempCRounded}°C ${lane.displayName}"
            }
            val reasonCue = when {
                candidate.colorScore >= 85.0 -> "strong color harmony"
                candidate.untriedMatch.isUntried -> "fresh untried pairing"
                candidate.layer != null -> "balanced ${candidate.layer!!.name.lowercase()} layer"
                else -> "balanced silhouette"
            }
            return "$scoreRounded% match · $weatherCue · $reasonCue"
        }
    }
}

/**
 * Serialized DataStore payload stored under [PreferencesGlanceStateDefinition].
 * New fields include defaults so legacy JSON payloads without them deserialize cleanly.
 */
@Serializable
data class WidgetStatePayload(
    val picks: List<WidgetOutfitSummary> = emptyList(),
    val selectedIndex: Int = 0,
    val statusBanner: String? = null,
    val tempCRounded: Int = 21,
    val isRainy: Boolean = false,
    val lane: OccasionLane = OccasionLane.COLLEGE,
    val selectedLane: OccasionLane = lane,
    val isPlannedForToday: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
) {
    val currentIndex: Int
        get() = normalizedIndex()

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
            .map { it.sanitized() }
            .take(MAX_CACHED_PICKS)
        val safeIdx = if (validPicks.isEmpty()) 0 else parsed.selectedIndex.coerceIn(0, validPicks.lastIndex)
        return parsed.copy(
            picks = validPicks,
            selectedIndex = safeIdx,
            statusBanner = parsed.statusBanner?.let { sanitizeLabel(it, maxLen = 64) }?.takeIf { it.isNotBlank() },
            isPlannedForToday = parsed.isPlannedForToday && validPicks.any { it.isPlanned },
        )
    }

    fun write(prefs: MutablePreferences, payload: WidgetStatePayload) {
        val sanitizedPicks = payload.picks
            .filter { it.hasValidDistinctIds() }
            .map { it.sanitized() }
            .take(MAX_CACHED_PICKS)
        val bounded = payload.copy(
            picks = sanitizedPicks,
            statusBanner = payload.statusBanner?.let { sanitizeLabel(it, maxLen = 64) }?.takeIf { it.isNotBlank() },
            isPlannedForToday = payload.isPlannedForToday && sanitizedPicks.any { it.isPlanned },
        ).let { p ->
            p.copy(selectedIndex = if (p.picks.isEmpty()) 0 else p.selectedIndex.coerceIn(0, p.picks.lastIndex))
        }
        prefs[KEY_STATE_JSON] = json.encodeToString(bounded)
    }

    fun cycleNext(payload: WidgetStatePayload): WidgetStatePayload {
        if (payload.picks.isEmpty()) return payload.copy(selectedIndex = 0, statusBanner = null)
        val nextIdx = (payload.normalizedIndex() + 1) % payload.picks.size
        return payload.copy(
            selectedIndex = nextIdx,
            statusBanner = null,
        )
    }

    fun cyclePrev(payload: WidgetStatePayload): WidgetStatePayload {
        if (payload.picks.isEmpty()) return payload.copy(selectedIndex = 0, statusBanner = null)
        val prevIdx = (payload.normalizedIndex() - 1 + payload.picks.size) % payload.picks.size
        return payload.copy(
            selectedIndex = prevIdx,
            statusBanner = null,
        )
    }

    fun nextLane(current: OccasionLane): OccasionLane {
        val entries = OccasionLane.entries
        val nextIdx = (entries.indexOf(current) + 1) % entries.size
        return entries[nextIdx]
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
