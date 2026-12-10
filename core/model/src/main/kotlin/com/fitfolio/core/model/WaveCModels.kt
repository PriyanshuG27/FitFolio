package com.fitfolio.core.model

private val WAVE_C_ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

/**
 * Persistent user styling rule or constraint stored in `taste_rules` (Room v6).
 * Encodes explicit preferences or exclusion rules (e.g., avoiding sneakers on work days)
 * applied transparently during outfit repair and daily ranking.
 */
data class TasteRule(
    val id: String,
    val ruleKey: String,
    val description: String,
    val scopeLane: OccasionLane? = null,
    val targetSlot: GarmentSlot? = null,
    val targetGarmentId: String? = null,
    val isExclusion: Boolean = false,
    val weight: Double = 1.0,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = createdAtEpochMs,
) {
    init {
        require(id.isNotBlank()) { "TasteRule id must not be blank" }
        require(ruleKey.isNotBlank()) { "TasteRule ruleKey must not be blank" }
        require(description.isNotBlank()) { "TasteRule description must not be blank" }
        if (targetGarmentId != null) {
            require(targetGarmentId.isNotBlank()) {
                "TasteRule targetGarmentId must not be blank when provided"
            }
        }
        require(weight.isFinite() && weight in MIN_WEIGHT..MAX_WEIGHT) {
            "TasteRule weight must be finite and in [$MIN_WEIGHT, $MAX_WEIGHT], got $weight"
        }
        require(createdAtEpochMs >= 0L) {
            "TasteRule createdAtEpochMs must be >= 0, got $createdAtEpochMs"
        }
        require(updatedAtEpochMs >= 0L) {
            "TasteRule updatedAtEpochMs must be >= 0, got $updatedAtEpochMs"
        }
    }

    companion object {
        const val MIN_WEIGHT: Double = -2.0
        const val MAX_WEIGHT: Double = 2.0
    }
}

/**
 * Category of proactive or on-demand wardrobe briefing persisted in `agent_briefings`.
 */
enum class AgentBriefingType {
    LAUNDRY_UNBLOCK,
    WEATHER_SHIFT_ALERT,
    OUTFIT_REPAIR,
    DORMANT_GEM_CHALLENGE,
    CAPSULE_AUDIT,
    STORE_AUDIT,
    BATCH_IMPORT,
}

/**
 * Lifecycle state of an [AgentBriefing] ensuring human-in-the-loop confirmation before
 * mutating wardrobe, laundry, or calendar state.
 */
enum class AgentBriefingStatus {
    PENDING,
    APPLIED,
    DISMISSED,
    EXPIRED,
}

/**
 * Single diff row describing a proposed slot swap, clean-state toggle, or plan update.
 */
data class AgentDiffMutation(
    val actionLabel: String,
    val slot: GarmentSlot? = null,
    val previousGarmentId: String? = null,
    val previousLabel: String? = null,
    val nextGarmentId: String? = null,
    val nextLabel: String? = null,
    val scoreDelta: Double = 0.0,
    val reason: String = "",
) {
    init {
        require(actionLabel.isNotBlank()) { "AgentDiffMutation actionLabel must not be blank" }
        if (previousGarmentId != null) {
            require(previousGarmentId.isNotBlank()) {
                "AgentDiffMutation previousGarmentId must not be blank when provided"
            }
        }
        if (nextGarmentId != null) {
            require(nextGarmentId.isNotBlank()) {
                "AgentDiffMutation nextGarmentId must not be blank when provided"
            }
        }
        require(scoreDelta.isFinite()) {
            "AgentDiffMutation scoreDelta must be finite, got $scoreDelta"
        }
    }
}

/**
 * Verified closet action proposal produced by counterfactual analysis or bounded tool calls.
 * Requires explicit user confirmation before any wardrobe write occurs.
 */
data class ClosetToolProposal(
    val proposalId: String,
    val toolName: String,
    val summary: String,
    val actionButtonLabel: String,
    val mutations: List<AgentDiffMutation> = emptyList(),
    val affectedGarmentIds: List<String> = emptyList(),
    val candidateOutfit: OutfitCandidate? = null,
    val scoreAfter: Double? = null,
    val verifiedVetoFree: Boolean = true,
    val requiresConfirmation: Boolean = true,
) {
    init {
        require(proposalId.isNotBlank()) { "ClosetToolProposal proposalId must not be blank" }
        require(toolName.isNotBlank()) { "ClosetToolProposal toolName must not be blank" }
        require(summary.isNotBlank()) { "ClosetToolProposal summary must not be blank" }
        require(actionButtonLabel.isNotBlank()) {
            "ClosetToolProposal actionButtonLabel must not be blank"
        }
        for (garmentId in affectedGarmentIds) {
            require(garmentId.isNotBlank()) {
                "ClosetToolProposal affectedGarmentIds must not contain blank ids"
            }
        }
        if (scoreAfter != null) {
            require(scoreAfter.isFinite() && scoreAfter in 0.0..100.0) {
                "ClosetToolProposal scoreAfter must be finite and in [0.0, 100.0], got $scoreAfter"
            }
        }
    }
}

