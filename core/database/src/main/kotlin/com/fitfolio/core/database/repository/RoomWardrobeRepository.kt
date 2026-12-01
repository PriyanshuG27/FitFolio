package com.fitfolio.core.database.repository

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.fitfolio.core.database.FitFolioDatabase
import com.fitfolio.core.database.FitFolioDatabaseManager
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.mapper.toDomain
import com.fitfolio.core.database.mapper.toEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Room 3 backed [WardrobeRepository] enforcing atomic write transactions, canonical
 * pairwise graph keys, multi-pack `stock_count` cooldown rotation, and safe cutout cleanup.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomWardrobeRepository(
    private val databaseManager: FitFolioDatabaseManager,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : WardrobeRepository {

    private fun db(): FitFolioDatabase = databaseManager.currentDatabase()

    override fun observeGarments(): Flow<List<Garment>> =
        databaseManager.generation.flatMapLatest {
            db().garmentDao().observeAllRows().map { rows ->
                val now = clockMs()
                rows.map { it.toDomain(now) }
            }
        }

    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        databaseManager.generation.flatMapLatest {
            db().garmentDao().observeAvailableRows(nowEpochMs).map { rows ->
                rows.map { it.toDomain(nowEpochMs) }
            }
        }

    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> =
        db().garmentDao().getAllRows().map { it.toDomain(nowEpochMs) }

    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        db().garmentDao().getAvailableRows(nowEpochMs).map { it.toDomain(nowEpochMs) }

    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
        db().garmentDao().getRowById(id)?.toDomain(nowEpochMs)

    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
        CutoutPathValidator.validateRelativeCutoutName(garment.imageCutoutPath, allowEmpty = true)
        if (embeddingFp16 != null) {
            require(embeddingFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
                "Expected ${Float16Codec.EMBEDDING_BYTE_SIZE}-byte fp16 embedding"
            }
        }
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val dao = database.garmentDao()
                val preservedEmbedding = embeddingFp16 ?: dao.getEmbedding(garment.id)
                dao.upsert(garment.toEntity(embeddingFp16 = preservedEmbedding))
            }
        }
    }

    override suspend fun deleteGarment(id: String) {
        val database = db()
        var cutoutPathToRemove = ""
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val garmentDao = database.garmentDao()
                val existing = garmentDao.getRowById(id)
                cutoutPathToRemove = existing?.imageCutoutPath.orEmpty()
                database.itemPairDao().deleteForGarment(id)
                garmentDao.deleteById(id)
            }
        }
        if (cutoutPathToRemove.isNotEmpty()) {
            val file = runCatching {
                CutoutPathValidator.resolveCutoutFile(databaseManager.storagePaths.cutoutsDir, cutoutPathToRemove)
            }.getOrNull()
            if (file != null && file.exists()) {
                file.delete()
            }
        }
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {
        require(stockCount >= 1) { "stockCount must be >= 1, got $stockCount" }
        db().garmentDao().updateStockCount(id, stockCount)
    }

    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? {
        val bytes = db().garmentDao().getEmbedding(id) ?: return null
        return GarmentEmbedding(garmentId = id, vectorFp16 = bytes)
    }

    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> =
        db().garmentDao().getAllEmbeddings().map { it.toDomain() }

    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {
        require(embedding.vectorFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
            "Expected ${Float16Codec.EMBEDDING_BYTE_SIZE}-byte fp16 embedding"
        }
        db().garmentDao().updateEmbedding(embedding.garmentId, embedding.vectorFp16)
    }

    override suspend fun markDidLaundry() {
        db().garmentDao().markDidLaundry()
    }

    override suspend fun markCleanNow(garmentId: String) {
        db().garmentDao().markCleanNow(garmentId)
    }

    override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {
        db().garmentDao().expireFinishedCooldowns(nowEpochMs)
    }

    override fun observePairEdges(): Flow<List<PairEdge>> =
        databaseManager.generation.flatMapLatest {
            db().itemPairDao().observeAll().map { entities -> entities.map { it.toDomain() } }
        }

    override suspend fun getAllPairEdges(): List<PairEdge> =
        db().itemPairDao().getAll().map { it.toDomain() }

    override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? {
        val (a, b) = PairEdge.canonicalKey(itemId1, itemId2)
        return db().itemPairDao().getPair(a, b)?.toDomain()
    }

    override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> =
        databaseManager.generation.flatMapLatest {
            db().outfitLogDao().observeRecent(limit).map { rows -> rows.map { it.toDomain() } }
        }

    override fun observeTotalWoreCount(): Flow<Int> =
        databaseManager.generation.flatMapLatest {
            db().outfitLogDao().observeCountByAction(OutfitAction.WORE)
        }

    override suspend fun getTotalWoreCount(): Int =
        db().outfitLogDao().getCountByAction(OutfitAction.WORE)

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
        val outfitIds = collectDistinctOutfitIds(topId, bottomId, footwearId, layerId)
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val garmentDao = database.garmentDao()
                val pairDao = database.itemPairDao()
                val logDao = database.outfitLogDao()

                val entities = garmentDao.getEntitiesByIds(outfitIds)
                require(entities.size == outfitIds.size) {
                    "Cannot log wear: one or more outfit garments do not exist"
                }

                val updatedGarments = entities.map { entity ->
                    val baseWears = if (entity.cooldownUntilEpochMs in 1..nowEpochMs) {
                        0
                    } else {
                        entity.wearsSinceWash
                    }
                    val nextWearsSinceWash = baseWears + 1
                    val triggersCooldown = entity.wearLimit > 0 &&
                        nextWearsSinceWash >= entity.stockCount * entity.wearLimit
                    val nextCooldown = when {
                        triggersCooldown -> nowEpochMs + FIVE_DAYS_MS
                        entity.cooldownUntilEpochMs <= nowEpochMs -> 0L
                        else -> entity.cooldownUntilEpochMs
                    }
                    entity.copy(
                        wearsSinceWash = nextWearsSinceWash,
                        totalWears = entity.totalWears + 1,
                        cooldownUntilEpochMs = nextCooldown,
                    )
                }
                garmentDao.upsertAll(updatedGarments)

                val existingPairs = pairDao.getPairsForIds(outfitIds)
                    .associateBy { it.itemAId to it.itemBId }

                val updatedPairs = ArrayList<ItemPairEntity>(6)
                for (i in outfitIds.indices) {
                    for (j in i + 1 until outfitIds.size) {
                        val (a, b) = PairEdge.canonicalKey(outfitIds[i], outfitIds[j])
                        val current = existingPairs[a to b]
                        val nextAffinity = ((current?.affinityScore ?: 0.0) + WORE_AFFINITY_DELTA)
                            .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                        updatedPairs.add(
                            ItemPairEntity(
                                itemAId = a,
                                itemBId = b,
                                affinityScore = nextAffinity,
                                pairWearCount = (current?.pairWearCount ?: 0) + 1,
                                vetoed = current?.vetoed ?: false,
                                updatedAtEpochMs = nowEpochMs,
                            ),
                        )
                    }
                }
                pairDao.upsertAll(updatedPairs)

                logDao.insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
                        topId = topId,
                        bottomId = bottomId,
                        footwearId = footwearId,
                        layerId = layerId,
                        lane = lane,
                        tempC = tempC,
                        action = OutfitAction.WORE,
                        swappedSlot = null,
                        ruleScore = ruleScore,
                        neuralScore = neuralScore,
                        personalScore = personalScore,
                        loggedAtEpochMs = nowEpochMs,
                    ),
                )
            }
        }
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
        val rejectedId = when (swappedSlot) {
            GarmentSlot.TOP -> topId
            GarmentSlot.BOTTOM -> bottomId
            GarmentSlot.FOOTWEAR -> footwearId
            GarmentSlot.LAYER -> requireNotNull(layerId) { "Cannot swap null LAYER slot" }
        }
        val outfitIds = collectDistinctOutfitIds(topId, bottomId, footwearId, layerId)
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val pairDao = database.itemPairDao()
                val logDao = database.outfitLogDao()
                val existingPairs = pairDao.getPairsForIds(outfitIds)
                    .associateBy { it.itemAId to it.itemBId }

                val updatedPairs = ArrayList<ItemPairEntity>(6)
                for (i in outfitIds.indices) {
                    for (j in i + 1 until outfitIds.size) {
                        val id1 = outfitIds[i]
                        val id2 = outfitIds[j]
                        val touchesRejected = id1 == rejectedId || id2 == rejectedId
                        val delta = when {
                            touchesRejected -> SWAP_AFFINITY_DELTA
                            keptPairBonus != 0.0 -> keptPairBonus
                            else -> continue
                        }
                        val (a, b) = PairEdge.canonicalKey(id1, id2)
                        val current = existingPairs[a to b]
                        val nextAffinity = ((current?.affinityScore ?: 0.0) + delta)
                            .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                        updatedPairs.add(
                            ItemPairEntity(
                                itemAId = a,
                                itemBId = b,
                                affinityScore = nextAffinity,
                                pairWearCount = current?.pairWearCount ?: 0,
                                vetoed = current?.vetoed ?: false,
                                updatedAtEpochMs = nowEpochMs,
                            ),
                        )
                    }
                }
                if (updatedPairs.isNotEmpty()) {
                    pairDao.upsertAll(updatedPairs)
                }

                logDao.insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
                        topId = topId,
                        bottomId = bottomId,
                        footwearId = footwearId,
                        layerId = layerId,
                        lane = lane,
                        tempC = tempC,
                        action = OutfitAction.SWAPPED,
                        swappedSlot = swappedSlot,
                        ruleScore = ruleScore,
                        neuralScore = neuralScore,
                        personalScore = personalScore,
                        loggedAtEpochMs = nowEpochMs,
                    ),
                )
            }
        }
    }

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
        val origIds = collectDistinctOutfitIds(originalTopId, originalBottomId, originalFootwearId, originalLayerId)
        val swapIds = collectDistinctOutfitIds(swappedTopId, swappedBottomId, swappedFootwearId, swappedLayerId)
        val allIds = (origIds + swapIds).distinct()
        val origSlotId = slotIdFor(originalTopId, originalBottomId, originalFootwearId, originalLayerId, swappedSlot)
        val swapSlotId = slotIdFor(swappedTopId, swappedBottomId, swappedFootwearId, swappedLayerId, swappedSlot)

        val deltaByKey = LinkedHashMap<Pair<String, String>, Double>()
        if (preferSwapped) {
            for (i in swapIds.indices) {
                for (j in i + 1 until swapIds.size) {
                    val a = swapIds[i]
                    val b = swapIds[j]
                    val delta = if (a == swapSlotId || b == swapSlotId) {
                        SWAP_BETTER_AFFINITY_DELTA
                    } else {
                        SWAP_BETTER_KEPT_BONUS
                    }
                    val key = PairEdge.canonicalKey(a, b)
                    deltaByKey[key] = (deltaByKey[key] ?: 0.0) + delta
                }
            }
            if (origSlotId != null && origSlotId != swapSlotId) {
                for (i in origIds.indices) {
                    for (j in i + 1 until origIds.size) {
                        val a = origIds[i]
                        val b = origIds[j]
                        if (a == origSlotId || b == origSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_CONFIRMED_REJECT_DELTA
                        }
                    }
                }
            }
        } else {
            if (origSlotId != null) {
                for (i in origIds.indices) {
                    for (j in i + 1 until origIds.size) {
                        val a = origIds[i]
                        val b = origIds[j]
                        if (a == origSlotId || b == origSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_ORIGINAL_RESTORE_DELTA
                        }
                    }
                }
            }
            if (swapSlotId != null && swapSlotId != origSlotId) {
                for (i in swapIds.indices) {
                    for (j in i + 1 until swapIds.size) {
                        val a = swapIds[i]
                        val b = swapIds[j]
                        if (a == swapSlotId || b == swapSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_REJECTED_CANDIDATE_DELTA
                        }
                    }
                }
            }
        }

        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val pairDao = database.itemPairDao()
                val existingPairs = pairDao.getPairsForIds(allIds)
                    .associateBy { it.itemAId to it.itemBId }

                val updatedPairs = deltaByKey.entries.mapNotNull { (key, delta) ->
                    if (delta == 0.0) return@mapNotNull null
                    val current = existingPairs[key]
                    val nextAffinity = ((current?.affinityScore ?: 0.0) + delta)
                        .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                    ItemPairEntity(
                        itemAId = key.first,
                        itemBId = key.second,
                        affinityScore = nextAffinity,
                        pairWearCount = current?.pairWearCount ?: 0,
                        vetoed = current?.vetoed ?: false,
                        updatedAtEpochMs = nowEpochMs,
                    )
                }
                if (updatedPairs.isNotEmpty()) {
                    pairDao.upsertAll(updatedPairs)
                }

                database.outfitLogDao().insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
                        topId = if (preferSwapped) swappedTopId else originalTopId,
                        bottomId = if (preferSwapped) swappedBottomId else originalBottomId,
                        footwearId = if (preferSwapped) swappedFootwearId else originalFootwearId,
                        layerId = if (preferSwapped) swappedLayerId else originalLayerId,
                        lane = lane,
                        tempC = tempC,
                        action = OutfitAction.SWAPPED,
                        swappedSlot = swappedSlot,
                        ruleScore = ruleScore,
                        neuralScore = neuralScore,
                        personalScore = personalScore,
                        loggedAtEpochMs = nowEpochMs,
                    ),
                )
            }
        }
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
        val (a, b) = PairEdge.canonicalKey(itemId1, itemId2)
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val pairDao = database.itemPairDao()
                val existing = pairDao.getPair(a, b)
                pairDao.upsert(
                    ItemPairEntity(
                        itemAId = a,
                        itemBId = b,
                        affinityScore = existing?.affinityScore ?: 0.0,
                        pairWearCount = existing?.pairWearCount ?: 0,
                        vetoed = true,
                        updatedAtEpochMs = nowEpochMs,
                    ),
                )
                if (topId != null && bottomId != null && footwearId != null && lane != null) {
                    database.outfitLogDao().insert(
                        OutfitLogEntity(
                            id = UUID.randomUUID().toString(),
                            topId = topId,
                            bottomId = bottomId,
                            footwearId = footwearId,
                            layerId = layerId,
                            lane = lane,
                            tempC = tempC,
                            action = OutfitAction.REJECTED,
                            swappedSlot = null,
                            ruleScore = ruleScore,
                            neuralScore = neuralScore,
                            personalScore = personalScore,
                            loggedAtEpochMs = nowEpochMs,
                        ),
                    )
                }
            }
        }
    }

    override fun observeColorProfiles(): Flow<List<UserColorProfile>> =
        databaseManager.generation.flatMapLatest {
            db().userColorProfileDao().observeAll().map { list -> list.map { it.toDomain() } }
        }

    override suspend fun getColorProfiles(): List<UserColorProfile> =
        db().userColorProfileDao().getAll().map { it.toDomain() }

    override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {
        if (profiles.isEmpty()) return
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val dao = database.userColorProfileDao()
                val overrideBuckets = dao.getBySource(ColorProfileSource.USER_OVERRIDE)
                    .mapTo(HashSet()) { it.colorBucket }
                val allowed = profiles
                    .filter { it.source == ColorProfileSource.USER_OVERRIDE || it.colorBucket !in overrideBuckets }
                    .map { it.toEntity() }
                if (allowed.isNotEmpty()) {
                    dao.upsertAll(allowed)
                }
            }
        }
    }

    override suspend fun saveAutoScanColorProfiles(profiles: List<UserColorProfile>) {
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val dao = database.userColorProfileDao()
                val overrideBuckets = dao.getBySource(ColorProfileSource.USER_OVERRIDE)
                    .mapTo(HashSet()) { it.colorBucket }
                dao.deleteBySource(ColorProfileSource.AUTO_SCAN)
                val autoEntities = profiles
                    .asSequence()
                    .filter { it.colorBucket !in overrideBuckets }
                    .distinctBy { it.colorBucket }
                    .map { it.copy(source = ColorProfileSource.AUTO_SCAN).toEntity() }
                    .toList()
                if (autoEntities.isNotEmpty()) {
                    dao.upsertAll(autoEntities)
                }
            }
        }
    }

    override suspend fun saveUserColorOverride(colorBucket: ColorBucket, faceModifier: Double) {
        val overrideProfile = UserColorProfile(
            colorBucket = colorBucket,
            faceModifier = faceModifier,
            source = ColorProfileSource.USER_OVERRIDE,
        )
        db().userColorProfileDao().upsert(overrideProfile.toEntity())
    }

    override suspend fun resetAutoScan(clearOverrides: Boolean) {
        val dao = db().userColorProfileDao()
        if (clearOverrides) {
            dao.deleteAll()
        } else {
            dao.deleteBySource(ColorProfileSource.AUTO_SCAN)
        }
    }

    override fun observeWeather(): Flow<WeatherContext?> =
        databaseManager.generation.flatMapLatest {
            db().weatherCacheDao().observeLatest().map { it?.toDomain() }
        }

    override suspend fun getWeather(): WeatherContext? =
        db().weatherCacheDao().getLatest()?.toDomain()

    override suspend fun saveWeather(weather: WeatherContext) {
        db().weatherCacheDao().upsert(weather.toEntity())
    }

    override fun observeTripPacks(): Flow<List<TripPack>> =
        databaseManager.generation.flatMapLatest {
            db().tripPackDao().observeAll().map { list -> list.map { it.toDomain() } }
        }

    override suspend fun getTripPack(id: String): TripPack? =
        db().tripPackDao().getById(id)?.toDomain()

    override suspend fun saveTripPack(tripPack: TripPack) {
        db().tripPackDao().upsert(tripPack.toEntity())
    }

    override suspend fun deleteTripPack(id: String) {
        db().tripPackDao().deleteById(id)
    }

    override fun observeUserTasteModel(): Flow<UserTasteModelState?> =
        databaseManager.generation.flatMapLatest {
            db().userTasteModelDao().observeState().map { it?.toDomain() }
        }

    override suspend fun getUserTasteModel(): UserTasteModelState? =
        db().userTasteModelDao().getState()?.toDomain()

    override suspend fun saveUserTasteModel(state: UserTasteModelState) {
        db().userTasteModelDao().upsert(state.toEntity(updatedAtEpochMs = clockMs()))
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
        if (ratingValue != null) {
            require(ratingValue.isFinite() && ratingValue in -1.0..1.0) {
                "ratingValue must be finite and in [-1.0, 1.0], got $ratingValue"
            }
        }
        require(pairRewardDelta.isFinite()) {
            "pairRewardDelta must be finite, got $pairRewardDelta"
        }
        val outfitIds = collectDistinctOutfitIds(topId, bottomId, footwearId, layerId)
        val delta = (RATING_PAIR_SCALE * pairRewardDelta)
            .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                if (delta != 0.0) {
                    val pairDao = database.itemPairDao()
                    val existingPairs = pairDao.getPairsForIds(outfitIds)
                        .associateBy { it.itemAId to it.itemBId }

                    val updatedPairs = ArrayList<ItemPairEntity>(6)
                    for (i in outfitIds.indices) {
                        for (j in i + 1 until outfitIds.size) {
                            val (a, b) = PairEdge.canonicalKey(outfitIds[i], outfitIds[j])
                            val current = existingPairs[a to b]
                            val nextAffinity = ((current?.affinityScore ?: 0.0) + delta)
                                .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                            updatedPairs.add(
                                ItemPairEntity(
                                    itemAId = a,
                                    itemBId = b,
                                    affinityScore = nextAffinity,
                                    pairWearCount = current?.pairWearCount ?: 0,
                                    vetoed = current?.vetoed ?: false,
                                    updatedAtEpochMs = nowEpochMs,
                                ),
                            )
                        }
                    }
                    if (updatedPairs.isNotEmpty()) {
                        pairDao.upsertAll(updatedPairs)
                    }
                }

                database.outfitLogDao().insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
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
                    ),
                )

                if (updatedTasteModel != null) {
                    database.userTasteModelDao().upsert(
                        updatedTasteModel.toEntity(updatedAtEpochMs = nowEpochMs),
                    )
                }
            }
        }
    }

    private fun slotIdFor(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
        slot: GarmentSlot,
    ): String? = when (slot) {
        GarmentSlot.TOP -> topId
        GarmentSlot.BOTTOM -> bottomId
        GarmentSlot.FOOTWEAR -> footwearId
        GarmentSlot.LAYER -> layerId
    }

    private fun collectDistinctOutfitIds(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
    ): List<String> {
        val raw = listOfNotNull(topId, bottomId, footwearId, layerId)
        val distinct = raw.distinct()
        require(distinct.size == raw.size) { "Outfit slots must reference distinct garment ids" }
        return distinct
    }

    companion object {
        const val FIVE_DAYS_MS: Long = 5L * 24L * 60L * 60L * 1000L
        const val WORE_AFFINITY_DELTA: Double = 0.25
        const val SWAP_AFFINITY_DELTA: Double = -0.35
        const val SWAP_BETTER_AFFINITY_DELTA: Double = 0.45
        const val SWAP_BETTER_KEPT_BONUS: Double = 0.15
        const val SWAP_CONFIRMED_REJECT_DELTA: Double = -0.25
        const val SWAP_ORIGINAL_RESTORE_DELTA: Double = 0.70
        const val SWAP_REJECTED_CANDIDATE_DELTA: Double = -0.35
        const val RATING_PAIR_SCALE: Double = 0.30
    }
}
