package com.fitfolio.testutil

import android.content.Context
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

internal object AppAgentTestFixtures {

    val fixedNowMs: Long = 1_800_000_000_000L

    fun createSeededRepo(
        weather: WeatherContext = WeatherContext(tempC = 22.0, precipProb = 80.0),
        forecasts: List<DailyWeatherForecast> = listOf(
            DailyWeatherForecast(dateIso = "2026-12-11", tempMinC = 14.0, tempMaxC = 21.0, precipProbPct = 75),
            DailyWeatherForecast(dateIso = "2026-12-12", tempMinC = 15.0, tempMaxC = 22.0, precipProbPct = 20),
            DailyWeatherForecast(dateIso = "2026-12-13", tempMinC = 16.0, tempMaxC = 23.0, precipProbPct = 10),
        ),
    ): FakeAppWardrobeRepository {
        val dayMs = 24L * 60L * 60L * 1000L
        val dormantCreatedMs = fixedNowMs - (45L * dayMs)
        val repo = FakeAppWardrobeRepository(
            initialWeather = weather,
            initialForecasts = forecasts,
        )
        repo.garments.addAll(
            listOf(
                Garment(
                    id = "top_linen",
                    name = "White Linen Shirt",
                    slot = GarmentSlot.TOP,
                    subCategory = "Oxford Button-Down",
                    primaryColor = ColorBucket.WHITE,
                    lightnessTier = LightnessTier.LIGHT,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.OXFORD_POPLIN,
                    warmth = WarmthTier.LIGHT,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
                    totalWears = 12,
                    createdAtEpochMs = fixedNowMs - (20L * dayMs),
                ),
                Garment(
                    id = "top_chambray_wash",
                    name = "Chambray Work Shirt",
                    slot = GarmentSlot.TOP,
                    subCategory = "Oxford Button-Down",
                    primaryColor = ColorBucket.MID_DENIM,
                    lightnessTier = LightnessTier.MID,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.OXFORD_POPLIN,
                    warmth = WarmthTier.LIGHT,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
                    cooldownUntilEpochMs = fixedNowMs + (3L * dayMs),
                    isVersatileBridge = true,
                    totalWears = 18,
                    createdAtEpochMs = fixedNowMs - (20L * dayMs),
                ),
                Garment(
                    id = "top_dormant_olive",
                    name = "Olive Knit Polo",
                    slot = GarmentSlot.TOP,
                    subCategory = "Polo Shirt",
                    primaryColor = ColorBucket.OLIVE,
                    lightnessTier = LightnessTier.MID,
                    formality = 3,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.COTTON_KNIT,
                    warmth = WarmthTier.LIGHT,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.OUTING, OccasionLane.COLLEGE),
                    totalWears = 0,
                    createdAtEpochMs = dormantCreatedMs,
                ),
                Garment(
                    id = "bot_chinos",
                    name = "Navy Pleated Chinos",
                    slot = GarmentSlot.BOTTOM,
                    subCategory = "Chinos",
                    primaryColor = ColorBucket.NAVY,
                    lightnessTier = LightnessTier.DARK,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.CHINO_TWILL,
                    warmth = WarmthTier.MID,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
                    totalWears = 10,
                    createdAtEpochMs = dormantCreatedMs,
                ),
                Garment(
                    id = "layer_cream",
                    name = "Cream Overshirt",
                    slot = GarmentSlot.LAYER,
                    subCategory = "Overshirt/Shacket",
                    primaryColor = ColorBucket.OFF_WHITE_CREAM,
                    lightnessTier = LightnessTier.LIGHT,
                    formality = 3,
                    fit = GarmentFit.RELAXED_OVERSIZED,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.CHINO_TWILL,
                    warmth = WarmthTier.MID,
                    isVersatileBridge = true,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
                    totalWears = 0,
                    createdAtEpochMs = dormantCreatedMs,
                ),
                Garment(
                    id = "shoe_sneakers",
                    name = "White Leather Sneakers",
                    slot = GarmentSlot.FOOTWEAR,
                    subCategory = "Low-Top Sneakers",
                    primaryColor = ColorBucket.WHITE,
                    lightnessTier = LightnessTier.LIGHT,
                    formality = 2,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.LEATHER_DRESS,
                    warmth = WarmthTier.LIGHT,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.GYM),
                ),
                Garment(
                    id = "shoe_loafers",
                    name = "Brown Leather Loafers",
                    slot = GarmentSlot.FOOTWEAR,
                    subCategory = "Loafers",
                    primaryColor = ColorBucket.BROWN_TAN,
                    lightnessTier = LightnessTier.MID,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.LEATHER_DRESS,
                    warmth = WarmthTier.LIGHT,
                    rainSensitive = false,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.DATE, OccasionLane.OUTING),
                ),
                Garment(
                    id = "shoe_suede",
                    name = "Sand Suede Chelsea Boots",
                    slot = GarmentSlot.FOOTWEAR,
                    subCategory = "Chelsea Boots",
                    primaryColor = ColorBucket.BEIGE_KHAKI,
                    lightnessTier = LightnessTier.LIGHT,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.LEATHER_SUEDE,
                    warmth = WarmthTier.MID,
                    rainSensitive = true,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.DATE),
                ),
                Garment(
                    id = "shoe_rain_boots",
                    name = "Black Weatherproof Boots",
                    slot = GarmentSlot.FOOTWEAR,
                    subCategory = "Chelsea Boots",
                    primaryColor = ColorBucket.BLACK,
                    lightnessTier = LightnessTier.DARK,
                    formality = 4,
                    fit = GarmentFit.REGULAR,
                    pattern = GarmentPattern.SOLID,
                    fabric = FabricClass.LEATHER_DRESS,
                    warmth = WarmthTier.MID,
                    rainSensitive = false,
                    occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
                ),
            ),
        )
        repo.colorProfiles.add(
            UserColorProfile(
                colorBucket = ColorBucket.WHITE,
                faceModifier = 1.0,
                source = ColorProfileSource.USER_OVERRIDE,
            ),
        )
        repo.pairEdges.add(
            PairEdge(
                itemAId = "bot_chinos",
                itemBId = "top_chambray_wash",
                pairWearCount = 6,
                affinityScore = 1.8,
            ),
        )
        repo.plannedOutfits["2026-12-10"] = PlannedOutfit(
            dateIso = "2026-12-10",
            lane = OccasionLane.COLLEGE,
            topId = "top_linen",
            bottomId = "bot_chinos",
            footwearId = "shoe_suede",
            layerId = "layer_cream",
        )
        return repo
    }

    fun createOfflineAgent(
        context: Context,
        repo: FakeAppWardrobeRepository,
    ): AtelierAgent {
        val fakeModelManager = object : ModelManager {
            private val _status = MutableStateFlow(MlModelsStatus(edgeAiEnabled = false))
            override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()
            override fun refreshStatus() {}
            override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_Q4F16
            override fun setActiveVisionModelKind(kind: ModelKind) {}
            override fun hasCompletedModelOnboarding(): Boolean = true
            override fun setModelOnboardingCompleted(completed: Boolean) {}
            override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false
            override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
            override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID =
                UUID.randomUUID()
            override fun cancelDownloads() {}
            override fun deleteDownloadedModels() {}
        }
        val liteRtClient = LiteRtLmGenAiClient(context, fakeModelManager)
        val offlineAdvisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability = EdgeAiCapability.DISABLED_BY_USER
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(
                    lane = OccasionLane.REGULAR,
                    requestedDays = 3,
                    precipProb = 75.0,
                    targetTempC = 17.0,
                    summary = "3-day rainy capsule plan.",
                )
            override suspend fun generateStylingTip(
                outfit: OutfitCandidate,
                context: ScoringContext,
            ): StylingTipResult? = null
        }
        val noopNeuralScorer = object : NeuralCompatibilityScorer {
            override val isModelLoaded: Boolean = false
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ) = null
        }
        return AtelierAgent(
            wardrobeRepository = repo,
            liteRtLmClient = liteRtClient,
            edgeAiAdvisor = offlineAdvisor,
            neuralScorer = noopNeuralScorer,
        )
    }
}

