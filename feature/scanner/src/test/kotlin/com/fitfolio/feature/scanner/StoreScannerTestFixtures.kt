package com.fitfolio.feature.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.feature.scanner.di.StoreScannerGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.sqrt

internal class FakeScannerRepository(
    initialGarments: List<Garment> = emptyList(),
    initialEmbeddings: List<GarmentEmbedding> = emptyList(),
    initialEdges: List<PairEdge> = emptyList(),
    initialColorProfiles: List<UserColorProfile> = emptyList(),
    initialWeather: WeatherContext? = WeatherContext(
        tempC = 21.0,
        precipProb = 0.0,
        humidity = 45.0,
        fetchedAtEpochMs = 1_000L,
    ),
    initialWoreCount: Int = 10,
    initialTasteModel: UserTasteModelState? = null,
    initialWishlistItems: List<StoreWishlistItem> = emptyList(),
    private val storagePaths: StoragePaths? = null,
) : WardrobeRepository {

    val garmentsFlow = MutableStateFlow(initialGarments)
    val embeddings = initialEmbeddings.toMutableList()
    val pairEdgesFlow = MutableStateFlow(initialEdges)
    val weatherFlow = MutableStateFlow(initialWeather)
    val colorProfilesFlow = MutableStateFlow(initialColorProfiles)
    val woreCountFlow = MutableStateFlow(initialWoreCount)
    val tasteModelFlow = MutableStateFlow(initialTasteModel)
    val wishlistFlow = MutableStateFlow(initialWishlistItems)

    var saveTasteModelCalls: Int = 0
        private set
    var upsertGarmentCalls: Int = 0
        private set
    var saveEmbeddingCalls: Int = 0
        private set
    var recordRatingCalls: Int = 0
        private set
    var promoteWishlistCalls: Int = 0
        private set
    var deleteWishlistCalls: Int = 0
        private set

    override fun observeGarments(): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filterNot { it.isDraft } }

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { !it.isDraft && it.isAvailable && !it.isOnCooldown(nowEpochMs) } }

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filterNot { it.isDraft }

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { !it.isDraft && it.isAvailable && !it.isOnCooldown(nowEpochMs) }

    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
        garmentsFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
        upsertGarmentCalls++
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == garment.id } + garment
        if (embeddingFp16 != null) {
            embeddings.removeAll { it.garmentId == garment.id }
            embeddings.add(GarmentEmbedding(garment.id, embeddingFp16))
        }
    }

    override suspend fun deleteGarment(id: String) {
        garmentsFlow.value = garmentsFlow.value.filterNot { it.id == id }
        embeddings.removeAll { it.garmentId == id }
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {}
    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? =
        embeddings.firstOrNull { it.garmentId == id }

    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddings.toList()
    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {
        saveEmbeddingCalls++
        embeddings.removeAll { it.garmentId == embedding.garmentId }
        embeddings.add(embedding)
    }

    override suspend fun markDidLaundry() {}
    override suspend fun markCleanNow(garmentId: String) {}
    override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}
    override fun observePairEdges(): Flow<List<PairEdge>> = pairEdgesFlow
    override suspend fun getAllPairEdges(): List<PairEdge> = pairEdgesFlow.value
    override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? = null
    override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = emptyFlow()
    override fun observeTotalWoreCount(): Flow<Int> = woreCountFlow
    override suspend fun getTotalWoreCount(): Int = woreCountFlow.value
    override suspend fun recordWoreThis(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
    override suspend fun recordSwapOnePiece(topId: String, bottomId: String, footwearId: String, layerId: String?, swappedSlot: GarmentSlot, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, keptPairBonus: Double, nowEpochMs: Long) {}
    override suspend fun recordNeverPair(itemId1: String, itemId2: String, topId: String?, bottomId: String?, footwearId: String?, layerId: String?, lane: OccasionLane?, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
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

    override fun observeTripPacks(): Flow<List<TripPack>> = emptyFlow()
    override suspend fun getTripPack(id: String): TripPack? = null
    override suspend fun saveTripPack(tripPack: TripPack) {}
    override suspend fun deleteTripPack(id: String) {}

    override fun observeWishlistItems(): Flow<List<StoreWishlistItem>> = wishlistFlow
    override suspend fun getWishlistItems(): List<StoreWishlistItem> = wishlistFlow.value
    override suspend fun getWishlistItem(id: String): StoreWishlistItem? =
        wishlistFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertWishlistItem(item: StoreWishlistItem) {
        CutoutPathValidator.validateRelativeWishlistPath(item.cutoutPath, allowEmpty = true)
        if (item.embeddingFp16.isNotEmpty()) {
            require(item.embeddingFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
                "Expected empty or ${Float16Codec.EMBEDDING_BYTE_SIZE}-byte fp16 embedding"
            }
        }
        wishlistFlow.value = listOf(item) + wishlistFlow.value.filterNot { it.id == item.id }
    }

    override suspend fun deleteWishlistItem(id: String) {
        deleteWishlistCalls++
        val existing = wishlistFlow.value.firstOrNull { it.id == id }
        wishlistFlow.value = wishlistFlow.value.filterNot { it.id == id }
        val paths = storagePaths
        if (existing != null && existing.cutoutPath.isNotEmpty() && paths != null) {
            runCatching {
                CutoutPathValidator.resolveWishlistFile(paths.wishlistDir, existing.cutoutPath)
            }.getOrNull()?.takeIf { it.exists() }?.delete()
        }
    }

    override suspend fun promoteWishlistItemToCloset(wishlistId: String, name: String): Garment? {
        promoteWishlistCalls++
        val item = wishlistFlow.value.firstOrNull { it.id == wishlistId } ?: return null
        val newGarmentId = "g_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val paths = storagePaths
        val targetCutoutName = if (item.cutoutPath.isNotEmpty() && paths != null) {
            val src = CutoutPathValidator.resolveWishlistFile(paths.wishlistDir, item.cutoutPath)
            if (!src.exists() || !src.isFile) {
                throw IllegalStateException("Missing wishlist cutout file: ${item.cutoutPath}")
            }
            paths.cutoutsDir.mkdirs()
            val fileName = CutoutPathValidator.extractWishlistFilename(item.cutoutPath)
            val dst = CutoutPathValidator.resolveCutoutFile(paths.cutoutsDir, fileName)
            if (dst.exists()) {
                dst.delete()
            }
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = true)
                if (!src.delete()) {
                    dst.delete()
                    throw IllegalStateException("Failed to delete source wishlist cutout $fileName")
                }
            }
            fileName
        } else {
            ""
        }

        val preset = CategoryDefaults.findBySubCategory(item.subCategory)
        val promoted = Garment(
            id = newGarmentId,
            name = name.trim().ifBlank { item.subCategory },
            slot = item.slot,
            subCategory = item.subCategory,
            primaryColor = item.primaryColor,
            lightnessTier = item.lightnessTier,
            formality = item.formality,
            fit = item.fit,
            pattern = GarmentPattern.SOLID,
            fabric = item.fabric,
            warmth = item.warmth,
            occasions = item.occasions,
            isVersatileBridge = preset?.isVersatileBridge ?: false,
            rainSensitive = preset?.rainSensitive ?: false,
            imageCutoutPath = targetCutoutName,
            wearLimit = preset?.wearLimit ?: 1,
            createdAtEpochMs = item.addedEpochMs,
            isDraft = false,
        )

        if (item.embeddingFp16.isNotEmpty()) {
            embeddings.removeAll { it.garmentId == promoted.id }
            embeddings.add(GarmentEmbedding(promoted.id, item.embeddingFp16))
        }
        garmentsFlow.value = garmentsFlow.value + promoted
        wishlistFlow.value = wishlistFlow.value.filterNot { it.id == wishlistId }
        return promoted
    }

    override fun observeUserTasteModel(): Flow<UserTasteModelState?> = tasteModelFlow
    override suspend fun getUserTasteModel(): UserTasteModelState? = tasteModelFlow.value
    override suspend fun saveUserTasteModel(state: UserTasteModelState) {
        saveTasteModelCalls++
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
        recordRatingCalls++
    }
}

