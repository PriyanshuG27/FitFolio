package com.fitfolio.core.model

/**
 * Single parsed fiber percentage entry from a garment care label or hang-tag
 * (e.g., `CareTagFiber(material = "Linen", percentage = 60)`).
 */
data class CareTagFiber(
    val material: String,
    val percentage: Int,
) {
    init {
        require(material.isNotBlank()) { "CareTagFiber material must not be blank" }
        require(percentage in 0..100) { "CareTagFiber percentage must be in 0..100, got $percentage" }
    }
}

/**
 * Structured garment metadata extracted on-device from an inner care label or store hang-tag.
 */
data class CareTagInfo(
    val rawText: String = "",
    val fibers: List<CareTagFiber> = emptyList(),
    val inferredFabric: FabricClass? = null,
    val inferredRainSensitive: Boolean? = null,
    val brandName: String? = null,
    val retailPriceAmount: Double? = null,
    val retailCurrencyCode: String? = null,
    val careWarnings: List<String> = emptyList(),
) {
    init {
        if (retailPriceAmount != null) {
            require(retailPriceAmount.isFinite() && retailPriceAmount >= 0.0) {
                "CareTagInfo retailPriceAmount must be finite and >= 0.0, got $retailPriceAmount"
            }
        }
    }
}
