package com.fitfolio.feature.wardrobe

import android.net.Uri
import com.fitfolio.core.database.backup.BackupExportResult
import com.fitfolio.core.database.backup.BackupManifest
import com.fitfolio.core.database.backup.BackupRestoreResult
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.feature.wardrobe.di.BackupStreamGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal class FakeWardrobe1DRepository(
    initialGarments: List<Garment> = emptyList(),
    initialEdges: List<PairEdge> = emptyList(),
    initialWeather: WeatherContext? = WeatherContext(
        tempC = 20.0,
        precipProb = 0.0,
        humidity = 45.0,
        fetchedAtEpochMs = 1_000L,
    ),
    initialWoreCount: Int = 0,
) : WardrobeRepository {

    val garmentsFlow = MutableStateFlow(initialGarments)
    val pairEdgesFlow = MutableStateFlow(initialEdges)
    val woreCountFlow = MutableStateFlow(initialWoreCount)
    val weatherFlow = MutableStateFlow(initialWeather)
    val colorProfilesFlow = MutableStateFlow<List<UserColorProfile>>(emptyList())
    val recentLogsFlow = MutableStateFlow<List<OutfitLog>>(emptyList())
    val tripPacksFlow = MutableStateFlow<List<TripPack>>(emptyList())

    val deletedIds = mutableListOf<String>()
    val upsertedGarments = mutableListOf<Garment>()
    var didLaundryCalls = 0
    val cleanNowIds = mutableListOf<String>()

    override fun observeGarments(): Flow<List<Garment>> = garmentsFlow

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { it.isAvailable && !it.isOnCooldown(nowEpochMs) } }

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garmentsFlow.value

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { it.isAvailable && !it.isOnCooldown(nowEpochMs) }

    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
        garmentsFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
        upsertedGarments.add(garment)
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == garment.id } + garment
    }

    override suspend fun deleteGarment(id: String) {
        deletedIds.add(id)
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == id }
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {
        garmentsFlow.value = garmentsFlow.value.map {
            if (it.id == id) it.copy(stockCount = stockCount) else it
        }
    }

    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? = null
    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = emptyList()
    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {}

    override suspend fun markDidLaundry() {
        didLaundryCalls += 1
        garmentsFlow.value = TasteGraphEngine.markDidLaundry(garmentsFlow.value)
    }

    override suspend fun markCleanNow(garmentId: String) {
        cleanNowIds.add(garmentId)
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

    override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = recentLogsFlow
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
}

internal class FakeBackupStreamGateway : BackupStreamGateway {
    var nextExportResult: Result<BackupExportResult> = Result.success(
        BackupExportResult(
            manifest = BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_700_000_000_000L,
                dbSha256 = "0".repeat(64),
                cutoutChecksums = emptyMap(),
            ),
            cutoutCount = 4,
            dbBytes = 16_384L,
        ),
    )
    var nextRestoreResult: Result<BackupRestoreResult> = Result.success(
        BackupRestoreResult(
            manifest = BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_700_000_000_000L,
                dbSha256 = "0".repeat(64),
                cutoutChecksums = emptyMap(),
            ),
            restoredCutouts = 4,
        ),
    )
    val exportedUris = mutableListOf<Uri>()
    val restoredUris = mutableListOf<Uri>()

    override suspend fun exportToUri(destinationUri: Uri, nowEpochMs: Long): BackupExportResult {
        exportedUris.add(destinationUri)
        return nextExportResult.getOrThrow()
    }

    override suspend fun restoreFromUri(sourceUri: Uri): BackupRestoreResult {
        restoredUris.add(sourceUri)
        return nextRestoreResult.getOrThrow()
    }
}

internal object Wardrobe1DFixtures {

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
        occasions: Set<OccasionLane> = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.DATE, OccasionLane.OUTING),
        isVersatileBridge: Boolean = false,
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
        stockCount = stockCount,
        inLaundry = inLaundry,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
    )

    fun seedCloset(): List<Garment> = listOf(
        garment("t_blk", "Black Tee Pack", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2, stockCount = 3),
        garment("t_laundry", "Navy Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, inLaundry = true, cooldownUntilEpochMs = 5_000_000L),
        garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, fabric = FabricClass.WOOL),
        garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true),
        garment("t_gym", "Gym Tank", GarmentSlot.TOP, primaryColor = ColorBucket.CHARCOAL, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
    )
}