/**
 * Episodic briefing stored in `agent_briefings` (Room v6) summarizing verified wardrobe
 * findings and hairline diff mutations awaiting user action.
 */
data class AgentBriefing(
    val id: String,
    val type: AgentBriefingType,
    val status: AgentBriefingStatus = AgentBriefingStatus.PENDING,
    val title: String,
    val summary: String,
    val actionLabel: String? = null,
    val targetDateIso: String? = null,
    val targetGarmentIds: List<String> = emptyList(),
    val diffMutations: List<AgentDiffMutation> = emptyList(),
    val scoreImpact: Double? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val expiresAtEpochMs: Long? = null,
) {
    init {
        require(id.isNotBlank()) { "AgentBriefing id must not be blank" }
        require(title.isNotBlank()) { "AgentBriefing title must not be blank" }
        require(summary.isNotBlank()) { "AgentBriefing summary must not be blank" }
        if (actionLabel != null) {
            require(actionLabel.isNotBlank()) {
                "AgentBriefing actionLabel must not be blank when provided"
            }
        }
        if (targetDateIso != null) {
            require(WAVE_C_ISO_DATE_REGEX.matches(targetDateIso)) {
                "AgentBriefing targetDateIso must be YYYY-MM-DD, got '$targetDateIso'"
            }
        }
        for (garmentId in targetGarmentIds) {
            require(garmentId.isNotBlank()) {
                "AgentBriefing targetGarmentIds must not contain blank ids"
            }
        }
        if (scoreImpact != null) {
            require(scoreImpact.isFinite()) {
                "AgentBriefing scoreImpact must be finite, got $scoreImpact"
            }
        }
        require(createdAtEpochMs >= 0L) {
            "AgentBriefing createdAtEpochMs must be >= 0, got $createdAtEpochMs"
        }
        require(updatedAtEpochMs >= 0L) {
            "AgentBriefing updatedAtEpochMs must be >= 0, got $updatedAtEpochMs"
        }
        if (expiresAtEpochMs != null) {
            require(expiresAtEpochMs >= 0L) {
                "AgentBriefing expiresAtEpochMs must be >= 0, got $expiresAtEpochMs"
            }
        }
    }
}

/**
 * Counterfactual 1-item or 2-item laundry candidate detailing the exact high-scoring outfits
 * unlocked and unworn tops freed if those garments are marked clean.
 */
data class UnblockLaundryCandidate(
    val garmentsToClean: List<Garment>,
    val unlockedHighScoreOutfitsDelta: Int,
    val unlockedTotalOutfitsDelta: Int,
    val totalHighScoreOutfitsAfter: Int,
    val freedDormantTopCount: Int,
    val freedDormantGarmentIds: List<String> = emptyList(),
    val summary: String,
) {
    init {
        require(garmentsToClean.size in 1..2) {
            "UnblockLaundryCandidate garmentsToClean must contain 1 or 2 garments, got ${garmentsToClean.size}"
        }
        val distinctIds = garmentsToClean.mapTo(HashSet(garmentsToClean.size)) { it.id }
        require(distinctIds.size == garmentsToClean.size) {
            "UnblockLaundryCandidate garmentsToClean must not contain duplicate garments"
        }
        require(unlockedHighScoreOutfitsDelta >= 0) {
            "unlockedHighScoreOutfitsDelta must be >= 0, got $unlockedHighScoreOutfitsDelta"
        }
        require(unlockedTotalOutfitsDelta >= 0) {
            "unlockedTotalOutfitsDelta must be >= 0, got $unlockedTotalOutfitsDelta"
        }
        require(totalHighScoreOutfitsAfter >= 0) {
            "totalHighScoreOutfitsAfter must be >= 0, got $totalHighScoreOutfitsAfter"
        }
        require(freedDormantTopCount >= 0) {
            "freedDormantTopCount must be >= 0, got $freedDormantTopCount"
        }
        for (garmentId in freedDormantGarmentIds) {
            require(garmentId.isNotBlank()) {
                "freedDormantGarmentIds must not contain blank ids"
            }
        }
        require(summary.isNotBlank()) { "UnblockLaundryCandidate summary must not be blank" }
    }
}

