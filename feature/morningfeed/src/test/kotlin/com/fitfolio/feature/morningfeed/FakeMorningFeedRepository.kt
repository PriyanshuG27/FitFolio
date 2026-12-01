package com.fitfolio.feature.morningfeed

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TasteGraphEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal class FakeMorningFeedRepository(
    initialGarments: List<Garment> = emptyList(),
    initialEdges: List<PairEdge> = emptyList(),
    initialWeather: WeatherContext? = WeatherContext(
        tempC = 21.0,
        precipProb = 0.0,
        humidity = 50.0,
        fetchedAtEpochMs = 1_000L,
    ),
    initialWoreCount: Int = 0,
    initialTasteModel: UserTasteModelState? = null,
    initialRecentLogs: List<OutfitLog> = emptyList(),
    initialEmbeddings: List<GarmentEmbedding> = emptyList(),
) : WardrobeRepository {

    val garmentsFlow = MutableStateFlow(initialGarments)
    val pairEdgesFlow = MutableStateFlow(initialEdges)
    val woreCountFlow = MutableStateFlow(initialWoreCount)
    val weatherFlow = MutableStateFlow(initialWeather)
    val colorProfilesFlow = MutableStateFlow<List<UserColorProfile>>(emptyList())
    val recentLogsFlow = MutableStateFlow<List<OutfitLog>>(initialRecentLogs)
    val tripPacksFlow = MutableStateFlow<List<TripPack>>(emptyList())
    val tasteModelFlow = MutableStateFlow<UserTasteModelState?>(initialTasteModel)
    val embeddingsFlow = MutableStateFlow<List<GarmentEmbedding>>(initialEmbeddings)

    var woreCalls = 0
    var swapCalls = 0
    var neverPairCalls = 0
    var ratingCalls = 0
    var failNextRating = false

    override fun observeGarments(): Flow<List<Garment>> = garmentsFlow

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { it.isAvailable && !it.isOnCooldown(nowEpochMs) } }

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garmentsFlow.value

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { it.isAvailable && !it.isOnCooldown(nowEpochMs) }

    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
        garmentsFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == garment.id } + garment
    }

    override suspend fun deleteGarment(id: String) {
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == id }
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {
        garmentsFlow.value = garmentsFlow.value.map {
            if (it.id == id) it.copy(stockCount = stockCount) else it
        }
    }

    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? =
        embeddingsFlow.value.firstOrNull { it.garmentId == id }

    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddingsFlow.value

    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {
        embeddingsFlow.value = embeddingsFlow.value.filterNot { it.garmentId == embedding.garmentId } + embedding
    }

    override suspend fun markDidLaundry() {
        garmentsFlow.value = TasteGraphEngine.markDidLaundry(garmentsFlow.value)
    }

    override suspend fun markCleanNow(garmentId: String) {
        garmentsFlow.value = garmentsFlow.value.map {
            if (it.id == garmentId) TasteGraphEngine.markCleanNow(it) else it
        }
    }

    override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}

    override fun observePairEdges(): Flow<List<PairEdge>> = pairEdgesFlow
    override suspend fun getAllPairEdges(): List<PairEdge> = pairEdgesFlow.value

    override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? {
        val (a, b) = PairEdge.canonicalKey(itemId1, itemId2)
        return pairEdgesFlow.value.firstOrNull { it.itemAId == a && it.itemBId == b }
    }

    override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> =
        recentLogsFlow.map { it.take(limit) }
    override fun observeTotalWoreCount(): Flow<Int> = woreCountFlow
    override suspend fun getTotalWoreCount(): Int = woreCountFlow.value

    override suspend fun recordWoreThis(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
        lane: OccasionLane,
        tempC: Double?,
        ruleScore: Double?,
        neuralScore: Double?,
        personalScore: Double?,
        nowEpochMs: Long,
    ) {
        woreCalls += 1
        val byId = garmentsFlow.value.associateBy { it.id }
        val outfit = OutfitCandidate(
            top = byId.getValue(topId),
            bottom = byId.getValue(bottomId),
            footwear = byId.getValue(footwearId),
            layer = layerId?.let { byId[it] },
            score = ruleScore ?: 80.0,
            ruleScore = ruleScore ?: 80.0,
            colorScore = 80.0,
            silhouetteScore = 80.0,
            footwearScore = 80.0,
            faceScore = 50.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        pairEdgesFlow.value = TasteGraphEngine.recordWoreThis(pairEdgesFlow.value, outfit, nowEpochMs)
        garmentsFlow.value = TasteGraphEngine.applyWoreThisToGarments(garmentsFlow.value, outfit, nowEpochMs)
        woreCountFlow.value = woreCountFlow.value + 1
    }

    override suspend fun recordSwapOnePiece(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
        swappedSlot: GarmentSlot,
        lane: OccasionLane,
        tempC: Double?,
        ruleScore: Double?,
        neuralScore: Double?,
        personalScore: Double?,
        keptPairBonus: Double,
        nowEpochMs: Long,
    ) {
        swapCalls += 1
        val byId = garmentsFlow.value.associateBy { it.id }
        val outfit = OutfitCandidate(
            top = byId.getValue(topId),
            bottom = byId.getValue(bottomId),
            footwear = byId.getValue(footwearId),
            layer = layerId?.let { byId[it] },
            score = ruleScore ?: 80.0,
            ruleScore = ruleScore ?: 80.0,
            colorScore = 80.0,
            silhouetteScore = 80.0,
            footwearScore = 80.0,
            faceScore = 50.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        pairEdgesFlow.value = TasteGraphEngine.recordSwapOnePiece(
            edges = pairEdgesFlow.value,
            outfit = outfit,
            swappedSlot = swappedSlot,
            nowEpochMs = nowEpochMs,
            keptPairBonus = keptPairBonus,
        )
    }

    var swapPreferenceCalls: Int = 0

    override suspend fun recordSwapPreference(
        originalTopId: String,
        originalBottomId: String,
        originalFootwearId: String,
        originalLayerId: String?,
        swappedTopId: String,
        swappedBottomId: String,
        swappedFootwearId: String,
        swappedLayerId: String?,
        swappedSlot: GarmentSlot,
        preferSwapped: Boolean,
        lane: OccasionLane,
        tempC: Double?,
        ruleScore: Double?,
        neuralScore: Double?,
        personalScore: Double?,
        nowEpochMs: Long,
    ) {
        swapPreferenceCalls += 1
        pairEdgesFlow.value = TasteGraphEngine.recordSwapPreference(
            edges = pairEdgesFlow.value,
            originalTopId = originalTopId,
            originalBottomId = originalBottomId,
            originalFootwearId = originalFootwearId,
            originalLayerId = originalLayerId,
            swappedTopId = swappedTopId,
            swappedBottomId = swappedBottomId,
            swappedFootwearId = swappedFootwearId,
            swappedLayerId = swappedLayerId,
            swappedSlot = swappedSlot,
            preferSwapped = preferSwapped,
            nowEpochMs = nowEpochMs,
        )
    }

    override suspend fun recordNeverPair(
        itemId1: String,
        itemId2: String,
        topId: String?,
        bottomId: String?,
        footwearId: String?,
        layerId: String?,
        lane: OccasionLane?,
        tempC: Double?,
        ruleScore: Double?,
        neuralScore: Double?,
        personalScore: Double?,
        nowEpochMs: Long,
    ) {
        neverPairCalls += 1
        pairEdgesFlow.value = TasteGraphEngine.recordNeverPair(
            edges = pairEdgesFlow.value,
            itemId1 = itemId1,
            itemId2 = itemId2,
            nowEpochMs = nowEpochMs,
        )
    }

    override fun observeColorProfiles(): Flow<List<UserColorProfile>> = colorProfilesFlow
    override suspend fun getColorProfiles(): List<UserColorProfile> = colorProfilesFlow.value
    override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {
        colorProfilesFlow.value = profiles
    }

    override fun observeWeather(): Flow<WeatherContext?> = weatherFlow
    override suspend fun getWeather(): WeatherContext? = weatherFlow.value
    override suspend fun saveWeather(weather: WeatherContext) {
        weatherFlow.value = weather
    }

    override fun observeTripPacks(): Flow<List<TripPack>> = tripPacksFlow
    override suspend fun getTripPack(id: String): TripPack? = tripPacksFlow.value.firstOrNull { it.id == id }
    override suspend fun saveTripPack(tripPack: TripPack) {
        tripPacksFlow.value = tripPacksFlow.value.filterNot { it.id == tripPack.id } + tripPack
    }

    override suspend fun deleteTripPack(id: String) {
        tripPacksFlow.value = tripPacksFlow.value.filterNot { it.id == id }
    }

    override fun observeUserTasteModel(): Flow<UserTasteModelState?> = tasteModelFlow

    override suspend fun getUserTasteModel(): UserTasteModelState? = tasteModelFlow.value

    override suspend fun saveUserTasteModel(state: UserTasteModelState) {
        tasteModelFlow.value = state
    }

    override suspend fun recordOutfitRating(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
        lane: OccasionLane,
        tempC: Double?,
        ratingValue: Double?,
        pairRewardDelta: Double,
        updatedTasteModel: UserTasteModelState?,
        ruleScore: Double?,
        neuralScore: Double?,
        personalScore: Double?,
        nowEpochMs: Long,
    ) {
        if (failNextRating) {
            failNextRating = false
            throw IllegalStateException("Simulated rating persistence failure")
        }
        if (ratingValue != null) {
            require(ratingValue.isFinite() && ratingValue in -1.0..1.0) {
                "ratingValue must be finite and in [-1.0, 1.0], got $ratingValue"
            }
        }
        require(pairRewardDelta.isFinite()) {
            "pairRewardDelta must be finite, got $pairRewardDelta"
        }
        ratingCalls += 1
        if (pairRewardDelta != 0.0) {
            pairEdgesFlow.value = TasteGraphEngine.recordOutfitRating(
                edges = pairEdgesFlow.value,
                topId = topId,
                bottomId = bottomId,
                footwearId = footwearId,
                layerId = layerId,
                reward = pairRewardDelta,
                nowEpochMs = nowEpochMs,
            )
        }
        val log = OutfitLog(
            id = "rate_${ratingCalls}_$nowEpochMs",
            topId = topId,
            bottomId = bottomId,
            footwearId = footwearId,
            layerId = layerId,
            lane = lane,
            tempC = tempC,
            action = OutfitAction.RATED,
            swappedSlot = null,
            ruleScore = ruleScore,
            neuralScore = neuralScore,
            personalScore = personalScore,
            loggedAtEpochMs = nowEpochMs,
            ratingValue = ratingValue,
        )
        recentLogsFlow.value = listOf(log) + recentLogsFlow.value
        if (updatedTasteModel != null) {
            tasteModelFlow.value = updatedTasteModel
        }
    }
}

internal object MorningFeedFixtures {

    fun garment(
        id: String,
        name: String,
        slot: GarmentSlot,
        subCategory: String = when (slot) {
            GarmentSlot.TOP -> "Solid Crewneck Tee"
            GarmentSlot.BOTTOM -> "Straight Trousers"
            GarmentSlot.FOOTWEAR -> "Minimalist Sneaker"
            GarmentSlot.LAYER -> "Overshirt / Shacket"
        },
        primaryColor: ColorBucket = ColorBucket.BLACK,
        secondaryColor: ColorBucket? = null,
        formality: Int = 3,
        fit: GarmentFit = GarmentFit.REGULAR,
        pattern: GarmentPattern = GarmentPattern.SOLID,
        fabric: FabricClass = FabricClass.COTTON_KNIT,
        warmth: WarmthTier = WarmthTier.LIGHT,
        occasions: Set<OccasionLane> = setOf(
            OccasionLane.COLLEGE,
            OccasionLane.REGULAR,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        ),
        isVersatileBridge: Boolean = false,
        rainSensitive: Boolean = false,
        stockCount: Int = 1,
        inLaundry: Boolean = false,
        cooldownUntilEpochMs: Long = 0L,
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        lightnessTier = primaryColor.defaultLightness,
        formality = formality,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        occasions = occasions,
        isVersatileBridge = isVersatileBridge,
        rainSensitive = rainSensitive,
        stockCount = stockCount,
        inLaundry = inLaundry,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
    )

    fun seedCloset(): List<Garment> = listOf(
        garment("t_blk", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2, stockCount = 3),
        garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN),
        garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, subCategory = "Korean / Baggy Pants", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, fabric = FabricClass.WOOL),
        garment("b_dn", "Dark Denim Jeans", GarmentSlot.BOTTOM, subCategory = "Dark Jeans", primaryColor = ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
        garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true),
        garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, subCategory = "Loafer", primaryColor = ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE, OccasionLane.OUTING)),
        garment("l_olv", "Olive Shacket", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, formality = 3, warmth = WarmthTier.MID),
        // Strictly Gym isolated items
        garment("t_gym", "Gym Tee", GarmentSlot.TOP, subCategory = "Gym Tee", primaryColor = ColorBucket.CHARCOAL, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
        garment("b_gym", "Gym Shorts", GarmentSlot.BOTTOM, subCategory = "Athletic Shorts", primaryColor = ColorBucket.BLACK, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
        garment("s_gym", "Running Trainers", GarmentSlot.FOOTWEAR, subCategory = "Running Trainer", primaryColor = ColorBucket.WHITE, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
    )
}
