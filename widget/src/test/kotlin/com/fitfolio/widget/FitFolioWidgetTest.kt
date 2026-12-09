package com.fitfolio.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.GlanceId
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.SizeMode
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
import com.fitfolio.core.model.PlannedOutfit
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
import java.util.TimeZone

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
        val onePiece = active.onePiece!!
        val accessory = active.accessory!!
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
        assertEquals(onePiece.id, persistedActive!!.onePiece!!.id)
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
                WoreItActionCallback.PARAM_ACCESSORY_ID to accessory.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to "../evil",
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_TOP_ID to "t_forged",
                WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_BOTTOM_ID to "b_forged",
                WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
                WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
                WoreItActionCallback.PARAM_ACCESSORY_ID to "",
            ),
            actionParametersOf(
                WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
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
                    WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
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
            WoreItActionCallback.PARAM_ONE_PIECE_ID to onePiece.id,
            WoreItActionCallback.PARAM_FOOTWEAR_ID to active.footwear.id,
            WoreItActionCallback.PARAM_LAYER_ID to (active.layer?.id ?: ""),
            WoreItActionCallback.PARAM_ACCESSORY_ID to accessory.id,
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
        val wornDressId = onePiece.id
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

    @Test
    fun plannedOutfitForTodayIsQueriedFirstAndPrioritizedBeforeMorningPicks() = runTest {
        val utc = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.DECEMBER, 9, 8, 15, 0)
        }
        val now = cal.timeInMillis
        val todayIso = WidgetRefreshHelper.formatTodayIso(now, utc)
        assertEquals("2026-12-09", todayIso)

        val planned = PlannedOutfit(
            dateIso = todayIso,
            lane = OccasionLane.DATE,
            topId = "t_nvy",
            bottomId = "b_bge",
            footwearId = "s_wht",
            notes = "Evening gallery opening",
            createdAtEpochMs = now - 3_600_000L,
        )
        val repo = FakeWidgetRepository(seedCloset()).apply {
            plannedOutfitsByDate[todayIso] = planned
        }

        // Default refresh queries getPlannedOutfit(todayIso) FIRST and promotes today's plan to slot 0.
        val payload = WidgetRefreshHelper.computePayload(repo, nowEpochMs = now, timeZone = utc)
        assertEquals("getPlannedOutfit:$todayIso", repo.callLog.firstOrNull())
        assertTrue(payload.isPlannedForToday)
        assertEquals(OccasionLane.DATE, payload.selectedLane)
        assertEquals(OccasionLane.DATE, payload.lane)
        assertTrue("Expected morning suggestions appended after planned look", payload.picks.size >= 2)

        val primary = payload.picks.first()
        assertTrue(primary.isPlanned)
        assertEquals("t_nvy", primary.top?.id)
        assertEquals("b_bge", primary.bottom?.id)
        assertEquals("s_wht", primary.footwear.id)
        assertEquals("Evening gallery opening", primary.rationale)
        assertEquals(OccasionLane.DATE, primary.lane)

        // Ensure planned look is not duplicated inside appended morning suggestions.
        val plannedKey = primary.tupleKey()
        assertEquals(1, payload.picks.count { it.tupleKey() == plannedKey })
        assertTrue(payload.picks.drop(1).all { !it.isPlanned && it.lane == OccasionLane.DATE })

        // Explicitly cycling selectedLane away from planned.lane filters purely to the selected lane.
        val collegeOnly = WidgetRefreshHelper.computePayload(
            repository = repo,
            nowEpochMs = now,
            selectedLane = OccasionLane.COLLEGE,
            timeZone = utc,
        )
        assertEquals(OccasionLane.COLLEGE, collegeOnly.selectedLane)
        assertFalse(collegeOnly.isPlannedForToday)
        assertTrue(collegeOnly.picks.isNotEmpty())
        assertTrue(collegeOnly.picks.none { it.isPlanned })

        // Cycling back to planned.lane restores today's PlannedOutfit at slot 0.
        val backToDate = WidgetRefreshHelper.computePayload(
            repository = repo,
            nowEpochMs = now,
            selectedLane = OccasionLane.DATE,
            timeZone = utc,
        )
        assertTrue(backToDate.isPlannedForToday)
        assertTrue(backToDate.picks.first().isPlanned)

        // If a constituent garment goes into laundry cooldown, PlannedOutfit falls back cleanly to morning picks.
        repo.garmentsFlow.value = repo.garmentsFlow.value.map {
            if (it.id == "t_nvy") it.copy(inLaundry = true) else it
        }
        val fallbackPayload = WidgetRefreshHelper.computePayload(repo, nowEpochMs = now, timeZone = utc)
        assertFalse(fallbackPayload.isPlannedForToday)
        assertTrue(fallbackPayload.picks.isNotEmpty())
        assertTrue(fallbackPayload.picks.none { it.isPlanned })

        // One-piece PlannedOutfit with accessory and notes also promotes cleanly to slot 0.
        val onePieceCloset = seedCloset() + listOf(
            garment("op_planned", "Emerald Slip Dress", GarmentSlot.ONE_PIECE, ColorBucket.FOREST_GREEN),
            garment("acc_planned", "Gold Cuff", GarmentSlot.ACCESSORY, ColorBucket.BEIGE_KHAKI),
        )
        val onePieceRepo = FakeWidgetRepository(onePieceCloset).apply {
            plannedOutfitsByDate[todayIso] = PlannedOutfit(
                dateIso = todayIso,
                lane = OccasionLane.OUTING,
                onePieceId = "op_planned",
                footwearId = "s_wht",
                accessoryIds = listOf("acc_planned"),
                notes = "Dinner with friends",
                createdAtEpochMs = now,
            )
        }
        val onePiecePayload = WidgetRefreshHelper.computePayload(onePieceRepo, nowEpochMs = now, timeZone = utc)
        assertTrue(onePiecePayload.isPlannedForToday)
        assertEquals(OccasionLane.OUTING, onePiecePayload.selectedLane)
        assertTrue(onePiecePayload.picks.first().isPlanned)
        assertEquals("op_planned", onePiecePayload.picks.first().onePiece?.id)
        assertEquals("acc_planned", onePiecePayload.picks.first().accessory?.id)
        assertEquals("Dinner with friends", onePiecePayload.picks.first().rationale)
    }

    @Test
    fun widgetStatePayloadRoundTripAndLegacyJsonBackwardsCompatibility() {
        val legacyJson = """
            {
              "picks": [
                {
                  "top": {"id": "t_blk", "name": "Black Tee", "slot": "TOP", "colorName": "BLACK"},
                  "bottom": {"id": "b_bge", "name": "Beige Trousers", "slot": "BOTTOM", "colorName": "BEIGE_KHAKI"},
                  "footwear": {"id": "s_wht", "name": "White Sneaker", "slot": "FOOTWEAR", "colorName": "WHITE"},
                  "lane": "OUTING",
                  "scoreRounded": 88,
                  "tempCRounded": 20,
                  "isRainy": false
                }
              ],
              "selectedIndex": 0,
              "tempCRounded": 20,
              "isRainy": false,
              "lane": "OUTING",
              "updatedAtEpochMs": 123456789,
              "unknownFutureKey": "ignored"
            }
        """.trimIndent()

        val legacyPrefs = mutablePreferencesOf(WidgetStateCodec.KEY_STATE_JSON to legacyJson)
        val decoded = WidgetStateCodec.read(legacyPrefs)
        assertEquals(1, decoded.picks.size)
        assertEquals(OccasionLane.OUTING, decoded.lane)
        assertEquals(OccasionLane.OUTING, decoded.selectedLane)
        assertFalse(decoded.isPlannedForToday)
        assertFalse(decoded.picks.first().isPlanned)
        assertEquals("Black Tee + Beige Trousers", decoded.picks.first().displayTitle())
        assertEquals("88% match · Friends Outings", decoded.picks.first().displayRationale())
        assertEquals(123456789L, decoded.updatedAtEpochMs)

        // Round-trip modern payload preserving selectedLane, isPlannedForToday, isPlanned, title, and rationale.
        val modern = decoded.copy(
            selectedLane = OccasionLane.DATE,
            isPlannedForToday = true,
            picks = listOf(
                decoded.picks.first().copy(
                    isPlanned = true,
                    title = "Tailored Neutrals",
                    rationale = "Scheduled dinner outfit",
                ),
            ),
        )
        val modernPrefs = mutablePreferencesOf()
        WidgetStateCodec.write(modernPrefs, modern)
        val roundTripped = WidgetStateCodec.read(modernPrefs)
        assertEquals(OccasionLane.DATE, roundTripped.selectedLane)
        assertTrue(roundTripped.isPlannedForToday)
        assertTrue(roundTripped.picks.first().isPlanned)
        assertEquals("Tailored Neutrals", roundTripped.picks.first().displayTitle())
        assertEquals("Scheduled dinner outfit", roundTripped.picks.first().displayRationale())

        // Malformed / oversized JSON falls back safely to defaults.
        val corruptPrefs = mutablePreferencesOf(WidgetStateCodec.KEY_STATE_JSON to "{not-json")
        assertEquals(WidgetStatePayload(), WidgetStateCodec.read(corruptPrefs))
    }

    @Test
    fun prevAndNextCallbacksWrapCleanlyAndPreserveSelectedLane() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = InMemoryPreferencesGateway()
        val glanceId = FakeGlanceId("nav_widget")
        val utc = TimeZone.getTimeZone("UTC")
        val now = 1_796_256_000_000L

        val repo = FakeWidgetRepository(seedCloset())
        val initial = WidgetRefreshHelper.computePayload(
            repository = repo,
            nowEpochMs = now,
            selectedLane = OccasionLane.OUTING,
            timeZone = utc,
        )
        assertTrue("Expected >= 3 outfits to verify Prev/Next wrap", initial.picks.size >= 3)
        val seeded = initial.copy(statusBanner = "Stale banner")
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, seeded)
        }

        // Prev from index 0 wraps to lastIndex and preserves selectedLane while clearing statusBanner.
        CyclePrevOutfitActionCallback.executeCyclePrev(context, glanceId, gateway, repo, now)
        val afterPrevWrap = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals(initial.picks.lastIndex, afterPrevWrap.selectedIndex)
        assertEquals(afterPrevWrap.selectedIndex, afterPrevWrap.currentIndex)
        assertEquals(OccasionLane.OUTING, afterPrevWrap.selectedLane)
        assertNull(afterPrevWrap.statusBanner)
        assertEquals(1, gateway.updateNotifications)

        // Prev again steps to lastIndex - 1.
        CyclePrevOutfitActionCallback.executeCyclePrev(context, glanceId, gateway, repo, now)
        assertEquals(initial.picks.lastIndex - 1, WidgetStateCodec.read(gateway.currentPrefs).selectedIndex)

        // Next steps forward to lastIndex, then wraps cleanly back to 0.
        CycleNextOutfitActionCallback.executeCycleNext(context, glanceId, gateway, repo, now)
        assertEquals(initial.picks.lastIndex, WidgetStateCodec.read(gateway.currentPrefs).selectedIndex)
        CycleNextOutfitActionCallback.executeCycleNext(context, glanceId, gateway, repo, now)
        val afterNextWrap = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals(0, afterNextWrap.selectedIndex)
        assertEquals(OccasionLane.OUTING, afterNextWrap.selectedLane)
        assertEquals(4, gateway.updateNotifications)
    }

    @Test
    fun cycleLaneActionCallbackCyclesAndPersistsOccasionLaneAcrossRefreshes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = InMemoryPreferencesGateway()
        val glanceId = FakeGlanceId("lane_widget")
        val utc = TimeZone.getTimeZone("UTC")
        val now = 1_796_256_000_000L

        val multiLaneCloset = listOf(
            garment("t_gym", "Tech Running Tee", GarmentSlot.TOP, ColorBucket.BLACK, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
            garment("b_gym", "Training Shorts", GarmentSlot.BOTTOM, ColorBucket.CHARCOAL, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
            garment("s_gym", "Running Sneakers", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
            garment("t_reg", "Heather Tee", GarmentSlot.TOP, ColorBucket.LIGHT_GRAY, occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE)),
            garment("b_reg", "Chino Shorts", GarmentSlot.BOTTOM, ColorBucket.BEIGE_KHAKI, fabric = FabricClass.CHINO_TWILL, occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE)),
            garment("t_out", "Olive Polo", GarmentSlot.TOP, ColorBucket.OLIVE, occasions = setOf(OccasionLane.OUTING, OccasionLane.DATE)),
            garment("b_out", "Dark Denim", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM, occasions = setOf(OccasionLane.OUTING, OccasionLane.DATE)),
            garment("s_uni", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, isBridge = true, occasions = OccasionLane.entries.toSet(), wearLimit = 0),
        )
        val repo = FakeWidgetRepository(multiLaneCloset)

        // Start at GYM and cycle through every OccasionLane.entries in order.
        val startPayload = WidgetRefreshHelper.computePayload(
            repository = repo,
            nowEpochMs = now,
            selectedLane = OccasionLane.GYM,
            timeZone = utc,
        )
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, startPayload.copy(selectedIndex = 0))
        }

        val expectedOrder = listOf(
            OccasionLane.REGULAR,
            OccasionLane.COLLEGE,
            OccasionLane.OUTING,
            OccasionLane.DATE,
            OccasionLane.GYM,
        )
        expectedOrder.forEachIndexed { step, expectedLane ->
            CycleLaneActionCallback.executeCycleLane(context, glanceId, gateway, repo, now, utc)
            val updated = WidgetStateCodec.read(gateway.currentPrefs)
            assertEquals("Step $step lane mismatch", expectedLane, updated.selectedLane)
            assertEquals(0, updated.selectedIndex)
            assertTrue("Expected picks for $expectedLane", updated.picks.isNotEmpty())
            assertTrue(updated.picks.all { it.lane == expectedLane })
        }

        // Background/manual widget refresh with gateway preserves persisted selectedLane.
        CycleLaneActionCallback.executeCycleLane(context, glanceId, gateway, repo, now, utc) // -> REGULAR
        CycleLaneActionCallback.executeCycleLane(context, glanceId, gateway, repo, now, utc) // -> COLLEGE
        CycleLaneActionCallback.executeCycleLane(context, glanceId, gateway, repo, now, utc) // -> OUTING
        val persistedRefresh = WidgetRefreshHelper.refreshGlanceIdInternal(
            context = context,
            glanceId = glanceId,
            repository = repo,
            gateway = gateway,
            nowEpochMs = now,
            timeZone = utc,
        )
        assertEquals(OccasionLane.OUTING, persistedRefresh.selectedLane)
        assertEquals(OccasionLane.OUTING, WidgetStateCodec.read(gateway.currentPrefs).selectedLane)

        // Fallback path when repository == null still cycles selectedLane and resets selectedIndex = 0.
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, persistedRefresh)
        }
        CycleLaneActionCallback.executeCycleLane(
            context = context,
            glanceId = glanceId,
            gateway = gateway,
            repository = null,
            nowEpochMs = now,
            timeZone = utc,
        )
        val offlineNext = WidgetStateCodec.read(gateway.currentPrefs)
        assertEquals(OccasionLane.DATE, offlineNext.selectedLane)
        assertEquals(0, offlineNext.selectedIndex)

        // WoreItActionCallback preserves persisted selectedLane (DATE) after logging wear and refreshing.
        val datePayload = WidgetRefreshHelper.computePayload(
            repository = repo,
            nowEpochMs = now,
            selectedLane = OccasionLane.DATE,
            timeZone = utc,
        )
        val activeDate = datePayload.activeOutfit()!!
        gateway.updatePreferences(context, glanceId) { prefs ->
            WidgetStateCodec.write(prefs, datePayload)
        }
        assertTrue(
            WoreItActionCallback.executeWoreIt(
                context = context,
                glanceId = glanceId,
                parameters = actionParametersOf(
                    WoreItActionCallback.PARAM_TOP_ID to (activeDate.top?.id ?: ""),
                    WoreItActionCallback.PARAM_BOTTOM_ID to (activeDate.bottom?.id ?: ""),
                    WoreItActionCallback.PARAM_ONE_PIECE_ID to (activeDate.onePiece?.id ?: ""),
                    WoreItActionCallback.PARAM_FOOTWEAR_ID to activeDate.footwear.id,
                ),
                repository = repo,
                gateway = gateway,
                nowEpochMs = now,
                timeZone = utc,
            ),
        )
        assertEquals(OccasionLane.DATE, WidgetStateCodec.read(gateway.currentPrefs).selectedLane)
    }

    @Test
    fun responsiveSizeBucketsAndFormattingHelpersCoverAllWidgetDimensions() {
        val widget = FitFolioWidget()
        val responsive = widget.sizeMode as? SizeMode.Responsive
        assertNotNull("FitFolioWidget must use SizeMode.Responsive", responsive)
        assertEquals(
            setOf(
                DpSize(140.dp, 120.dp),
                DpSize(260.dp, 120.dp),
                DpSize(260.dp, 240.dp),
            ),
            responsive!!.sizes,
        )

        assertEquals(WidgetSizeBucket.COMPACT, resolveWidgetSizeBucket(DpSize(140.dp, 120.dp)))
        assertEquals(WidgetSizeBucket.COMPACT, resolveWidgetSizeBucket(DpSize(219.dp, 240.dp)))
        assertEquals(WidgetSizeBucket.MEDIUM, resolveWidgetSizeBucket(DpSize(220.dp, 120.dp)))
        assertEquals(WidgetSizeBucket.MEDIUM, resolveWidgetSizeBucket(DpSize(260.dp, 199.dp)))
        assertEquals(WidgetSizeBucket.EXPANDED, resolveWidgetSizeBucket(DpSize(220.dp, 200.dp)))
        assertEquals(WidgetSizeBucket.EXPANDED, resolveWidgetSizeBucket(DpSize(260.dp, 240.dp)))

        val utc = TimeZone.getTimeZone("UTC")
        val janFifth = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.JANUARY, 5, 7, 30, 0)
        }
        assertEquals("2026-01-05", WidgetRefreshHelper.formatTodayIso(janFifth.timeInMillis, utc))

        assertEquals("Outing", shortLaneLabel(OccasionLane.OUTING))
        assertEquals("Dates", shortLaneLabel(OccasionLane.DATE))
        assertEquals("Gym", shortLaneLabel(OccasionLane.GYM))
        assertEquals("19°C · Rain", formatWeatherLine(WidgetStatePayload(tempCRounded = 19, isRainy = true)))
        assertEquals("22°C · Dry", formatWeatherLine(WidgetStatePayload(tempCRounded = 22, isRainy = false)))
    }

    private class FakeWidgetRepository(
        initialGarments: List<Garment>,
    ) : WardrobeRepository {
        val garmentsFlow = MutableStateFlow(initialGarments)
        val pairEdgesFlow = MutableStateFlow<List<PairEdge>>(emptyList())
        val woreCountFlow = MutableStateFlow(0)
        val weatherFlow = MutableStateFlow<WeatherContext?>(WeatherContext(tempC = 20.0, precipProb = 0.0))
        val plannedOutfitsByDate = LinkedHashMap<String, PlannedOutfit>()
        val callLog = mutableListOf<String>()
        var woreCalls = 0

        override fun observeGarments(): Flow<List<Garment>> =
            garmentsFlow.map { list -> list.filterNot { it.isDraft } }
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
            garmentsFlow.map { list -> list.filter { !it.isDraft && !it.isOnCooldown(nowEpochMs) } }
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> {
            callLog.add("getAllGarments")
            return garmentsFlow.value.filterNot { it.isDraft }
        }
        override suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? {
            callLog.add("getPlannedOutfit:$dateIso")
            return plannedOutfitsByDate[dateIso]
        }
        override suspend fun getPlannedOutfits(): List<PlannedOutfit> = plannedOutfitsByDate.values.toList()
        override suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {
            plannedOutfitsByDate[plannedOutfit.dateIso] = plannedOutfit
        }
        override suspend fun deletePlannedOutfit(dateIso: String) {
            plannedOutfitsByDate.remove(dateIso)
        }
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
        occasions: Set<OccasionLane> = setOf(
            OccasionLane.COLLEGE,
            OccasionLane.REGULAR,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        ),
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
        occasions = occasions,
        isVersatileBridge = isBridge,
        wearLimit = wearLimit,
        isDraft = isDraft,
    )
}
