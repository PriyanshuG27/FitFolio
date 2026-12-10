package com.fitfolio.core.database.repository

import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Single source of truth for local wardrobe persistence, taste-graph feedback transactions,
 * automatic laundry rotation, weather caching, trip packing lists, drafts, planner, favorites,
 * and store wishlist persistence.
 */
interface WardrobeRepository {
    fun observeGarments(): Flow<List<Garment>>
    fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>>
    suspend fun getAllGarments(nowEpochMs: Long = System.currentTimeMillis()): List<Garment>
    suspend fun getAvailableGarments(nowEpochMs: Long = System.currentTimeMillis()): List<Garment>
    suspend fun getGarmentById(id: String, nowEpochMs: Long = System.currentTimeMillis()): Garment?
    suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray? = null)
    suspend fun deleteGarment(id: String)
    suspend fun updateStockCount(id: String, stockCount: Int)

    fun observeActiveGarmentCount(): Flow<Int> = flowOf(0)
    suspend fun getActiveGarmentCount(): Int = 0
    fun observeDraftGarments(): Flow<List<Garment>> = flowOf(emptyList())
    suspend fun getDraftGarments(nowEpochMs: Long = System.currentTimeMillis()): List<Garment> = emptyList()
    suspend fun confirmDraftGarments(ids: List<String>) {}
    suspend fun confirmDraftGarment(garment: Garment) {}
    suspend fun discardDraftGarment(id: String) {}

    suspend fun getGarmentEmbedding(id: String): GarmentEmbedding?
    suspend fun getAllEmbeddings(): List<GarmentEmbedding>
    suspend fun saveEmbedding(embedding: GarmentEmbedding)

    suspend fun markDidLaundry()
    suspend fun markCleanNow(garmentId: String)
    suspend fun expireFinishedCooldowns(nowEpochMs: Long = System.currentTimeMillis())

    fun observePairEdges(): Flow<List<PairEdge>>
    suspend fun getAllPairEdges(): List<PairEdge>
    suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge?

    fun observeRecentLogs(limit: Int = 50): Flow<List<OutfitLog>>
    fun observeTotalWoreCount(): Flow<Int>
    suspend fun getTotalWoreCount(): Int

    suspend fun recordWoreThis(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        lane: OccasionLane,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun recordWoreOutfit(
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        lane: OccasionLane,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (onePieceId == null && topId != null && bottomId != null && accessoryIds.isEmpty()) {
            recordWoreThis(
                topId = topId,
                bottomId = bottomId,
                footwearId = footwearId,
                layerId = layerId,
                lane = lane,
                tempC = tempC,
                ruleScore = ruleScore,
                neuralScore = neuralScore,
                personalScore = personalScore,
                nowEpochMs = nowEpochMs,
            )
        }
    }

    suspend fun recordSwapOnePiece(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        swappedSlot: GarmentSlot,
        lane: OccasionLane,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        keptPairBonus: Double = 0.0,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun recordSwapOutfitPiece(
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        swappedSlot: GarmentSlot,
        lane: OccasionLane,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        keptPairBonus: Double = 0.0,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (onePieceId == null && topId != null && bottomId != null && accessoryIds.isEmpty()) {
            recordSwapOnePiece(
                topId = topId,
                bottomId = bottomId,
                footwearId = footwearId,
                layerId = layerId,
                swappedSlot = swappedSlot,
                lane = lane,
                tempC = tempC,
                ruleScore = ruleScore,
                neuralScore = neuralScore,
                personalScore = personalScore,
                keptPairBonus = keptPairBonus,
                nowEpochMs = nowEpochMs,
            )
        }
    }

    suspend fun recordSwapPreference(
        originalTopId: String,
        originalBottomId: String,
        originalFootwearId: String,
        originalLayerId: String? = null,
        swappedTopId: String,
        swappedBottomId: String,
        swappedFootwearId: String,
        swappedLayerId: String? = null,
        swappedSlot: GarmentSlot,
        preferSwapped: Boolean,
        lane: OccasionLane,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        // Default no-op allows test fakes focusing on unrelated modules to compile cleanly.
    }

    suspend fun recordNeverPair(
        itemId1: String,
        itemId2: String,
        topId: String? = null,
        bottomId: String? = null,
        footwearId: String? = null,
        layerId: String? = null,
        lane: OccasionLane? = null,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    suspend fun recordNeverPairOutfit(
        itemId1: String,
        itemId2: String,
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String? = null,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        lane: OccasionLane? = null,
        tempC: Double? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        recordNeverPair(
            itemId1 = itemId1,
            itemId2 = itemId2,
            topId = topId,
            bottomId = bottomId,
            footwearId = footwearId,
            layerId = layerId,
            lane = lane,
            tempC = tempC,
            ruleScore = ruleScore,
            neuralScore = neuralScore,
            personalScore = personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    fun observeColorProfiles(): Flow<List<UserColorProfile>>
    suspend fun getColorProfiles(): List<UserColorProfile>
    suspend fun upsertColorProfiles(profiles: List<UserColorProfile>)

    /**
     * Persists [ColorProfileSource.AUTO_SCAN] profiles while preserving any existing
     * [ColorProfileSource.USER_OVERRIDE] entries and replacing stale auto-scan entries.
     */
    suspend fun saveAutoScanColorProfiles(profiles: List<UserColorProfile>) {
        val overridesByBucket = getColorProfiles()
            .filter { it.source == ColorProfileSource.USER_OVERRIDE }
            .associateBy { it.colorBucket }
        val mergedAuto = profiles
            .asSequence()
            .filter { it.colorBucket !in overridesByBucket }
            .distinctBy { it.colorBucket }
            .map { it.copy(source = ColorProfileSource.AUTO_SCAN) }
            .toList()
        upsertColorProfiles(overridesByBucket.values.toList() + mergedAuto)
    }

    /**
     * Persists a manual [ColorProfileSource.USER_OVERRIDE] modifier for [colorBucket],
     * overriding any existing [ColorProfileSource.AUTO_SCAN] entry.
     */
    suspend fun saveUserColorOverride(colorBucket: ColorBucket, faceModifier: Double) {
        val overrideProfile = UserColorProfile(
            colorBucket = colorBucket,
            faceModifier = faceModifier,
            source = ColorProfileSource.USER_OVERRIDE,
        )
        val merged = getColorProfiles().filterNot { it.colorBucket == colorBucket } + overrideProfile
        upsertColorProfiles(merged)
    }

    /**
     * Clears [ColorProfileSource.AUTO_SCAN] rows while keeping [ColorProfileSource.USER_OVERRIDE]
     * rows unless [clearOverrides] is `true`.
     */
    suspend fun resetAutoScan(clearOverrides: Boolean = false) {
        if (clearOverrides) {
            upsertColorProfiles(emptyList())
        } else {
            upsertColorProfiles(getColorProfiles().filter { it.source == ColorProfileSource.USER_OVERRIDE })
        }
    }

    fun observeWeather(): Flow<WeatherContext?>
    suspend fun getWeather(): WeatherContext?
    suspend fun saveWeather(weather: WeatherContext)

    fun observeWeeklyForecastCache(): Flow<List<DailyWeatherForecast>> = flowOf(emptyList())
    suspend fun getWeeklyForecastCache(): List<DailyWeatherForecast> = emptyList()
    suspend fun saveWeeklyForecastCache(forecasts: List<DailyWeatherForecast>) {}

    fun observeTripPacks(): Flow<List<TripPack>>
    suspend fun getTripPack(id: String): TripPack?
    suspend fun saveTripPack(tripPack: TripPack)
    suspend fun deleteTripPack(id: String)

    fun observePlannedOutfits(): Flow<List<PlannedOutfit>> = flowOf(emptyList())
    suspend fun getPlannedOutfits(): List<PlannedOutfit> = emptyList()
    suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? = null
    suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {}
    suspend fun deletePlannedOutfit(dateIso: String) {}

    fun observeFavoriteOutfits(): Flow<List<FavoriteOutfit>> = flowOf(emptyList())
    suspend fun getFavoriteOutfits(): List<FavoriteOutfit> = emptyList()
    suspend fun getFavoriteOutfit(id: String): FavoriteOutfit? = null
    suspend fun upsertFavoriteOutfit(favoriteOutfit: FavoriteOutfit) {}
    suspend fun deleteFavoriteOutfit(id: String) {}

    fun observeWishlistItems(): Flow<List<StoreWishlistItem>> = flowOf(emptyList())
    suspend fun getWishlistItems(): List<StoreWishlistItem> = emptyList()
    suspend fun getWishlistItem(id: String): StoreWishlistItem? = null
    suspend fun upsertWishlistItem(item: StoreWishlistItem) {}
    suspend fun deleteWishlistItem(id: String) {}
    suspend fun promoteWishlistItemToCloset(wishlistId: String, name: String): Garment? = null

    fun observeUserTasteModel(): Flow<UserTasteModelState?> = flowOf(null)
    suspend fun getUserTasteModel(): UserTasteModelState? = null
    suspend fun saveUserTasteModel(state: UserTasteModelState) {}

    suspend fun recordOutfitRating(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        lane: OccasionLane,
        tempC: Double? = null,
        ratingValue: Double? = null,
        pairRewardDelta: Double = ratingValue ?: 0.0,
        updatedTasteModel: UserTasteModelState? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        // Default no-op allows test fakes focusing on unrelated modules to compile cleanly.
    }

    suspend fun recordOutfitRatingFull(
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        lane: OccasionLane,
        tempC: Double? = null,
        ratingValue: Double? = null,
        pairRewardDelta: Double = ratingValue ?: 0.0,
        updatedTasteModel: UserTasteModelState? = null,
        ruleScore: Double? = null,
        neuralScore: Double? = null,
        personalScore: Double? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (onePieceId == null && topId != null && bottomId != null && accessoryIds.isEmpty()) {
            recordOutfitRating(
                topId = topId,
                bottomId = bottomId,
                footwearId = footwearId,
                layerId = layerId,
                lane = lane,
                tempC = tempC,
                ratingValue = ratingValue,
                pairRewardDelta = pairRewardDelta,
                updatedTasteModel = updatedTasteModel,
                ruleScore = ruleScore,
                neuralScore = neuralScore,
                personalScore = personalScore,
                nowEpochMs = nowEpochMs,
            )
        }
    }

    fun observeTasteRules(): Flow<List<TasteRule>> = flowOf(emptyList())
    fun observeActiveTasteRules(): Flow<List<TasteRule>> = flowOf(emptyList())
    suspend fun getTasteRules(): List<TasteRule> = emptyList()
    suspend fun getActiveTasteRules(): List<TasteRule> = emptyList()
    suspend fun getTasteRule(id: String): TasteRule? = null
    suspend fun upsertTasteRule(rule: TasteRule) {}
    suspend fun setTasteRuleActive(id: String, isActive: Boolean, nowEpochMs: Long = System.currentTimeMillis()) {}
    suspend fun deleteTasteRule(id: String) {}

    fun observeAgentBriefings(): Flow<List<AgentBriefing>> = flowOf(emptyList())
    fun observePendingAgentBriefings(): Flow<List<AgentBriefing>> = flowOf(emptyList())
    suspend fun getAgentBriefings(): List<AgentBriefing> = emptyList()
    suspend fun getPendingAgentBriefings(): List<AgentBriefing> = emptyList()
    suspend fun getAgentBriefing(id: String): AgentBriefing? = null
    suspend fun upsertAgentBriefing(briefing: AgentBriefing) {}
    suspend fun upsertAgentBriefings(briefings: List<AgentBriefing>) {}
    suspend fun updateAgentBriefingStatus(
        id: String,
        status: AgentBriefingStatus,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
    }
    suspend fun deleteAgentBriefing(id: String) {}
    suspend fun pruneExpiredAgentBriefings(nowEpochMs: Long = System.currentTimeMillis()) {}
}
