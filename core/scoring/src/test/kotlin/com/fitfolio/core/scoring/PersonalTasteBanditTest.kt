package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.garment
import com.fitfolio.core.scoring.TestFixtures.loadPhase0Closet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PersonalTasteBanditTest {

    @Test
    fun `float16 decoder and deterministic projection matrix decode 1536-byte vectors and reject malformed inputs`() {
        val matrix = PersonalTasteBandit.projectionMatrix
        assertEquals(PersonalTasteBandit.PROJECTED_VISUAL_DIM, matrix.size)
        for (row in matrix) {
            assertEquals(PersonalTasteBandit.EMBEDDING_DIM, row.size)
            for (v in row) {
                assertEquals(0.25f, abs(v), 1e-6f)
            }
        }

        val rawA = FloatArray(768) { idx -> sin(idx * 0.13).toFloat() }
        val rawB = FloatArray(768) { idx -> -rawA[idx] }
        val rawC = FloatArray(768) { idx -> cos(idx * 0.17).toFloat() }

        val embA = GarmentEmbedding("a", encodeFp16(rawA))
        val embB = GarmentEmbedding("b", encodeFp16(rawB))
        val embC = GarmentEmbedding("c", encodeFp16(rawC))

        val decodedA = PersonalTasteBandit.decodeEmbeddingFp16(embA.vectorFp16)
        assertNotNull(decodedA)
        assertEquals(768, decodedA!!.size)
        val decodedNorm = sqrt(decodedA.sumOf { it.toDouble() * it.toDouble() })
        assertEquals(1.0, decodedNorm, 1e-5)

        val projA1 = PersonalTasteBandit.projectEmbedding(embA)!!
        val projA2 = PersonalTasteBandit.projectEmbedding(embA)!!
        val projB = PersonalTasteBandit.projectEmbedding(embB)!!
        val projC = PersonalTasteBandit.projectEmbedding(embC)!!

        assertEquals(16, projA1.size)
        for (i in 0 until 16) {
            assertEquals(projA1[i], projA2[i], 1e-7f)
            assertEquals(-projA1[i], projB[i], 1e-6f)
        }
        assertEquals(1.0, dot(projA1, projA1), 1e-5)
        assertEquals(-1.0, dot(projA1, projB), 1e-5)
        assertTrue(abs(dot(projA1, projC)) < 0.75)

        // Malformed lengths, non-finite values, and zero vectors safely resolve to null
        assertNull(PersonalTasteBandit.decodeEmbeddingFp16(ByteArray(4)))
        assertNull(PersonalTasteBandit.decodeEmbeddingFp16(ByteArray(1534)))
        assertNull(PersonalTasteBandit.decodeEmbeddingFp16(ByteArray(1536))) // all zeros

        val nanBytes = encodeFp16(rawA).also { bytes ->
            // IEEE-754 half NaN (0x7E00 little-endian)
            bytes[0] = 0x00
            bytes[1] = 0x7E
        }
        assertNull(PersonalTasteBandit.decodeEmbeddingFp16(nanBytes))
        assertNull(PersonalTasteBandit.projectEmbedding(GarmentEmbedding("nan", nanBytes)))
    }

    @Test
    fun `feature extractor zero-fills all 24 visual dims without valid embeddings and encodes context, fit, color, pattern, formality`() {
        val top = garment(
            "t1",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            fit = GarmentFit.SLIM,
            pattern = GarmentPattern.SUBTLE,
            formality = 2,
        )
        val layer = garment(
            "l1",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            fit = GarmentFit.RELAXED_OVERSIZED,
            pattern = GarmentPattern.SOLID,
            formality = 4,
        )
        val bottom = garment(
            "b1",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.DARK_DENIM,
            lightnessTier = LightnessTier.DARK,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.BUSY,
            formality = 3,
        )
        val shoe = garment(
            "s1",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            formality = 3,
        )

        val invalidCtx = ScoringContext(
            lane = OccasionLane.OUTING,
            weather = WeatherContext(tempC = 14.0, precipProb = 75.0),
            embeddingsByGarmentId = mapOf(
                "t1" to GarmentEmbedding("t1", byteArrayOf(1, 2, 3, 4)),
                "b1" to GarmentEmbedding("b1", ByteArray(1536)),
            ),
        )

        val scratch = FloatArray(48) { 999f }
        PersonalTasteBandit.extractFeaturesInto(scratch, top, bottom, shoe, layer, invalidCtx)
        val extracted = PersonalTasteBandit.extractFeatures(top, bottom, shoe, layer, invalidCtx)

        for (i in 0 until 48) {
            assertEquals(extracted[i], scratch[i], 1e-7f)
            assertTrue(extracted[i].isFinite())
        }
        // Strict zero-fill for ALL 24 visual dims when no garment has a valid 1536-byte embedding
        for (i in 0 until 24) {
            assertEquals(0.0f, extracted[i], "Expected dim $i to be strictly 0f without valid embeddings")
        }
        val norm = sqrt(extracted.sumOf { it.toDouble() * it.toDouble() })
        assertEquals(1.0, norm, 1e-5)

        // Expected unnormalized non-visual vector [24..47]:
        // [24..28] OUTING (ordinal 3) -> index 27 = 1
        // [29] tempC=14.0 (<16) -> -1
        // [30] precipProb=75 (>50) -> +1
        // [31..34] upper=layer fit RELAXED_OVERSIZED (ordinal 2) -> index 33 = 1
        // [35..38] bottom fit REGULAR (ordinal 1) -> index 36 = 1
        // [39] hasLayer -> 1
        // [40..43] upper=OLIVE(MUTED_ACCENT=2 -> +0.5 at 42), bottom=DARK_DENIM(DENIM_NEUTRAL=1 -> +0.5 at 41)
        // [44] hasSubtle=1, [45] hasBusy=1
        // [46] avgFormality = (2 + 4 + 3 + 3)/4 = 3.0 -> (3-1)/4 = 0.5
        // [47] lightnessContrast = |MID(1) - DARK(0)| / 2 = 0.5
        val expectedRaw = FloatArray(48)
        expectedRaw[27] = 1f
        expectedRaw[29] = -1f
        expectedRaw[30] = 1f
        expectedRaw[33] = 1f
        expectedRaw[36] = 1f
        expectedRaw[39] = 1f
        expectedRaw[41] = 0.5f
        expectedRaw[42] = 0.5f
        expectedRaw[44] = 1f
        expectedRaw[45] = 1f
        expectedRaw[46] = 0.5f
        expectedRaw[47] = 0.5f
        val expectedNorm = PersonalTasteBandit.l2Normalize(expectedRaw)
        for (i in 0 until 48) {
            assertEquals(expectedNorm[i], extracted[i], 1e-6f, "Mismatch at dim $i")
        }

        // Now test with valid embeddings for top, bottom, and layer (3 of 4 slots -> coverage = 0.75 before final L2)
        val v1 = FloatArray(768) { idx -> sin(idx * 0.09).toFloat() }
        val v2 = FloatArray(768) { idx -> cos(idx * 0.11).toFloat() }
        val v3 = FloatArray(768) { idx -> sin(idx * 0.23 + 0.5).toFloat() }
        val embCtx = invalidCtx.copy(
            weather = WeatherContext(tempC = 20.0, precipProb = 50.0), // neutral temp tier 0, not rainy
            embeddingsByGarmentId = mapOf(
                "t1" to GarmentEmbedding("t1", encodeFp16(v1)),
                "b1" to GarmentEmbedding("b1", encodeFp16(v2)),
                "l1" to GarmentEmbedding("l1", encodeFp16(v3)),
            ),
        )
        val withEmb = PersonalTasteBandit.extractFeatures(top, bottom, shoe, layer, embCtx)
        assertTrue((0 until 16).any { abs(withEmb[it]) > 1e-4f })
        assertTrue(abs(withEmb[16]) > 1e-4f || abs(withEmb[18]) > 1e-4f)
        assertEquals(0.0f, withEmb[17], 1e-6f) // footwear has no embedding -> upper-footwear cosine is 0
        assertEquals(0.0f, withEmb[19], 1e-6f) // footwear has no embedding -> bottom-footwear cosine is 0
        assertTrue(withEmb[20] > 0f) // coverage = 3/4 * invTotalNorm
        assertTrue(withEmb[21] > 0f) // visual projection variance > 0
        assertTrue(withEmb[22] > 0f) // upper-bottom L2 distance > 0
        assertTrue(withEmb[23] > 0f) // formality-weighted visual spread > 0
        assertEquals(1.0, sqrt(withEmb.sumOf { it.toDouble() * it.toDouble() }), 1e-5)

        // Verify exact parity with BanditFeatureEvaluator
        val evaluator = BanditFeatureEvaluator(
            state = UserTasteModelState.initial(),
            tops = listOf(top),
            bottoms = listOf(bottom),
            footwears = listOf(shoe),
            layerChoices = arrayOf(null, layer),
            context = embCtx,
        )
        val evalScratch = FloatArray(48)
        evaluator.extractFeaturesInto(evalScratch, 0, 0, 0, 1, top, bottom, shoe, layer)
        for (i in 0 until 48) {
            assertEquals(withEmb[i], evalScratch[i], 1e-7f)
        }
    }

    @Test
    fun `sherman-morrison update with gamma 1_0 matches exact Gaussian elimination ridge regression within 1e-4`() {
        val closet = loadPhase0Closet("sample_closet.json")
        val tops = closet.filter { it.slot == GarmentSlot.TOP }
        val bottoms = closet.filter { it.slot == GarmentSlot.BOTTOM }
        val footwears = closet.filter { it.slot == GarmentSlot.FOOTWEAR }
        val layers = closet.filter { it.slot == GarmentSlot.LAYER }

        val embeddings = closet.mapIndexed { idx, g ->
            val vec = FloatArray(768) { d -> sin((idx + 1) * 0.37 + d * 0.05).toFloat() }
            g.id to GarmentEmbedding(g.id, encodeFp16(vec))
        }.toMap()

        val contexts = listOf(
            ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 21.0, precipProb = 10.0), embeddingsByGarmentId = embeddings),
            ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 14.0, precipProb = 65.0), embeddingsByGarmentId = embeddings),
            ScoringContext(lane = OccasionLane.OUTING, weather = WeatherContext(tempC = 28.0, precipProb = 0.0), embeddingsByGarmentId = embeddings),
        )

        val observations = ArrayList<Pair<FloatArray, Double>>()
        for (k in 0 until 28) {
            val top = tops[k % tops.size]
            val bottom = bottoms[(k * 3 + 1) % bottoms.size]
            val shoe = footwears[(k * 2) % footwears.size]
            val layer = if (k % 3 == 0) layers[k % layers.size] else null
            val ctx = contexts[k % contexts.size]
            val x = PersonalTasteBandit.extractFeatures(top, bottom, shoe, layer, ctx)
            val r = when (k % 5) {
                0 -> OutfitRatingLevel.LOVE.reward
                1 -> OutfitRatingLevel.GOOD.reward
                2 -> OutfitRatingLevel.PASS.reward
                3 -> OutfitRatingLevel.MEH.reward
                else -> 1.35 // rating-change delta in [-2, 2]
            }
            observations.add(x to r)
        }

        for (lambda in listOf(1.0, 2.5)) {
            var state = UserTasteModelState.initial(lambda = lambda)
            for ((x, r) in observations) {
                state = PersonalTasteBandit.update(
                    state = state,
                    features = x,
                    reward = r,
                    forgettingFactor = 1.0,
                    lambda = lambda,
                )
            }
            assertEquals(observations.size, state.updateCount)

            val (exactTheta, exactA) = solveExactRidgeRegression(observations, lambda)
            for (i in 0 until 48) {
                assertEquals(
                    exactTheta[i],
                    state.weights[i].toDouble(),
                    1e-4,
                    "Weight mismatch at index $i for lambda=$lambda",
                )
            }

            // Verify A * covInv == I within 1e-4
            for (i in 0 until 48) {
                for (j in 0 until 48) {
                    var prod = 0.0
                    for (k in 0 until 48) {
                        prod += exactA[i][k] * state.covInv[k * 48 + j].toDouble()
                    }
                    val expected = if (i == j) 1.0 else 0.0
                    assertEquals(expected, prod, 1e-4, "Inverse drift at ($i, $j) for lambda=$lambda")
                }
            }
        }
    }

    @Test
    fun `1000 sequential updates with forgettingFactor 0_995 remain finite, symmetric, PSD, bounded, and adaptive`() {
        val topA = garment("ta", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, fit = GarmentFit.RELAXED_OVERSIZED)
        val topB = garment("tb", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BRIGHT_RED_ORANGE, fit = GarmentFit.SLIM)
        val bottomA = garment("ba", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, fit = GarmentFit.RELAXED_OVERSIZED)
        val bottomB = garment("bb", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.LIGHT_DENIM, fit = GarmentFit.SLIM)
        val shoe = garment("s1", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE)

        // Intentionally leave GYM, isRainy, hasLayer, etc. unvisited for all 1,000 updates
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 21.0, precipProb = 0.0))
        val featA = PersonalTasteBandit.extractFeatures(topA, bottomA, shoe, null, ctx)
        val featB = PersonalTasteBandit.extractFeatures(topB, bottomB, shoe, null, ctx)

        var state = UserTasteModelState.initial(lambda = 1.0)
        // First 40 ratings favor A; next 960 ratings favor B -> tests adaptation + stability
        repeat(1_000) { step ->
            val useA = step < 40 || step % 5 == 0
            val features = if (useA) featA else featB
            val reward = if (step < 40) {
                if (useA) 0.90 else -0.80
            } else {
                if (useA) -0.80 else 0.90
            }
            state = PersonalTasteBandit.update(
                state = state,
                features = features,
                reward = reward,
                forgettingFactor = PersonalTasteBandit.DEFAULT_FORGETTING_FACTOR,
                lambda = 1.0,
            )
        }

        assertEquals(1_000, state.updateCount)
        assertTrue(state.weights.all { it.isFinite() && abs(it) < 10.0f })

        val d = PersonalTasteBandit.FEATURE_DIM
        val maxDiag = 1.0 / PersonalTasteBandit.DEFAULT_LAMBDA
        for (i in 0 until d) {
            val diag = state.covInv[i * d + i].toDouble()
            assertTrue(diag.isFinite())
            assertTrue(diag in PersonalTasteBandit.MIN_COV_INV_DIAG..(maxDiag + 1e-5), "Diag[$i]=$diag out of bounds")
            for (j in 0 until d) {
                val vij = state.covInv[i * d + j]
                val vji = state.covInv[j * d + i]
                assertTrue(vij.isFinite())
                assertEquals(vij, vji, 0f, "Matrix must be strictly symmetric at ($i, $j)")
                val diagJ = state.covInv[j * d + j].toDouble()
                assertTrue(abs(vij.toDouble()) <= sqrt(diag * diagJ) + 1e-5)
            }
        }

        // Verify PSD across deterministic probe vectors
        for (probeIdx in 0 until 20) {
            val probe = PersonalTasteBandit.l2Normalize(
                FloatArray(d) { idx -> sin((probeIdx + 1) * 0.7 + idx * 0.3).toFloat() },
            )
            var quad = 0.0
            for (i in 0 until d) {
                for (j in 0 until d) {
                    quad += probe[i].toDouble() * state.covInv[i * d + j].toDouble() * probe[j].toDouble()
                }
            }
            assertTrue(quad >= -1e-6, "Expected PSD quadratic form >= 0, got $quad")
        }

        // Verify forgetting adapted preference toward B after regime flip
        val scoreA = PersonalTasteBandit.scoreExpectedPreference(state, featA)
        val scoreB = PersonalTasteBandit.scoreExpectedPreference(state, featB)
        assertTrue(scoreB > scoreA + 20.0, "Expected adapted scoreB ($scoreB) >> scoreA ($scoreA)")
    }

    @Test
    fun `cold-start generalizes to completely unseen garments both with embeddings and with zero-fill attributes`() {
        val goodVec = FloatArray(768) { idx -> if (idx % 2 == 0) 1.0f else 0.1f }
        val badVec = FloatArray(768) { idx -> if (idx % 2 == 0) -1.0f else 0.1f }

        val trainTopGood = garment("tr_tg", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, fit = GarmentFit.RELAXED_OVERSIZED)
        val trainBotGood = garment("tr_bg", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, fit = GarmentFit.RELAXED_OVERSIZED)
        val trainShoe = garment("tr_s", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, isVersatileBridge = true)

        val trainTopBad = garment("tr_tb", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BRIGHT_RED_ORANGE, fit = GarmentFit.SLIM)
        val trainBotBad = garment("tr_bb", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.LIGHT_DENIM, fit = GarmentFit.SLIM)

        val trainEmbeddings = mapOf(
            "tr_tg" to GarmentEmbedding("tr_tg", encodeFp16(goodVec)),
            "tr_bg" to GarmentEmbedding("tr_bg", encodeFp16(goodVec)),
            "tr_s" to GarmentEmbedding("tr_s", encodeFp16(goodVec)),
            "tr_tb" to GarmentEmbedding("tr_tb", encodeFp16(badVec)),
            "tr_bb" to GarmentEmbedding("tr_bb", encodeFp16(badVec)),
        )
        val trainCtx = ScoringContext(
            lane = OccasionLane.OUTING,
            embeddingsByGarmentId = trainEmbeddings,
            mode = ScoringMode.HYBRID_TASTE,
        )

        val goodFeat = PersonalTasteBandit.extractFeatures(trainTopGood, trainBotGood, trainShoe, null, trainCtx)
        val badFeat = PersonalTasteBandit.extractFeatures(trainTopBad, trainBotBad, trainShoe, null, trainCtx)

        var stateWithEmb = UserTasteModelState.initial()
        repeat(15) {
            stateWithEmb = PersonalTasteBandit.update(stateWithEmb, goodFeat, OutfitRatingLevel.LOVE.reward)
            stateWithEmb = PersonalTasteBandit.update(stateWithEmb, badFeat, OutfitRatingLevel.PASS.reward)
        }

        // Completely unseen garment IDs & zero pairEdges
        val unseenTopGood = trainTopGood.copy(id = "unseen_tg")
        val unseenBotGood = trainBotGood.copy(id = "unseen_bg")
        val unseenTopBad = trainTopBad.copy(id = "unseen_tb")
        val unseenBotBad = trainBotBad.copy(id = "unseen_bb")
        val unseenShoe = trainShoe.copy(id = "unseen_s")

        val evalCtxWithEmb = ScoringContext(
            lane = OccasionLane.OUTING,
            totalLoggedWears = 30,
            mode = ScoringMode.HYBRID_TASTE,
            embeddingsByGarmentId = mapOf(
                "unseen_tg" to GarmentEmbedding("unseen_tg", encodeFp16(goodVec)),
                "unseen_bg" to GarmentEmbedding("unseen_bg", encodeFp16(goodVec)),
                "unseen_s" to GarmentEmbedding("unseen_s", encodeFp16(goodVec)),
                "unseen_tb" to GarmentEmbedding("unseen_tb", encodeFp16(badVec)),
                "unseen_bb" to GarmentEmbedding("unseen_bb", encodeFp16(badVec)),
            ),
            banditState = stateWithEmb,
        )
        val scoredGoodEmb = OutfitScoringEngine.scoreOutfit(unseenTopGood, unseenBotGood, unseenShoe, null, evalCtxWithEmb)
        val scoredBadEmb = OutfitScoringEngine.scoreOutfit(unseenTopBad, unseenBotBad, unseenShoe, null, evalCtxWithEmb)
        assertTrue(scoredGoodEmb.personalScore > scoredBadEmb.personalScore + 15.0)
        assertTrue(scoredGoodEmb.score > scoredBadEmb.score)

        // Also train & test completely WITHOUT embeddings (zero-fill [0..23], attribute/context only)
        val noEmbCtx = trainCtx.copy(embeddingsByGarmentId = emptyMap())
        val goodAttrFeat = PersonalTasteBandit.extractFeatures(trainTopGood, trainBotGood, trainShoe, null, noEmbCtx)
        val badAttrFeat = PersonalTasteBandit.extractFeatures(trainTopBad, trainBotBad, trainShoe, null, noEmbCtx)
        var stateNoEmb = UserTasteModelState.initial()
        repeat(15) {
            stateNoEmb = PersonalTasteBandit.update(stateNoEmb, goodAttrFeat, OutfitRatingLevel.LOVE.reward)
            stateNoEmb = PersonalTasteBandit.update(stateNoEmb, badAttrFeat, OutfitRatingLevel.PASS.reward)
        }
        val evalNoEmb = evalCtxWithEmb.copy(embeddingsByGarmentId = emptyMap(), banditState = stateNoEmb)
        val scoredGoodAttr = OutfitScoringEngine.scoreOutfit(unseenTopGood, unseenBotGood, unseenShoe, null, evalNoEmb)
        val scoredBadAttr = OutfitScoringEngine.scoreOutfit(unseenTopBad, unseenBotBad, unseenShoe, null, evalNoEmb)
        assertTrue(scoredGoodAttr.personalScore > scoredBadAttr.personalScore + 15.0)
        assertTrue(scoredGoodAttr.score > scoredBadAttr.score)
    }

    @Test
    fun `uncertainty gates strictly on S_rules at least 75, preserves parity at 0 updates, respects vetoes and neural cap`() {
        val state = UserTasteModelState.initial().copy(updateCount = 10)
        val x = FloatArray(48).also {
            it[26] = 1f
            PersonalTasteBandit.l2NormalizeInPlace(it)
        }

        assertEquals(0.0, PersonalTasteBandit.computeUncertaintyBonus(state, x, ruleScore = 74.99))
        val bonusAt75 = PersonalTasteBandit.computeUncertaintyBonus(state, x, ruleScore = 75.0)
        assertTrue(bonusAt75 > 0.2)
        assertEquals(
            PersonalTasteBandit.scoreExpectedPreference(state, x),
            PersonalTasteBandit.scoreBandit(state, x, ruleScore = 74.99, includeUncertainty = true),
            1e-9,
        )
        assertEquals(
            PersonalTasteBandit.scoreExpectedPreference(state, x),
            PersonalTasteBandit.scoreBandit(state, x, ruleScore = 85.0, includeUncertainty = false),
            1e-9,
        )
        assertTrue(
            PersonalTasteBandit.scoreBandit(state, x, ruleScore = 75.0, includeUncertainty = true) >
                PersonalTasteBandit.scoreBandit(state, x, ruleScore = 74.99, includeUncertainty = true),
        )

        assertEquals(0.0, PersonalTasteBandit.banditPersonalWeight(0))
        assertEquals(0.60 * 12.0 / 25.0, PersonalTasteBandit.banditPersonalWeight(12), 1e-9)
        assertEquals(0.60, PersonalTasteBandit.banditPersonalWeight(25), 1e-9)
        assertEquals(0.60, PersonalTasteBandit.banditPersonalWeight(100), 1e-9)

        // Parity when banditState == null or updateCount == 0
        val closet = loadPhase0Closet("sample_closet.json")
        val baseCtx = ScoringContext(lane = OccasionLane.COLLEGE, totalLoggedWears = 25, mode = ScoringMode.HYBRID_TASTE)
        val zeroUpdateCtx = baseCtx.copy(banditState = UserTasteModelState.initial())
        val baseOutfits = OutfitScoringEngine.generateOutfits(closet, baseCtx, topK = 15).outfits
        val zeroOutfits = OutfitScoringEngine.generateOutfits(closet, zeroUpdateCtx, topK = 15).outfits
        assertEquals(baseOutfits.size, zeroOutfits.size)
        for (i in baseOutfits.indices) {
            assertEquals(baseOutfits[i].label(), zeroOutfits[i].label())
            assertEquals(baseOutfits[i].score, zeroOutfits[i].score)
            assertEquals(baseOutfits[i].personalScore, zeroOutfits[i].personalScore)
        }

        // Batch guard test: only top banditUncertaintyBatchLimit candidates receive UCB bonus
        val top1 = garment("t1", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val top2 = garment("t2", slot = GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, lightnessTier = LightnessTier.LIGHT)
        val top3 = garment("t3", slot = GarmentSlot.TOP, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID)
        val bot = garment("b1", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK)
        val shoe = garment("s1", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)
        val miniCloset = listOf(top1, top2, top3, bot, shoe)

        val trained = PersonalTasteBandit.update(
            UserTasteModelState.initial(),
            PersonalTasteBandit.extractFeatures(top1, bot, shoe, null, baseCtx),
            OutfitRatingLevel.GOOD.reward,
        )
        val miniCtx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            totalLoggedWears = 30,
            mode = ScoringMode.HYBRID_TASTE,
            banditState = trained.copy(updateCount = 25),
        )
        val limit1Engine = OutfitScoringEngine(banditUncertaintyBatchLimit = 1)
        val limit3Engine = OutfitScoringEngine(banditUncertaintyBatchLimit = 3)
        val res1 = limit1Engine.generateOutfits(miniCloset, miniCtx, topK = 3, diverse = false).outfits
        val res3 = limit3Engine.generateOutfits(miniCloset, miniCtx, topK = 3, diverse = false).outfits
        assertEquals(3, res1.size)
        // Top-1 gets UCB in both engines; #3 ("t3") only gets UCB when batch limit >= 3
        val t1Res1 = res1.first { it.top?.id == "t1" }
        val t1Res3 = res3.first { it.top?.id == "t1" }
        assertEquals(t1Res1.personalScore, t1Res3.personalScore, 1e-9)

        val t3Res1 = res1.first { it.top?.id == "t3" }
        val t3Res3 = res3.first { it.top?.id == "t3" }
        assertTrue(t3Res3.personalScore > t3Res1.personalScore)

        // Stage 1 vetoes remain strictly enforced and Stage 3 neural weight remains <= 30%
        val gymTop = garment("gym", slot = GarmentSlot.TOP, occasions = setOf(OccasionLane.GYM))
        assertEquals(
            VetoReason.LANE_LOCK,
            OutfitScoringEngine.checkVeto(gymTop, bot, shoe, null, miniCtx),
        )
        val lowNeural = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(outfit: NeuralOutfitTuple, embeddingsByGarmentId: Map<String, GarmentEmbedding>) =
                NeuralOutfitPrediction(neuralScore = 0.0)
        }
        val highNeural = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(outfit: NeuralOutfitTuple, embeddingsByGarmentId: Map<String, GarmentEmbedding>) =
                NeuralOutfitPrediction(neuralScore = 100.0)
        }
        val sLow = OutfitScoringEngine(neuralScorer = lowNeural).generateOutfits(listOf(top1, bot, shoe), miniCtx).outfits.single()
        val sHigh = OutfitScoringEngine(neuralScorer = highNeural).generateOutfits(listOf(top1, bot, shoe), miniCtx).outfits.single()
        assertEquals(30.0, sHigh.score - sLow.score, 0.05)
    }

    @Test
    fun `warm JVM benchmark evaluates 25920 combos with active banditState and 768-dim embeddings in under 30ms`() {
        val base = loadPhase0Closet("sample_closet.json")
        val largeCloset = (0 until 3).flatMap { copyIdx ->
            base.map { g -> g.copy(id = "${g.id}_$copyIdx") }
        }
        assertEquals(54, largeCloset.size)

        val embeddings = largeCloset.mapIndexed { idx, g ->
            val vec = FloatArray(768) { d -> sin((idx + 1) * 0.21 + d * 0.03).toFloat() }
            g.id to GarmentEmbedding(g.id, encodeFp16(vec))
        }.toMap()

        val baseCtx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 10.0),
            accessoryAccent = ColorBucket.BROWN_TAN,
            totalLoggedWears = 25,
            mode = ScoringMode.HYBRID_TASTE,
            embeddingsByGarmentId = embeddings,
        )

        val tops = largeCloset.filter { it.slot == GarmentSlot.TOP }
        val bottoms = largeCloset.filter { it.slot == GarmentSlot.BOTTOM }
        val shoes = largeCloset.filter { it.slot == GarmentSlot.FOOTWEAR }
        var trainedState = UserTasteModelState.initial()
        for (i in 0 until 30) {
            val feat = PersonalTasteBandit.extractFeatures(
                tops[i % tops.size],
                bottoms[i % bottoms.size],
                shoes[i % shoes.size],
                null,
                baseCtx,
            )
            val reward = if (i % 2 == 0) OutfitRatingLevel.LOVE.reward else OutfitRatingLevel.PASS.reward
            trainedState = PersonalTasteBandit.update(trainedState, feat, reward)
        }
        val activeCtx = baseCtx.copy(banditState = trainedState)

        val engine = OutfitScoringEngine.Default
        repeat(8) {
            engine.generateOutfits(largeCloset, activeCtx, topK = 15)
        }

        val timingsMs = DoubleArray(10)
        var lastTotal = 0
        var lastPassed = 0
        for (i in timingsMs.indices) {
            val res = engine.generateOutfits(largeCloset, activeCtx, topK = 15)
            timingsMs[i] = res.stats.elapsedMs
            lastTotal = res.stats.totalCandidates
            lastPassed = res.stats.passed
        }
        timingsMs.sort()
        val medianMs = timingsMs[timingsMs.size / 2]
        println(
            "FitFolio LinUCB Bandit Benchmark: evaluated=$lastTotal combos, passed=$lastPassed, " +
                "median=${"%.2f".format(medianMs)} ms, min=${"%.2f".format(timingsMs.first())} ms, " +
                "max=${"%.2f".format(timingsMs.last())} ms",
        )

        assertTrue(lastTotal >= 15_000, "Expected >= 15,000 candidates, got $lastTotal")
        assertEquals(25_920, lastTotal)
        assertEquals(6_318, lastPassed)
        assertTrue(medianMs < 30.0, "Warm JVM LinUCB median latency ${medianMs}ms exceeded 30ms target")
    }

    private fun dot(a: FloatArray, b: FloatArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i].toDouble() * b[i].toDouble()
        return sum
    }

    private fun solveExactRidgeRegression(
        observations: List<Pair<FloatArray, Double>>,
        lambda: Double,
    ): Pair<DoubleArray, Array<DoubleArray>> {
        val d = PersonalTasteBandit.FEATURE_DIM
        val aMat = Array(d) { i -> DoubleArray(d) { j -> if (i == j) lambda else 0.0 } }
        val bVec = DoubleArray(d)

        for ((x, r) in observations) {
            for (i in 0 until d) {
                val xi = x[i].toDouble()
                bVec[i] += r * xi
                for (j in 0 until d) {
                    aMat[i][j] += xi * x[j].toDouble()
                }
            }
        }

        val aug = Array(d) { i -> DoubleArray(d + 1) { j -> if (j < d) aMat[i][j] else bVec[i] } }
        for (col in 0 until d) {
            var pivot = col
            var maxVal = abs(aug[col][col])
            for (row in col + 1 until d) {
                val candidate = abs(aug[row][col])
                if (candidate > maxVal) {
                    maxVal = candidate
                    pivot = row
                }
            }
            val tmp = aug[col]
            aug[col] = aug[pivot]
            aug[pivot] = tmp

            val diag = aug[col][col]
            for (j in col..d) aug[col][j] /= diag
            for (row in 0 until d) {
                if (row == col) continue
                val factor = aug[row][col]
                if (factor == 0.0) continue
                for (j in col..d) aug[row][j] -= factor * aug[col][j]
            }
        }
        val theta = DoubleArray(d) { aug[it][d] }
        return theta to aMat
    }

    private fun encodeFp16(values: FloatArray): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val h = floatToHalfBits(values[i])
            out[i * 2] = (h and 0xFF).toByte()
            out[i * 2 + 1] = ((h ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun floatToHalfBits(value: Float): Int {
        val fBits = value.toRawBits()
        val sign = (fBits ushr 16) and 0x8000
        var valBits = (fBits and 0x7FFFFFFF) + 0x1000
        if (valBits >= 0x47800000) {
            if ((fBits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) return sign or 0x7C00
                return sign or 0x7C00 or ((fBits and 0x007FFFFF) ushr 13)
            }
            return sign or 0x7BFF
        }
        if (valBits >= 0x38800000) return sign or ((valBits - 0x38000000) ushr 13)
        if (valBits < 0x33000000) return sign
        valBits = (fBits and 0x7FFFFFFF) ushr 23
        val mantissa = ((fBits and 0x007FFFFF) or 0x00800000) + (0x00800000 ushr (valBits - 102))
        return sign or (mantissa ushr (126 - valBits))
    }
}
