package com.fitfolio.feature.morningfeed.studio

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.feature.morningfeed.FakeMorningFeedRepository
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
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
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MannequinStudioViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initializeOrdersValidFirstAndIncludesNoLayerAtZero() = runTest {
        val now = 1_000_000L
        val closet = listOf(
            // Cooldown + lane-supporting top
            MorningFeedFixtures.garment(
                id = "t_cool",
                name = "Alpha Cooldown Tee",
                slot = GarmentSlot.TOP,
                cooldownUntilEpochMs = now + 50_000L,
                occasions = setOf(OccasionLane.COLLEGE),
            ),
            // Non-lane + clean top
            MorningFeedFixtures.garment(
                id = "t_gym",
                name = "Beta Gym Tee",
                slot = GarmentSlot.TOP,
                fabric = FabricClass.POLY_ATHLETIC,
                formality = 1,
                occasions = setOf(OccasionLane.GYM),
            ),
            // Clean + lane-supporting top (must sort first!)
            MorningFeedFixtures.garment(
                id = "t_clean",
                name = "Zeta Clean Tee",
                slot = GarmentSlot.TOP,
                occasions = setOf(OccasionLane.COLLEGE),
            ),
            MorningFeedFixtures.garment("b_1", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI),
            MorningFeedFixtures.garment("s_1", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE),
            MorningFeedFixtures.garment(
                id = "l_cool",
                name = "Cooldown Shacket",
                slot = GarmentSlot.LAYER,
                cooldownUntilEpochMs = now + 50_000L,
            ),
            MorningFeedFixtures.garment(
                id = "l_clean",
                name = "Clean Jacket",
                slot = GarmentSlot.LAYER,
                primaryColor = ColorBucket.OLIVE,
            ),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.initialize(
            seedTopId = "t_cool",
            seedBottomId = "b_1",
            seedFootwearId = "s_1",
            seedLayerId = "l_clean",
            lockedSlot = GarmentSlot.TOP,
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf("t_clean", "t_cool", "t_gym"), state.topItems.map { it.id })
        assertEquals(listOf(null, "l_clean", "l_cool"), state.layerItems.map { it?.id })
        assertEquals("t_cool", state.selectedTop?.id)
        assertEquals(1, state.topPageIndex)
        assertEquals("l_clean", state.selectedLayer?.id)
        assertEquals(1, state.layerPageIndex)
        assertEquals(setOf(GarmentSlot.TOP), state.lockedSlots)
        // Cooldown seed top surfaces vetoWarning without hiding activeOutfit
        assertEquals(VetoReason.COOLDOWN, state.activeVeto)
        assertNotNull(state.activeOutfit)
        assertNotNull(state.vetoWarning)
    }

    @Test
    fun rapidSlotSwipesBenchmarkUnderFiveMillisecondsPerEvaluation() = runTest {
        val now = 1_000_000L
        val tops = (1..12).map { i ->
            MorningFeedFixtures.garment(
                id = "t_$i",
                name = "Top $i",
                slot = GarmentSlot.TOP,
                primaryColor = if (i % 2 == 0) ColorBucket.WHITE else ColorBucket.NAVY,
                formality = 3,
            )
        }
        val bottoms = (1..10).map { i ->
            MorningFeedFixtures.garment(
                id = "b_$i",
                name = "Bottom $i",
                slot = GarmentSlot.BOTTOM,
                primaryColor = if (i % 2 == 0) ColorBucket.BEIGE_KHAKI else ColorBucket.CHARCOAL,
                formality = 3,
            )
        }
        val shoes = (1..8).map { i ->
            MorningFeedFixtures.garment(
                id = "s_$i",
                name = "Shoe $i",
                slot = GarmentSlot.FOOTWEAR,
                primaryColor = ColorBucket.WHITE,
                formality = 3,
            )
        }
        val layers = (1..6).map { i ->
            MorningFeedFixtures.garment(
                id = "l_$i",
                name = "Layer $i",
                slot = GarmentSlot.LAYER,
                primaryColor = ColorBucket.OLIVE,
                formality = 3,
            )
        }
        val closet = tops + bottoms + shoes + layers
        val fakeNeural = object : NeuralCompatibilityScorer {
            override val isModelLoaded: Boolean = true
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = NeuralOutfitPrediction(
                neuralScore = 84.0,
                slotMismatchProbs = mapOf(GarmentSlot.FOOTWEAR to 0.15),
                modelLoaded = true,
            )
        }
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialTasteModel = UserTasteModelState.initial(),
        )
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
            neuralScorer = fakeNeural,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.initialize()
        advanceUntilIdle()

        // Warm-up pass before measuring rapid consecutive swipes
        vm.onSlotPageSettled(GarmentSlot.TOP, 1)
        advanceUntilIdle()

        val evalSamples = ArrayList<Double>(80)
        repeat(80) { step ->
            val slot = when (step % 4) {
                0 -> GarmentSlot.TOP
                1 -> GarmentSlot.BOTTOM
                2 -> GarmentSlot.FOOTWEAR
                else -> GarmentSlot.LAYER
            }
            val size = when (slot) {
                GarmentSlot.TOP -> vm.uiState.value.topItems.size
                GarmentSlot.BOTTOM -> vm.uiState.value.bottomItems.size
                GarmentSlot.ONE_PIECE -> vm.uiState.value.onePieceItems.size
                GarmentSlot.FOOTWEAR -> vm.uiState.value.footwearItems.size
                GarmentSlot.LAYER -> vm.uiState.value.layerItems.size
                GarmentSlot.ACCESSORY -> vm.uiState.value.accessoryItems.size
            }
            vm.onSlotPageSettled(slot, (step + 1) % size)
            advanceUntilIdle()
            val ms = vm.uiState.value.lastEvalMs
            evalSamples.add(ms)
            assertTrue("Expected swipe eval < 5.0 ms at step $step, got $ms ms", ms < 5.0)
        }

        val maxEvalMs = evalSamples.maxOrNull() ?: 0.0
        val avgEvalMs = evalSamples.average()
        assertTrue("Expected max eval < 5.0 ms, got $maxEvalMs ms (avg $avgEvalMs ms)", maxEvalMs < 5.0)
    }

    @Test
    fun slotLocksStayInvariantUnderRandomizeCleanAndLaneChanges() = runTest {
        val now = 1_000_000L
        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "t_wht",
                name = "White Oxford",
                slot = GarmentSlot.TOP,
                subCategory = "Oxford Button-Down",
                primaryColor = ColorBucket.WHITE,
                formality = 3,
                fabric = FabricClass.OXFORD_POPLIN,
            ),
            MorningFeedFixtures.garment(
                id = "l_nvy",
                name = "Navy Blazer",
                slot = GarmentSlot.LAYER,
                primaryColor = ColorBucket.NAVY,
                formality = 4,
            ),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
            random = Random(12345),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.initialize(
            seedTopId = "t_blk",
            seedBottomId = "b_bge",
            seedFootwearId = "s_wht",
            seedLayerId = null,
            lockedSlot = GarmentSlot.BOTTOM,
        )
        advanceUntilIdle()

        assertEquals("b_bge", vm.uiState.value.selectedBottom?.id)
        assertEquals(setOf(GarmentSlot.BOTTOM), vm.uiState.value.lockedSlots)

        // Lock LAYER to "No Layer" (null) as well, then run Randomize Clean 10 times
        vm.toggleSlotLock(GarmentSlot.LAYER)
        advanceUntilIdle()
        assertEquals(setOf(GarmentSlot.BOTTOM, GarmentSlot.LAYER), vm.uiState.value.lockedSlots)

        repeat(10) {
            vm.randomizeClean()
            advanceUntilIdle()
            val st = vm.uiState.value
            assertEquals("b_bge", st.selectedBottom?.id)
            assertNull(st.selectedLayer)
            assertNull(st.activeVeto)
            assertTrue("Expected S_rules >= 75, got ${st.activeOutfit?.ruleScore}", (st.activeOutfit?.ruleScore ?: 0.0) >= 75.0)
        }

        // Switch lane to GYM -> locked BOTTOM ("b_bge") MUST remain invariant even though it's not a GYM garment!
        vm.selectLane(OccasionLane.GYM)
        advanceUntilIdle()
        val gymState = vm.uiState.value
        assertEquals(OccasionLane.GYM, gymState.selectedLane)
        assertEquals("b_bge", gymState.selectedBottom?.id)
        assertNull(gymState.selectedLayer)
        // Unlocked TOP and FOOTWEAR switch to valid-first GYM garments
        assertEquals("t_gym", gymState.selectedTop?.id)
        assertEquals("s_gym", gymState.selectedFootwear?.id)
        // Active mix remains visible with LANE_LOCK veto warning
        assertNotNull(gymState.activeOutfit)
        assertEquals(VetoReason.LANE_LOCK, gymState.activeVeto)
        assertTrue(gymState.vetoWarning?.contains("Beige Korean Trousers") == true)

        // Attempting to settle locked BOTTOM slot on another index is ignored
        val beforeBottomId = gymState.selectedBottom?.id
        vm.onSlotPageSettled(GarmentSlot.BOTTOM, 0)
        advanceUntilIdle()
        assertEquals(beforeBottomId, vm.uiState.value.selectedBottom?.id)
    }

    @Test
    fun allElevenVetoReasonsSurfaceHumanReadableWarningWithoutHidingActiveOutfit() = runTest {
        val now = 1_000_000L
        val baseTop = MorningFeedFixtures.garment("t_base", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 3)
        val baseBottom = MorningFeedFixtures.garment("b_base", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3)
        val baseShoe = MorningFeedFixtures.garment("s_base", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3)

        val cooldownTop = baseTop.copy(id = "t_cool", name = "Cooldown Tee", cooldownUntilEpochMs = now + 60_000L)
        val gymTop = baseTop.copy(id = "t_gym_only", name = "Gym Only Tee", occasions = setOf(OccasionLane.GYM))
        val pairBlockedBottom = baseBottom.copy(id = "b_blocked", name = "Charcoal Slacks", primaryColor = ColorBucket.CHARCOAL)
        val formalTop = baseTop.copy(id = "t_f5", name = "Tux Shirt", formality = 5)
        val casualShoe = baseShoe.copy(id = "s_f1", name = "Flip Flop", formality = 1)
        val busyTop = baseTop.copy(id = "t_busy", name = "Graphic Tee", pattern = GarmentPattern.BUSY)
        val busyBottom = baseBottom.copy(id = "b_busy", name = "Plaid Pants", pattern = GarmentPattern.BUSY)
        val darkDenimTop = baseTop.copy(id = "t_ddenim", name = "Dark Denim Shirt", primaryColor = ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM)
        val darkDenimBottom = baseBottom.copy(id = "b_ddenim", name = "Dark Denim Jeans", primaryColor = ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM)
        val athleticBottom = baseBottom.copy(id = "b_poly", name = "Track Pants", fabric = FabricClass.POLY_ATHLETIC)
        val oxfordTop = baseTop.copy(id = "t_oxf", name = "Navy Oxford", primaryColor = ColorBucket.NAVY, fabric = FabricClass.OXFORD_POPLIN)
        val heavyLayer = MorningFeedFixtures.garment("l_heavy", "Wool Overcoat", GarmentSlot.LAYER, primaryColor = ColorBucket.CHARCOAL, warmth = WarmthTier.HEAVY)
        val rainShoe = baseShoe.copy(id = "s_rain", name = "Suede Loafer", primaryColor = ColorBucket.BROWN_TAN, rainSensitive = true)
        val hoodieTop = baseTop.copy(id = "t_hoodie", name = "Grey Hoodie", subCategory = "Pullover Hoodie", primaryColor = ColorBucket.LIGHT_GRAY)
        val slimLayer = MorningFeedFixtures.garment("l_slim", "Slim Bomber", GarmentSlot.LAYER, primaryColor = ColorBucket.BLACK, fit = GarmentFit.SLIM)

        val allGarments = listOf(
            baseTop, baseBottom, baseShoe,
            cooldownTop, gymTop, pairBlockedBottom,
            formalTop, casualShoe, busyTop, busyBottom,
            darkDenimTop, darkDenimBottom, athleticBottom, oxfordTop,
            heavyLayer, rainShoe, hoodieTop, slimLayer,
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = allGarments,
            initialEdges = listOf(PairEdge.of("t_base", "b_blocked", vetoed = true)),
        )
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val observedReasons = LinkedHashMap<VetoReason, String>()

        suspend fun verifyScenario(
            top: Garment = baseTop,
            bottom: Garment = baseBottom,
            footwear: Garment = baseShoe,
            layer: Garment? = null,
            tempC: Double = 21.0,
            precipProb: Double = 0.0,
            expectedReason: VetoReason,
        ) {
            repo.weatherFlow.value = WeatherContext(tempC = tempC, precipProb = precipProb, fetchedAtEpochMs = now)
            vm.initialize(
                seedTopId = top.id,
                seedBottomId = bottom.id,
                seedFootwearId = footwear.id,
                seedLayerId = layer?.id,
            )
            advanceUntilIdle()
            val st = vm.uiState.value
            assertNotNull("activeOutfit must stay visible for $expectedReason", st.activeOutfit)
            assertEquals(expectedReason, st.activeVeto)
            val warning = st.vetoWarning
            assertNotNull("vetoWarning must be non-null for $expectedReason", warning)
            assertTrue("vetoWarning must be non-blank for $expectedReason", !warning.isNullOrBlank())
            observedReasons[expectedReason] = warning!!
        }

        verifyScenario(top = cooldownTop, expectedReason = VetoReason.COOLDOWN)
        verifyScenario(top = gymTop, expectedReason = VetoReason.LANE_LOCK)
        verifyScenario(bottom = pairBlockedBottom, expectedReason = VetoReason.PERMANENT_PAIR_VETO)
        verifyScenario(top = formalTop, footwear = casualShoe, expectedReason = VetoReason.FORMALITY_BAND)
        verifyScenario(top = busyTop, bottom = busyBottom, expectedReason = VetoReason.PATTERN_CLASH)
        verifyScenario(top = darkDenimTop, bottom = darkDenimBottom, expectedReason = VetoReason.DOUBLE_DENIM_LOW_CONTRAST)
        verifyScenario(top = oxfordTop, bottom = athleticBottom, expectedReason = VetoReason.FABRIC_CLASH)
        verifyScenario(layer = heavyLayer, tempC = 28.0, expectedReason = VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER)
        verifyScenario(tempC = 12.0, expectedReason = VetoReason.WEATHER_REQUIRES_WARM_LAYER)
        verifyScenario(footwear = rainShoe, precipProb = 80.0, expectedReason = VetoReason.RAIN_SENSITIVE_FOOTWEAR)
        verifyScenario(top = hoodieTop, layer = slimLayer, expectedReason = VetoReason.BULKY_HOODIE_LAYER)

        assertEquals(VetoReason.entries.toSet(), observedReasons.keys)
        // Each reason produces a distinct human-readable explanation
        assertEquals(VetoReason.entries.size, observedReasons.values.toSet().size)
    }

    @Test
    fun ratingWoreThisNeverPairOverlayAndWeatherWorkEndToEnd() = runTest {
        val now = 1_000_000L
        val seed = MorningFeedFixtures.seedCloset().map {
            it.copy(wearsSinceWash = 1, totalWears = 2, cooldownUntilEpochMs = 0L)
        }
        val repo = FakeMorningFeedRepository(initialGarments = seed)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.initialize(
            seedTopId = "t_blk",
            seedBottomId = "b_bge",
            seedFootwearId = "s_wht",
            seedLayerId = "l_olv",
        )
        advanceUntilIdle()

        // Open Layer overlay toggle
        assertFalse(vm.uiState.value.openLayerOverlay)
        vm.toggleOpenLayerOverlay()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.openLayerOverlay)

        // 4-level tap rating -> updates PersonalTasteBandit & pair graph without laundry side-effects
        val outfit = requireNotNull(vm.uiState.value.activeOutfit)
        val key = OutfitActionHelper.outfitKey(outfit)
        vm.onRateOutfit(OutfitRatingLevel.LOVE)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.LOVE, vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(1, repo.ratingCalls)
        assertEquals(1, repo.getUserTasteModel()?.updateCount)
        val (kA, kB) = PairEdge.canonicalKey(requireNotNull(outfit.top).id, requireNotNull(outfit.bottom).id)
        assertEquals(
            TasteGraphEngine.RATING_PAIR_SCALE * OutfitRatingLevel.LOVE.reward,
            repo.getPairEdge(kA, kB)!!.affinityScore,
            1e-6,
        )
        assertEquals(0, repo.woreCalls)
        assertTrue(repo.garmentsFlow.value.all { it.wearsSinceWash == 1 && it.totalWears == 2 && it.cooldownUntilEpochMs == 0L })

        // Switch rating to PASS, then toggle off
        vm.onRateOutfit(OutfitRatingLevel.PASS)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.PASS, vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(2, repo.getUserTasteModel()?.updateCount)

        vm.onRateOutfit(OutfitRatingLevel.PASS)
        advanceUntilIdle()
        assertNull(vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(2, repo.getUserTasteModel()?.updateCount)
        assertEquals(OutfitAction.RATED, repo.recentLogsFlow.value.first().action)
        assertNull(repo.recentLogsFlow.value.first().ratingValue)

        // Weather override sheet
        vm.openWeatherSheet()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showWeatherSheet)
        vm.updateWeather(tempC = 20.0, precipProb = 10.0)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showWeatherSheet)
        assertEquals(20.0, vm.uiState.value.weather.tempC, 1e-6)

        // Never Pair keeps activeOutfit visible and immediately raises PERMANENT_PAIR_VETO
        val currentActive = requireNotNull(vm.uiState.value.activeOutfit)
        vm.openNeverPairDialog()
        advanceUntilIdle()
        assertEquals(currentActive, vm.uiState.value.neverPairTarget)
        vm.confirmNeverPair(requireNotNull(outfit.top).id, requireNotNull(outfit.bottom).id)
        advanceUntilIdle()
        assertNull(vm.uiState.value.neverPairTarget)
        assertEquals(1, repo.neverPairCalls)
        assertNotNull(vm.uiState.value.activeOutfit)
        assertEquals(VetoReason.PERMANENT_PAIR_VETO, vm.uiState.value.activeVeto)
        assertEquals("Pair permanently vetoed.", vm.uiState.value.feedbackBanner)

        // Wore This logs wear event and updates totalWoreCount
        vm.onWoreThis()
        advanceUntilIdle()
        assertEquals(1, repo.woreCalls)
        assertEquals(1, repo.getTotalWoreCount())
        assertEquals("Logged outfit! Laundry rotation & taste graph updated.", vm.uiState.value.feedbackBanner)
    }

    @Test
    fun onePieceModeAccessorySlotAndDraftExclusionWorkEndToEnd() = runTest {
        val closet = listOf(
            MorningFeedFixtures.garment("t_confirmed", "Black Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
            MorningFeedFixtures.garment("b_confirmed", "Beige Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
            MorningFeedFixtures.garment("op_dress", "Emerald Midi Dress", GarmentSlot.ONE_PIECE, subCategory = "Midi Dress", primaryColor = ColorBucket.FOREST_GREEN, formality = 3),
            MorningFeedFixtures.garment("op_draft", "Draft Dress", GarmentSlot.ONE_PIECE, subCategory = "Midi Dress", primaryColor = ColorBucket.WHITE, formality = 3, isDraft = true),
            MorningFeedFixtures.garment("acc_watch", "Silver Watch", GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.LIGHT_GRAY, formality = 3),
            MorningFeedFixtures.garment("acc_draft", "Draft Belt", GarmentSlot.ACCESSORY, subCategory = "Belt", primaryColor = ColorBucket.BLACK, formality = 3, isDraft = true),
            MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
            random = Random(11),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Draft items must never appear in Studio slots
        assertTrue(vm.uiState.value.onePieceItems.none { it.id == "op_draft" })
        assertTrue(vm.uiState.value.accessoryItems.filterNotNull().none { it.id == "acc_draft" })
        assertEquals(listOf("op_dress"), vm.uiState.value.onePieceItems.map { it.id })
        assertEquals(listOf(null, "acc_watch"), vm.uiState.value.accessoryItems.map { it?.id })

        // Switch to One-Piece mode and select Accessory
        vm.toggleOnePieceMode(true)
        vm.onSlotPageSettled(GarmentSlot.ACCESSORY, 1)
        vm.toggleSlotLock(GarmentSlot.ACCESSORY)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isOnePieceMode)
        val onePieceOutfit = requireNotNull(vm.uiState.value.activeOutfit)
        assertEquals("op_dress", onePieceOutfit.onePiece?.id)
        assertNull(onePieceOutfit.top)
        assertNull(onePieceOutfit.bottom)
        assertEquals("acc_watch", onePieceOutfit.accessory?.id)
        assertTrue(GarmentSlot.ACCESSORY in vm.uiState.value.lockedSlots)

        // Randomize preserves locked accessory
        vm.randomizeClean()
        advanceUntilIdle()
        assertEquals("acc_watch", vm.uiState.value.selectedAccessory?.id)

        // Rate, Never-Pair, and Wore This succeed on One-Piece + Accessory outfit
        val activeBefore = requireNotNull(vm.uiState.value.activeOutfit)
        vm.onRateOutfit(OutfitRatingLevel.LOVE)
        advanceUntilIdle()
        assertEquals(1, repo.ratingCalls)

        vm.confirmNeverPair("op_dress", activeBefore.footwear.id)
        advanceUntilIdle()
        assertEquals(1, repo.neverPairCalls)
        assertEquals(VetoReason.PERMANENT_PAIR_VETO, vm.uiState.value.activeVeto)

        vm.onWoreThis()
        advanceUntilIdle()
        assertEquals(1, repo.woreCalls)
        assertEquals(1, repo.getTotalWoreCount())
    }

    @Test
    fun inlineCompoundRepairAppliesSlotsOnTapWithoutSilentDbWrites() = runTest {
        val closet = listOf(
            MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, subCategory = "Tailored Trousers", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 4, fabric = FabricClass.WOOL, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_snk", "White Court Sneakers", GarmentSlot.FOOTWEAR, subCategory = "Minimalist Sneaker", primaryColor = ColorBucket.WHITE, formality = 3, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_oxf", "Espresso Leather Oxford", GarmentSlot.FOOTWEAR, subCategory = "Dress Oxford", primaryColor = ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_DRESS, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("l_crm", "Cream Linen Overshirt", GarmentSlot.LAYER, subCategory = "Overshirt / Shacket", primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, fabric = FabricClass.OXFORD_POPLIN, warmth = WarmthTier.MID, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 5.0),
        )
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.REGULAR,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.initialize(
            seedTopId = "t_nvy",
            seedBottomId = "b_bge",
            seedFootwearId = "s_snk",
            seedLayerId = "l_crm",
        )
        advanceUntilIdle()

        assertEquals("s_snk", vm.uiState.value.selectedFootwear?.id)
        vm.updateConstraintRepairQuery("Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt")
        vm.submitConstraintRepair()
        advanceUntilIdle()

        val plan = requireNotNull(vm.uiState.value.activeRepairPlan)
        assertEquals("s_oxf", plan.proposal.candidateOutfit?.footwear?.id)
        assertEquals("l_crm", plan.proposal.candidateOutfit?.layer?.id)
        // Slots and DB remain untouched before explicit tap
        assertEquals("s_snk", vm.uiState.value.selectedFootwear?.id)
        assertEquals(0, repo.upsertTasteRuleCalls)
        assertEquals(0, repo.woreCalls)

        vm.saveRepairTasteRule()
        advanceUntilIdle()
        assertEquals(1, repo.upsertTasteRuleCalls)
        assertTrue(repo.tasteRulesFlow.value.single().isExclusion)
        assertTrue(vm.uiState.value.isRepairRuleSaved)

        vm.applyRepairInStudio()
        advanceUntilIdle()
        assertEquals(OccasionLane.COLLEGE, vm.uiState.value.selectedLane)
        assertEquals("s_oxf", vm.uiState.value.selectedFootwear?.id)
        assertEquals("l_crm", vm.uiState.value.selectedLayer?.id)
        assertNull(vm.uiState.value.activeRepairPlan)
    }
}
