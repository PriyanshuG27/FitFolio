package com.fitfolio.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.GlanceId
import androidx.glance.action.actionParametersOf
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioWidgetTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeGlanceId(val tag: String = "widget_1") : GlanceId

    private class InMemoryPreferencesGateway(
        initialPrefs: Preferences = mutablePreferencesOf(),
    ) : WidgetStateGateway {
        var currentPrefs: Preferences = initialPrefs
            private set
        var updateNotifications = 0

        override suspend fun readPreferences(context: Context, glanceId: GlanceId): Preferences =
            currentPrefs

        override suspend fun updatePreferences(
            context: Context,
            glanceId: GlanceId,
            transform: (MutablePreferences) -> Unit,
        ) {
            val next = currentPrefs.toMutablePreferences()
            transform(next)
            currentPrefs = next
        }

        override suspend fun notifyWidgetUpdated(context: Context, glanceId: GlanceId) {
            updateNotifications++
        }
    }

    @Test
    fun dataStoreShuffleCyclesTopPicksAndHandlesBoundsSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = InMemoryPreferencesGateway()
        val glanceId = FakeGlanceId()

        val repo = FakeWidgetRepository(seedCloset())
        val payload = WidgetRefreshHelper.computePayload(repo, nowEpochMs = 1_000_000L)
        assertTrue("Expected >= 2 diverse outfits to shuffle", payload.picks.size >= 2)

        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, payload)
        }

        assertEquals(0, WidgetStateCodec.read(gateway.currentPrefs).selectedIndex)
        ShuffleOutfitActionCallback.executeShuffle(context, glanceId, gateway, repo)
        assertEquals(1, WidgetStateCodec.read(gateway.currentPrefs).selectedIndex)
        assertEquals(1, gateway.updateNotifications)

        // Cycle through all picks and verify wrap-around back to 0
        repeat(payload.picks.size - 1) {
            ShuffleOutfitActionCallback.executeShuffle(context, glanceId, gateway, repo)
        }
        assertEquals(0, WidgetStateCodec.read(gateway.currentPrefs).selectedIndex)

        // Verify single-write Preferences DataStore disk persistence round-trip
        val dsFile = File(tempFolder.newFolder(), "widget_roundtrip.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { dsFile },
        )
        dataStore.edit { prefs ->
            WidgetStateCodec.write(prefs, payload.copy(selectedIndex = 1))
        }
        assertEquals(1, WidgetStateCodec.read(dataStore.data.first()).selectedIndex)

        // Verify out-of-bounds / negative selectedIndex & traversal cutout names are sanitized
        val dirtyPrefs = mutablePreferencesOf()
        WidgetStateCodec.write(
            dirtyPrefs,
            payload.copy(selectedIndex = 999),
        )
        assertEquals(payload.picks.lastIndex, WidgetStateCodec.read(dirtyPrefs).selectedIndex)
        assertEquals("", sanitizeCutoutFileName("../secret/cutout.webp"))
        assertEquals("", sanitizeCutoutFileName("/data/user/0/com.fitfolio/files/cutouts/a.webp"))
        assertEquals("g_top1.webp", sanitizeCutoutFileName("g_top1.webp"))
    }

    @Test
    fun woreItActionCallbackUpdatesPairGraphCooldownsAndRefreshesState() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = InMemoryPreferencesGateway()
        val glanceId = FakeGlanceId()

        val repo = FakeWidgetRepository(seedCloset())
        val initialPayload = WidgetRefreshHelper.computePayload(repo, nowEpochMs = 1_000_000L)
        val active = initialPayload.activeOutfit()!!
        val top = active.top!!
        val bottom = active.bottom!!
        assertNull(active.onePiece)
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, initialPayload)
        }

        // Forged / mismatched ActionParameters across any slot must be rejected without modifying repository
        val forgedCases = listOf(
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to "../evil",
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to "bad id with spaces",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to "",
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_LAYER_ID to "../layer",
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to "",
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_ONE_PIECE_ID to "op_forged",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_ACCESSORY_ID to "acc_forged",
            ),
        )
        for (forgedParams in forgedCases) {
            assertFalse(
                WoreItActionCallback.executeWoreIt(
                    context = context,
                    glanceId = glanceId,
                    parameters = forgedParams,
                    repository = repo,
                    gateway = gateway,
                    nowEpochMs = 2_000_000L,
                ),
            )
        }
        assertEquals(0, repo.woreCalls)

        // Valid ActionParameters log wear, update pair edges & laundry cooldowns, and refresh state
        val validParams = actionParametersOf(
            WoreItActionCallback.PARAM_TOP_ID to top.id,
            WoreItActionCallback.PARAM_BOTTOM_ID to bottom.id,
            WoreItActionCallback.PARAM_ONE_PIECE_ID to (active.onePiece?.id ?: ""),
            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
            WoreItActionCallback.PARAM_ACCESSORY_ID to (active.accessory?.id ?: ""),
        )
        assertTrue(
            WoreItActionCallback.executeWoreIt(
                context = context,
                glanceId = glanceId,
                parameters = validParams,
                repository = repo,
                gateway = gateway,
                nowEpochMs = 2_000_000L,
            ),
        )
        assertEquals(1, repo.woreCalls)
        assertEquals(1, repo.getTotalWoreCount())
        val (kA, kB) = PairEdge.canonicalKey(top.id, bottom.id)
        val edge = repo.getPairEdge(kA, kB)
        assertNotNull(edge)
        assertEquals(1, edge!!.pairWearCount)
        assertTrue(repo.getGarmentById(top.id)!!.isOnCooldown(2_000_000L))

        val refreshed = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals("Logged outfit! Laundry & taste updated.", refreshed.statusBanner)
        assertEquals(1, gateway.updateNotifications)
    }

    @Test
    fun onePieceAndAccessoryWidgetRefreshExcludesDraftsAndLogsWoreOutfit() = runTest {
        assertEquals("One-Piece", WidgetRefreshHelper.slotShortLabel(GarmentSlot.ONE_PIECE))
        assertEquals("Accessory", WidgetRefreshHelper.slotShortLabel(GarmentSlot.ACCESSORY))
        assertEquals("Top", WidgetRefreshHelper.slotShortLabel(GarmentSlot.TOP))
        assertEquals("Bottom", WidgetRefreshHelper.slotShortLabel(GarmentSlot.BOTTOM))
        assertEquals("Layer", WidgetRefreshHelper.slotShortLabel(GarmentSlot.LAYER))
        assertEquals("Shoes", WidgetRefreshHelper.slotShortLabel(GarmentSlot.FOOTWEAR))

        val closetWithDrafts = listOf(
            garment("op_nvy", "Navy Midi Dress", GarmentSlot.ONE_PIECE, ColorBucket.NAVY, wearLimit = 1),
            garment("op_olv", "Olive Jumpsuit", GarmentSlot.ONE_PIECE, ColorBucket.OLIVE, wearLimit = 1),
            garment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, isBridge = true, wearLimit = 0),
            garment("acc_watch", "Black Watch", GarmentSlot.ACCESSORY, ColorBucket.BLACK, isBridge = true, wearLimit = 0),
            garment("t_draft", "Draft Tee", GarmentSlot.TOP, ColorBucket.WHITE, isDraft = true),
            garment("b_draft", "Draft Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, isDraft = true),
            garment("op_draft", "Draft Dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK, isDraft = true),
            garment("s_draft", "Draft Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.BLACK, isBridge = true, isDraft = true),
            garment("acc_draft", "Draft Tote", GarmentSlot.ACCESSORY, ColorBucket.BEIGE_KHAKI, isBridge = true, isDraft = true),
        )
        val repo = FakeWidgetRepository(closetWithDrafts)
        // Exercise defense-in-depth inside WidgetRefreshHelper.computePayload even when a repo returns drafts.
        val unfilteredRepo = object : WardrobeRepository by repo {
            override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = closetWithDrafts
        }

        val payload = WidgetRefreshHelper.computePayload(unfilteredRepo, nowEpochMs = 1_000_000L)
        assertTrue("Expected >= 2 one-piece outfits", payload.picks.size >= 2)
        val draftIds = setOf("t_draft", "b_draft", "op_draft", "s_draft", "acc_draft")
        assertTrue(payload.picks.all { pick ->
            pick.onePiece != null &&
                pick.top == null &&
                pick.bottom == null &&
                pick.accessory?.id == "acc_watch" &&
                pick.hasValidDistinctIds() &&
                pick.distinctGarmentIds().none { it in draftIds }
        })

        val active = payload.activeOutfit()!!
        assertEquals(
            listOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR, GarmentSlot.ACCESSORY),
            active.pieces().map { it.slot },
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = InMemoryPreferencesGateway()
        val glanceId = FakeGlanceId("one_piece_widget")
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, payload)
        }
        val persistedActive = WidgetStateCodec.read(gateway.currentPrefs).activeOutfit()
        assertNotNull(persistedActive)
        assertEquals(active.onePiece!!.id, persistedActive!!.onePiece!!.id)
        assertEquals("acc_watch", persistedActive.accessory!!.id)
        assertNull(persistedActive.top)
        assertNull(persistedActive.bottom)

        // Malformed summaries (missing both onePiece and top/bottom, or setting both) must be dropped by codec.
        val malformedEmpty = active.copy(onePiece = null, top = null, bottom = null)
        val malformedBoth = active.copy(top = WidgetGarmentSummary("t1", "Tee", GarmentSlot.TOP, "WHITE"))
        assertFalse(malformedEmpty.hasValidDistinctIds())
        assertFalse(malformedBoth.hasValidDistinctIds())
        val dirtyPrefs = mutablePreferencesOf()
        WidgetStateCodec.write(dirtyPrefs, payload.copy(picks = listOf(malformedEmpty, malformedBoth, active)))
        assertEquals(1, WidgetStateCodec.read(dirtyPrefs).picks.size)

        // Forged parameters against a one-piece + accessory outfit must be rejected.
        val forgedOnePieceCases = listOf(
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to "",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_ACCESSORY_ID to active.accessory!!.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to "../evil",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to "t_forged",
                WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_BOTTOM_ID to "b_forged",
                WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_ACCESSORY_ID to "",
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_ACCESSORY_ID to "acc_other",
            ),
        )
        for (forged in forgedOnePieceCases) {
            assertFalse(
                WoreItActionCallback.executeWoreIt(
                    context = context,
                    glanceId = glanceId,
                    parameters = forged,
                    repository = repo,
                    gateway = gateway,
                    nowEpochMs = 2_000_000L,
                ),
            )
        }
        assertEquals(0, repo.woreCalls)

        // Swapped non-empty accessory param when active outfit has no accessory must also be rejected.
        val noAccessoryGlanceId = FakeGlanceId("one_piece_no_acc")
        val noAccessoryGateway = InMemoryPreferencesGateway()
        noAccessoryGateway.updatePreferences(context, noAccessoryGlanceId) { prefs ->
            WidgetStateCodec.write(prefs, payload.copy(picks = listOf(active.copy(accessory = null))))
        }
        assertFalse(
            WoreItActionCallback.executeWoreIt(
                context = context,
                glanceId = noAccessoryGlanceId,
                parameters = actionParametersOf(
                    WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
                    WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                    WoreItActionCallback.PARAM_ACCESSORY_ID to "acc_watch",
                ),
                repository = repo,
                gateway = noAccessoryGateway,
                nowEpochMs = 2_000_000L,
            ),
        )
        assertEquals(0, repo.woreCalls)

        // Valid 1-tap Wore It logs one-piece + accessory via recordWoreOutfit, updates cooldown & edges, and refreshes.
        val validParams = actionParametersOf(
            WoreItActionCallback.PARAM_TOP_ID to "",
            WoreItActionCallback.PARAM_BOTTOM_ID to "",
            WoreItActionCallback.PARAM_ONE_PIECE_ID to active.onePiece!!.id,
            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
            WoreItActionCallback.PARAM_ACCESSORY_ID to active.accessory!!.id,
        )
        assertTrue(
            WoreItActionCallback.executeWoreIt(
                context = context,
                glanceId = glanceId,
                parameters = validParams,
                repository = repo,
                gateway = gateway,
                nowEpochMs = 2_000_000L,
            ),
        )
        assertEquals(1, repo.woreCalls)
        assertEquals(1, repo.getTotalWoreCount())
        val wornDressId = active.onePiece!!.id
        val accEdge = repo.getPairEdge(wornDressId, "acc_watch")
        assertNotNull(accEdge)
        assertEquals(1, accEdge!!.pairWearCount)
        assertTrue(repo.getGarmentById(wornDressId)!!.isOnCooldown(2_000_000L))

        val refreshed = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals("Logged outfit! Laundry & taste updated.", refreshed.statusBanner)
        assertNotNull(refreshed.activeOutfit())
        assertTrue(refreshed.activeOutfit()!!.onePiece!!.id != wornDressId)
        assertEquals(1, gateway.updateNotifications)
    }

    @Test
    fun morningWidgetWorkerExecutesPureKotlinAndSchedulerTargets730Am() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = FakeWidgetRepository(seedCloset())
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = MorningWidgetRefreshWorker(appContext, workerParameters, repo)
        }
        val worker = TestListenableWorkerBuilder<MorningWidgetRefreshWorker>(context)
            .setWorkerFactory(factory)
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)

        // Before 7:30 AM (06:00) -> 90 minutes delay
        val beforeCal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(90L * 60L * 1000L, MorningWidgetScheduler.computeInitialDelayMs(beforeCal.timeInMillis))

        // After 7:30 AM (08:30) -> 23 hours delay (next day 07:30)
        val afterCal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 8, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(23L * 60L * 60L * 1000L, MorningWidgetScheduler.computeInitialDelayMs(afterCal.timeInMillis))
    }

    @Test
    fun safeCutoutThumbnailDecoderBlocksTraversalAndLoadsValidWebp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cutoutsDir = StoragePaths.fromContext(context).cutoutsDir.apply { mkdirs() }
        val validFile = File(cutoutsDir, "g_valid_widget.webp")
        val sampleBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        try {
            FileOutputStream(validFile).use { out ->
                sampleBmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            assertNull(WidgetRefreshHelper.decodeSafeCutoutThumbnail(context, "../g_valid_widget.webp"))
            assertNull(WidgetRefreshHelper.decodeSafeCutoutThumbnail(context, "missing.webp"))
            val loaded = WidgetRefreshHelper.decodeSafeCutoutThumbnail(context, "g_valid_widget.webp")
            assertNotNull(loaded)
            loaded?.recycle()
        } finally {
            sampleBmp.recycle()
            validFile.delete()
        }
    }

    private class FakeWidgetRepository(
        initialGarments: List<Garment>,
    ) : WardrobeRepository {
        val garmentsFlow = MutableStateFlow(initialGarments)
        val pairEdgesFlow = MutableStateFlow<List<PairEdge>>(emptyList())
        val woreCountFlow = MutableStateFlow(0)
        val weatherFlow = MutableStateFlow<WeatherContext?>(WeatherContext(tempC = 20.0, precipProb = 0.0))
        var woreCalls = 0

        override fun observeGarments(): Flow<List<Garment>> =
            garmentsFlow.map { list -> list.filterNot { it.isDraft } }
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
            garmentsFlow.map { list -> list.filter { !it.isDraft && !it.isOnCooldown(nowEpochMs) } }
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> =
            garmentsFlow.value.filterNot { it.isDraft }
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
            garmentsFlow.value.filter { !it.isDraft && !it.isOnCooldown(nowEpochMs) }
        override fun observeDraftGarments(): Flow<List<Garment>> =
            garmentsFlow.map { list -> list.filter { it.isDraft } }
        override suspend fun getDraftGarments(nowEpochMs: Long): List<Garment> =
            garmentsFlow.value.filter { it.isDraft }
        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
            garmentsFlow.value.firstOrNull { it.id == id }
        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {}
        override suspend fun deleteGarment(id: String) {}
        override suspend fun updateStockCount(id: String, stockCount: Int) {}
        override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? = null
        override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = emptyList()
        override suspend fun saveEmbedding(embedding: GarmentEmbedding) {}
        override suspend fun markDidLaundry() {}
        override suspend fun markCleanNow(garmentId: String) {}
        override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}
        override fun observePairEdges(): Flow<List<PairEdge>> = pairEdgesFlow
        override suspend fun getAllPairEdges(): List<PairEdge> = pairEdgesFlow.value
        override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? {
            val (a, b) = PairEdge.canonicalKey(itemId1, itemId2)
            return pairEdgesFlow.value.firstOrNull { it.itemAId == a && it.itemBId == b }
        }
        override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = emptyFlow()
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
            val byId = garmentsFlow.value.associateBy { it.id }
            val outfit = OutfitCandidate(
                top = topId?.let { byId.getValue(it) },
                bottom = bottomId?.let { byId.getValue(it) },
                onePiece = onePieceId?.let { byId.getValue(it) },
                footwear = byId.getValue(footwearId),
                layer = layerId?.let { byId.getValue(it) },
                accessory = accessoryIds.firstOrNull()?.let { byId.getValue(it) },
                score = ruleScore ?: 80.0,
                ruleScore = ruleScore ?: 80.0,
                colorScore = 80.0,
                silhouetteScore = 80.0,
                footwearScore = 80.0,
                faceScore = 50.0,
                untriedMatch = UntriedMatchMetadata(isUntried = false),
            )
            require(outfit.garments().none { it.isDraft }) { "Cannot log wear for draft garments" }
            woreCalls++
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
            woreCountFlow.value += 1
        }

        override suspend fun recordSwapOnePiece(topId: String, bottomId: String, footwearId: String, layerId: String?, swappedSlot: GarmentSlot, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, keptPairBonus: Double, nowEpochMs: Long) {}
        override suspend fun recordNeverPair(itemId1: String, itemId2: String, topId: String?, bottomId: String?, footwearId: String?, layerId: String?, lane: OccasionLane?, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override fun observeColorProfiles(): Flow<List<UserColorProfile>> = MutableStateFlow(emptyList())
        override suspend fun getColorProfiles(): List<UserColorProfile> = emptyList()
        override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {}
        override fun observeWeather(): Flow<WeatherContext?> = weatherFlow
        override suspend fun getWeather(): WeatherContext? = weatherFlow.value
        override suspend fun saveWeather(weather: WeatherContext) { weatherFlow.value = weather }
        override fun observeTripPacks(): Flow<List<TripPack>> = emptyFlow()
        override suspend fun getTripPack(id: String): TripPack? = null
        override suspend fun saveTripPack(tripPack: TripPack) {}
        override suspend fun deleteTripPack(id: String) {}
    }

    private fun seedCloset(): List<Garment> = listOf(
        garment("t_blk", "Black Tee", GarmentSlot.TOP, ColorBucket.BLACK, wearLimit = 1),
        garment("t_wht", "White Tee", GarmentSlot.TOP, ColorBucket.WHITE, wearLimit = 1),
        garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, wearLimit = 1),
        garment("b_bge", "Beige Trousers", GarmentSlot.BOTTOM, ColorBucket.BEIGE_KHAKI, fabric = FabricClass.CHINO_TWILL, wearLimit = 2),
        garment("b_dn", "Dark Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM, wearLimit = 3),
        garment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, isBridge = true, wearLimit = 0),
    )

    private fun garment(
        id: String,
        name: String,
        slot: GarmentSlot,
        color: ColorBucket,
        formality: Int = 3,
        fabric: FabricClass = FabricClass.COTTON_KNIT,
        isBridge: Boolean = false,
        wearLimit: Int = 1,
        isDraft: Boolean = false,
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = name,
        primaryColor = color,
        lightnessTier = color.defaultLightness,
        formality = formality,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = fabric,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.OUTING, OccasionLane.DATE),
        isVersatileBridge = isBridge,
        wearLimit = wearLimit,
        isDraft = isDraft,
    )
}