internal class FakeStoreScannerGateway : StoreScannerGateway {
    val analysisByUri = LinkedHashMap<Uri, Result<EphemeralGarmentAnalysis>>()
    var defaultAnalysis: Result<EphemeralGarmentAnalysis>? = null
    val hangTagByUri = LinkedHashMap<Uri, Result<CareTagInfo>>()
    var framingAssessmentHandler: (Bitmap) -> MirrorFramingAssessment = {
        MirrorFramingAssessment(isFullBodyVisible = false, confidence = 0f)
    }
    var mirrorCheckHandler: (Bitmap, List<Garment>, List<GarmentEmbedding>, ScoringContext) -> LiveMirrorCheckResult =
        { _, _, _, _ -> LiveMirrorCheckResult() }
    val mirrorCheckUriResults = LinkedHashMap<Uri, Result<LiveMirrorCheckResult>>()
    val deletedTempFiles = mutableListOf<File?>()
    var nextCaptureFile: File = File("fake_store_capture.jpg")

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        CameraTempFileHelper.CameraCaptureTarget(nextCaptureFile, Uri.fromFile(nextCaptureFile))

    override fun deleteTempFile(file: File?) {
        deletedTempFiles.add(file)
    }

    override suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis {
        val result = analysisByUri[sourceUri] ?: defaultAnalysis
            ?: Result.failure(IllegalArgumentException("No fake analysis registered for $sourceUri"))
        return result.getOrThrow()
    }

