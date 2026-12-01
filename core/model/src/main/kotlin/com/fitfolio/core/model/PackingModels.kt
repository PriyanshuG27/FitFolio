package com.fitfolio.core.model

/**
 * Input specification for the Phase 3 Set-Cover Trip Packing Solver.
 */
data class TripPackRequest(
    val days: Int,
    val targetTempC: Double = 21.0,
    val precipProb: Double = 0.0,
    val laneCounts: Map<OccasionLane, Int> = mapOf(OccasionLane.REGULAR to days),
    val title: String = "Trip Pack",
) {
    init {
        require(days >= 1) { "TripPackRequest days must be >= 1, got $days" }
        require(targetTempC.isFinite()) { "targetTempC must be finite, got $targetTempC" }
        require(precipProb.isFinite() && precipProb in 0.0..100.0) {
            "precipProb must be in [0.0, 100.0], got $precipProb"
        }
        for ((lane, count) in laneCounts) {
            require(count >= 0) { "Requested count for $lane must be >= 0, got $count" }
        }
    }
}

/**
 * Solved minimal packing checklist and lane-coverage report returned by `SetCoverPackingSolver`.
 */
data class TripPackPlan(
    val garments: List<Garment>,
    val packedBySlot: Map<GarmentSlot, List<Garment>>,
    val coveredOutfitsByLane: Map<OccasionLane, List<OutfitCandidate>>,
    val uncoveredDemands: Map<OccasionLane, Int> = emptyMap(),
    val totalUniqueOutfits: Int,
    val estimatedBagSlots: Int,
) {
    val isFullyCovered: Boolean
        get() = uncoveredDemands.values.all { it <= 0 }

    fun toTripPack(
        id: String,
        request: TripPackRequest,
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): TripPack = TripPack(
        id = id,
        title = request.title.ifBlank { "${request.days}-Day Trip" },
        days = request.days,
        targetTempC = request.targetTempC,
        garmentIds = garments.map { it.id },
        createdAtEpochMs = createdAtEpochMs,
    )
}
