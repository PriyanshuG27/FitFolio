package com.fitfolio.feature.morningfeed

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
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
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.core.weather.WeeklyWeatherSyncResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    initialPlannedOutfits: List<PlannedOutfit> = emptyList(),
    initialFavoriteOutfits: List<FavoriteOutfit> = emptyList(),
    initialWeeklyForecasts: List<DailyWeatherForecast> = emptyList(),
    initialTasteRules: List<TasteRule> = emptyList(),
    initialAgentBriefings: List<AgentBriefing> = emptyList(),
) : WardrobeRepository {

    val garmentsFlow = MutableStateFlow(initialGarments)
    val pairEdgesFlow = MutableStateFlow(initialEdges)
    val woreCountFlow = MutableStateFlow(initialWoreCount)
    val weatherFlow = MutableStateFlow(initialWeather)
    val weeklyForecastFlow = MutableStateFlow(initialWeeklyForecasts)
    val plannedOutfitsFlow = MutableStateFlow(initialPlannedOutfits)
    val favoriteOutfitsFlow = MutableStateFlow(initialFavoriteOutfits)
    val colorProfilesFlow = MutableStateFlow<List<UserColorProfile>>(emptyList())
    val recentLogsFlow = MutableStateFlow<List<OutfitLog>>(initialRecentLogs)
    val tripPacksFlow = MutableStateFlow<List<TripPack>>(emptyList())
    val tasteModelFlow = MutableStateFlow<UserTasteModelState?>(initialTasteModel)
    val embeddingsFlow = MutableStateFlow<List<GarmentEmbedding>>(initialEmbeddings)
    val tasteRulesFlow = MutableStateFlow<List<TasteRule>>(initialTasteRules)
    val agentBriefingsFlow = MutableStateFlow<List<AgentBriefing>>(initialAgentBriefings)

    var woreCalls = 0
    var swapCalls = 0
    var neverPairCalls = 0
    var ratingCalls = 0
    var failNextRating = false
    val markCleanCalls = mutableListOf<String>()
    var upsertTasteRuleCalls = 0
    var upsertAgentBriefingCalls = 0
    val updateAgentBriefingStatusCalls = mutableListOf<Pair<String, AgentBriefingStatus>>()

    override fun observeGarments(): Flow<List<Garment>> = garmentsFlow

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { !it.isDraft && it.isAvailable && !it.isOnCooldown(nowEpochMs) } }

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garmentsFlow.value

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { !it.isDraft && it.isAvailable && !it.isOnCooldown(nowEpochMs) }

    override fun observeActiveGarmentCount(): Flow<Int> =
        garmentsFlow.map { list -> list.count { !it.isDraft } }

    override suspend fun getActiveGarmentCount(): Int =
        garmentsFlow.value.count { !it.isDraft }

    override fun observeDraftGarments(): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { it.isDraft } }

    override suspend fun getDraftGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { it.isDraft }

    override suspend fun confirmDraftGarments(ids: List<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        garmentsFlow.value = garmentsFlow.value.map { g ->
            if (g.id in idSet) g.copy(isDraft = false) else g
        }
    }

    override suspend fun confirmDraftGarment(garment: Garment) {
        upsertGarment(garment.copy(isDraft = false), embeddingFp16 = null)
    }

    override suspend fun discardDraftGarment(id: String) {
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == id && it.isDraft }
    }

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
        markCleanCalls.add(garmentId)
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
        recordWoreOutfit(
            topId = topId,
            bottomId = bottomId,
            onePieceId = null,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = emptyList(),
            lane = lane,
            tempC = tempC,
            ruleScore = ruleScore,
            neuralScore = neuralScore,
            personalScore = personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    override suspend fun recordWoreOutfit(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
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
            top = topId?.let { byId.getValue(it) },
            bottom = bottomId?.let { byId.getValue(it) },
            onePiece = onePieceId?.let { byId.getValue(it) },
            footwear = byId.getValue(footwearId),
            layer = layerId?.let { byId[it] },
            accessory = accessoryIds.firstOrNull()?.let { byId[it] },
            score = ruleScore ?: 80.0,
            ruleScore = ruleScore ?: 80.0,
            colorScore = 80.0,
            silhouetteScore = 80.0,
            footwearScore = 80.0,
            faceScore = 50.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        pairEdgesFlow.value = TasteGraphEngine.recordWoreOutfit(
            edges = pairEdgesFlow.value,
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
            nowEpochMs = nowEpochMs,
        )
        garmentsFlow.value = TasteGraphEngine.applyWoreThisToGarments(garmentsFlow.value, outfit, nowEpochMs)
        woreCountFlow.value = woreCountFlow.value + 1
        val log = OutfitLog(
            id = "wore_${woreCalls}_$nowEpochMs",
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
            lane = lane,
            tempC = tempC,
            action = OutfitAction.WORE,
            swappedSlot = null,
            ruleScore = ruleScore,
            neuralScore = neuralScore,
            personalScore = personalScore,
            loggedAtEpochMs = nowEpochMs,
        )
        recentLogsFlow.value = listOf(log) + recentLogsFlow.value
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
        recordSwapOutfitPiece(
            topId = topId,
            bottomId = bottomId,
            onePieceId = null,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = emptyList(),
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

    override suspend fun recordSwapOutfitPiece(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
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
        pairEdgesFlow.value = TasteGraphEngine.recordSwapOutfitPiece(
            edges = pairEdgesFlow.value,
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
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
        recordNeverPairOutfit(
            itemId1 = itemId1,
            itemId2 = itemId2,
            topId = topId,
            bottomId = bottomId,
            onePieceId = null,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = emptyList(),
            lane = lane,
            tempC = tempC,
            ruleScore = ruleScore,
            neuralScore = neuralScore,
            personalScore = personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    override suspend fun recordNeverPairOutfit(
        itemId1: String,
        itemId2: String,
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String?,
        layerId: String?,
        accessoryIds: List<String>,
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

    override fun observeWeeklyForecastCache(): Flow<List<DailyWeatherForecast>> = weeklyForecastFlow
    override suspend fun getWeeklyForecastCache(): List<DailyWeatherForecast> = weeklyForecastFlow.value
    override suspend fun saveWeeklyForecastCache(forecasts: List<DailyWeatherForecast>) {
        weeklyForecastFlow.value = forecasts
    }

    override fun observePlannedOutfits(): Flow<List<PlannedOutfit>> = plannedOutfitsFlow
    override suspend fun getPlannedOutfits(): List<PlannedOutfit> = plannedOutfitsFlow.value
    override suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? =
        plannedOutfitsFlow.value.firstOrNull { it.dateIso == dateIso }
    override suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {
        plannedOutfitsFlow.value = (plannedOutfitsFlow.value.filterNot { it.dateIso == plannedOutfit.dateIso } + plannedOutfit)
            .sortedBy { it.dateIso }
    }
    override suspend fun deletePlannedOutfit(dateIso: String) {
        plannedOutfitsFlow.value = plannedOutfitsFlow.value.filterNot { it.dateIso == dateIso }
    }

    override fun observeFavoriteOutfits(): Flow<List<FavoriteOutfit>> = favoriteOutfitsFlow
    override suspend fun getFavoriteOutfits(): List<FavoriteOutfit> = favoriteOutfitsFlow.value
    override suspend fun getFavoriteOutfit(id: String): FavoriteOutfit? =
        favoriteOutfitsFlow.value.firstOrNull { it.id == id }
    override suspend fun upsertFavoriteOutfit(favoriteOutfit: FavoriteOutfit) {
        favoriteOutfitsFlow.value = (favoriteOutfitsFlow.value.filterNot { it.id == favoriteOutfit.id } + favoriteOutfit)
            .sortedByDescending { it.createdAtEpochMs }
    }
    override suspend fun deleteFavoriteOutfit(id: String) {
        favoriteOutfitsFlow.value = favoriteOutfitsFlow.value.filterNot { it.id == id }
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
        recordOutfitRatingFull(
            topId = topId,
            bottomId = bottomId,
            onePieceId = null,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = emptyList(),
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

    override suspend fun recordOutfitRatingFull(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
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
            pairEdgesFlow.value = TasteGraphEngine.recordOutfitRatingFull(
                edges = pairEdgesFlow.value,
                topId = topId,
                bottomId = bottomId,
                onePieceId = onePieceId,
                footwearId = footwearId,
                layerId = layerId,
                accessoryIds = accessoryIds,
                reward = pairRewardDelta,
                nowEpochMs = nowEpochMs,
            )
        }
        val log = OutfitLog(
            id = "rate_${ratingCalls}_$nowEpochMs",
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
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

    override fun observeTasteRules(): Flow<List<TasteRule>> = tasteRulesFlow
    override fun observeActiveTasteRules(): Flow<List<TasteRule>> =
        tasteRulesFlow.map { rules -> rules.filter { it.isActive } }
    override suspend fun getTasteRules(): List<TasteRule> = tasteRulesFlow.value
    override suspend fun getActiveTasteRules(): List<TasteRule> = tasteRulesFlow.value.filter { it.isActive }
    override suspend fun getTasteRule(id: String): TasteRule? = tasteRulesFlow.value.firstOrNull { it.id == id }
    override suspend fun upsertTasteRule(rule: TasteRule) {
        upsertTasteRuleCalls += 1
        tasteRulesFlow.value = (tasteRulesFlow.value.filterNot { it.id == rule.id } + rule)
            .sortedByDescending { it.updatedAtEpochMs }
    }
    override suspend fun setTasteRuleActive(id: String, isActive: Boolean, nowEpochMs: Long) {
        tasteRulesFlow.value = tasteRulesFlow.value.map {
            if (it.id == id) it.copy(isActive = isActive, updatedAtEpochMs = nowEpochMs) else it
        }
    }
    override suspend fun deleteTasteRule(id: String) {
        tasteRulesFlow.value = tasteRulesFlow.value.filterNot { it.id == id }
    }

    override fun observeAgentBriefings(): Flow<List<AgentBriefing>> = agentBriefingsFlow
    override fun observePendingAgentBriefings(): Flow<List<AgentBriefing>> =
        agentBriefingsFlow.map { list -> list.filter { it.status == AgentBriefingStatus.PENDING } }
    override suspend fun getAgentBriefings(): List<AgentBriefing> = agentBriefingsFlow.value
    override suspend fun getPendingAgentBriefings(): List<AgentBriefing> =
        agentBriefingsFlow.value.filter { it.status == AgentBriefingStatus.PENDING }
    override suspend fun getAgentBriefing(id: String): AgentBriefing? =
        agentBriefingsFlow.value.firstOrNull { it.id == id }
    override suspend fun upsertAgentBriefing(briefing: AgentBriefing) {
        upsertAgentBriefingCalls += 1
        agentBriefingsFlow.value = (agentBriefingsFlow.value.filterNot { it.id == briefing.id } + briefing)
            .sortedByDescending { it.createdAtEpochMs }
    }
    override suspend fun upsertAgentBriefings(briefings: List<AgentBriefing>) {
        for (b in briefings) upsertAgentBriefing(b)
    }
    override suspend fun updateAgentBriefingStatus(
        id: String,
        status: AgentBriefingStatus,
        nowEpochMs: Long,
    ) {
        updateAgentBriefingStatusCalls.add(id to status)
        agentBriefingsFlow.value = agentBriefingsFlow.value.map {
            if (it.id == id) it.copy(status = status, updatedAtEpochMs = nowEpochMs) else it
        }
    }
    override suspend fun deleteAgentBriefing(id: String) {
        agentBriefingsFlow.value = agentBriefingsFlow.value.filterNot { it.id == id }
    }
    override suspend fun pruneExpiredAgentBriefings(nowEpochMs: Long) {
        agentBriefingsFlow.value = agentBriefingsFlow.value.filterNot {
            it.expiresAtEpochMs != null &&
                it.expiresAtEpochMs!! <= nowEpochMs &&
                it.status == AgentBriefingStatus.PENDING
        }
    }
}

internal class FakeMorningFeedWeatherRepository(
    private val repo: FakeMorningFeedRepository,
    initialLocation: WeatherLocation = WeatherLocation.DEFAULT,
) : WeatherRepository {
    private val _selectedLocation = MutableStateFlow(initialLocation)
    override val selectedLocation: StateFlow<WeatherLocation> = _selectedLocation.asStateFlow()

    var syncCalls = 0
    var weeklySyncCalls = 0
    val weeklyForceRefreshHistory = mutableListOf<Boolean>()
    var nextTempC = 24.0
    var nextPrecipProb = 10.0
    var simulateOffline = false
    var nextWeeklyForecasts: List<DailyWeatherForecast>? = null

    override fun observeWeather(): Flow<WeatherContext?> = repo.observeWeather()

    override fun observeWeeklyForecast(): Flow<List<DailyWeatherForecast>> = repo.observeWeeklyForecastCache()

    override fun presetCities(): List<WeatherLocation> = WeatherLocation.CURATED_PRESETS

    override fun isCacheStale(weather: WeatherContext?, nowEpochMs: Long): Boolean = true

    override fun isWeeklyCacheStale(forecasts: List<DailyWeatherForecast>, nowEpochMs: Long): Boolean = true

    override suspend fun syncIfStale(forceRefresh: Boolean): WeatherSyncResult {
        syncCalls += 1
        val loc = _selectedLocation.value
        if (simulateOffline) {
            val cached = repo.getWeather() ?: WeatherContext(fetchedAtEpochMs = 0L)
            return WeatherSyncResult(
                weather = cached,
                location = loc,
                source = WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                isStale = true,
                errorMessage = "Offline",
            )
        }
        val fresh = WeatherContext(
            tempC = nextTempC,
            apparentTempC = nextTempC,
            precipProb = nextPrecipProb,
            humidity = 55.0,
            fetchedAtEpochMs = 1_000_000L,
        )
        repo.saveWeather(fresh)
        return WeatherSyncResult(
            weather = fresh,
            location = loc,
            source = WeatherSyncSource.NETWORK_REFRESHED,
            isStale = false,
        )
    }

    override suspend fun syncWeeklyForecastIfStale(forceRefresh: Boolean): WeeklyWeatherSyncResult {
        weeklySyncCalls += 1
        weeklyForceRefreshHistory.add(forceRefresh)
        val loc = _selectedLocation.value
        if (simulateOffline) {
            val cached = repo.getWeeklyForecastCache()
            return WeeklyWeatherSyncResult(
                forecasts = cached,
                location = loc,
                source = if (cached.isNotEmpty()) {
                    WeatherSyncSource.OFFLINE_CACHE_FALLBACK
                } else {
                    WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK
                },
                isStale = true,
                errorMessage = "Offline",
            )
        }
        val updated = nextWeeklyForecasts ?: repo.getWeeklyForecastCache()
        repo.saveWeeklyForecastCache(updated)
        return WeeklyWeatherSyncResult(
            forecasts = updated,
            location = loc,
            source = WeatherSyncSource.NETWORK_REFRESHED,
            isStale = false,
        )
    }

    override suspend fun selectLocationAndRefresh(location: WeatherLocation): WeatherSyncResult {
        _selectedLocation.value = location
        return syncIfStale(forceRefresh = true)
    }

    override suspend fun searchCities(query: String): Result<List<WeatherLocation>> =
        Result.success(emptyList())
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
            GarmentSlot.ONE_PIECE -> "Midi Slip Dress"
            GarmentSlot.ACCESSORY -> "Minimalist Watch"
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
        isDraft: Boolean = false,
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
        isDraft = isDraft,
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