    override suspend fun scanHangTag(sourceUri: Uri): CareTagInfo =
        hangTagByUri[sourceUri]?.getOrThrow() ?: CareTagInfo()

    override suspend fun assessMirrorFraming(bitmap: Bitmap): MirrorFramingAssessment =
        framingAssessmentHandler(bitmap)

    override suspend fun analyzeMirrorCheck(
        bitmap: Bitmap,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult = mirrorCheckHandler(bitmap, closetGarments, closetEmbeddings, scoringContext)

    override suspend fun analyzeMirrorCheckFromUri(
        sourceUri: Uri,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult =
        mirrorCheckUriResults[sourceUri]?.getOrThrow() ?: LiveMirrorCheckResult()
}

internal class FakeScannerModelManager(
    initialStatus: MlModelsStatus = MlModelsStatus(visionReady = false),
) : ModelManager {
    private val _status = MutableStateFlow(initialStatus)
    override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

    var wifiDownloadRequests = 0
    var cancelRequests = 0

    override fun refreshStatus() {}
    override fun getActiveVisionModelKind(): ModelKind = _status.value.activeVisionKind
    override fun setActiveVisionModelKind(kind: ModelKind) {
        _status.value = _status.value.copy(activeVisionKind = kind)
    }

    override fun isModelPresentOnDisk(kind: ModelKind): Boolean = _status.value.visionReady
    override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
    override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID {
        wifiDownloadRequests++
        _status.value = _status.value.copy(
            activeVisionKind = visionKind,
            downloadState = ModelDownloadState.QUEUED_WIFI,
            statusMessage = "Queued Wi-Fi download",
        )
        return UUID.randomUUID()
    }

    override fun cancelDownloads() {
        cancelRequests++
        _status.value = _status.value.copy(downloadState = ModelDownloadState.NOT_DOWNLOADED)
    }

    override fun deleteDownloadedModels() {
        _status.value = _status.value.copy(visionReady = false, outfitSplitterReady = false)
    }
}

internal object StoreScannerFixtures {
    fun makeGarment(
        id: String,
        name: String,
        slot: GarmentSlot,
        subCategory: String = when (slot) {
            GarmentSlot.TOP -> "Solid Crewneck Tee"
            GarmentSlot.BOTTOM -> "Straight-Fit Trousers"
            GarmentSlot.FOOTWEAR -> "Minimalist Sneaker"
            GarmentSlot.LAYER -> "Overshirt/Shacket"
            GarmentSlot.ONE_PIECE -> "Dress"
            GarmentSlot.ACCESSORY -> "Watch"
        },
        primaryColor: ColorBucket = ColorBucket.BLACK,
        secondaryColor: ColorBucket? = null,
        formality: Int = 3,
        fit: GarmentFit = GarmentFit.REGULAR,
        pattern: GarmentPattern = GarmentPattern.SOLID,
        fabric: FabricClass = when (slot) {
            GarmentSlot.TOP -> FabricClass.COTTON_KNIT
            GarmentSlot.BOTTOM -> FabricClass.CHINO_TWILL
            GarmentSlot.FOOTWEAR -> FabricClass.LEATHER_SUEDE
            GarmentSlot.LAYER -> FabricClass.CHINO_TWILL
            GarmentSlot.ONE_PIECE -> FabricClass.COTTON_KNIT
            GarmentSlot.ACCESSORY -> FabricClass.LEATHER_SUEDE
        },
        warmth: WarmthTier = WarmthTier.LIGHT,
        occasions: Set<OccasionLane> = setOf(
            OccasionLane.COLLEGE,
            OccasionLane.REGULAR,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        ),
        isVersatileBridge: Boolean = slot == GarmentSlot.FOOTWEAR || slot == GarmentSlot.ACCESSORY,
        inLaundry: Boolean = false,
        cooldownUntilEpochMs: Long = 0L,
        isAvailable: Boolean = true,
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
        inLaundry = inLaundry,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        isAvailable = isAvailable,
        isDraft = isDraft,
    )

    fun makeWishlistItem(
        id: String = "wish_1",
        slot: GarmentSlot = GarmentSlot.LAYER,
        subCategory: String = when (slot) {
            GarmentSlot.TOP -> "Casual Solid Shirt"
            GarmentSlot.BOTTOM -> "Straight-Fit Trousers"
            GarmentSlot.LAYER -> "Overshirt/Shacket"
            GarmentSlot.FOOTWEAR -> "Minimalist Sneaker"
            GarmentSlot.ONE_PIECE -> "Dress"
            GarmentSlot.ACCESSORY -> "Watch"
        },
        primaryColor: ColorBucket = ColorBucket.OLIVE,
        formality: Int = 3,
        warmth: WarmthTier = WarmthTier.MID,
        fit: GarmentFit = GarmentFit.RELAXED_OVERSIZED,
        fabric: FabricClass = FabricClass.CHINO_TWILL,
        occasions: Set<OccasionLane> = setOf(
            OccasionLane.REGULAR,
            OccasionLane.COLLEGE,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        ),
        cutoutPath: String = "",
        embeddingFp16: ByteArray = ByteArray(0),
        priceNote: String? = "$55",
        brandNote: String? = "COS",
        addedEpochMs: Long = 10_000L,
        lastVersatilityPct: Int = 80,
        lastNewOutfitsCount: Int = 10,
    ): StoreWishlistItem = StoreWishlistItem(
        id = id,
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        lightnessTier = primaryColor.defaultLightness,
        formality = formality,
        warmth = warmth,
        fit = fit,
        fabric = fabric,
        occasions = occasions,
        cutoutPath = cutoutPath,
        embeddingFp16 = embeddingFp16,
        priceNote = priceNote,
        brandNote = brandNote,
        addedEpochMs = addedEpochMs,
        lastVersatilityPct = lastVersatilityPct,
        lastNewOutfitsCount = lastNewOutfitsCount,
    )

    /**
     * Builds a rich closet with 5 bottoms x 4 footwears = 20 high-scoring (`>= 82`) combinations
     * for a crisp neutral top, including items currently in laundry cooldown.
     */
    fun largeClosetWithLaundry(): List<Garment> = listOf(
        makeGarment("t_black_1", "Black Boxy Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2),
        makeGarment("t_black_2", "Black Heavy Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2),
        makeGarment("t_black_3", "Black Waffle Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2),
        makeGarment("t_white_1", "White Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 2),

        makeGarment("b_blk_1", "Black Straight Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, formality = 3),
        makeGarment("b_nvy_1", "Navy Straight Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.NAVY, formality = 3),
        makeGarment(
            "b_denim_laundry",
            "Dark Indigo Jeans (Laundry)",
            GarmentSlot.BOTTOM,
            subCategory = "Straight/Slim Jeans",
            primaryColor = ColorBucket.DARK_DENIM,
            fabric = FabricClass.DENIM,
            formality = 3,
            inLaundry = true,
            cooldownUntilEpochMs = 9_999_999L,
        ),
        makeGarment("b_charcoal", "Charcoal Pleated Pants", GarmentSlot.BOTTOM, primaryColor = ColorBucket.CHARCOAL, formality = 3),
        makeGarment("b_olive", "Olive Twill Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.OLIVE, formality = 3),

        makeGarment("s_white_1", "White Court Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
        makeGarment("s_white_2", "Off-White Retro Trainers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3),
        makeGarment("s_black_1", "Black Leather Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, formality = 3),
        makeGarment(
            "s_gray_laundry",
            "Gray Suede Runners (Cooldown)",
            GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.LIGHT_GRAY,
            formality = 3,
            cooldownUntilEpochMs = 8_000_000L,
        ),
    )

    fun mixedClosetWithOnePieceAndAccessory(): List<Garment> = largeClosetWithLaundry() + listOf(
        makeGarment(
            id = "op_navy",
            name = "Navy Midi Dress",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.NAVY,
            formality = 3,
        ),
        makeGarment(
            id = "l_beige",
            name = "Beige Linen Overshirt",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.BEIGE_KHAKI,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
        ),
        makeGarment(
            id = "acc_watch",
            name = "Black Leather Watch",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            primaryColor = ColorBucket.BLACK,
            formality = 3,
            isVersatileBridge = true,
        ),
    )

    /**
     * Produces a deterministic 768-dim L2-normalized vector at exact target cosine similarity [cos]
     * relative to canonical basis vector `e_0` (`[1, 0, 0, ...]`).
     */
    fun vectorAtCosineFromBasis0(cos: Float): FloatArray {
        val clamped = cos.coerceIn(-1f, 1f)
        val sin = sqrt(maxOf(0.0, 1.0 - clamped.toDouble() * clamped.toDouble())).toFloat()
        return FloatArray(Float16Codec.EMBEDDING_DIMENSIONS).apply {
            this[0] = clamped
            this[1] = sin
        }
    }

    fun defaultColorProfiles(): List<UserColorProfile> = listOf(
        UserColorProfile(ColorBucket.BLACK, faceModifier = 0.8),
        UserColorProfile(ColorBucket.WHITE, faceModifier = 0.8),
        UserColorProfile(ColorBucket.NAVY, faceModifier = 0.8),
    )

    fun inMemoryWebpBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.DKGRAY)
        val out = ByteArrayOutputStream()
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        bmp.compress(format, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
