package com.fitfolio.core.model

private val ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

private fun validateOutfitTupleIds(
    ownerName: String,
    topId: String?,
    bottomId: String?,
    onePieceId: String?,
    footwearId: String,
    layerId: String?,
    accessoryIds: List<String>,
) {
    require(footwearId.isNotBlank()) { "$ownerName footwearId must not be blank" }
    val hasStandard = onePieceId == null && !topId.isNullOrBlank() && !bottomId.isNullOrBlank()
    val hasOnePiece = !onePieceId.isNullOrBlank() && topId == null && bottomId == null
    require(hasStandard || hasOnePiece) {
        "$ownerName must specify either (topId, bottomId) or (onePieceId) exclusively"
    }
    if (layerId != null) {
        require(layerId.isNotBlank()) { "$ownerName layerId must not be blank when provided" }
    }
    for (accId in accessoryIds) {
        require(accId.isNotBlank()) { "$ownerName accessoryIds must not contain blank ids" }
    }
}

/**
 * Scheduled outfit plan for a specific calendar date (`planned_outfits` table).
 * Supports either `(topId, bottomId)` or `(onePieceId)` exclusively alongside `footwearId`,
 * optional `layerId`, and optional `accessoryIds`.
 */
data class PlannedOutfit(
    val dateIso: String,
    val lane: OccasionLane,
    val topId: String? = null,
    val bottomId: String? = null,
    val onePieceId: String? = null,
    val footwearId: String,
    val layerId: String? = null,
    val accessoryIds: List<String> = emptyList(),
    val notes: String? = null,
    val createdAtEpochMs: Long = 0L,
) {
    val isOnePiece: Boolean
        get() = onePieceId != null

    init {
        require(ISO_DATE_REGEX.matches(dateIso)) {
            "PlannedOutfit dateIso must be YYYY-MM-DD, got '$dateIso'"
        }
        require(createdAtEpochMs >= 0L) {
            "PlannedOutfit createdAtEpochMs must be >= 0, got $createdAtEpochMs"
        }
        validateOutfitTupleIds(
            ownerName = "PlannedOutfit",
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
        )
    }

    fun garmentIds(): List<String> =
        listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds
}

/**
 * User-saved favorite outfit look (`favorite_outfits` table).
 * Supports either `(topId, bottomId)` or `(onePieceId)` exclusively alongside `footwearId`,
 * optional `layerId`, and optional `accessoryIds`.
 */
data class FavoriteOutfit(
    val id: String,
    val title: String,
    val lane: OccasionLane,
    val topId: String? = null,
    val bottomId: String? = null,
    val onePieceId: String? = null,
    val footwearId: String,
    val layerId: String? = null,
    val accessoryIds: List<String> = emptyList(),
    val createdAtEpochMs: Long = 0L,
) {
    val isOnePiece: Boolean
        get() = onePieceId != null

    init {
        require(id.isNotBlank()) { "FavoriteOutfit id must not be blank" }
        require(title.isNotBlank()) { "FavoriteOutfit title must not be blank" }
        require(createdAtEpochMs >= 0L) {
            "FavoriteOutfit createdAtEpochMs must be >= 0, got $createdAtEpochMs"
        }
        validateOutfitTupleIds(
            ownerName = "FavoriteOutfit",
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
        )
    }

    fun garmentIds(): List<String> =
        listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds
}

/**
 * Persisted Store Scanner candidate saved to the user's local wishlist (`store_wishlist` table).
 * Isolated from owned `garments` until explicitly promoted via "Bought This".
 */
