package com.fitfolio.core.ml.agent

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import java.util.Locale

internal data class ClosetContextSnapshot(
    val allGarments: List<Garment>,
    val nonDraftGarments: List<Garment>,
    val weather: WeatherContext,
    val weeklyForecasts: List<DailyWeatherForecast>,
    val colorProfiles: List<UserColorProfile>,
    val pairEdges: List<PairEdge>,
    val totalLoggedWears: Int,
    val tasteModel: UserTasteModelState?,
    val embeddingsById: Map<String, GarmentEmbedding>,
    val activeTasteRules: List<TasteRule>,
    val nowEpochMs: Long,
) {
    fun buildScoringContext(
        lane: OccasionLane,
        weatherOverride: WeatherContext? = null,
    ): ScoringContext = ScoringContext.fromProfiles(
        lane = lane,
        weather = weatherOverride ?: weather,
        nowEpochMs = nowEpochMs,
        profiles = colorProfiles,
        pairEdges = pairEdges,
        totalLoggedWears = totalLoggedWears.coerceAtLeast(0),
        embeddingsByGarmentId = embeddingsById,
        banditState = tasteModel,
    )

    fun excludedGarmentIdsFor(lane: OccasionLane): Set<String> {
        if (activeTasteRules.isEmpty()) return emptySet()
        val excluded = LinkedHashSet<String>()
        for (rule in activeTasteRules) {
            if (!rule.isActive || !rule.isExclusion) continue
            if (rule.scopeLane != null && rule.scopeLane != lane) continue
            val directId = rule.targetGarmentId
            if (directId != null) {
                excluded.add(directId)
                continue
            }
            val keywords = extractRuleExclusionKeywords(rule)
            if (keywords.isEmpty()) continue
            for (garment in nonDraftGarments) {
                if (rule.targetSlot != null && garment.slot != rule.targetSlot) continue
                if (matchesAnyKeyword(garment, keywords)) {
                    excluded.add(garment.id)
                }
            }
        }
        return excluded
    }

    fun preferredGarmentIdsFor(lane: OccasionLane): Set<String> {
        if (activeTasteRules.isEmpty()) return emptySet()
        val preferred = LinkedHashSet<String>()
        for (rule in activeTasteRules) {
            if (!rule.isActive || rule.isExclusion || rule.weight <= 0.0) continue
            if (rule.scopeLane != null && rule.scopeLane != lane) continue
            rule.targetGarmentId?.let { preferred.add(it) }
        }
        return preferred
    }
}

internal object ClosetSnapshotLoader {

    suspend fun load(
        repository: WardrobeRepository,
        nowEpochMs: Long,
    ): ClosetContextSnapshot {
        val allGarments = repository.getAllGarments(nowEpochMs)
        val nonDraft = allGarments.filter { !it.isDraft }
        val weather = repository.getWeather() ?: WeatherContext()
        val weekly = repository.getWeeklyForecastCache()
        val profiles = repository.getColorProfiles()
        val pairEdges = repository.getAllPairEdges()
        val totalWears = repository.getTotalWoreCount()
        val tasteModel = repository.getUserTasteModel()
        val embeddings = repository.getAllEmbeddings().associateBy { it.garmentId }
        val tasteRules = repository.getActiveTasteRules()

        return ClosetContextSnapshot(
            allGarments = allGarments,
            nonDraftGarments = nonDraft,
            weather = weather,
            weeklyForecasts = weekly,
            colorProfiles = profiles,
            pairEdges = pairEdges,
            totalLoggedWears = totalWears,
            tasteModel = tasteModel,
            embeddingsById = embeddings,
            activeTasteRules = tasteRules,
            nowEpochMs = nowEpochMs,
        )
    }
}

internal object AgentDomainParsers {

    val ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

    fun parseLane(raw: String?, fallback: OccasionLane = OccasionLane.REGULAR): OccasionLane {
        val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return fallback
        return runCatching { OccasionLane.fromWireName(clean) }.getOrDefault(fallback)
    }

    fun parseSlot(raw: String?): GarmentSlot? {
        val clean = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotBlank() && it != "ALL" }
            ?: return null
        return runCatching { GarmentSlot.valueOf(clean) }.getOrNull()
    }

    fun parseColor(raw: String?, fallback: ColorBucket = ColorBucket.NAVY): ColorBucket {
        val clean = raw?.trim()?.uppercase(Locale.ROOT)?.replace(' ', '_')
            ?.takeIf { it.isNotBlank() } ?: return fallback
        return runCatching { ColorBucket.valueOf(clean) }.getOrDefault(fallback)
    }

    fun computeNearDuplicates(
        candidateId: String,
        candidateSlot: GarmentSlot,
        candidateNormalizedEmbedding: FloatArray?,
        closet: List<Garment>,
        embeddingsById: Map<String, GarmentEmbedding>,
        threshold: Float = NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD,
    ): List<NearDuplicateMatch> {
        if (candidateNormalizedEmbedding == null ||
            candidateNormalizedEmbedding.size != Float16Codec.EMBEDDING_DIMENSIONS
        ) {
            return emptyList()
        }
        val matches = ArrayList<NearDuplicateMatch>()
        for (garment in closet) {
            if (garment.isDraft || garment.id == candidateId) continue
            if (garment.slot != candidateSlot) continue
            val emb = embeddingsById[garment.id] ?: continue
            if (emb.vectorFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) continue
            val decoded = Float16Codec.decodeEmbedding(emb.vectorFp16)
            val sim = Float16Codec.cosineSimilarity(candidateNormalizedEmbedding, decoded)
            if (sim > threshold) {
                matches.add(
                    NearDuplicateMatch(
                        garment = garment,
                        cosineSimilarity = sim,
                        totalWears = garment.totalWears,
                    ),
                )
            }
        }
        matches.sortByDescending { it.cosineSimilarity }
        return matches
    }
}

private val EXCLUSION_TOKEN_REGEX = Regex("""[a-z0-9]+""")

private val RULE_NOISE_WORDS = setOf(
    "no", "not", "avoid", "never", "exclude", "skip", "drop", "rule", "work", "day", "days",
    "only", "for", "on", "in", "with", "the", "a", "an", "and", "or",
)

private fun extractRuleExclusionKeywords(rule: TasteRule): Set<String> {
    val combined = "${rule.ruleKey} ${rule.description}".lowercase(Locale.ROOT)
    return EXCLUSION_TOKEN_REGEX.findAll(combined)
        .map { it.value }
        .filter { it.length >= 3 && it !in RULE_NOISE_WORDS }
        .map { singularizeSimple(it) }
        .toSet()
}

internal fun matchesAnyKeyword(garment: Garment, keywords: Set<String>): Boolean {
    if (keywords.isEmpty()) return false
    val haystack = buildString {
        append(garment.name.lowercase(Locale.ROOT)).append(' ')
        append(garment.subCategory.lowercase(Locale.ROOT)).append(' ')
        append(garment.fabric.name.lowercase(Locale.ROOT)).append(' ')
        append(garment.primaryColor.name.lowercase(Locale.ROOT))
    }
    return keywords.any { kw -> haystack.contains(kw) }
}

internal fun singularizeSimple(token: String): String = when {
    token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
    token.length > 4 && token.endsWith("es") && !token.endsWith("shoes") -> token.dropLast(2)
    token.length > 3 && token.endsWith("s") && !token.endsWith("ss") -> token.dropLast(1)
    else -> token
}
