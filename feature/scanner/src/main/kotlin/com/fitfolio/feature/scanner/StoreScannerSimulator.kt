package com.fitfolio.feature.scanner

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.scoring.DiversityReranker
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.components.OutfitActionHelper

/**
 * Existing wardrobe item flagged by the > 0.90 Marqo-FashionSigLIP cosine redundancy check.
 */
data class RedundantClosetMatch(
    val garment: Garment,
    val cosineSimilarity: Float,
)

/**
 * Deterministic whole-closet simulation & redundancy verdict for an ephemeral store candidate.
 */
data class StoreScanSimulationReport(
    val candidate: Garment,
    val lane: OccasionLane,
    val unlocked82PlusCount: Int,
    val totalCleanOutfitsCount: Int,
    val stats: GenerationStats,
    val topComboPreviews: List<OutfitCandidate>,
    val laundryGarmentIds: Set<String>,
    val laundryIncludedOutfitsCount: Int,
    val redundantMatches: List<RedundantClosetMatch>,
    val isStrongSkipWarning: Boolean,
    val hasCandidateEmbedding: Boolean,
    val emptyReason: String?,
    val elapsedNanos: Long,
) {
    val laundryIncludedCount: Int
        get() = laundryGarmentIds.size

    val elapsedMs: Double
        get() = elapsedNanos / 1_000_000.0
}

/**
 * Pure-Kotlin, deterministic "Should I Buy This?" simulator and cosine redundancy checker.
 * Evaluates the ephemeral [candidate] against the user's ENTIRE owned closet (including items
 * currently in laundry cooldown) with zero disk persistence.
 */