/**
 * Counterfactual "Unblock My Closet" laundry report across a target [OccasionLane].
 */
data class UnblockLaundryReport(
    val lane: OccasionLane,
    val scoreThreshold: Double = DEFAULT_SCORE_THRESHOLD,
    val baselineHighScoreOutfitsCount: Int,
    val baselineTotalOutfitsCount: Int,
    val laundryGarmentCount: Int,
    val topCandidates: List<UnblockLaundryCandidate> = emptyList(),
    val singlePointDependency: SinglePointDependencyWarning? = null,
    val elapsedNanos: Long = 0L,
) {
    val bestCandidate: UnblockLaundryCandidate?
        get() = topCandidates.firstOrNull()

    init {
        require(scoreThreshold.isFinite() && scoreThreshold in 0.0..100.0) {
            "scoreThreshold must be finite and in [0.0, 100.0], got $scoreThreshold"
        }
        require(baselineHighScoreOutfitsCount >= 0) {
            "baselineHighScoreOutfitsCount must be >= 0, got $baselineHighScoreOutfitsCount"
        }
        require(baselineTotalOutfitsCount >= 0) {
            "baselineTotalOutfitsCount must be >= 0, got $baselineTotalOutfitsCount"
        }
        require(laundryGarmentCount >= 0) {
            "laundryGarmentCount must be >= 0, got $laundryGarmentCount"
        }
        require(elapsedNanos >= 0L) {
            "elapsedNanos must be >= 0, got $elapsedNanos"
        }
    }

    companion object {
        const val DEFAULT_SCORE_THRESHOLD: Double = 85.0
    }
}

/**
 * Deduplicated cross-photo garment cluster merging repeated sightings across gallery imports
 * or shared screenshots via FashionSigLIP cosine similarity.
 */
data class CrossPhotoCluster(
    val clusterId: String,
    val representativeUri: String,
    val memberUris: List<String>,
    val inferredSlot: GarmentSlot? = null,
    val primaryColor: ColorBucket? = null,
    val subCategory: String? = null,
    val averageCosineSimilarity: Float = 1.0f,
    val matchedOwnedGarmentId: String? = null,
    val matchedOwnedCosine: Float? = null,
    val careTagInfo: CareTagInfo? = null,
) {
    val occurrenceCount: Int
        get() = memberUris.size

    init {
        require(clusterId.isNotBlank()) { "CrossPhotoCluster clusterId must not be blank" }
        require(representativeUri.isNotBlank()) {
            "CrossPhotoCluster representativeUri must not be blank"
        }
        require(memberUris.isNotEmpty()) {
            "CrossPhotoCluster memberUris must not be empty"
        }
        for (uri in memberUris) {
            require(uri.isNotBlank()) {
                "CrossPhotoCluster memberUris must not contain blank entries"
            }
        }
        require(averageCosineSimilarity.isFinite() && averageCosineSimilarity in -1f..1f) {
            "CrossPhotoCluster averageCosineSimilarity must be finite and in [-1.0, 1.0], got $averageCosineSimilarity"
        }
        if (matchedOwnedGarmentId != null) {
            require(matchedOwnedGarmentId.isNotBlank()) {
                "CrossPhotoCluster matchedOwnedGarmentId must not be blank when provided"
            }
        }
        if (matchedOwnedCosine != null) {
            require(matchedOwnedCosine.isFinite() && matchedOwnedCosine in -1f..1f) {
                "CrossPhotoCluster matchedOwnedCosine must be finite and in [-1.0, 1.0], got $matchedOwnedCosine"
            }
        }
    }
}

/**
 * Blunt purchase recommendation tier rendered on the Fitting-Room Verdict sheet.
 */
enum class FittingRoomVerdictTier(val headline: String) {
    BUY("BUY"),
    SLEEP_ON_IT("SLEEP ON IT"),
    SKIP("SKIP"),
}

/**
 * Owned garment closely resembling a store candidate (`cosineSimilarity > 0.85`).
 */
