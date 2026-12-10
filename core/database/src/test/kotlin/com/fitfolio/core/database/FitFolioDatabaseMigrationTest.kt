package com.fitfolio.core.database

import android.content.Context
import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.repository.RoomWardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.UserTasteModelState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioDatabaseMigrationTest {

    private lateinit var storagePaths: StoragePaths
    private lateinit var dbManager: FitFolioDatabaseManager
    private lateinit var repository: RoomWardrobeRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        storagePaths = StoragePaths.fromContext(context, databaseName = "mig.db")
            .apply { ensureDirectories() }
        deleteDbFiles(storagePaths.databaseFile)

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
        repository = RoomWardrobeRepository(dbManager, clockMs = { 50_000L })
    }

    @After
    fun tearDown() {
        dbManager.close()
        deleteDbFiles(storagePaths.databaseFile)
    }

    private fun deleteDbFiles(dbFile: File) {
        dbFile.delete()
        val parent = dbFile.parentFile ?: return
        File(parent, "${dbFile.name}-wal").delete()
        File(parent, "${dbFile.name}-shm").delete()
        File(parent, "${dbFile.name}-journal").delete()
    }

    /**
     * Verifies Migration(1, 2) adds outfit_logs.rating_value and user_taste_model while preserving v1 rows.
     */
    @Test
    fun migration1To2() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 7) / 10.0f },
        )
        createSeededV1DatabaseFile(storagePaths.databaseFile, embBytes)

        val conn = BundledSQLiteDriver().open(storagePaths.databaseFile.absolutePath)
        try {
            FitFolioDatabase.MIGRATION_1_2.migrate(conn)
            conn.execSQL("PRAGMA user_version = 2")

            val outfitLogCols = HashSet<String>()
            conn.prepare("PRAGMA table_info(outfit_logs)").use { stmt ->
                while (stmt.step()) {
                    outfitLogCols.add(stmt.getText(1))
                }
            }
            assertEquals(true, "rating_value" in outfitLogCols)

            val tables = HashSet<String>()
            conn.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").use { stmt ->
                while (stmt.step()) {
                    tables.add(stmt.getText(0))
                }
            }
            assertEquals(true, "user_taste_model" in tables)

            conn.prepare("SELECT id, rating_value FROM outfit_logs").use { stmt ->
                assertEquals(true, stmt.step())
                assertEquals("log_v1", stmt.getText(0))
                assertEquals(true, stmt.isNull(1))
            }
        } finally {
            conn.close()
        }
    }

    /**
     * Verifies chained Migration(1, 2) -> Migration(2, 3) preserves all v1 rows across all 6 tables,
     * defaults outfit_logs.rating_value to null and garments mannequin offsets to identity, and
     * supports v3 reads and writes.
     */
    @Test
    fun migration1To3() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 7) / 10.0f },
        )
        createSeededV1DatabaseFile(storagePaths.databaseFile, embBytes)

        // Opening Room v3 with MIGRATION_1_2 + MIGRATION_2_3 (no fallbackToDestructiveMigration) must migrate cleanly.
        val garments = repository.getAllGarments(nowEpochMs = 2_000L)
        assertEquals(3, garments.size)
        assertEquals(setOf("t1", "b1", "s1"), garments.map { it.id }.toSet())
        garments.forEach { garment ->
            assertEquals(MannequinAnchorOffset.IDENTITY, garment.mannequinOffset)
        }
        assertArrayEquals(embBytes, repository.getGarmentEmbedding("t1")?.vectorFp16)

        val pair = repository.getPairEdge("b1", "t1")
        assertNotNull(pair)
        assertEquals(0.25, pair!!.affinityScore, 1e-6)
        assertEquals(1, pair.pairWearCount)

        val logs = repository.observeRecentLogs(10).first()
        assertEquals(1, logs.size)
        val v1Log = logs.single()
        assertEquals("log_v1", v1Log.id)
        assertEquals(OutfitAction.WORE, v1Log.action)
        assertEquals(84.0, v1Log.ruleScore!!, 1e-6)
        assertNull(v1Log.ratingValue)

        val profiles = repository.getColorProfiles()
        assertEquals(1, profiles.size)
        assertEquals(ColorBucket.OLIVE, profiles.single().colorBucket)
        assertEquals(0.5, profiles.single().faceModifier, 1e-6)
        assertEquals(ColorProfileSource.USER_OVERRIDE, profiles.single().source)

        val weather = repository.getWeather()
        assertNotNull(weather)
        assertEquals(20.0, weather!!.tempC, 1e-6)

        val tripPack = repository.getTripPack("pack_v1")
        assertNotNull(tripPack)
        assertEquals(listOf("t1", "b1", "s1"), tripPack!!.garmentIds)

        // PRAGMA user_version must now be 6 and user_taste_model starts empty.
        val migratedVersion = dbManager.currentDatabase().useReaderConnection { conn ->
            conn.usePrepared("PRAGMA user_version") { stmt ->
                stmt.step()
                stmt.getLong(0)
            }
        }
        assertEquals(6L, migratedVersion)
        assertNull(repository.getUserTasteModel())
        assertNull(repository.observeUserTasteModel().first())

        // Verify v2/v3 reads & writes work cleanly after 1 -> 3 migration.
        val initial = UserTasteModelState.initial()
        val updatedState = UserTasteModelState(
            weights = initial.weights.copyOf().apply { this[0] = 0.42f },
            covInv = initial.covInv.copyOf().apply { this[0] = 0.85f },
            updateCount = 3,
        )
        repository.saveUserTasteModel(updatedState)
        assertEquals(updatedState, repository.getUserTasteModel())
        assertEquals(updatedState, repository.observeUserTasteModel().first())

        val nextState = updatedState.copy(
            weights = updatedState.weights.copyOf().apply { this[1] = 0.31f },
            updateCount = 4,
        )
        repository.recordOutfitRating(
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            lane = OccasionLane.COLLEGE,
            tempC = 20.0,
            ratingValue = OutfitRatingLevel.LOVE.reward,
            updatedTasteModel = nextState,
            ruleScore = 88.0,
            nowEpochMs = 60_000L,
        )
        assertEquals(nextState, repository.getUserTasteModel())
        val updatedLogs = repository.observeRecentLogs(10).first()
        assertEquals(2, updatedLogs.size)
        assertEquals(OutfitAction.RATED, updatedLogs.first().action)
        assertEquals(OutfitRatingLevel.LOVE.reward, updatedLogs.first().ratingValue!!, 1e-6)
        assertNull(updatedLogs.last().ratingValue)

        val customOffset = MannequinAnchorOffset(
            offsetX = -0.25f,
            offsetY = 0.35f,
            scale = 1.25f,
            rotationDegrees = -14f,
        )
        val top = repository.getGarmentById("t1", nowEpochMs = 2_000L)!!
        repository.upsertGarment(top.copy(mannequinOffset = customOffset))
        assertEquals(customOffset, repository.getGarmentById("t1", nowEpochMs = 2_000L)!!.mannequinOffset)
    }

    /**
     * Verifies Migration(2, 4) preserves all v2 rows across all 7 tables, defaults
     * garments mannequin offsets to identity (0f, 0f, 1f, 0f), and supports reading/writing
     * custom MannequinAnchorOffset values.
     */
    @Test
    fun migration2To3() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 5) / 10.0f },
        )
        val initial = UserTasteModelState.initial()
        val seededTaste = UserTasteModelState(
            weights = initial.weights.copyOf().apply {
                this[0] = 0.55f
                this[47] = -0.18f
            },
            covInv = initial.covInv.copyOf().apply { this[0] = 0.77f },
            updateCount = 5,
        )
        createSeededV2DatabaseFile(storagePaths.databaseFile, embBytes, seededTaste)

        val garments = repository.getAllGarments(nowEpochMs = 2_000L)
        assertEquals(3, garments.size)
        assertEquals(setOf("t1", "b1", "s1"), garments.map { it.id }.toSet())
        garments.forEach { garment ->
            assertEquals(MannequinAnchorOffset.IDENTITY, garment.mannequinOffset)
            assertEquals(0f, garment.mannequinOffset.offsetX)
            assertEquals(0f, garment.mannequinOffset.offsetY)
            assertEquals(1f, garment.mannequinOffset.scale)
            assertEquals(0f, garment.mannequinOffset.rotationDegrees)
        }
        assertArrayEquals(embBytes, repository.getGarmentEmbedding("t1")?.vectorFp16)
        assertEquals(seededTaste, repository.getUserTasteModel())

        val logs = repository.observeRecentLogs(10).first()
        assertEquals(2, logs.size)
        assertEquals(OutfitAction.RATED, logs.first().action)
        assertEquals(OutfitRatingLevel.LOVE.reward, logs.first().ratingValue!!, 1e-6)
        assertEquals(OutfitAction.WORE, logs.last().action)
        assertNull(logs.last().ratingValue)

        val migratedVersion = dbManager.currentDatabase().useReaderConnection { conn ->
            conn.usePrepared("PRAGMA user_version") { stmt ->
                stmt.step()
                stmt.getLong(0)
            }
        }
        assertEquals(6L, migratedVersion)

        val customTopOffset = MannequinAnchorOffset(offsetX = 0.45f, offsetY = -0.3f, scale = 1.35f, rotationDegrees = 18f)
        val customBottomOffset = MannequinAnchorOffset(offsetX = -0.5f, offsetY = 0.5f, scale = 0.75f, rotationDegrees = -22f)
        val top = repository.getGarmentById("t1", nowEpochMs = 2_000L)!!
        val bottom = repository.getGarmentById("b1", nowEpochMs = 2_000L)!!
        repository.upsertGarment(top.copy(mannequinOffset = customTopOffset))
        repository.upsertGarment(bottom.copy(mannequinOffset = customBottomOffset))

        val observed = repository.observeGarments().first().associateBy { it.id }
        assertEquals(customTopOffset, observed.getValue("t1").mannequinOffset)
        assertEquals(customBottomOffset, observed.getValue("b1").mannequinOffset)
        assertEquals(MannequinAnchorOffset.IDENTITY, observed.getValue("s1").mannequinOffset)
        assertArrayEquals(embBytes, repository.getGarmentEmbedding("t1")?.vectorFp16)
    }

    /**
     * Verifies Migration(3, 4) preserves existing v3 mannequin offset/scale values,
     * defaults mannequin_rotation_deg to 0f, and enables rotation persistence.
     */
    @Test
    fun migration3To4() = runBlocking {
        createSeededV2DatabaseFile(storagePaths.databaseFile)
        val conn = BundledSQLiteDriver().open(storagePaths.databaseFile.absolutePath)
        try {
            FitFolioDatabase.MIGRATION_2_3.migrate(conn)
            conn.execSQL("UPDATE garments SET mannequin_offset_x = 0.12, mannequin_offset_y = -0.18, mannequin_scale = 1.2 WHERE id = 't1'")
            conn.execSQL("PRAGMA user_version = 3")
        } finally {
            conn.close()
        }

        val garments = repository.getAllGarments(nowEpochMs = 2_000L).associateBy { it.id }
        assertEquals(
            MannequinAnchorOffset(offsetX = 0.12f, offsetY = -0.18f, scale = 1.2f, rotationDegrees = 0f),
            garments.getValue("t1").mannequinOffset,
        )
        assertEquals(MannequinAnchorOffset.IDENTITY, garments.getValue("s1").mannequinOffset)

        val rotatedShoe = garments.getValue("s1").copy(
            mannequinOffset = MannequinAnchorOffset(offsetX = 0f, offsetY = 0.04f, scale = 1.05f, rotationDegrees = 24f),
        )
        repository.upsertGarment(rotatedShoe)
        assertEquals(24f, repository.getGarmentById("s1", nowEpochMs = 2_000L)!!.mannequinOffset.rotationDegrees)
    }

    /**
     * Verifies Migration(4, 5) preserves all v4 rows across garments/outfit_logs/taste/etc.,
     * defaults is_draft = 0, recreates outfit_logs with nullable top_id/bottom_id + one_piece_id +
     * accessory_ids_json while keeping indices, and creates planned_outfits, favorite_outfits,
     * store_wishlist, and daily_weather_cache cleanly.
     */
    @Test
    fun migration4To5() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 5) / 10.0f },
        )
        createSeededV4DatabaseFile(storagePaths.databaseFile, embBytes)

        val garments = repository.getAllGarments(nowEpochMs = 2_000L).associateBy { it.id }
        assertEquals(setOf("t1", "b1", "s1"), garments.keys)
        assertEquals(false, garments.getValue("t1").isDraft)
        assertEquals(
            MannequinAnchorOffset(offsetX = 0.1f, offsetY = -0.1f, scale = 1.15f, rotationDegrees = 12f),
            garments.getValue("t1").mannequinOffset,
        )
        assertArrayEquals(embBytes, repository.getGarmentEmbedding("t1")?.vectorFp16)

        val logs = repository.observeRecentLogs(10).first()
        assertEquals(2, logs.size)
        val v4Log = logs.first { it.id == "log_v1" }
        assertEquals("t1", v4Log.topId)
        assertEquals("b1", v4Log.bottomId)
        assertNull(v4Log.onePieceId)
        assertEquals(emptyList<String>(), v4Log.accessoryIds)

        val migratedVersion = dbManager.currentDatabase().useReaderConnection { conn ->
            conn.usePrepared("PRAGMA user_version") { stmt ->
                stmt.step()
                stmt.getLong(0)
            }
        }
        assertEquals(6L, migratedVersion)

        // Verify v5 tables & one-piece/draft writes work after 4 -> 6 migration
        val draftDress = com.fitfolio.core.model.Garment(
            id = "op_draft",
            name = "Midi Dress Draft",
            slot = com.fitfolio.core.model.GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = com.fitfolio.core.model.LightnessTier.DARK,
            formality = 3,
            fit = com.fitfolio.core.model.GarmentFit.REGULAR,
            pattern = com.fitfolio.core.model.GarmentPattern.SOLID,
            fabric = com.fitfolio.core.model.FabricClass.COTTON_KNIT,
            warmth = com.fitfolio.core.model.WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
            createdAtEpochMs = 3_000L,
            isDraft = true,
        )
        repository.upsertGarment(draftDress)
        assertEquals(3, repository.getAllGarments(2_000L).size)
        assertEquals(listOf("op_draft"), repository.getDraftGarments(2_000L).map { it.id })

        repository.confirmDraftGarments(listOf("op_draft"))
        assertEquals(4, repository.getAllGarments(2_000L).size)
        assertEquals(emptyList<com.fitfolio.core.model.Garment>(), repository.getDraftGarments(2_000L))

        val watch = draftDress.copy(
            id = "acc1",
            name = "Leather Watch",
            slot = com.fitfolio.core.model.GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            isDraft = false,
            wearLimit = 0,
        )
        repository.upsertGarment(watch)

        repository.recordWoreOutfit(
            onePieceId = "op_draft",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            lane = OccasionLane.DATE,
            nowEpochMs = 5_000L,
        )
        val latestLog = repository.observeRecentLogs(1).first().single()
        assertNull(latestLog.topId)
        assertNull(latestLog.bottomId)
        assertEquals("op_draft", latestLog.onePieceId)
        assertEquals(listOf("acc1"), latestLog.accessoryIds)

        val planned = com.fitfolio.core.model.PlannedOutfit(
            dateIso = "2026-12-05",
            lane = OccasionLane.DATE,
            onePieceId = "op_draft",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            notes = "Dinner",
            createdAtEpochMs = 6_000L,
        )
        repository.upsertPlannedOutfit(planned)
        assertEquals(planned, repository.getPlannedOutfit("2026-12-05"))

        val favorite = com.fitfolio.core.model.FavoriteOutfit(
            id = "fav_1",
            title = "Go-To Date Look",
            lane = OccasionLane.DATE,
            onePieceId = "op_draft",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            createdAtEpochMs = 6_500L,
        )
        repository.upsertFavoriteOutfit(favorite)
        assertEquals(favorite, repository.getFavoriteOutfit("fav_1"))

        val forecast = com.fitfolio.core.model.DailyWeatherForecast(
            dateIso = "2026-12-05",
            tempMinC = 14.0,
            tempMaxC = 23.0,
            precipProbPct = 20,
            weatherCode = 1,
            conditionSummary = "Partly cloudy",
            fetchedEpochMs = 7_000L,
        )
        repository.saveWeeklyForecastCache(listOf(forecast))
        assertEquals(listOf(forecast), repository.getWeeklyForecastCache())
    }

    /**
     * Verifies Migration(5, 6) preserves all v5 rows across garments, outfit_logs, planned_outfits,
     * favorite_outfits, store_wishlist, and daily_weather_cache, creates taste_rules and
     * agent_briefings matching Room schema validation, and supports v6 reads and writes.
     */
    @Test
    fun migration5To6() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 5) / 10.0f },
        )
        createSeededV5DatabaseFile(storagePaths.databaseFile, embBytes)

        val garments = repository.getAllGarments(nowEpochMs = 2_000L).associateBy { it.id }
        assertEquals(setOf("t1", "b1", "s1"), garments.keys)
        assertArrayEquals(embBytes, repository.getGarmentEmbedding("t1")?.vectorFp16)
        assertNotNull(repository.getPlannedOutfit("2026-12-05"))
        assertNotNull(repository.getFavoriteOutfit("fav_v5"))
        assertNotNull(repository.getWishlistItem("wish_v5"))
        assertEquals(1, repository.getWeeklyForecastCache().size)

        val migratedVersion = dbManager.currentDatabase().useReaderConnection { conn ->
            conn.usePrepared("PRAGMA user_version") { stmt ->
                stmt.step()
                stmt.getLong(0)
            }
        }
        assertEquals(6L, migratedVersion)

        // Verify v6 taste_rules and agent_briefings tables start empty and support full CRUD
        assertEquals(emptyList<TasteRule>(), repository.getTasteRules())
        assertEquals(emptyList<AgentBriefing>(), repository.getAgentBriefings())

        val rule = TasteRule(
            id = "rule_v6",
            ruleKey = "no_athletic_date",
            description = "Avoid athletic shoes on dates",
            scopeLane = OccasionLane.DATE,
            targetSlot = GarmentSlot.FOOTWEAR,
            isExclusion = true,
            weight = -1.0,
            isActive = true,
            createdAtEpochMs = 8_000L,
            updatedAtEpochMs = 8_000L,
        )
        repository.upsertTasteRule(rule)
        assertEquals(listOf(rule), repository.observeActiveTasteRules().first())

        val briefing = AgentBriefing(
            id = "brief_v6",
            type = AgentBriefingType.LAUNDRY_UNBLOCK,
            status = AgentBriefingStatus.PENDING,
            title = "Laundry Unblocker",
            summary = "Washing Dark Jeans unlocks 4 outfits >= 85.",
            actionLabel = "Mark Clean",
            targetDateIso = "2026-12-10",
            targetGarmentIds = listOf("b1"),
            diffMutations = listOf(
                AgentDiffMutation(
                    actionLabel = "Mark Clean",
                    slot = GarmentSlot.BOTTOM,
                    nextGarmentId = "b1",
                    nextLabel = "Dark Jeans",
                    scoreDelta = 0.0,
                    reason = "Unlocks 4 outfits",
                ),
            ),
            scoreImpact = 4.0,
            createdAtEpochMs = 9_000L,
            updatedAtEpochMs = 9_000L,
            expiresAtEpochMs = 19_000L,
        )
        repository.upsertAgentBriefing(briefing)
        assertEquals(listOf(briefing), repository.observePendingAgentBriefings().first())

        repository.updateAgentBriefingStatus("brief_v6", AgentBriefingStatus.APPLIED, nowEpochMs = 10_000L)
        assertEquals(emptyList<AgentBriefing>(), repository.getPendingAgentBriefings())
        assertEquals(AgentBriefingStatus.APPLIED, repository.getAgentBriefing("brief_v6")!!.status)
    }

    /**
     * Verifies full chained migration 1 -> 2 -> 3 -> 4 -> 5 -> 6 preserves v1 rows and unlocks v6 tables.
     */
    @Test
    fun migration1To6Chain() = runBlocking {
        val embBytes = Float16Codec.encodeEmbedding(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { (it % 3) / 10.0f },
        )
        createSeededV1DatabaseFile(storagePaths.databaseFile, embBytes)

        assertEquals(setOf("t1", "b1", "s1"), repository.getAllGarments(2_000L).map { it.id }.toSet())
        val migratedVersion = dbManager.currentDatabase().useReaderConnection { conn ->
            conn.usePrepared("PRAGMA user_version") { stmt ->
                stmt.step()
                stmt.getLong(0)
            }
        }
        assertEquals(6L, migratedVersion)

        val rule = TasteRule(
            id = "rule_chain",
            ruleKey = "keep_olive_layer",
            description = "Prefer olive overshirt in College",
            scopeLane = OccasionLane.COLLEGE,
            targetSlot = GarmentSlot.LAYER,
            createdAtEpochMs = 11_000L,
        )
        repository.upsertTasteRule(rule)
        assertEquals(rule, repository.getTasteRule("rule_chain"))
    }

    companion object {
        internal fun createSeededV1DatabaseFile(
            dbFile: File,
            topEmbeddingFp16: ByteArray = Float16Codec.encodeEmbedding(
                FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f },
            ),
        ) {
            dbFile.parentFile?.mkdirs()
            if (dbFile.exists()) {
                dbFile.delete()
            }
            val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
            try {
                // Exact v1 DDL from core/database/schemas/com.fitfolio.core.database.FitFolioDatabase/1.json
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `garments` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `image_cutout_path` TEXT NOT NULL, `slot` TEXT NOT NULL, `subcategory` TEXT NOT NULL, `primary_color` TEXT NOT NULL, `secondary_color` TEXT, `lightness_tier` TEXT NOT NULL, `is_neutral` INTEGER NOT NULL, `is_denim` INTEGER NOT NULL, `formality` INTEGER NOT NULL, `is_versatile_bridge` INTEGER NOT NULL DEFAULT 0, `fit` TEXT NOT NULL, `pattern` TEXT NOT NULL, `fabric` TEXT NOT NULL, `warmth` TEXT NOT NULL, `rain_sensitive` INTEGER NOT NULL DEFAULT 0, `lanes_bitmask` INTEGER NOT NULL, `stock_count` INTEGER NOT NULL DEFAULT 1, `embedding_fp16` BLOB, `wears_since_wash` INTEGER NOT NULL DEFAULT 0, `wear_limit` INTEGER NOT NULL DEFAULT 1, `cooldown_until_epoch` INTEGER NOT NULL DEFAULT 0, `is_available` INTEGER NOT NULL DEFAULT 1, `total_wears` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_garments_slot_is_available_cooldown_until_epoch` ON `garments` (`slot`, `is_available`, `cooldown_until_epoch`)",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `item_pair_graph` (`item_a_id` TEXT NOT NULL, `item_b_id` TEXT NOT NULL, `affinity_score` REAL NOT NULL DEFAULT 0.0, `pair_wear_count` INTEGER NOT NULL DEFAULT 0, `vetoed` INTEGER NOT NULL DEFAULT 0, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`item_a_id`, `item_b_id`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `outfit_logs` (`id` TEXT NOT NULL, `top_id` TEXT NOT NULL, `bottom_id` TEXT NOT NULL, `footwear_id` TEXT NOT NULL, `layer_id` TEXT, `lane` TEXT NOT NULL, `temp_c` REAL, `action` TEXT NOT NULL, `swapped_slot` TEXT, `rule_score` REAL, `neural_score` REAL, `personal_score` REAL, `logged_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_logged_at` ON `outfit_logs` (`logged_at`)",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_action` ON `outfit_logs` (`action`)",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_color_profile` (`color_bucket` TEXT NOT NULL, `face_modifier` REAL NOT NULL DEFAULT 0.0, `source` TEXT NOT NULL, PRIMARY KEY(`color_bucket`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weather_cache` (`id` INTEGER NOT NULL, `temp_c` REAL NOT NULL, `apparent_temp_c` REAL NOT NULL, `precip_prob` REAL NOT NULL, `humidity` REAL NOT NULL, `fetched_at_epoch` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trip_packs` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `days` INTEGER NOT NULL, `target_temp_c` REAL NOT NULL, `garment_ids_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                conn.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '76d9d149fb8daca53b450997701bffff')",
                )

                conn.prepare(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('t1', 'Black Tee', '', 'TOP', 'Tee', 'BLACK', NULL, 'DARK', 1, 0, 2, 0, 'REGULAR', 'SOLID', 'COTTON_KNIT', 'LIGHT', 0, 6, 1, ?, 1, 1, 0, 1, 2, 1000)",
                ).use { stmt ->
                    stmt.bindBlob(1, topEmbeddingFp16)
                    stmt.step()
                }
                conn.execSQL(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('b1', 'Dark Jeans', '', 'BOTTOM', 'Jeans', 'DARK_DENIM', NULL, 'DARK', 1, 1, 3, 0, 'REGULAR', 'SOLID', 'DENIM', 'MID', 0, 6, 1, NULL, 0, 1, 0, 1, 1, 1001)",
                )
                conn.execSQL(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('s1', 'White Sneakers', '', 'FOOTWEAR', 'Sneaker', 'WHITE', NULL, 'LIGHT', 1, 0, 3, 1, 'REGULAR', 'SOLID', 'LEATHER_SUEDE', 'LIGHT', 0, 6, 1, NULL, 0, 0, 0, 1, 3, 1002)",
                )
                conn.execSQL(
                    "INSERT INTO item_pair_graph (item_a_id, item_b_id, affinity_score, pair_wear_count, vetoed, updated_at) VALUES ('b1', 't1', 0.25, 1, 0, 1500)",
                )
                conn.execSQL(
                    "INSERT INTO outfit_logs (id, top_id, bottom_id, footwear_id, layer_id, lane, temp_c, action, swapped_slot, rule_score, neural_score, personal_score, logged_at) VALUES ('log_v1', 't1', 'b1', 's1', NULL, 'COLLEGE', 20.5, 'WORE', NULL, 84.0, NULL, 56.25, 1500)",
                )
                conn.execSQL(
                    "INSERT INTO user_color_profile (color_bucket, face_modifier, source) VALUES ('OLIVE', 0.5, 'USER_OVERRIDE')",
                )
                conn.execSQL(
                    "INSERT INTO weather_cache (id, temp_c, apparent_temp_c, precip_prob, humidity, fetched_at_epoch) VALUES (1, 20.0, 19.5, 10.0, 45.0, 1600)",
                )
                conn.execSQL(
                    "INSERT INTO trip_packs (id, title, days, target_temp_c, garment_ids_json, created_at) VALUES ('pack_v1', 'Weekend Trip', 3, 21.0, '[\"t1\",\"b1\",\"s1\"]', 1700)",
                )
                conn.execSQL("PRAGMA user_version = 1")
            } finally {
                conn.close()
            }
        }

        internal fun createSeededV2DatabaseFile(
            dbFile: File,
            topEmbeddingFp16: ByteArray = Float16Codec.encodeEmbedding(
                FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f },
            ),
            tasteState: UserTasteModelState = UserTasteModelState.initial(),
        ) {
            dbFile.parentFile?.mkdirs()
            if (dbFile.exists()) {
                dbFile.delete()
            }
            val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
            try {
                // Exact v2 DDL from core/database/schemas/com.fitfolio.core.database.FitFolioDatabase/2.json
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `garments` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `image_cutout_path` TEXT NOT NULL, `slot` TEXT NOT NULL, `subcategory` TEXT NOT NULL, `primary_color` TEXT NOT NULL, `secondary_color` TEXT, `lightness_tier` TEXT NOT NULL, `is_neutral` INTEGER NOT NULL, `is_denim` INTEGER NOT NULL, `formality` INTEGER NOT NULL, `is_versatile_bridge` INTEGER NOT NULL DEFAULT 0, `fit` TEXT NOT NULL, `pattern` TEXT NOT NULL, `fabric` TEXT NOT NULL, `warmth` TEXT NOT NULL, `rain_sensitive` INTEGER NOT NULL DEFAULT 0, `lanes_bitmask` INTEGER NOT NULL, `stock_count` INTEGER NOT NULL DEFAULT 1, `embedding_fp16` BLOB, `wears_since_wash` INTEGER NOT NULL DEFAULT 0, `wear_limit` INTEGER NOT NULL DEFAULT 1, `cooldown_until_epoch` INTEGER NOT NULL DEFAULT 0, `is_available` INTEGER NOT NULL DEFAULT 1, `total_wears` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_garments_slot_is_available_cooldown_until_epoch` ON `garments` (`slot`, `is_available`, `cooldown_until_epoch`)",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `item_pair_graph` (`item_a_id` TEXT NOT NULL, `item_b_id` TEXT NOT NULL, `affinity_score` REAL NOT NULL DEFAULT 0.0, `pair_wear_count` INTEGER NOT NULL DEFAULT 0, `vetoed` INTEGER NOT NULL DEFAULT 0, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`item_a_id`, `item_b_id`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `outfit_logs` (`id` TEXT NOT NULL, `top_id` TEXT NOT NULL, `bottom_id` TEXT NOT NULL, `footwear_id` TEXT NOT NULL, `layer_id` TEXT, `lane` TEXT NOT NULL, `temp_c` REAL, `action` TEXT NOT NULL, `swapped_slot` TEXT, `rule_score` REAL, `neural_score` REAL, `personal_score` REAL, `logged_at` INTEGER NOT NULL, `rating_value` REAL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_logged_at` ON `outfit_logs` (`logged_at`)",
                )
                conn.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_action` ON `outfit_logs` (`action`)",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_color_profile` (`color_bucket` TEXT NOT NULL, `face_modifier` REAL NOT NULL DEFAULT 0.0, `source` TEXT NOT NULL, PRIMARY KEY(`color_bucket`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weather_cache` (`id` INTEGER NOT NULL, `temp_c` REAL NOT NULL, `apparent_temp_c` REAL NOT NULL, `precip_prob` REAL NOT NULL, `humidity` REAL NOT NULL, `fetched_at_epoch` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trip_packs` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `days` INTEGER NOT NULL, `target_temp_c` REAL NOT NULL, `garment_ids_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_taste_model` (`id` INTEGER NOT NULL, `theta_blob` BLOB NOT NULL, `cov_inv_blob` BLOB NOT NULL, `update_count` INTEGER NOT NULL DEFAULT 0, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                conn.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                conn.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '305f6e905673242106e765d6aa8a83dc')",
                )

                conn.prepare(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('t1', 'Black Tee', '', 'TOP', 'Tee', 'BLACK', NULL, 'DARK', 1, 0, 2, 0, 'REGULAR', 'SOLID', 'COTTON_KNIT', 'LIGHT', 0, 6, 1, ?, 1, 1, 0, 1, 2, 1000)",
                ).use { stmt ->
                    stmt.bindBlob(1, topEmbeddingFp16)
                    stmt.step()
                }
                conn.execSQL(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('b1', 'Dark Jeans', '', 'BOTTOM', 'Jeans', 'DARK_DENIM', NULL, 'DARK', 1, 1, 3, 0, 'REGULAR', 'SOLID', 'DENIM', 'MID', 0, 6, 1, NULL, 0, 1, 0, 1, 1, 1001)",
                )
                conn.execSQL(
                    "INSERT INTO garments (id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, embedding_fp16, wears_since_wash, wear_limit, cooldown_until_epoch, is_available, total_wears, created_at) VALUES ('s1', 'White Sneakers', '', 'FOOTWEAR', 'Sneaker', 'WHITE', NULL, 'LIGHT', 1, 0, 3, 1, 'REGULAR', 'SOLID', 'LEATHER_SUEDE', 'LIGHT', 0, 6, 1, NULL, 0, 0, 0, 1, 3, 1002)",
                )
                conn.execSQL(
                    "INSERT INTO item_pair_graph (item_a_id, item_b_id, affinity_score, pair_wear_count, vetoed, updated_at) VALUES ('b1', 't1', 0.25, 1, 0, 1500)",
                )
                conn.execSQL(
                    "INSERT INTO outfit_logs (id, top_id, bottom_id, footwear_id, layer_id, lane, temp_c, action, swapped_slot, rule_score, neural_score, personal_score, logged_at, rating_value) VALUES ('log_v1', 't1', 'b1', 's1', NULL, 'COLLEGE', 20.5, 'WORE', NULL, 84.0, NULL, 56.25, 1500, NULL)",
                )
                conn.execSQL(
                    "INSERT INTO outfit_logs (id, top_id, bottom_id, footwear_id, layer_id, lane, temp_c, action, swapped_slot, rule_score, neural_score, personal_score, logged_at, rating_value) VALUES ('log_v2', 't1', 'b1', 's1', NULL, 'COLLEGE', 20.5, 'RATED', NULL, 88.0, NULL, 60.0, 2500, 0.9)",
                )
                conn.execSQL(
                    "INSERT INTO user_color_profile (color_bucket, face_modifier, source) VALUES ('OLIVE', 0.5, 'USER_OVERRIDE')",
                )
                conn.execSQL(
                    "INSERT INTO weather_cache (id, temp_c, apparent_temp_c, precip_prob, humidity, fetched_at_epoch) VALUES (1, 20.0, 19.5, 10.0, 45.0, 1600)",
                )
                conn.execSQL(
                    "INSERT INTO trip_packs (id, title, days, target_temp_c, garment_ids_json, created_at) VALUES ('pack_v1', 'Weekend Trip', 3, 21.0, '[\"t1\",\"b1\",\"s1\"]', 1700)",
                )
                conn.prepare(
                    "INSERT INTO user_taste_model (id, theta_blob, cov_inv_blob, update_count, updated_at) VALUES (1, ?, ?, ?, 2600)",
                ).use { stmt ->
                    stmt.bindBlob(1, TasteModelBlobCodec.encodeWeights(tasteState.weights))
                    stmt.bindBlob(2, TasteModelBlobCodec.encodeCovInv(tasteState.covInv))
                    stmt.bindLong(3, tasteState.updateCount.toLong())
                    stmt.step()
                }
                conn.execSQL("PRAGMA user_version = 2")
            } finally {
                conn.close()
            }
        }

        internal fun createSeededV4DatabaseFile(
            dbFile: File,
            topEmbeddingFp16: ByteArray = Float16Codec.encodeEmbedding(
                FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f },
            ),
            tasteState: UserTasteModelState = UserTasteModelState.initial(),
        ) {
            createSeededV2DatabaseFile(dbFile, topEmbeddingFp16, tasteState)
            val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
            try {
                runBlocking {
                    FitFolioDatabase.MIGRATION_2_3.migrate(conn)
                    FitFolioDatabase.MIGRATION_3_4.migrate(conn)
                }
                conn.execSQL(
                    "UPDATE garments SET mannequin_offset_x = 0.1, mannequin_offset_y = -0.1, mannequin_scale = 1.15, mannequin_rotation_deg = 12.0 WHERE id = 't1'",
                )
                conn.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '789a8818030779eee54b08beba282a82')",
                )
                conn.execSQL("PRAGMA user_version = 4")
            } finally {
                conn.close()
            }
        }

        internal fun createSeededV5DatabaseFile(
            dbFile: File,
            topEmbeddingFp16: ByteArray = Float16Codec.encodeEmbedding(
                FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f },
            ),
            tasteState: UserTasteModelState = UserTasteModelState.initial(),
        ) {
            createSeededV4DatabaseFile(dbFile, topEmbeddingFp16, tasteState)
            val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
            try {
                runBlocking {
                    FitFolioDatabase.MIGRATION_4_5.migrate(conn)
                }
                conn.execSQL(
                    "INSERT INTO planned_outfits (date_iso, lane, top_id, bottom_id, one_piece_id, footwear_id, layer_id, accessory_ids_json, notes, created_at_epoch_ms) " +
                        "VALUES ('2026-12-05', 'COLLEGE', 't1', 'b1', NULL, 's1', NULL, '[]', 'Library day', 5000)",
                )
                conn.execSQL(
                    "INSERT INTO favorite_outfits (id, title, lane, top_id, bottom_id, one_piece_id, footwear_id, layer_id, accessory_ids_json, created_at_epoch_ms) " +
                        "VALUES ('fav_v5', 'College Uniform', 'COLLEGE', 't1', 'b1', NULL, 's1', NULL, '[]', 5100)",
                )
                conn.execSQL(
                    "INSERT INTO store_wishlist (id, slot, sub_category, primary_color, lightness_tier, formality_level, warmth_tier, fit, fabric, occasions_json, cutout_path, embedding_fp16, price_note, brand_note, added_epoch_ms, last_versatility_pct, last_new_outfits_count) " +
                        "VALUES ('wish_v5', 'LAYER', 'Overshirt/Shacket', 'OLIVE', 'MID', 3, 'MID', 'REGULAR', 'CHINO_TWILL', '[\"COLLEGE\"]', '', X'', '$49', 'COS', 5200, 78, 12)",
                )
                conn.execSQL(
                    "INSERT INTO daily_weather_cache (date_iso, temp_min_c, temp_max_c, precip_prob_pct, weather_code, condition_summary, fetched_epoch_ms) " +
                        "VALUES ('2026-12-05', 14.0, 22.0, 15, 1, 'Partly cloudy', 5300)",
                )
                conn.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '488a7af105feb35d854c701a55996f62')",
                )
                conn.execSQL("PRAGMA user_version = 5")
            } finally {
                conn.close()
            }
        }
    }
}
