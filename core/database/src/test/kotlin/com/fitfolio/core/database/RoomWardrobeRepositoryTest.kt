package com.fitfolio.core.database

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.repository.RoomWardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomWardrobeRepositoryTest {

    private lateinit var storagePaths: StoragePaths
    private lateinit var dbManager: FitFolioDatabaseManager
    private lateinit var repository: RoomWardrobeRepository
    private var nowMs: Long = 10_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        storagePaths = StoragePaths.fromContext(context, databaseName = "test_wardrobe.db")
            .apply { ensureDirectories() }
        dbManager = FitFolioDatabaseManager(
            storagePaths = storagePaths,
            databaseFactory = {
                Room.databaseBuilder(
                    context,
                    FitFolioDatabase::class.java,
                    storagePaths.databaseName,
                )
                    .addMigrations(
                        FitFolioDatabase.MIGRATION_1_2,
                        FitFolioDatabase.MIGRATION_2_3,
                        FitFolioDatabase.MIGRATION_3_4,
                        FitFolioDatabase.MIGRATION_4_5,
                        FitFolioDatabase.MIGRATION_5_6,
                    )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()
            },
            sqliteDriver = BundledSQLiteDriver(),
        )
        repository = RoomWardrobeRepository(dbManager, clockMs = { nowMs })
    }

    @After
    fun tearDown() {
        dbManager.close()
    }

    private fun sampleGarment(
        id: String,
        name: String,
        slot: GarmentSlot,
        primaryColor: ColorBucket = ColorBucket.BLACK,
        stockCount: Int = 1,
        wearLimit: Int = 1,
        cutoutPath: String = "",
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = "Test",
        primaryColor = primaryColor,
        lightnessTier = primaryColor.defaultLightness,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        imageCutoutPath = cutoutPath,
        stockCount = stockCount,
        wearLimit = wearLimit,
        createdAtEpochMs = 1_000L,
    )

    @Test
    fun `stockCountCooldownRotation`() = runBlocking {
        val teePack = sampleGarment("z_tee", "Black Tee x4", GarmentSlot.TOP, stockCount = 4, wearLimit = 1)
        val jeans = sampleGarment("m_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, stockCount = 1, wearLimit = 1)
        val sneakers = sampleGarment("a_shoe", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, wearLimit = 0)

        repository.upsertGarment(teePack)
        repository.upsertGarment(jeans)
        repository.upsertGarment(sneakers)

        // Wear 1: jeans hit cooldown immediately (1 * 1), teePack stays clean (1 < 4 * 1), sneakers never cool down
        nowMs = 100_000L
        repository.recordWoreThis(
            topId = teePack.id,
            bottomId = jeans.id,
            footwearId = sneakers.id,
            lane = OccasionLane.COLLEGE,
            nowEpochMs = nowMs,
        )
        assertFalse(repository.getGarmentById(teePack.id, nowMs)!!.isOnCooldown(nowMs))
        assertEquals(1, repository.getGarmentById(teePack.id, nowMs)!!.wearsSinceWash)
        assertTrue(repository.getGarmentById(jeans.id, nowMs)!!.isOnCooldown(nowMs))
        assertEquals(nowMs + RoomWardrobeRepository.FIVE_DAYS_MS, repository.getGarmentById(jeans.id, nowMs)!!.cooldownUntilEpochMs)
        assertFalse(repository.getGarmentById(sneakers.id, nowMs)!!.isOnCooldown(nowMs))

        // Clean jeans individually; wear 2 & 3 keep teePack available
        repository.markCleanNow(jeans.id)
        assertFalse(repository.getGarmentById(jeans.id, nowMs)!!.isOnCooldown(nowMs))

        nowMs = 200_000L
        repository.recordWoreThis(teePack.id, jeans.id, sneakers.id, lane = OccasionLane.COLLEGE, nowEpochMs = nowMs)
        repository.markCleanNow(jeans.id)
        nowMs = 300_000L
        repository.recordWoreThis(teePack.id, jeans.id, sneakers.id, lane = OccasionLane.COLLEGE, nowEpochMs = nowMs)
        assertFalse(repository.getGarmentById(teePack.id, nowMs)!!.isOnCooldown(nowMs))
        assertEquals(3, repository.getGarmentById(teePack.id, nowMs)!!.wearsSinceWash)

        // Wear 4: teePack triggers 5-day cooldown
        repository.markCleanNow(jeans.id)
        nowMs = 400_000L
        repository.recordWoreThis(teePack.id, jeans.id, sneakers.id, lane = OccasionLane.COLLEGE, nowEpochMs = nowMs)
        assertTrue(repository.getGarmentById(teePack.id, nowMs)!!.isOnCooldown(nowMs))
        assertEquals(listOf("a_shoe"), repository.getAvailableGarments(nowMs).map { it.id })

        // Advance past 5 days: getAvailableGarments includes them & recordWoreThis rolls over expired wash counter
        val afterFiveDays = nowMs + RoomWardrobeRepository.FIVE_DAYS_MS + 1L
        nowMs = afterFiveDays
        assertEquals(3, repository.getAvailableGarments(afterFiveDays).size)

        repository.recordWoreThis(teePack.id, jeans.id, sneakers.id, lane = OccasionLane.COLLEGE, nowEpochMs = afterFiveDays)
        val rolledTee = repository.getGarmentById(teePack.id, afterFiveDays)!!
        assertEquals(1, rolledTee.wearsSinceWash)
        assertEquals(0L, rolledTee.cooldownUntilEpochMs)
        assertEquals(5, rolledTee.totalWears)

        // Expire cooldowns & Did Laundry global reset
        repository.expireFinishedCooldowns(afterFiveDays + RoomWardrobeRepository.FIVE_DAYS_MS)
        assertEquals(0, repository.getGarmentById(jeans.id, afterFiveDays)!!.wearsSinceWash)

        repository.markDidLaundry()
        val allAfterWash = repository.getAllGarments(afterFiveDays)
        assertTrue(allAfterWash.all { it.wearsSinceWash == 0 && it.cooldownUntilEpochMs == 0L && it.isAvailable })
    }

    @Test
    fun `tasteGraphAndLogs`() = runBlocking {
        val top = sampleGarment("z_top", "Top", GarmentSlot.TOP)
        val bottom = sampleGarment("m_bot", "Bottom", GarmentSlot.BOTTOM)
        val shoe = sampleGarment("a_shoe", "Shoe", GarmentSlot.FOOTWEAR)
        val layer = sampleGarment("b_layer", "Layer", GarmentSlot.LAYER)
        listOf(top, bottom, shoe, layer).forEach { repository.upsertGarment(it) }

        repository.recordWoreThis(
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            layerId = layer.id,
            lane = OccasionLane.DATE,
            tempC = 18.0,
            ruleScore = 88.5,
            nowEpochMs = 1_000L,
        )
        val edgesAfterWore = repository.getAllPairEdges()
        assertEquals(6, edgesAfterWore.size)
        assertTrue(edgesAfterWore.all { it.itemAId < it.itemBId && it.affinityScore == 0.25 && it.pairWearCount == 1 })
        assertEquals(1, repository.getTotalWoreCount())

        // Swap footwear only touches edges involving a_shoe
        repository.recordSwapOnePiece(
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            layerId = layer.id,
            swappedSlot = GarmentSlot.FOOTWEAR,
            lane = OccasionLane.DATE,
            keptPairBonus = 0.05,
            nowEpochMs = 2_000L,
        )
        val shoeTopEdge = repository.getPairEdge("z_top", "a_shoe")!!
        assertEquals("a_shoe", shoeTopEdge.itemAId)
        assertEquals("z_top", shoeTopEdge.itemBId)
        assertEquals(-0.10, shoeTopEdge.affinityScore, 1e-6)
        assertEquals(0.30, repository.getPairEdge("m_bot", "z_top")!!.affinityScore, 1e-6)

        // Never Pair sets vetoed = true and logs REJECTED
        repository.recordNeverPair(
            itemId1 = "z_top",
            itemId2 = "a_shoe",
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            lane = OccasionLane.DATE,
            nowEpochMs = 3_000L,
        )
        assertTrue(repository.getPairEdge("a_shoe", "z_top")!!.vetoed)

        val logs = repository.observeRecentLogs(10).first()
        assertEquals(3, logs.size)
        assertEquals(listOf(OutfitAction.REJECTED, OutfitAction.SWAPPED, OutfitAction.WORE), logs.map { it.action })
    }

    @Test
    fun `embeddingsAndCleanup`() = runBlocking {
        val cutoutFile = File(storagePaths.cutoutsDir, "g_emb.webp").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val vec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 10) / 10.0f }
        val fp16Bytes = Float16Codec.encodeEmbedding(vec)

        val garment = sampleGarment("g_emb", "Olive Overshirt", GarmentSlot.LAYER, ColorBucket.OLIVE, cutoutPath = "g_emb.webp")
        val shoe = sampleGarment("a_shoe", "Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE)
        val top = sampleGarment("t_top", "Tee", GarmentSlot.TOP)
        val bot = sampleGarment("b_bot", "Jeans", GarmentSlot.BOTTOM)
        repository.upsertGarment(garment, embeddingFp16 = fp16Bytes)
        repository.upsertGarment(shoe)
        repository.upsertGarment(top)
        repository.upsertGarment(bot)

        val loadedEmb = repository.getGarmentEmbedding("g_emb")
        assertNotNull(loadedEmb)
        assertArrayEquals(fp16Bytes, loadedEmb!!.vectorFp16)

        // Updating metadata with embeddingFp16 = null must preserve existing BLOB
        repository.upsertGarment(garment.copy(name = "Renamed Overshirt"), embeddingFp16 = null)
        assertEquals("Renamed Overshirt", repository.getGarmentById("g_emb")!!.name)
        assertArrayEquals(fp16Bytes, repository.getGarmentEmbedding("g_emb")!!.vectorFp16)

        // Also verify standalone saveEmbedding, color profile, weather cache, and trip packs
        val updatedBytes = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.25f })
        repository.saveEmbedding(GarmentEmbedding("g_emb", updatedBytes))
        assertArrayEquals(updatedBytes, repository.getGarmentEmbedding("g_emb")!!.vectorFp16)

        repository.upsertColorProfiles(
            listOf(
                UserColorProfile(ColorBucket.OLIVE, 0.75, ColorProfileSource.USER_OVERRIDE),
                UserColorProfile(ColorBucket.NAVY, 0.4, ColorProfileSource.AUTO_SCAN),
            ),
        )
        assertEquals(2, repository.getColorProfiles().size)

        val weather = WeatherContext(tempC = 17.5, apparentTempC = 16.0, precipProb = 20.0, humidity = 55.0, fetchedAtEpochMs = 999L)
        repository.saveWeather(weather)
        assertEquals(weather, repository.getWeather())

        val pack = TripPack("pack_1", "Goa", 4, 28.0, listOf("t_top", "b_bot", "a_shoe"), 500L)
        repository.saveTripPack(pack)
        assertEquals(pack, repository.getTripPack("pack_1"))

        // Deleting garment removes DB row, pair edges, and cutout file
        repository.recordWoreThis("t_top", "b_bot", "a_shoe", "g_emb", lane = OccasionLane.COLLEGE, nowEpochMs = 7_000L)
        assertTrue(repository.getAllPairEdges().any { it.itemAId == "g_emb" || it.itemBId == "g_emb" })

        repository.deleteGarment("g_emb")
        assertNull(repository.getGarmentById("g_emb"))
        assertFalse(cutoutFile.exists())
        assertTrue(repository.getAllPairEdges().none { it.itemAId == "g_emb" || it.itemBId == "g_emb" })
    }

    @Test
    fun `recordSwapPreference persists swapped and restored affinity deltas in Room`() = runBlocking {
        val tOrig = sampleGarment("t_orig", "Original Tee", GarmentSlot.TOP)
        val tNew = sampleGarment("t_new", "Swapped Polo", GarmentSlot.TOP)
        val b = sampleGarment("b_jeans", "Jeans", GarmentSlot.BOTTOM)
        val s = sampleGarment("s_shoe", "Sneaker", GarmentSlot.FOOTWEAR)
        repository.upsertGarment(tOrig)
        repository.upsertGarment(tNew)
        repository.upsertGarment(b)
        repository.upsertGarment(s)

        repository.recordSwapPreference(
            originalTopId = tOrig.id,
            originalBottomId = b.id,
            originalFootwearId = s.id,
            swappedTopId = tNew.id,
            swappedBottomId = b.id,
            swappedFootwearId = s.id,
            swappedSlot = GarmentSlot.TOP,
            preferSwapped = true,
            lane = OccasionLane.COLLEGE,
            nowEpochMs = 4_000L,
        )
        assertEquals(0.45, repository.getPairEdge(tNew.id, b.id)!!.affinityScore, 1e-6)
        assertEquals(-0.25, repository.getPairEdge(tOrig.id, b.id)!!.affinityScore, 1e-6)

        repository.recordSwapPreference(
            originalTopId = tOrig.id,
            originalBottomId = b.id,
            originalFootwearId = s.id,
            swappedTopId = tNew.id,
            swappedBottomId = b.id,
            swappedFootwearId = s.id,
            swappedSlot = GarmentSlot.TOP,
            preferSwapped = false,
            lane = OccasionLane.COLLEGE,
            nowEpochMs = 5_000L,
        )
        assertEquals(0.45, repository.getPairEdge(tOrig.id, b.id)!!.affinityScore, 1e-6)
        assertEquals(0.10, repository.getPairEdge(tNew.id, b.id)!!.affinityScore, 1e-6)
    }

    /**
     * Verifies recordOutfitRating updates pair affinities (0.30 * r), logs OutfitAction.RATED
     * with ratingValue, persists UserTasteModelState, avoids PASS vetoes, and leaves garments untouched.
     */
    @Test
    fun recordOutfitRating() = runBlocking {
        val top = sampleGarment("t_rate", "Rated Tee", GarmentSlot.TOP).copy(
            wearsSinceWash = 1,
            totalWears = 3,
            cooldownUntilEpochMs = 2_500L,
        )
        val bottom = sampleGarment("b_rate", "Rated Chinos", GarmentSlot.BOTTOM).copy(
            wearsSinceWash = 0,
            totalWears = 2,
            cooldownUntilEpochMs = 0L,
        )
        val shoe = sampleGarment("s_rate", "Rated Sneaker", GarmentSlot.FOOTWEAR).copy(
            wearsSinceWash = 0,
            totalWears = 5,
            cooldownUntilEpochMs = 0L,
            wearLimit = 0,
        )
        val layer = sampleGarment("l_rate", "Rated Overshirt", GarmentSlot.LAYER).copy(
            wearsSinceWash = 2,
            totalWears = 4,
            cooldownUntilEpochMs = 9_000L,
        )
        listOf(top, bottom, shoe, layer).forEach { repository.upsertGarment(it) }

        assertNull(repository.getUserTasteModel())
        assertNull(repository.observeUserTasteModel().first())

        val baseState = UserTasteModelState.initial()
        val loveState = UserTasteModelState(
            weights = baseState.weights.copyOf().apply {
                this[0] = 0.55f
                this[47] = -0.25f
            },
            covInv = baseState.covInv.copyOf().apply {
                this[0] = 0.72f
            },
            updateCount = 1,
        )

        repository.recordOutfitRating(
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            layerId = layer.id,
            lane = OccasionLane.COLLEGE,
            tempC = 21.0,
            ratingValue = OutfitRatingLevel.LOVE.reward,
            updatedTasteModel = loveState,
            ruleScore = 89.0,
            neuralScore = 81.5,
            personalScore = 77.0,
            nowEpochMs = 10_000L,
        )

        val edgesAfterLove = repository.getAllPairEdges()
        assertEquals(6, edgesAfterLove.size)
        val expectedLoveAffinity = RoomWardrobeRepository.RATING_PAIR_SCALE * OutfitRatingLevel.LOVE.reward
        assertTrue(
            edgesAfterLove.all {
                kotlin.math.abs(it.affinityScore - expectedLoveAffinity) < 1e-6 &&
                    it.pairWearCount == 0 &&
                    !it.vetoed
            },
        )
        assertEquals(loveState, repository.getUserTasteModel())
        assertEquals(loveState, repository.observeUserTasteModel().first())
        assertEquals(0, repository.getTotalWoreCount())

        val logsAfterLove = repository.observeRecentLogs(10).first()
        assertEquals(1, logsAfterLove.size)
        assertEquals(OutfitAction.RATED, logsAfterLove.single().action)
        assertEquals(OutfitRatingLevel.LOVE.reward, logsAfterLove.single().ratingValue!!, 1e-6)
        assertEquals(89.0, logsAfterLove.single().ruleScore!!, 1e-6)

        // Garment wear counters & cooldowns must remain untouched.
        val topAfter = repository.getGarmentById(top.id, nowEpochMs = 1_000L)!!
        val layerAfter = repository.getGarmentById(layer.id, nowEpochMs = 1_000L)!!
        assertEquals(1, topAfter.wearsSinceWash)
        assertEquals(3, topAfter.totalWears)
        assertEquals(2_500L, topAfter.cooldownUntilEpochMs)
        assertEquals(2, layerAfter.wearsSinceWash)
        assertEquals(4, layerAfter.totalWears)
        assertEquals(9_000L, layerAfter.cooldownUntilEpochMs)

        // Direct PASS rating on a fresh outfit must apply -0.30 * 0.80 = -0.24 without vetoing any pair.
        val topPass = sampleGarment("t_pass", "Pass Tee", GarmentSlot.TOP)
        val botPass = sampleGarment("b_pass", "Pass Jeans", GarmentSlot.BOTTOM)
        val shoePass = sampleGarment("s_pass", "Pass Boots", GarmentSlot.FOOTWEAR)
        listOf(topPass, botPass, shoePass).forEach { repository.upsertGarment(it) }

        val passState = loveState.copy(
            weights = loveState.weights.copyOf().apply { this[2] = -0.4f },
            updateCount = 2,
        )
        repository.recordOutfitRating(
            topId = topPass.id,
            bottomId = botPass.id,
            footwearId = shoePass.id,
            lane = OccasionLane.OUTING,
            tempC = 19.0,
            ratingValue = OutfitRatingLevel.PASS.reward,
            updatedTasteModel = passState,
            nowEpochMs = 11_000L,
        )

        val passEdges = listOf(
            repository.getPairEdge(topPass.id, botPass.id)!!,
            repository.getPairEdge(topPass.id, shoePass.id)!!,
            repository.getPairEdge(botPass.id, shoePass.id)!!,
        )
        val expectedPassAffinity = RoomWardrobeRepository.RATING_PAIR_SCALE * OutfitRatingLevel.PASS.reward
        assertTrue(
            passEdges.all {
                kotlin.math.abs(it.affinityScore - expectedPassAffinity) < 1e-6 &&
                    it.pairWearCount == 0 &&
                    !it.vetoed
            },
        )
        assertEquals(passState, repository.getUserTasteModel())

        // Rating change delta (PASS -> GOOD) and clearing a rating (ratingValue = null) work cleanly.
        val changeDelta = OutfitRatingLevel.GOOD.reward - OutfitRatingLevel.PASS.reward
        repository.recordOutfitRating(
            topId = topPass.id,
            bottomId = botPass.id,
            footwearId = shoePass.id,
            lane = OccasionLane.OUTING,
            ratingValue = OutfitRatingLevel.GOOD.reward,
            pairRewardDelta = changeDelta,
            updatedTasteModel = null,
            nowEpochMs = 12_000L,
        )
        val expectedGoodAffinity = RoomWardrobeRepository.RATING_PAIR_SCALE * OutfitRatingLevel.GOOD.reward
        assertEquals(expectedGoodAffinity, repository.getPairEdge(topPass.id, botPass.id)!!.affinityScore, 1e-6)
        assertEquals(passState, repository.getUserTasteModel())

        repository.recordOutfitRating(
            topId = topPass.id,
            bottomId = botPass.id,
            footwearId = shoePass.id,
            lane = OccasionLane.OUTING,
            ratingValue = null,
            pairRewardDelta = -OutfitRatingLevel.GOOD.reward,
            updatedTasteModel = null,
            nowEpochMs = 13_000L,
        )
        assertEquals(0.0, repository.getPairEdge(topPass.id, botPass.id)!!.affinityScore, 1e-6)
        val latestLog = repository.observeRecentLogs(10).first().first()
        assertEquals(OutfitAction.RATED, latestLog.action)
        assertNull(latestLog.ratingValue)
    }

    @Test
    fun `mannequinOffsetRoundTripsAndSurvivesWearUpdates`() = runBlocking {
        val customOffset = MannequinAnchorOffset(offsetX = -0.35f, offsetY = 0.45f, scale = 1.35f)
        val minBoundaryOffset = MannequinAnchorOffset(offsetX = -0.5f, offsetY = -0.5f, scale = 0.75f)
        val fp16 = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.15f })

        val top = sampleGarment("t_anchor", "Anchor Tee", GarmentSlot.TOP)
            .copy(mannequinOffset = customOffset)
        val bottom = sampleGarment("b_anchor", "Anchor Jeans", GarmentSlot.BOTTOM)
            .copy(mannequinOffset = minBoundaryOffset)
        val shoe = sampleGarment("s_anchor", "Anchor Sneaker", GarmentSlot.FOOTWEAR, wearLimit = 0)

        repository.upsertGarment(top, embeddingFp16 = fp16)
        repository.upsertGarment(bottom)
        repository.upsertGarment(shoe)

        assertEquals(customOffset, repository.getGarmentById(top.id)!!.mannequinOffset)
        assertEquals(minBoundaryOffset, repository.getGarmentById(bottom.id)!!.mannequinOffset)
        assertEquals(MannequinAnchorOffset.IDENTITY, repository.getGarmentById(shoe.id)!!.mannequinOffset)

        val observedById = repository.observeGarments().first().associateBy { it.id }
        assertEquals(customOffset, observedById.getValue(top.id).mannequinOffset)
        assertEquals(minBoundaryOffset, observedById.getValue(bottom.id).mannequinOffset)

        val updatedOffset = MannequinAnchorOffset(offsetX = 0.2f, offsetY = -0.15f, scale = 0.9f)
        repository.upsertGarment(top.copy(mannequinOffset = updatedOffset), embeddingFp16 = null)
        assertEquals(updatedOffset, repository.getGarmentById(top.id)!!.mannequinOffset)
        assertArrayEquals(fp16, repository.getGarmentEmbedding(top.id)!!.vectorFp16)

        repository.recordWoreThis(
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            lane = OccasionLane.COLLEGE,
            nowEpochMs = 20_000L,
        )
        assertEquals(updatedOffset, repository.getGarmentById(top.id, nowEpochMs = 20_000L)!!.mannequinOffset)
        assertEquals(minBoundaryOffset, repository.getGarmentById(bottom.id, nowEpochMs = 20_000L)!!.mannequinOffset)
    }

    @Test
    fun `draftGarmentsExcludedFromClosetAndConfirmedOrDiscarded`() = runBlocking {
        val activeEmb = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f })
        val draftEmb = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.3f })

        val activeTop = sampleGarment("active_top", "Active Tee", GarmentSlot.TOP, cutoutPath = "active.webp")
        val draftCutout1 = File(storagePaths.cutoutsDir, "draft_1.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val draftCutout2 = File(storagePaths.cutoutsDir, "draft_2.webp").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val draft1 = sampleGarment("draft_1", "Draft Polo", GarmentSlot.TOP, cutoutPath = "draft_1.webp").copy(isDraft = true)
        val draft2 = sampleGarment("draft_2", "Draft Chino", GarmentSlot.BOTTOM, cutoutPath = "draft_2.webp").copy(isDraft = true)

        repository.upsertGarment(activeTop, activeEmb)
        repository.upsertGarment(draft1, draftEmb)
        repository.upsertGarment(draft2, draftEmb)

        // Drafts must never leak into active closet streams, snapshots, counts, or embeddings
        assertEquals(listOf("active_top"), repository.getAllGarments(nowMs).map { it.id })
        assertEquals(listOf("active_top"), repository.observeGarments().first().map { it.id })
        assertEquals(listOf("active_top"), repository.getAvailableGarments(nowMs).map { it.id })
        assertEquals(listOf("active_top"), repository.observeAvailableGarments(nowMs).first().map { it.id })
        assertEquals(1, repository.getActiveGarmentCount())
        assertEquals(1, repository.observeActiveGarmentCount().first())
        assertEquals(listOf("active_top"), repository.getAllEmbeddings().map { it.garmentId })

        assertEquals(setOf("draft_1", "draft_2"), repository.getDraftGarments(nowMs).map { it.id }.toSet())
        assertEquals(setOf("draft_1", "draft_2"), repository.observeDraftGarments().first().map { it.id }.toSet())

        // Discard draft_2 removes row and cutout file, while refusing to delete confirmed garments
        repository.discardDraftGarment("draft_2")
        assertFalse(draftCutout2.exists())
        assertNull(repository.getGarmentById("draft_2"))
        repository.discardDraftGarment("active_top")
        assertNotNull(repository.getGarmentById("active_top"))

        // Confirm edited draft_1 preserves embedding and promotes to active closet
        repository.confirmDraftGarment(draft1.copy(name = "Confirmed Polo"))
        assertTrue(draftCutout1.exists())
        assertTrue(repository.getDraftGarments(nowMs).isEmpty())
        assertEquals(setOf("active_top", "draft_1"), repository.getAllGarments(nowMs).map { it.id }.toSet())
        assertEquals("Confirmed Polo", repository.getGarmentById("draft_1")!!.name)
        assertFalse(repository.getGarmentById("draft_1")!!.isDraft)
        assertArrayEquals(draftEmb, repository.getGarmentEmbedding("draft_1")!!.vectorFp16)
        assertEquals(2, repository.getActiveGarmentCount())
    }

    @Test
    fun `onePieceAndAccessoryWearSwapAndRating`() = runBlocking {
        val dress = sampleGarment("op_1", "Midi Dress", GarmentSlot.ONE_PIECE, wearLimit = 1)
        val shoe = sampleGarment("s_1", "Loafers", GarmentSlot.FOOTWEAR, wearLimit = 0)
        val watch = sampleGarment("acc_1", "Leather Watch", GarmentSlot.ACCESSORY, wearLimit = 0)
        val scarf = sampleGarment("acc_2", "Wool Scarf", GarmentSlot.ACCESSORY, wearLimit = 2)
        listOf(dress, shoe, watch, scarf).forEach { repository.upsertGarment(it) }

        nowMs = 50_000L
        repository.recordWoreOutfit(
            onePieceId = dress.id,
            footwearId = shoe.id,
            accessoryIds = listOf(watch.id, scarf.id),
            lane = OccasionLane.DATE,
            tempC = 19.0,
            ruleScore = 91.0,
            nowEpochMs = nowMs,
        )
        assertTrue(repository.getGarmentById(dress.id, nowMs)!!.isOnCooldown(nowMs))
        assertFalse(repository.getGarmentById(watch.id, nowMs)!!.isOnCooldown(nowMs))
        assertEquals(1, repository.getGarmentById(scarf.id, nowMs)!!.wearsSinceWash)
        assertEquals(6, repository.getAllPairEdges().size)
        assertEquals(0.25, repository.getPairEdge(dress.id, watch.id)!!.affinityScore, 1e-6)

        repository.recordSwapOutfitPiece(
            onePieceId = dress.id,
            footwearId = shoe.id,
            accessoryIds = listOf(watch.id),
            swappedSlot = GarmentSlot.ACCESSORY,
            lane = OccasionLane.DATE,
            keptPairBonus = 0.05,
            nowEpochMs = 55_000L,
        )
        assertEquals(-0.10, repository.getPairEdge(dress.id, watch.id)!!.affinityScore, 1e-6)
        assertEquals(0.30, repository.getPairEdge(dress.id, shoe.id)!!.affinityScore, 1e-6)

        repository.recordOutfitRatingFull(
            onePieceId = dress.id,
            footwearId = shoe.id,
            accessoryIds = listOf(watch.id),
            lane = OccasionLane.DATE,
            ratingValue = OutfitRatingLevel.LOVE.reward,
            nowEpochMs = 60_000L,
        )
        val logs = repository.observeRecentLogs(10).first()
        assertEquals(3, logs.size)
        assertTrue(logs.all { it.topId == null && it.bottomId == null && it.onePieceId == dress.id })
        assertEquals(listOf(watch.id), logs.first().accessoryIds)
    }

    @Test
    fun `plannedOutfitsFavoriteOutfitsAndWeeklyForecast`() = runBlocking {
        val planned1 = PlannedOutfit(
            dateIso = "2026-12-03",
            lane = OccasionLane.COLLEGE,
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            notes = "First day",
            createdAtEpochMs = 1_000L,
        )
        val planned2 = PlannedOutfit(
            dateIso = "2026-12-04",
            lane = OccasionLane.DATE,
            onePieceId = "op1",
            footwearId = "s1",
            createdAtEpochMs = 2_000L,
        )
        repository.upsertPlannedOutfit(planned1)
        repository.upsertPlannedOutfit(planned2)
        assertEquals(listOf(planned1, planned2), repository.observePlannedOutfits().first())
        assertEquals(planned2, repository.getPlannedOutfit("2026-12-04"))
        repository.deletePlannedOutfit("2026-12-03")
        assertNull(repository.getPlannedOutfit("2026-12-03"))

        val fav = FavoriteOutfit(
            id = "fav_1",
            title = "Clean Date",
            lane = OccasionLane.DATE,
            onePieceId = "op1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            createdAtEpochMs = 3_000L,
        )
        repository.upsertFavoriteOutfit(fav)
        assertEquals(listOf(fav), repository.observeFavoriteOutfits().first())
        assertEquals(fav, repository.getFavoriteOutfit("fav_1"))
        repository.deleteFavoriteOutfit("fav_1")
        assertNull(repository.getFavoriteOutfit("fav_1"))

        val day1 = DailyWeatherForecast("2026-12-03", 12.0, 21.0, 10, 0, "Clear sky", 10_000L)
        val day2 = DailyWeatherForecast("2026-12-04", 11.0, 19.0, 70, 61, "Rain", 10_000L)
        repository.saveWeeklyForecastCache(listOf(day1, day2))
        assertEquals(listOf(day1, day2), repository.observeWeeklyForecastCache().first())

        val day3 = DailyWeatherForecast("2026-12-05", 13.0, 23.0, 5, 1, "Partly cloudy", 20_000L)
        repository.saveWeeklyForecastCache(listOf(day3))
        assertEquals(listOf(day3), repository.getWeeklyForecastCache())
    }

    @Test
    fun `wishlistPersistenceAndAtomicPromoteToCloset`() = runBlocking {
        val emb = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.2f })
        val wishFile = File(storagePaths.wishlistDir, "wish_jacket.webp").apply {
            writeBytes(byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x42))
        }
        val item = StoreWishlistItem(
            id = "wish_1",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            warmth = WarmthTier.MID,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
            cutoutPath = "wishlist/wish_jacket.webp",
            embeddingFp16 = emb,
            priceNote = "$55",
            brandNote = "COS",
            addedEpochMs = 15_000L,
            lastVersatilityPct = 88,
            lastNewOutfitsCount = 21,
        )
        repository.upsertWishlistItem(item)
        assertEquals(listOf(item), repository.observeWishlistItems().first())

        // Missing file must fail safely without deleting wishlist row or inserting garment
        val missingFileItem = item.copy(id = "wish_missing", cutoutPath = "missing.webp")
        repository.upsertWishlistItem(missingFileItem)
        var failed = false
        try {
            repository.promoteWishlistItemToCloset("wish_missing", "Ghost Jacket")
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
        assertNotNull(repository.getWishlistItem("wish_missing"))
        assertTrue(repository.getAllGarments(nowMs).isEmpty())

        // Valid promotion moves file wishlist/ -> cutouts/, creates confirmed garment with embedding, and deletes wishlist row
        val promoted = repository.promoteWishlistItemToCloset("wish_1", "Olive COS Overshirt")
        assertNotNull(promoted)
        assertFalse(promoted!!.isDraft)
        assertEquals("Olive COS Overshirt", promoted.name)
        assertEquals("wish_jacket.webp", promoted.imageCutoutPath)
        assertFalse(wishFile.exists())
        val movedCutout = File(storagePaths.cutoutsDir, "wish_jacket.webp")
        assertTrue(movedCutout.exists())
        assertArrayEquals(byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x42), movedCutout.readBytes())
        assertNull(repository.getWishlistItem("wish_1"))
        assertEquals(promoted.id, repository.getGarmentById(promoted.id, nowMs)!!.id)
        assertArrayEquals(emb, repository.getGarmentEmbedding(promoted.id)!!.vectorFp16)
    }

    @Test
    fun `tasteRulesAndAgentBriefingsLifecycle`() = runBlocking {
        val rule1 = TasteRule(
            id = "rule_1",
            ruleKey = "no_sneakers_date",
            description = "Avoid athletic sneakers on date nights",
            scopeLane = OccasionLane.DATE,
            targetSlot = GarmentSlot.FOOTWEAR,
            targetGarmentId = "s_gym",
            isExclusion = true,
            weight = -1.25,
            isActive = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val rule2 = TasteRule(
            id = "rule_2",
            ruleKey = "keep_cream_overshirt",
            description = "Prefer Cream Overshirt in College lane",
            scopeLane = OccasionLane.COLLEGE,
            targetSlot = GarmentSlot.LAYER,
            targetGarmentId = "l_cream",
            isExclusion = false,
            weight = 1.0,
            isActive = false,
            createdAtEpochMs = 2_000L,
            updatedAtEpochMs = 2_000L,
        )
        repository.upsertTasteRule(rule1)
        repository.upsertTasteRule(rule2)

        assertEquals(listOf(rule2, rule1), repository.observeTasteRules().first())
        assertEquals(listOf(rule1), repository.observeActiveTasteRules().first())
        assertEquals(rule1, repository.getTasteRule("rule_1"))

        repository.setTasteRuleActive("rule_1", isActive = false, nowEpochMs = 3_000L)
        repository.setTasteRuleActive("rule_2", isActive = true, nowEpochMs = 4_000L)
        assertEquals(listOf("rule_2"), repository.getActiveTasteRules().map { it.id })
        assertEquals(false, repository.getTasteRule("rule_1")!!.isActive)

        repository.deleteTasteRule("rule_1")
        assertNull(repository.getTasteRule("rule_1"))
        assertEquals(1, repository.getTasteRules().size)

        val diff = AgentDiffMutation(
            actionLabel = "Swap Footwear",
            slot = GarmentSlot.FOOTWEAR,
            previousGarmentId = "s_loafers",
            previousLabel = "Suede Loafers",
            nextGarmentId = "s_boots",
            nextLabel = "Chelsea Boots",
            scoreDelta = -1.0,
            reason = "75% rain forecast",
        )
        val pendingBriefing = AgentBriefing(
            id = "brief_weather",
            type = AgentBriefingType.WEATHER_SHIFT_ALERT,
            status = AgentBriefingStatus.PENDING,
            title = "Weather Shift Alert",
            summary = "Rain forecast conflicts with Suede Loafers.",
            actionLabel = "Apply Swap",
            targetDateIso = "2026-12-10",
            targetGarmentIds = listOf("s_loafers", "s_boots"),
            diffMutations = listOf(diff),
            scoreImpact = -1.0,
            createdAtEpochMs = 10_000L,
            updatedAtEpochMs = 10_000L,
            expiresAtEpochMs = 20_000L,
        )
        val staleBriefing = AgentBriefing(
            id = "brief_expired",
            type = AgentBriefingType.LAUNDRY_UNBLOCK,
            status = AgentBriefingStatus.PENDING,
            title = "Laundry Unblocker",
            summary = "Washing Charcoal Chinos unlocks 12 outfits >= 85.",
            actionLabel = "Mark Clean",
            targetGarmentIds = listOf("b_chinos"),
            createdAtEpochMs = 5_000L,
            updatedAtEpochMs = 5_000L,
            expiresAtEpochMs = 15_000L,
        )
        repository.upsertAgentBriefings(listOf(pendingBriefing, staleBriefing))

        assertEquals(listOf(pendingBriefing, staleBriefing), repository.observeAgentBriefings().first())
        assertEquals(2, repository.observePendingAgentBriefings().first().size)
        assertEquals(pendingBriefing, repository.getAgentBriefing("brief_weather"))

        repository.pruneExpiredAgentBriefings(nowEpochMs = 15_000L)
        assertNull(repository.getAgentBriefing("brief_expired"))
        assertEquals(listOf("brief_weather"), repository.getPendingAgentBriefings().map { it.id })

        repository.updateAgentBriefingStatus("brief_weather", AgentBriefingStatus.APPLIED, nowEpochMs = 18_000L)
        assertTrue(repository.getPendingAgentBriefings().isEmpty())
        assertEquals(AgentBriefingStatus.APPLIED, repository.getAgentBriefing("brief_weather")!!.status)

        repository.deleteAgentBriefing("brief_weather")
        assertTrue(repository.getAgentBriefings().isEmpty())
    }
}