data class NearDuplicateMatch(
    val garment: Garment,
    val cosineSimilarity: Float,
    val totalWears: Int = garment.totalWears,
) {
    val isStrongDuplicate: Boolean
        get() = cosineSimilarity > DEFAULT_NEAR_DUPLICATE_THRESHOLD

    init {
        require(cosineSimilarity.isFinite() && cosineSimilarity in -1f..1f) {
            "NearDuplicateMatch cosineSimilarity must be finite and in [-1.0, 1.0], got $cosineSimilarity"
        }
        require(totalWears >= 0) {
            "NearDuplicateMatch totalWears must be >= 0, got $totalWears"
        }
    }

    companion object {
        const val DEFAULT_NEAR_DUPLICATE_THRESHOLD: Float = 0.85f
    }
}

/**
 * Warning emitted when more than 60% of unlocked outfits depend on a single owned garment
 * in another slot (e.g., 1 pair of pants or 1 pair of shoes).
 */
data class SinglePointDependencyWarning(
    val bottleneckGarment: Garment,
    val dependentOutfitCount: Int,
    val totalUnlockedOutfitsCount: Int,
    val dependencySharePct: Double,
    val message: String,
) {
    val isOverThreshold: Boolean
        get() = dependencySharePct > DEFAULT_THRESHOLD_PCT

    init {
        require(dependentOutfitCount >= 0) {
            "dependentOutfitCount must be >= 0, got $dependentOutfitCount"
        }
        require(totalUnlockedOutfitsCount >= 0) {
            "totalUnlockedOutfitsCount must be >= 0, got $totalUnlockedOutfitsCount"
        }
        require(dependentOutfitCount <= totalUnlockedOutfitsCount) {
            "dependentOutfitCount ($dependentOutfitCount) must be <= totalUnlockedOutfitsCount ($totalUnlockedOutfitsCount)"
        }
        require(dependencySharePct.isFinite() && dependencySharePct in 0.0..100.0) {
            "dependencySharePct must be finite and in [0.0, 100.0], got $dependencySharePct"
        }
        require(message.isNotBlank()) {
            "SinglePointDependencyWarning message must not be blank"
        }
    }

    companion object {
        const val DEFAULT_THRESHOLD_PCT: Double = 60.0
    }
}

/**
 * Fitting-room purchase evaluation combining unlocked outfit proofs, near-duplicate matches,
 * single-point closet dependency detection, cost-per-wear projection, and care risk warnings.
 */
data class FittingRoomVerdict(
    val candidate: Garment,
    val tier: FittingRoomVerdictTier,
    val headline: String = tier.headline,
    val rationale: String,
    val unlockedHighScoreOutfitsCount: Int,
    val totalCleanOutfitsCount: Int,
    val versatilityPct: Int,
    val nearDuplicates: List<NearDuplicateMatch> = emptyList(),
    val singlePointDependency: SinglePointDependencyWarning? = null,
    val projectedCostPerWear: Double? = null,
    val projectedWearsPerYear: Int? = null,
    val careRiskWarnings: List<String> = emptyList(),
    val proofOutfits: List<OutfitCandidate> = emptyList(),
) {
    init {
        require(headline.isNotBlank()) { "FittingRoomVerdict headline must not be blank" }
        require(rationale.isNotBlank()) { "FittingRoomVerdict rationale must not be blank" }
        require(unlockedHighScoreOutfitsCount >= 0) {
            "unlockedHighScoreOutfitsCount must be >= 0, got $unlockedHighScoreOutfitsCount"
        }
        require(totalCleanOutfitsCount >= 0) {
            "totalCleanOutfitsCount must be >= 0, got $totalCleanOutfitsCount"
        }
        require(versatilityPct in 0..100) {
            "versatilityPct must be in 0..100, got $versatilityPct"
        }
        if (projectedCostPerWear != null) {
            require(projectedCostPerWear.isFinite() && projectedCostPerWear >= 0.0) {
                "projectedCostPerWear must be finite and >= 0.0, got $projectedCostPerWear"
            }
        }
        if (projectedWearsPerYear != null) {
            require(projectedWearsPerYear >= 0) {
                "projectedWearsPerYear must be >= 0, got $projectedWearsPerYear"
            }
        }
    }
}

/**
 * Trip packing single-point failure and rain-resilience audit report for a [TripPackPlan].
 */