internal class FakeAppWardrobeRepository(
    initialWeather: WeatherContext? = null,
    initialForecasts: List<DailyWeatherForecast> = emptyList(),
) : WardrobeRepository {

    val garments = mutableListOf<Garment>()
    val embeddings = mutableListOf<GarmentEmbedding>()
    val pairEdges = mutableListOf<PairEdge>()
    val colorProfiles = mutableListOf<UserColorProfile>()
    var weather: WeatherContext? = initialWeather
    var forecasts: List<DailyWeatherForecast> = initialForecasts
    val plannedOutfits = mutableMapOf<String, PlannedOutfit>()
    val tripPacks = mutableMapOf<String, TripPack>()
    val favoriteOutfits = mutableMapOf<String, FavoriteOutfit>()
    val wishlist = mutableMapOf<String, StoreWishlistItem>()
    val tasteRules = mutableListOf<TasteRule>()
    val agentBriefings = mutableListOf<AgentBriefing>()
    var tasteModel: UserTasteModelState? = null
    var totalWoreCount: Int = 10

    val writeCallCount = AtomicInteger(0)
    val markedCleanIds = mutableListOf<String>()

    override fun observeGarments(): Flow<List<Garment>> = flowOf(garments.toList())

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        flowOf(garments.filter { !it.isOnCooldown(nowEpochMs) && !it.isDraft })

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garments.toList()

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garments.filter { !it.isOnCooldown(nowEpochMs) && !it.isDraft }

    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
        garments.firstOrNull { it.id == id }

    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun deleteGarment(id: String) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? =
        embeddings.firstOrNull { it.garmentId == id }

    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddings.toList()

    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun markDidLaundry() {
        writeCallCount.incrementAndGet()
    }

    override suspend fun markCleanNow(garmentId: String) {
        writeCallCount.incrementAndGet()
        markedCleanIds.add(garmentId)
        val idx = garments.indexOfFirst { it.id == garmentId }
        if (idx >= 0) {
            garments[idx] = garments[idx].copy(cooldownUntilEpochMs = 0L)
        }
    }

    override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}

    override fun observePairEdges(): Flow<List<PairEdge>> = flowOf(pairEdges.toList())

    override suspend fun getAllPairEdges(): List<PairEdge> = pairEdges.toList()

    override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? =
        pairEdges.firstOrNull {
            (it.itemAId == itemId1 && it.itemBId == itemId2) ||
                (it.itemAId == itemId2 && it.itemBId == itemId1)
        }

    override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = flowOf(emptyList())

    override fun observeTotalWoreCount(): Flow<Int> = flowOf(totalWoreCount)

    override suspend fun getTotalWoreCount(): Int = totalWoreCount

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
        writeCallCount.incrementAndGet()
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
        writeCallCount.incrementAndGet()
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
        writeCallCount.incrementAndGet()
    }

    override fun observeColorProfiles(): Flow<List<UserColorProfile>> = flowOf(colorProfiles.toList())

    override suspend fun getColorProfiles(): List<UserColorProfile> = colorProfiles.toList()

    override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {
        writeCallCount.incrementAndGet()
    }

    override fun observeWeather(): Flow<WeatherContext?> = flowOf(weather)

    override suspend fun getWeather(): WeatherContext? = weather

    override suspend fun saveWeather(weather: WeatherContext) {
        writeCallCount.incrementAndGet()
    }

    override fun observeWeeklyForecastCache(): Flow<List<DailyWeatherForecast>> = flowOf(forecasts)

    override suspend fun getWeeklyForecastCache(): List<DailyWeatherForecast> = forecasts

    override suspend fun saveWeeklyForecastCache(forecasts: List<DailyWeatherForecast>) {
        writeCallCount.incrementAndGet()
    }

    override fun observeTripPacks(): Flow<List<TripPack>> = flowOf(tripPacks.values.toList())

    override suspend fun getTripPack(id: String): TripPack? = tripPacks[id]

    override suspend fun saveTripPack(tripPack: TripPack) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun deleteTripPack(id: String) {
        writeCallCount.incrementAndGet()
    }

    override fun observePlannedOutfits(): Flow<List<PlannedOutfit>> = flowOf(plannedOutfits.values.toList())

    override suspend fun getPlannedOutfits(): List<PlannedOutfit> = plannedOutfits.values.toList()

    override suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? = plannedOutfits[dateIso]

    override suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun deletePlannedOutfit(dateIso: String) {
        writeCallCount.incrementAndGet()
    }

    override fun observeFavoriteOutfits(): Flow<List<FavoriteOutfit>> = flowOf(favoriteOutfits.values.toList())

    override suspend fun getFavoriteOutfits(): List<FavoriteOutfit> = favoriteOutfits.values.toList()

    override suspend fun getFavoriteOutfit(id: String): FavoriteOutfit? = favoriteOutfits[id]

    override suspend fun upsertFavoriteOutfit(favoriteOutfit: FavoriteOutfit) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun deleteFavoriteOutfit(id: String) {
        writeCallCount.incrementAndGet()
    }

    override fun observeWishlistItems(): Flow<List<StoreWishlistItem>> = flowOf(wishlist.values.toList())

    override suspend fun getWishlistItems(): List<StoreWishlistItem> = wishlist.values.toList()

    override suspend fun getWishlistItem(id: String): StoreWishlistItem? = wishlist[id]

    override suspend fun upsertWishlistItem(item: StoreWishlistItem) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun deleteWishlistItem(id: String) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun getUserTasteModel(): UserTasteModelState? = tasteModel

    override suspend fun saveUserTasteModel(state: UserTasteModelState) {
        writeCallCount.incrementAndGet()
    }

    override suspend fun getTasteRules(): List<TasteRule> = tasteRules.toList()

    override suspend fun getActiveTasteRules(): List<TasteRule> = tasteRules.filter { it.isActive }

    override suspend fun getAgentBriefings(): List<AgentBriefing> = agentBriefings.toList()

    override suspend fun getPendingAgentBriefings(): List<AgentBriefing> =
        agentBriefings.filter { it.status == AgentBriefingStatus.PENDING }
}
