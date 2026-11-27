package com.fitfolio.core.database.repository

import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth for local wardrobe persistence, taste-graph feedback transactions,
 * automatic laundry rotation, weather caching, and trip packing lists.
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

    fun observeColorProfiles(): Flow<List<UserColorProfile>>
    suspend fun getColorProfiles(): List<UserColorProfile>
    suspend fun upsertColorProfiles(profiles: List<UserColorProfile>)

    fun observeWeather(): Flow<WeatherContext?>
    suspend fun getWeather(): WeatherContext?
    suspend fun saveWeather(weather: WeatherContext)

    fun observeTripPacks(): Flow<List<TripPack>>
    suspend fun getTripPack(id: String): TripPack?
    suspend fun saveTripPack(tripPack: TripPack)
    suspend fun deleteTripPack(id: String)
}