data class CapsuleAuditReport(
    val tripDays: Int,
    val maxPrecipProbPct: Double,
    val rainyDaysCount: Int,
    val packedFootwearCount: Int,
    val singleFootwearReliance: Garment? = null,
    val rainSensitiveFootwear: List<Garment> = emptyList(),
    val hasSinglePointRainFailure: Boolean,
    val hasSinglePointFootwearReliance: Boolean,
    val singlePointDependency: SinglePointDependencyWarning? = null,
    val warnings: List<String> = emptyList(),
    val suggestedBackupGarments: List<Garment> = emptyList(),
) {
    init {
        require(tripDays >= 1) { "CapsuleAuditReport tripDays must be >= 1, got $tripDays" }
        require(maxPrecipProbPct.isFinite() && maxPrecipProbPct in 0.0..100.0) {
            "CapsuleAuditReport maxPrecipProbPct must be finite and in [0.0, 100.0], got $maxPrecipProbPct"
        }
        require(rainyDaysCount >= 0) {
            "CapsuleAuditReport rainyDaysCount must be >= 0, got $rainyDaysCount"
        }
        require(packedFootwearCount >= 0) {
            "CapsuleAuditReport packedFootwearCount must be >= 0, got $packedFootwearCount"
        }
    }
}

/**
 * Single day entry in a [DormantGemChallenge], pairing an unworn clean garment (`totalWears == 0`)
 * with its highest-scoring veto-free outfit completion.
 */
data class DormantGemChallengeDay(
    val dayNumber: Int,
    val dormantGarment: Garment,
    val outfit: OutfitCandidate,
    val ageDays: Long = 0L,
    val targetDateIso: String? = null,
    val plannedOutfit: PlannedOutfit? = null,
) {
    init {
        require(dayNumber in 1..MAX_CHALLENGE_DAYS) {
            "DormantGemChallengeDay dayNumber must be in 1..$MAX_CHALLENGE_DAYS, got $dayNumber"
        }
        require(ageDays >= 0L) {
            "DormantGemChallengeDay ageDays must be >= 0, got $ageDays"
        }
        if (targetDateIso != null) {
            require(WAVE_C_ISO_DATE_REGEX.matches(targetDateIso)) {
                "DormantGemChallengeDay targetDateIso must be YYYY-MM-DD, got '$targetDateIso'"
            }
        }
    }

    companion object {
        const val MAX_CHALLENGE_DAYS: Int = 3
    }
}

/**
 * Up to 3-day challenge pairing dormant (`totalWears == 0`, prioritizing `>= 30` days old)
 * clean garments with ready-to-wear outfits.
 */
data class DormantGemChallenge(
    val lane: OccasionLane,
    val days: List<DormantGemChallengeDay> = emptyList(),
    val prioritized30DayCount: Int = 0,
    val totalDormantCleanCount: Int = 0,
    val summary: String = "",
) {
    val dormantGarments: List<Garment>
        get() = days.map { it.dormantGarment }

    val challengeOutfits: List<OutfitCandidate>
        get() = days.map { it.outfit }

    init {
        require(days.size <= DormantGemChallengeDay.MAX_CHALLENGE_DAYS) {
            "DormantGemChallenge supports at most ${DormantGemChallengeDay.MAX_CHALLENGE_DAYS} days, got ${days.size}"
        }
        require(prioritized30DayCount >= 0) {
            "prioritized30DayCount must be >= 0, got $prioritized30DayCount"
        }
        require(totalDormantCleanCount >= 0) {
            "totalDormantCleanCount must be >= 0, got $totalDormantCleanCount"
        }
    }
}

/**
 * Evaluation result returned by the Weather-Shift Sentinel only when fresh forecast weather
 * triggers a Stage 1 veto on a scheduled [PlannedOutfit], optionally preloading a dry/safe swap.
 */
data class WeatherShiftRiskReport(
    val plannedDateIso: String,
    val lane: OccasionLane,
    val vetoReason: VetoReason,
    val originalGarments: List<Garment>,
    val originalScore: Double? = null,
    val repairedOutfit: OutfitCandidate? = null,
    val proposal: ClosetToolProposal? = null,
    val summary: String,
) {
    init {
        require(WAVE_C_ISO_DATE_REGEX.matches(plannedDateIso)) {
            "WeatherShiftRiskReport plannedDateIso must be YYYY-MM-DD, got '$plannedDateIso'"
        }
        require(originalGarments.isNotEmpty()) {
            "WeatherShiftRiskReport originalGarments must not be empty"
        }
        if (originalScore != null) {
            require(originalScore.isFinite() && originalScore in 0.0..100.0) {
                "WeatherShiftRiskReport originalScore must be finite and in [0.0, 100.0], got $originalScore"
            }
        }
        require(summary.isNotBlank()) {
            "WeatherShiftRiskReport summary must not be blank"
        }
    }
}