class StoreScannerSimulator(
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
) {
    fun simulate(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        closet: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): StoreScanSimulationReport {
        val startNs = System.nanoTime()
        val availableCloset = closet.filter { it.isAvailable && it.id != candidate.id }
        val effectiveContext = buildEffectiveScoringContext(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateNormalizedEmbedding,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
        )

        val lockResult = scoringEngine.solveLockedItem(
            closet = availableCloset,
            request = LockItemRequest(
                lockedGarments = listOf(candidate),
                context = effectiveContext,
                topK = Int.MAX_VALUE,
                diverse = false,
                ignoreAllCooldowns = true,
            ),
        )

        val allOutfits = lockResult.outfits
        val unlocked82PlusCount = allOutfits.count { it.score >= HIGH_SCORE_THRESHOLD }
        val totalCleanOutfitsCount = allOutfits.size
        val topComboPreviews = DiversityReranker.selectDiverseTopK(
            ranked = allOutfits,
            topK = TOP_COMBO_PREVIEW_LIMIT,
        )

        val now = scoringContext.nowEpochMs
        val laundryGarmentIds = HashSet<String>()
        var laundryOutfitsCount = 0
        for (outfit in allOutfits) {
            var usesLaundry = false
            for (piece in outfit.garments()) {
                if (piece.id != candidate.id && piece.isOnCooldown(now)) {
                    laundryGarmentIds.add(piece.id)
                    usesLaundry = true
                }
            }
            if (usesLaundry) {
                laundryOutfitsCount++
            }
        }

        val (hasCandidateEmbedding, redundantMatches) = findRedundantMatches(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateNormalizedEmbedding,
            availableCloset = availableCloset,
            closetEmbeddings = closetEmbeddings,
        )

        val emptyReason = if (allOutfits.isEmpty()) {
            OutfitActionHelper.explainDominantVeto(lockResult.stats.vetoCounts)
        } else {
            null
        }

        val elapsedNanos = System.nanoTime() - startNs
        return StoreScanSimulationReport(
            candidate = candidate,
            lane = scoringContext.lane,
            unlocked82PlusCount = unlocked82PlusCount,
            totalCleanOutfitsCount = totalCleanOutfitsCount,
            stats = lockResult.stats,
            topComboPreviews = topComboPreviews,
            laundryGarmentIds = laundryGarmentIds,
            laundryIncludedOutfitsCount = laundryOutfitsCount,
            redundantMatches = redundantMatches,
            isStrongSkipWarning = redundantMatches.size >= STRONG_SKIP_MATCH_COUNT,
            hasCandidateEmbedding = hasCandidateEmbedding,
            emptyReason = emptyReason,
            elapsedNanos = elapsedNanos,
        )
    }

    private fun findRedundantMatches(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        availableCloset: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
    ): Pair<Boolean, List<RedundantClosetMatch>> {
        if (candidateNormalizedEmbedding == null ||
            candidateNormalizedEmbedding.size != Float16Codec.EMBEDDING_DIMENSIONS ||
            candidateNormalizedEmbedding.any { !it.isFinite() }
        ) {
            return false to emptyList()
        }

        val candidateUnit = Float16Codec.l2Normalize(candidateNormalizedEmbedding)
        if (candidateUnit.all { it == 0f }) {
            return false to emptyList()
        }

        val closetById = availableCloset.associateBy { it.id }
        val matches = ArrayList<RedundantClosetMatch>()

        for (entry in closetEmbeddings) {
            val garment = closetById[entry.garmentId] ?: continue
            if (garment.slot != candidate.slot || garment.primaryColor != candidate.primaryColor) {
                continue
            }
            if (entry.vectorFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) {
                continue
            }
            val decoded = runCatching { Float16Codec.decodeEmbedding(entry.vectorFp16) }.getOrNull()
                ?: continue
            if (decoded.any { !it.isFinite() }) {
                continue
            }
            val normalized = Float16Codec.l2Normalize(decoded)
            val similarity = Float16Codec.cosineSimilarity(candidateUnit, normalized)
            if (similarity > REDUNDANCY_COSINE_THRESHOLD) {
                matches.add(
                    RedundantClosetMatch(
                        garment = garment,
                        cosineSimilarity = similarity,
                    ),
                )
            }
        }

        matches.sortWith(
            compareByDescending<RedundantClosetMatch> { it.cosineSimilarity }
                .thenBy { it.garment.name }
                .thenBy { it.garment.id },
        )
        return true to matches
    }

    private fun buildEffectiveScoringContext(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): ScoringContext {
        val validCandidateVector = candidateNormalizedEmbedding?.takeIf {
            it.size == Float16Codec.EMBEDDING_DIMENSIONS && it.all { value -> value.isFinite() }
        }
        val needsCandidateEmbedding = validCandidateVector != null &&
            candidate.id !in scoringContext.embeddingsByGarmentId
        val hasMissingClosetEmbedding = closetEmbeddings.any {
            it.garmentId !in scoringContext.embeddingsByGarmentId
        }
        if (!needsCandidateEmbedding && !hasMissingClosetEmbedding) {
            return scoringContext
        }

        val mergedEmbeddings = LinkedHashMap<String, GarmentEmbedding>(
            scoringContext.embeddingsByGarmentId.size + closetEmbeddings.size + 1,
        )
        mergedEmbeddings.putAll(scoringContext.embeddingsByGarmentId)

        if (needsCandidateEmbedding && validCandidateVector != null) {
            mergedEmbeddings[candidate.id] = GarmentEmbedding(
                garmentId = candidate.id,
                vectorFp16 = Float16Codec.encodeEmbedding(validCandidateVector),
            )
        }

        for (entry in closetEmbeddings) {
            if (entry.garmentId in scoringContext.embeddingsByGarmentId) continue
            if (entry.garmentId == candidate.id && needsCandidateEmbedding) continue
            val existing = mergedEmbeddings[entry.garmentId]
            if (existing == null ||
                (existing.vectorFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE &&
                    entry.vectorFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE)
            ) {
                mergedEmbeddings[entry.garmentId] = entry
            }
        }

        return scoringContext.copy(embeddingsByGarmentId = mergedEmbeddings)
    }

    companion object {
        const val HIGH_SCORE_THRESHOLD = 82.0
        const val TOP_COMBO_PREVIEW_LIMIT = 8
        const val REDUNDANCY_COSINE_THRESHOLD = 0.90f
        const val STRONG_SKIP_MATCH_COUNT = 2
    }
}
