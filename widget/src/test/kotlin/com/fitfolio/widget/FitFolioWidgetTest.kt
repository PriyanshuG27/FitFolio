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
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, initialPayload)
        }

        // Forged / mismatched ActionParameters across any slot must be rejected without modifying repository
        val forgedCases = listOf(
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to "../evil",
                WoreItActionCallback.PARAM_BOTTOM_ID to active.bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to active.top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to "bad id with spaces",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to active.top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to active.bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to "",
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to active.top.id,
                WoreItActionCallback.PARAM_BOTTOM_ID to active.bottom.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_LAYER_ID to "../layer",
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
            WoreItActionCallback.PARAM_TOP_ID to active.top.id,
            WoreItActionCallback.PARAM_BOTTOM_ID to active.bottom.id,
            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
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
        val (kA, kB) = PairEdge.canonicalKey(active.top.id, active.bottom.id)
        val edge = repo.getPairEdge(kA, kB)
        assertNotNull(edge)
        assertEquals(1, edge!!.pairWearCount)
        assertTrue(repo.getGarmentById(active.top.id)!!.isOnCooldown(2_000_000L))

        val refreshed = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals("Logged outfit! Laundry & taste updated.", refreshed.statusBanner)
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

        override fun observeGarments(): Flow<List<Garment>> = garmentsFlow
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = garmentsFlow
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garmentsFlow.value
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = garmentsFlow.value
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
            woreCalls++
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
    )
}
