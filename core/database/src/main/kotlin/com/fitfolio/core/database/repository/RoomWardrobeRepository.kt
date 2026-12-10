package com.fitfolio.core.database.repository

import android.annotation.TargetApi
import android.os.Build
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.fitfolio.core.database.FitFolioDatabase
import com.fitfolio.core.database.FitFolioDatabaseManager
import com.fitfolio.core.database.dao.ItemPairDao
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.mapper.encodeStringListJson
import com.fitfolio.core.database.mapper.toDomain
import com.fitfolio.core.database.mapper.toEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Room 3 backed [WardrobeRepository] enforcing atomic write transactions, canonical
 * pairwise graph keys, multi-pack `stock_count` cooldown rotation, draft isolation,
 * planner/favorites/wishlist persistence, and safe cutout/wishlist path containment.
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
        deleteCutoutFileIfPresent(cutoutPathToRemove)
    }

    override suspend fun updateStockCount(id: String, stockCount: Int) {
        require(stockCount >= 1) { "stockCount must be >= 1, got $stockCount" }
        db().garmentDao().updateStockCount(id, stockCount)
    }

    override fun observeActiveGarmentCount(): Flow<Int> =
        databaseManager.generation.flatMapLatest {
            db().garmentDao().observeActiveGarmentCount()
        }

    override suspend fun getActiveGarmentCount(): Int =
        db().garmentDao().getActiveGarmentCount()

    override fun observeDraftGarments(): Flow<List<Garment>> =
        databaseManager.generation.flatMapLatest {
            db().garmentDao().observeDraftRows().map { rows ->
                val now = clockMs()
                rows.map { it.toDomain(now) }
            }
        }

    override suspend fun getDraftGarments(nowEpochMs: Long): List<Garment> =
        db().garmentDao().getDraftRows().map { it.toDomain(nowEpochMs) }

    override suspend fun confirmDraftGarments(ids: List<String>) {
        if (ids.isEmpty()) return
        db().garmentDao().confirmDrafts(ids)
    }

    override suspend fun confirmDraftGarment(garment: Garment) {
        upsertGarment(garment.copy(isDraft = false), embeddingFp16 = null)
    }

    override suspend fun discardDraftGarment(id: String) {
        val database = db()
        var cutoutPathToRemove = ""
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val garmentDao = database.garmentDao()
                val existing = garmentDao.getRowById(id) ?: return@immediateTransaction
                if (!existing.isDraft) return@immediateTransaction
                cutoutPathToRemove = existing.imageCutoutPath
                database.itemPairDao().deleteForGarment(id)
                garmentDao.deleteDraftById(id)
            }
        }
        deleteCutoutFileIfPresent(cutoutPathToRemove)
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
        val outfitIds = collectDistinctOutfitIds(
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
        )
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
                require(entities.none { it.isDraft }) {
                    "Cannot log wear for draft garments"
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

                applyUniformPairDelta(
                    pairDao = pairDao,
                    outfitIds = outfitIds,
                    affinityDelta = WORE_AFFINITY_DELTA,
                    wearIncrement = 1,
                    nowEpochMs = nowEpochMs,
                )

                logDao.insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
                        topId = topId,
                        bottomId = bottomId,
                        footwearId = footwearId,
                        layerId = layerId,
                        onePieceId = onePieceId,
                        accessoryIdsJson = encodeStringListJson(accessoryIds),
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
        val outfitIds = collectDistinctOutfitIds(
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
        )
        val rejectedId = requireNotNull(
            slotIdFor(topId, bottomId, onePieceId, footwearId, layerId, accessoryIds, swappedSlot),
        ) {
            "Cannot swap missing $swappedSlot slot"
        }
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val pairDao = database.itemPairDao()
                val logDao = database.outfitLogDao()
                val existingPairs = pairDao.getPairsForIds(outfitIds)
                    .associateBy { it.itemAId to it.itemBId }

                val updatedPairs = ArrayList<ItemPairEntity>(outfitIds.size * (outfitIds.size - 1) / 2)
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
                        onePieceId = onePieceId,
                        accessoryIdsJson = encodeStringListJson(accessoryIds),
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
        val origIds = collectDistinctOutfitIds(
            topId = originalTopId,
            bottomId = originalBottomId,
            onePieceId = null,
            footwearId = originalFootwearId,
            layerId = originalLayerId,
        )
        val swapIds = collectDistinctOutfitIds(
            topId = swappedTopId,
            bottomId = swappedBottomId,
            onePieceId = null,
            footwearId = swappedFootwearId,
            layerId = swappedLayerId,
        )
        val allIds = (origIds + swapIds).distinct()
        val origSlotId = slotIdFor(originalTopId, originalBottomId, null, originalFootwearId, originalLayerId, emptyList(), swappedSlot)
        val swapSlotId = slotIdFor(swappedTopId, swappedBottomId, null, swappedFootwearId, swappedLayerId, emptyList(), swappedSlot)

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
        val (a, b) = PairEdge.canonicalKey(itemId1, itemId2)
        val hasValidStandard = onePieceId == null && !topId.isNullOrBlank() && !bottomId.isNullOrBlank()
        val hasValidOnePiece = !onePieceId.isNullOrBlank() && topId == null && bottomId == null
        val canLogOutfit = (hasValidStandard || hasValidOnePiece) && !footwearId.isNullOrBlank() && lane != null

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
                if (canLogOutfit) {
                    database.outfitLogDao().insert(
                        OutfitLogEntity(
                            id = UUID.randomUUID().toString(),
                            topId = topId,
                            bottomId = bottomId,
                            footwearId = footwearId,
                            layerId = layerId,
                            onePieceId = onePieceId,
                            accessoryIdsJson = encodeStringListJson(accessoryIds),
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

    override fun observeWeeklyForecastCache(): Flow<List<DailyWeatherForecast>> =
        databaseManager.generation.flatMapLatest {
            db().dailyWeatherCacheDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getWeeklyForecastCache(): List<DailyWeatherForecast> =
        db().dailyWeatherCacheDao().getAll().map { it.toDomain() }

    override suspend fun saveWeeklyForecastCache(forecasts: List<DailyWeatherForecast>) {
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val dao = database.dailyWeatherCacheDao()
                dao.deleteAll()
                if (forecasts.isNotEmpty()) {
                    dao.upsertAll(forecasts.map { it.toEntity() })
                }
            }
        }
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

    override fun observePlannedOutfits(): Flow<List<PlannedOutfit>> =
        databaseManager.generation.flatMapLatest {
            db().plannedOutfitDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getPlannedOutfits(): List<PlannedOutfit> =
        db().plannedOutfitDao().getAll().map { it.toDomain() }

    override suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? =
        db().plannedOutfitDao().getByDateIso(dateIso)?.toDomain()

    override suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {
        db().plannedOutfitDao().upsert(plannedOutfit.toEntity())
    }

    override suspend fun deletePlannedOutfit(dateIso: String) {
        db().plannedOutfitDao().deleteByDateIso(dateIso)
    }

    override fun observeFavoriteOutfits(): Flow<List<FavoriteOutfit>> =
        databaseManager.generation.flatMapLatest {
            db().favoriteOutfitDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getFavoriteOutfits(): List<FavoriteOutfit> =
        db().favoriteOutfitDao().getAll().map { it.toDomain() }

    override suspend fun getFavoriteOutfit(id: String): FavoriteOutfit? =
        db().favoriteOutfitDao().getById(id)?.toDomain()

    override suspend fun upsertFavoriteOutfit(favoriteOutfit: FavoriteOutfit) {
        db().favoriteOutfitDao().upsert(favoriteOutfit.toEntity())
    }

    override suspend fun deleteFavoriteOutfit(id: String) {
        db().favoriteOutfitDao().deleteById(id)
    }

    override fun observeWishlistItems(): Flow<List<StoreWishlistItem>> =
        databaseManager.generation.flatMapLatest {
            db().storeWishlistDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getWishlistItems(): List<StoreWishlistItem> =
        db().storeWishlistDao().getAll().map { it.toDomain() }

    override suspend fun getWishlistItem(id: String): StoreWishlistItem? =
        db().storeWishlistDao().getById(id)?.toDomain()

    override suspend fun upsertWishlistItem(item: StoreWishlistItem) {
        CutoutPathValidator.validateRelativeWishlistPath(item.cutoutPath, allowEmpty = true)
        if (item.embeddingFp16.isNotEmpty()) {
            require(item.embeddingFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
                "Expected empty or ${Float16Codec.EMBEDDING_BYTE_SIZE}-byte fp16 embedding"
            }
        }
        db().storeWishlistDao().upsert(item.toEntity())
    }

    override suspend fun deleteWishlistItem(id: String) {
        val database = db()
        var cutoutPathToRemove = ""
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val dao = database.storeWishlistDao()
                val existing = dao.getById(id)
                cutoutPathToRemove = existing?.cutoutPath.orEmpty()
                dao.deleteById(id)
            }
        }
        deleteWishlistFileIfPresent(cutoutPathToRemove)
    }

    override suspend fun promoteWishlistItemToCloset(wishlistId: String, name: String): Garment? {
        require(wishlistId.isNotBlank()) { "wishlistId must not be blank" }
        val database = db()
        var promoted: Garment? = null

        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val wishlistDao = database.storeWishlistDao()
                val garmentDao = database.garmentDao()
                val entity = wishlistDao.getById(wishlistId) ?: return@immediateTransaction
                val item = entity.toDomain()

                val embeddingForGarment = if (item.embeddingFp16.isEmpty()) {
                    null
                } else {
                    require(item.embeddingFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
                        "Invalid wishlist embedding size: ${item.embeddingFp16.size}"
                    }
                    item.embeddingFp16
                }

                val newGarmentId = UUID.randomUUID().toString()
                val finalName = name.trim().ifBlank { item.subCategory }
                val preset = CategoryDefaults.findBySubCategory(item.subCategory)

                var movedSrcFile: File? = null
                var movedDstFile: File? = null
                val targetCutoutName: String

                if (item.cutoutPath.isNotEmpty()) {
                    val storagePaths = databaseManager.storagePaths
                    val srcFile = CutoutPathValidator.resolveWishlistFile(storagePaths.wishlistDir, item.cutoutPath)
                    if (!srcFile.exists() || !srcFile.isFile) {
                        throw IllegalStateException("Wishlist cutout file missing: ${item.cutoutPath}")
                    }
                    val preferredName = CutoutPathValidator.extractWishlistFilename(item.cutoutPath)
                    val preferredDst = CutoutPathValidator.resolveCutoutFile(storagePaths.cutoutsDir, preferredName)
                    val resolvedPair = if (!preferredDst.exists()) {
                        preferredName to preferredDst
                    } else {
                        val fallbackName = "${newGarmentId}.webp"
                        fallbackName to CutoutPathValidator.resolveCutoutFile(storagePaths.cutoutsDir, fallbackName)
                    }
                    targetCutoutName = resolvedPair.first
                    val dstFile = resolvedPair.second
                    withContext(Dispatchers.IO) {
                        moveFileAtomically(srcFile, dstFile)
                    }
                    movedSrcFile = srcFile
                    movedDstFile = dstFile
                } else {
                    targetCutoutName = ""
                }

                val garment = Garment(
                    id = newGarmentId,
                    name = finalName,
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
                    createdAtEpochMs = clockMs(),
                    isDraft = false,
                )

                try {
                    garmentDao.upsert(garment.toEntity(embeddingFp16 = embeddingForGarment))
                    wishlistDao.deleteById(wishlistId)
                } catch (dbFailure: Throwable) {
                    if (movedSrcFile != null && movedDstFile != null && movedDstFile.exists()) {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                moveFileAtomically(movedDstFile, movedSrcFile)
                            }
                        }
                    }
                    throw dbFailure
                }

                promoted = garment
            }
        }
        return promoted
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
        if (ratingValue != null) {
            require(ratingValue.isFinite() && ratingValue in -1.0..1.0) {
                "ratingValue must be finite and in [-1.0, 1.0], got $ratingValue"
            }
        }
        require(pairRewardDelta.isFinite()) {
            "pairRewardDelta must be finite, got $pairRewardDelta"
        }
        val outfitIds = collectDistinctOutfitIds(
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = footwearId,
            layerId = layerId,
            accessoryIds = accessoryIds,
        )
        val delta = (RATING_PAIR_SCALE * pairRewardDelta)
            .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
        val database = db()
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                if (delta != 0.0) {
                    applyUniformPairDelta(
                        pairDao = database.itemPairDao(),
                        outfitIds = outfitIds,
                        affinityDelta = delta,
                        wearIncrement = 0,
                        nowEpochMs = nowEpochMs,
                    )
                }

                database.outfitLogDao().insert(
                    OutfitLogEntity(
                        id = UUID.randomUUID().toString(),
                        topId = topId,
                        bottomId = bottomId,
                        footwearId = footwearId,
                        layerId = layerId,
                        onePieceId = onePieceId,
                        accessoryIdsJson = encodeStringListJson(accessoryIds),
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

    override fun observeTasteRules(): Flow<List<TasteRule>> =
        databaseManager.generation.flatMapLatest {
            db().tasteRuleDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override fun observeActiveTasteRules(): Flow<List<TasteRule>> =
        databaseManager.generation.flatMapLatest {
            db().tasteRuleDao().observeActive().map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getTasteRules(): List<TasteRule> =
        db().tasteRuleDao().getAll().map { it.toDomain() }

    override suspend fun getActiveTasteRules(): List<TasteRule> =
        db().tasteRuleDao().getActive().map { it.toDomain() }

    override suspend fun getTasteRule(id: String): TasteRule? =
        db().tasteRuleDao().getById(id)?.toDomain()

    override suspend fun upsertTasteRule(rule: TasteRule) {
        db().tasteRuleDao().upsert(rule.toEntity())
    }

    override suspend fun setTasteRuleActive(id: String, isActive: Boolean, nowEpochMs: Long) {
        require(nowEpochMs >= 0L) { "nowEpochMs must be >= 0, got $nowEpochMs" }
        db().tasteRuleDao().setActive(id, isActive, nowEpochMs)
    }

    override suspend fun deleteTasteRule(id: String) {
        db().tasteRuleDao().deleteById(id)
    }

    override fun observeAgentBriefings(): Flow<List<AgentBriefing>> =
        databaseManager.generation.flatMapLatest {
            db().agentBriefingDao().observeAll().map { rows -> rows.map { it.toDomain() } }
        }

    override fun observePendingAgentBriefings(): Flow<List<AgentBriefing>> =
        databaseManager.generation.flatMapLatest {
            db().agentBriefingDao().observeByStatus(AgentBriefingStatus.PENDING)
                .map { rows -> rows.map { it.toDomain() } }
        }

    override suspend fun getAgentBriefings(): List<AgentBriefing> =
        db().agentBriefingDao().getAll().map { it.toDomain() }

    override suspend fun getPendingAgentBriefings(): List<AgentBriefing> =
        db().agentBriefingDao().getByStatus(AgentBriefingStatus.PENDING).map { it.toDomain() }

    override suspend fun getAgentBriefing(id: String): AgentBriefing? =
        db().agentBriefingDao().getById(id)?.toDomain()

    override suspend fun upsertAgentBriefing(briefing: AgentBriefing) {
        db().agentBriefingDao().upsert(briefing.toEntity())
    }

    override suspend fun upsertAgentBriefings(briefings: List<AgentBriefing>) {
        if (briefings.isEmpty()) return
        db().agentBriefingDao().upsertAll(briefings.map { it.toEntity() })
    }

    override suspend fun updateAgentBriefingStatus(
        id: String,
        status: AgentBriefingStatus,
        nowEpochMs: Long,
    ) {
        require(nowEpochMs >= 0L) { "nowEpochMs must be >= 0, got $nowEpochMs" }
        db().agentBriefingDao().updateStatus(id, status, nowEpochMs)
    }

    override suspend fun deleteAgentBriefing(id: String) {
        db().agentBriefingDao().deleteById(id)
    }

    override suspend fun pruneExpiredAgentBriefings(nowEpochMs: Long) {
        require(nowEpochMs >= 0L) { "nowEpochMs must be >= 0, got $nowEpochMs" }
        db().agentBriefingDao().deleteExpiredPending(nowEpochMs)
    }

    private suspend fun applyUniformPairDelta(
        pairDao: ItemPairDao,
        outfitIds: List<String>,
        affinityDelta: Double,
        wearIncrement: Int,
        nowEpochMs: Long,
    ) {
        if (outfitIds.size < 2) return
        val existingPairs = pairDao.getPairsForIds(outfitIds)
            .associateBy { it.itemAId to it.itemBId }

        val updatedPairs = ArrayList<ItemPairEntity>(outfitIds.size * (outfitIds.size - 1) / 2)
        for (i in outfitIds.indices) {
            for (j in i + 1 until outfitIds.size) {
                val (a, b) = PairEdge.canonicalKey(outfitIds[i], outfitIds[j])
                val current = existingPairs[a to b]
                val nextAffinity = ((current?.affinityScore ?: 0.0) + affinityDelta)
                    .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                updatedPairs.add(
                    ItemPairEntity(
                        itemAId = a,
                        itemBId = b,
                        affinityScore = nextAffinity,
                        pairWearCount = (current?.pairWearCount ?: 0) + wearIncrement,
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

    private fun slotIdFor(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
        slot: GarmentSlot,
    ): String? = when (slot) {
        GarmentSlot.TOP -> topId
        GarmentSlot.BOTTOM -> bottomId
        GarmentSlot.ONE_PIECE -> onePieceId
        GarmentSlot.FOOTWEAR -> footwearId
        GarmentSlot.LAYER -> layerId
        GarmentSlot.ACCESSORY -> accessoryIds.firstOrNull()
    }

    private fun collectDistinctOutfitIds(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String> = emptyList(),
    ): List<String> {
        require(footwearId.isNotBlank()) { "footwearId must not be blank" }
        val hasStandard = onePieceId == null && !topId.isNullOrBlank() && !bottomId.isNullOrBlank()
        val hasOnePiece = !onePieceId.isNullOrBlank() && topId == null && bottomId == null
        require(hasStandard || hasOnePiece) {
            "Outfit must specify either (topId, bottomId) or (onePieceId) exclusively"
        }
        val raw = listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds
        val distinct = raw.distinct()
        require(distinct.size == raw.size) { "Outfit slots must reference distinct garment ids" }
        return distinct
    }

    private fun deleteCutoutFileIfPresent(cutoutPath: String) {
        if (cutoutPath.isEmpty()) return
        val file = runCatching {
            CutoutPathValidator.resolveCutoutFile(databaseManager.storagePaths.cutoutsDir, cutoutPath)
        }.getOrNull()
        if (file != null && file.exists()) {
            file.delete()
        }
    }

    private fun deleteWishlistFileIfPresent(cutoutPath: String) {
        if (cutoutPath.isEmpty()) return
        val file = runCatching {
            CutoutPathValidator.resolveWishlistFile(databaseManager.storagePaths.wishlistDir, cutoutPath)
        }.getOrNull()
        if (file != null && file.exists()) {
            file.delete()
        }
    }

    private fun moveFileAtomically(srcFile: File, dstFile: File) {
        dstFile.parentFile?.mkdirs()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && tryMoveAtomicallyApi26(srcFile, dstFile)) {
            return
        }
        moveViaStagingCopy(srcFile, dstFile)
    }

    @TargetApi(Build.VERSION_CODES.O)
    private fun tryMoveAtomicallyApi26(srcFile: File, dstFile: File): Boolean =
        try {
            Files.move(
                srcFile.toPath(),
                dstFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            true
        } catch (_: AtomicMoveNotSupportedException) {
            false
        }

    private fun moveViaStagingCopy(srcFile: File, dstFile: File) {
        val tmpFile = File(dstFile.parentFile, "${dstFile.name}.tmp_${UUID.randomUUID()}")
        try {
            FileInputStream(srcFile).use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                replaceWithNioApi26(tmpFile, dstFile)
            } else {
                if (dstFile.exists() && !dstFile.delete()) {
                    throw IllegalStateException("Failed to delete existing cutout before replacement: ${dstFile.name}")
                }
                if (!tmpFile.renameTo(dstFile)) {
                    throw IllegalStateException("Failed to rename staged cutout into place: ${dstFile.name}")
                }
            }
            if (!srcFile.delete()) {
                throw IllegalStateException("Failed to delete source wishlist cutout after move: ${srcFile.name}")
            }
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private fun replaceWithNioApi26(tmpFile: File, dstFile: File) {
        Files.move(
            tmpFile.toPath(),
            dstFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
        )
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
