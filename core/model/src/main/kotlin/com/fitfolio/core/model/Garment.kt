package com.fitfolio.core.model

/**
 * Normalized per-garment anchor nudge, scale, and rotation override on the 2D mannequin stage.
 */
data class MannequinAnchorOffset(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val rotationDegrees: Float = 0f,
) {
    init {
        require(offsetX.isFinite() && offsetX in MIN_OFFSET..MAX_OFFSET) {
            "MannequinAnchorOffset offsetX must be finite and in [$MIN_OFFSET, $MAX_OFFSET], got $offsetX"
        }
        require(offsetY.isFinite() && offsetY in MIN_OFFSET..MAX_OFFSET) {
            "MannequinAnchorOffset offsetY must be finite and in [$MIN_OFFSET, $MAX_OFFSET], got $offsetY"
        }
        require(scale.isFinite() && scale in MIN_SCALE..MAX_SCALE) {
            "MannequinAnchorOffset scale must be finite and in [$MIN_SCALE, $MAX_SCALE], got $scale"
        }
        require(rotationDegrees.isFinite() && rotationDegrees in MIN_ROTATION..MAX_ROTATION) {
            "MannequinAnchorOffset rotationDegrees must be finite and in [$MIN_ROTATION, $MAX_ROTATION], got $rotationDegrees"
        }
    }

    companion object {
        const val MIN_OFFSET: Float = -0.5f
        const val MAX_OFFSET: Float = 0.5f
        const val MIN_SCALE: Float = 0.75f
        const val MAX_SCALE: Float = 1.35f
        const val MIN_ROTATION: Float = -45f
        const val MAX_ROTATION: Float = 45f

        val IDENTITY: MannequinAnchorOffset = MannequinAnchorOffset()

        /**
         * Clamps [offsetX], [offsetY], [scale], and [rotationDegrees] into valid finite bounds,
         * falling back to identity defaults for non-finite values.
         */
        fun coerce(
            offsetX: Float = 0f,
            offsetY: Float = 0f,
            scale: Float = 1f,
            rotationDegrees: Float = 0f,
        ): MannequinAnchorOffset = MannequinAnchorOffset(
            offsetX = sanitizeFloat(offsetX, MIN_OFFSET, MAX_OFFSET, default = 0f),
            offsetY = sanitizeFloat(offsetY, MIN_OFFSET, MAX_OFFSET, default = 0f),
            scale = sanitizeFloat(scale, MIN_SCALE, MAX_SCALE, default = 1f),
            rotationDegrees = sanitizeFloat(rotationDegrees, MIN_ROTATION, MAX_ROTATION, default = 0f),
        )

        private fun sanitizeFloat(value: Float, min: Float, max: Float, default: Float): Float {
            if (!value.isFinite()) return default
            val clamped = value.coerceIn(min, max)
            return if (clamped == 0f) 0f else clamped
        }
    }
}

/**
 * Pure-Kotlin domain representation of a wardrobe garment item.
 */
data class Garment(
    val id: String,
    val name: String,
    val slot: GarmentSlot,
    val subCategory: String,
    val primaryColor: ColorBucket,
    val lightnessTier: LightnessTier,
    val formality: Int,
    val fit: GarmentFit,
    val pattern: GarmentPattern,
    val fabric: FabricClass,
    val warmth: WarmthTier,
    val occasions: Set<OccasionLane>,
    val secondaryColor: ColorBucket? = null,
    val isVersatileBridge: Boolean = false,
    val rainSensitive: Boolean = false,
    val imageCutoutPath: String = "",
    val stockCount: Int = 1,
    val wearsSinceWash: Int = 0,
    val wearLimit: Int = 1,
    val cooldownUntilEpochMs: Long = 0L,
    val isAvailable: Boolean = true,
    val inLaundry: Boolean = false,
    val totalWears: Int = 0,
    val createdAtEpochMs: Long = 0L,
    val mannequinOffset: MannequinAnchorOffset = MannequinAnchorOffset(),
    val isDraft: Boolean = false,
) {
    /** Derived neutrality flag; always reflects current [primaryColor] across `.copy(...)`. */
    val isNeutral: Boolean = primaryColor.isNeutral

    /** Derived denim flag; always reflects current [fabric] and [primaryColor] across `.copy(...)`. */
    val isDenim: Boolean = fabric == FabricClass.DENIM || primaryColor.isDenim

    /** Alias matching UI/domain naming. */
    val category: GarmentSlot
        get() = slot

    /** Alias matching Phase 0 JSON schema naming. */
    val subcategory: String
        get() = subCategory

    /** Alias matching Room/Phase 0 naming. */
    val lanes: Set<OccasionLane>
        get() = occasions

    /** Precomputed bitmask of [occasions] for zero-allocation hot-path checks. */
    val lanesBitmask: Int = OccasionLane.toBitmask(occasions)

    /** Total wears permitted across multi-pack duplicates before laundry cooldown triggers. */
    val totalCleanWearsCapacity: Int
        get() = if (wearLimit <= 0) Int.MAX_VALUE else stockCount * wearLimit

    init {
        require(id.isNotBlank()) { "Garment id must not be blank" }
        require(formality in 1..5) { "Garment formality must be in 1..5, got $formality" }
        require(stockCount >= 1) { "Garment stockCount must be >= 1, got $stockCount" }
        require(wearsSinceWash >= 0) { "Garment wearsSinceWash must be >= 0, got $wearsSinceWash" }
        require(wearLimit >= 0) { "Garment wearLimit must be >= 0, got $wearLimit" }
        require(totalWears >= 0) { "Garment totalWears must be >= 0, got $totalWears" }
    }

    /**
     * Returns true if this garment is unavailable due to laundry cooldown, explicit [inLaundry],
     * or [isAvailable] == false at [nowEpochMs].
     */
    fun isOnCooldown(nowEpochMs: Long = 0L): Boolean =
        !isAvailable || inLaundry || cooldownUntilEpochMs > nowEpochMs

    /**
     * Returns true when this garment can be worn in [lane].
     */
    fun supportsLane(lane: OccasionLane): Boolean =
        (lanesBitmask and lane.bit) != 0
}

/**
 * Separate 768-dim float16 vision embedding payload so [Garment] keeps clean value semantics
 * and stays lightweight on the combinatorial scoring hot path.
 */
data class GarmentEmbedding(
    val garmentId: String,
    val vectorFp16: ByteArray,
) {
    init {
        require(garmentId.isNotBlank()) { "garmentId must not be blank" }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GarmentEmbedding) return false
        return garmentId == other.garmentId && vectorFp16.contentEquals(other.vectorFp16)
    }

    override fun hashCode(): Int {
        var result = garmentId.hashCode()
        result = 31 * result + vectorFp16.contentHashCode()
        return result
    }
}
