package com.fitfolio.core.model

/**
 * Single outfit piece detected during a Live Mirror Check and optionally matched to an owned garment.
 */
data class MirrorMatchedPiece(
    val slot: GarmentSlot,
    val matchedGarmentId: String? = null,
    val matchedTitle: String? = null,
    val cosineSimilarity: Float = 0f,
    val matchedCloset: Boolean = false,
) {
    init {
        require(cosineSimilarity.isFinite() && cosineSimilarity in -1f..1f) {
            "MirrorMatchedPiece cosineSimilarity must be finite and in [-1.0, 1.0], got $cosineSimilarity"
        }
    }
}

/**
 * Single highest-impact swap suggestion produced by a Live Mirror Check evaluation.
 */
data class MirrorSwapSuggestion(
    val slotToSwap: GarmentSlot,
    val suggestedGarmentId: String,
    val suggestedTitle: String,
    val scoreDelta: Double,
    val reason: String,
) {
    init {
        require(suggestedGarmentId.isNotBlank()) { "MirrorSwapSuggestion suggestedGarmentId must not be blank" }
        require(scoreDelta.isFinite()) { "MirrorSwapSuggestion scoreDelta must be finite, got $scoreDelta" }
    }
}

/**
 * Full on-device Live Mirror Outfit Check evaluation result.
 */
data class LiveMirrorCheckResult(
    val matchedPieces: List<MirrorMatchedPiece> = emptyList(),
    val overallScore: Double = 0.0,
    val summary: String = "",
    val swapSuggestion: MirrorSwapSuggestion? = null,
    val warnings: List<String> = emptyList(),
    val isFullBodyFraming: Boolean = true,
) {
    init {
        require(overallScore.isFinite() && overallScore in 0.0..100.0) {
            "LiveMirrorCheckResult overallScore must be finite and in [0.0, 100.0], got $overallScore"
        }
    }
}
