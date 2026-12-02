package com.fitfolio.core.model

/**
 * Runtime availability status for optional zero-cost on-device Edge-AI (ML Kit GenAI / AICore).
 */
enum class EdgeAiCapability {
    AVAILABLE,
    DOWNLOADABLE,
    UNAVAILABLE,
    DISABLED_BY_USER,
    ;

    val isUsable: Boolean
        get() = this == AVAILABLE
}

/**
 * Request to parse a natural-language occasion or trip description into structured deterministic parameters.
 */
data class WildcardContextRequest(
    val prompt: String,
    val fallbackLane: OccasionLane = OccasionLane.REGULAR,
    val defaultTempC: Double = 21.0,
    val defaultPrecipProb: Double = 0.0,
    val defaultDays: Int = 1,
)

/**
 * Structured context parameters produced by an on-device wildcard occasion parser.
 */
data class WildcardContextResult(
    val lane: OccasionLane,
    val targetTempC: Double? = null,
    val precipProb: Double? = null,
    val formalityMin: Int? = null,
    val formalityMax: Int? = null,
    val maxWarmth: WarmthTier? = null,
    val preferredFabrics: Set<FabricClass> = emptySet(),
    val requestedDays: Int? = null,
    val laneCounts: Map<OccasionLane, Int> = emptyMap(),
    val summary: String = "",
    val usedEdgeAi: Boolean = false,
)

/**
 * Concise on-tap styling tip generated for a specific outfit candidate.
 */
data class StylingTipResult(
    val tip: String,
    val usedEdgeAi: Boolean = false,
)

/**
 * Request for low-confidence garment auto-tag disambiguation (calibrated confidence `< 0.65` or
 * narrow top-1/top-2 margin `< 0.18`; legacy uncalibrated threshold `0.08` preserved when
 * [isCalibratedConfidence] is `false`).
 */
data class GarmentTagFallbackRequest(
    val primaryColor: ColorBucket,
    val detectedSlot: GarmentSlot? = null,
    val candidateSubCategory: String? = null,
    val confidence: Float = 0f,
    val hintText: String? = null,
    val confidenceMargin: Float? = null,
    val isCalibratedConfidence: Boolean = false,
    val imageCutoutPath: String? = null,
)

/**
 * Low-confidence garment tagging fallback suggestion (e.g. when `subcategoryConfidence < 0.08`).
 */
data class GarmentTagFallbackSuggestion(
    val subCategory: String? = null,
    val slot: GarmentSlot? = null,
    val fabric: FabricClass? = null,
    val fit: GarmentFit? = null,
    val formality: Int? = null,
    val warmth: WarmthTier? = null,
    val pattern: GarmentPattern? = null,
    val occasions: Set<OccasionLane> = emptySet(),
    val rationale: String = "",
    val usedEdgeAi: Boolean = false,
)

typealias EdgeAiTagSuggestion = GarmentTagFallbackSuggestion

/**
 * Optional pure-Kotlin port for zero-cost on-device Edge-LLM enhancements (never required for daily ranking).
 */
interface EdgeAiAdvisor {
    suspend fun checkCapability(): EdgeAiCapability

    suspend fun prepareModel(): EdgeAiCapability = checkCapability()

    suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult

    suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult?

    suspend fun suggestLowConfidenceTags(request: GarmentTagFallbackRequest): GarmentTagFallbackSuggestion? = null
}