data class StoreWishlistItem(
    val id: String,
    val slot: GarmentSlot,
    val subCategory: String,
    val primaryColor: ColorBucket,
    val lightnessTier: LightnessTier,
    val formality: Int,
    val warmth: WarmthTier,
    val fit: GarmentFit,
    val fabric: FabricClass,
    val occasions: Set<OccasionLane>,
    val cutoutPath: String = "",
    val embeddingFp16: ByteArray = ByteArray(0),
    val priceNote: String? = null,
    val brandNote: String? = null,
    val addedEpochMs: Long = 0L,
    val lastVersatilityPct: Int = 0,
    val lastNewOutfitsCount: Int = 0,
) {
    init {
        require(id.isNotBlank()) { "StoreWishlistItem id must not be blank" }
        require(subCategory.isNotBlank()) { "StoreWishlistItem subCategory must not be blank" }
        require(formality in 1..5) { "StoreWishlistItem formality must be in 1..5, got $formality" }
        require(addedEpochMs >= 0L) { "StoreWishlistItem addedEpochMs must be >= 0, got $addedEpochMs" }
        require(lastVersatilityPct in 0..100) {
            "StoreWishlistItem lastVersatilityPct must be in 0..100, got $lastVersatilityPct"
        }
        require(lastNewOutfitsCount >= 0) {
            "StoreWishlistItem lastNewOutfitsCount must be >= 0, got $lastNewOutfitsCount"
        }
    }

    /**
     * Converts this wishlist candidate into an ephemeral [Garment] for whole-closet re-scoring
     * and side-by-side comparison without writing to `garments`.
     */
    fun toCandidateGarment(): Garment {
        val preset = CategoryDefaults.findBySubCategory(subCategory)
        return Garment(
            id = id,
            name = listOfNotNull(brandNote?.takeIf { it.isNotBlank() }, subCategory).joinToString(" "),
            slot = slot,
            subCategory = subCategory,
            primaryColor = primaryColor,
            lightnessTier = lightnessTier,
            formality = formality,
            fit = fit,
            pattern = GarmentPattern.SOLID,
            fabric = fabric,
            warmth = warmth,
            occasions = occasions,
            isVersatileBridge = preset?.isVersatileBridge ?: false,
            rainSensitive = preset?.rainSensitive ?: false,
            imageCutoutPath = cutoutPath,
            wearLimit = preset?.wearLimit ?: 1,
            createdAtEpochMs = addedEpochMs,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StoreWishlistItem) return false
        return id == other.id &&
            slot == other.slot &&
            subCategory == other.subCategory &&
            primaryColor == other.primaryColor &&
            lightnessTier == other.lightnessTier &&
            formality == other.formality &&
            warmth == other.warmth &&
            fit == other.fit &&
            fabric == other.fabric &&
            occasions == other.occasions &&
            cutoutPath == other.cutoutPath &&
            embeddingFp16.contentEquals(other.embeddingFp16) &&
            priceNote == other.priceNote &&
            brandNote == other.brandNote &&
            addedEpochMs == other.addedEpochMs &&
            lastVersatilityPct == other.lastVersatilityPct &&
            lastNewOutfitsCount == other.lastNewOutfitsCount
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + slot.hashCode()
        result = 31 * result + subCategory.hashCode()
        result = 31 * result + primaryColor.hashCode()
        result = 31 * result + lightnessTier.hashCode()
        result = 31 * result + formality
        result = 31 * result + warmth.hashCode()
        result = 31 * result + fit.hashCode()
        result = 31 * result + fabric.hashCode()
        result = 31 * result + occasions.hashCode()
        result = 31 * result + cutoutPath.hashCode()
        result = 31 * result + embeddingFp16.contentHashCode()
        result = 31 * result + (priceNote?.hashCode() ?: 0)
        result = 31 * result + (brandNote?.hashCode() ?: 0)
        result = 31 * result + addedEpochMs.hashCode()
        result = 31 * result + lastVersatilityPct
        result = 31 * result + lastNewOutfitsCount
        return result
    }
}

/**
 * Cached daily weather forecast entry for the 7-day calendar planner (`daily_weather_cache` table).
 */
data class DailyWeatherForecast(
    val dateIso: String,
    val tempMinC: Double,
    val tempMaxC: Double,
    val precipProbPct: Int,
    val weatherCode: Int = 0,
    val conditionSummary: String = "",
    val fetchedEpochMs: Long = 0L,
) {
    val midTempC: Double
        get() = (tempMinC + tempMaxC) / 2.0

    init {
        require(ISO_DATE_REGEX.matches(dateIso)) {
            "DailyWeatherForecast dateIso must be YYYY-MM-DD, got '$dateIso'"
        }
        require(tempMinC.isFinite() && tempMinC in -60.0..65.0) {
            "DailyWeatherForecast tempMinC must be finite and in [-60.0, 65.0], got $tempMinC"
        }
        require(tempMaxC.isFinite() && tempMaxC in -60.0..65.0) {
            "DailyWeatherForecast tempMaxC must be finite and in [-60.0, 65.0], got $tempMaxC"
        }
        require(tempMaxC >= tempMinC) {
            "DailyWeatherForecast tempMaxC ($tempMaxC) must be >= tempMinC ($tempMinC)"
        }
        require(precipProbPct in 0..100) {
            "DailyWeatherForecast precipProbPct must be in 0..100, got $precipProbPct"
        }
        require(weatherCode >= 0) {
            "DailyWeatherForecast weatherCode must be >= 0, got $weatherCode"
        }
        require(fetchedEpochMs >= 0L) {
            "DailyWeatherForecast fetchedEpochMs must be >= 0, got $fetchedEpochMs"
        }
    }

    /** Projects this daily forecast into a [WeatherContext] for scoring & auto-planning. */
    fun toWeatherContext(): WeatherContext = WeatherContext(
        tempC = midTempC,
        apparentTempC = midTempC,
        precipProb = precipProbPct.toDouble(),
        humidity = 50.0,
        fetchedAtEpochMs = fetchedEpochMs,
    )
}
