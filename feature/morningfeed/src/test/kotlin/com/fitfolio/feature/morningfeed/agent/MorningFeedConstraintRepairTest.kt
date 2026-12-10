package com.fitfolio.feature.morningfeed.agent

import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ClosetToolProposal
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningFeedConstraintRepairTest {

    private fun testCandidate(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        score: Double = 81.0,
    ): OutfitCandidate = OutfitCandidate(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        score = score,
        ruleScore = score,
        colorScore = score,
        silhouetteScore = score,
        footwearScore = score,
        faceScore = score,
        untriedMatch = UntriedMatchMetadata(isUntried = false),
    )

    private fun buildRichCloset(): List<Garment> = listOf(
        MorningFeedFixtures.garment(
            id = "t_nvy",
            name = "Navy Oxford",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.NAVY,
            formality = 4,
            fabric = FabricClass.OXFORD_POPLIN,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.DATE),
        ),
        MorningFeedFixtures.garment(
            id = "b_bge",
            name = "Beige Korean Trousers",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Tailored Trousers",
            primaryColor = ColorBucket.BEIGE_KHAKI,
            formality = 4,
            fabric = FabricClass.WOOL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.DATE),
        ),
        MorningFeedFixtures.garment(
            id = "s_snk",
            name = "White Court Sneakers",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Minimalist Sneaker",
            primaryColor = ColorBucket.WHITE,
            formality = 3,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.OUTING),
        ),
        MorningFeedFixtures.garment(
            id = "s_oxf",
            name = "Espresso Leather Oxford",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Dress Oxford",
            primaryColor = ColorBucket.BROWN_TAN,
            formality = 4,
            fabric = FabricClass.LEATHER_DRESS,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.DATE),
        ),
        MorningFeedFixtures.garment(
            id = "l_crm",
            name = "Cream Linen Overshirt",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt / Shacket",
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            formality = 3,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.OUTING),
        ),
        MorningFeedFixtures.garment(
            id = "l_hvy",
            name = "Heavy Wool Coat",
            slot = GarmentSlot.LAYER,
            subCategory = "Overcoat",
            primaryColor = ColorBucket.CHARCOAL,
            formality = 4,
            fabric = FabricClass.WOOL,
            warmth = WarmthTier.HEAVY,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        ),
    )

    @Test
    fun compoundParserExtractsPitchHumidAcNoSneakersAndKeepCreamOvershirt() {
        val parsed = MorningFeedCompoundConstraintParser.parse(
            prompt = "Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt",
            baseLane = OccasionLane.REGULAR,
            baseWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 10.0),
        )

        assertEquals(OccasionLane.COLLEGE, parsed.lane)
        assertEquals(3, parsed.formalityMin)
        assertTrue(parsed.effectiveWeather.tempC >= 26.0)
        assertTrue(parsed.preferLayer)
        assertFalse(parsed.requireNoLayer)
        assertEquals(WarmthTier.MID, parsed.maxLayerWarmth)
        assertTrue(parsed.exclusionPhrases.any { it.contains("sneaker", ignoreCase = true) })
        assertTrue(parsed.keepPhrases.any { it.contains("cream overshirt", ignoreCase = true) })
    }

    @Test
    fun deterministicOfflineRepairSolvesComplexPromptWithZeroLlm() = runTest {
        val closet = buildRichCloset()
        val top = closet.first { it.id == "t_nvy" }
        val bottom = closet.first { it.id == "b_bge" }
        val sneakers = closet.first { it.id == "s_snk" }
        val creamOvershirt = closet.first { it.id == "l_crm" }

        val baseOutfit = testCandidate(
            top = top,
            bottom = bottom,
            footwear = sneakers,
            layer = creamOvershirt,
            score = 81.0,
        )

        val coordinator = MorningFeedConstraintRepairCoordinator(
            providers = emptySet(),
            edgeAiAdvisor = null,
            scoringEngine = OutfitScoringEngine.Default,
            counterfactualEngine = AtelierCounterfactualEngine.Default,
        )

        val plan = coordinator.repair(
            ConstraintRepairRequest(
                prompt = "Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt",
                baseOutfit = baseOutfit,
                closet = closet,
                context = ScoringContext(
                    lane = OccasionLane.REGULAR,
                    weather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 10.0),
                    nowEpochMs = 1_000_000L,
                ),
            ),
        )

        assertNotNull(plan)
        val nonNullPlan = requireNotNull(plan)
        assertFalse(nonNullPlan.usedExternalAgent)
        assertEquals(OccasionLane.COLLEGE, nonNullPlan.parsedLane)
        val candidate = requireNotNull(nonNullPlan.proposal.candidateOutfit)
        assertEquals("l_crm", candidate.layer?.id)
        assertEquals("s_oxf", candidate.footwear.id)
        assertTrue(nonNullPlan.proposal.mutations.any { it.slot == GarmentSlot.FOOTWEAR && it.nextGarmentId == "s_oxf" })
        assertNotNull(nonNullPlan.suggestedRule)
        assertTrue(nonNullPlan.suggestedRule?.isExclusion == true)
        assertNull(
            OutfitScoringEngine.Default.checkVeto(
                outfit = candidate,
                context = ScoringContext(
                    lane = OccasionLane.COLLEGE,
                    weather = WeatherContext(tempC = 26.0, apparentTempC = 26.0, precipProb = 10.0),
                    nowEpochMs = 1_000_000L,
                ),
            ),
        )
    }

    @Test
    fun unsafeExternalProviderProposalIsRejectedAndFallsBackToVerifiedOfflineSolver() = runTest {
        val closet = buildRichCloset()
        val top = closet.first { it.id == "t_nvy" }
        val bottom = closet.first { it.id == "b_bge" }
        val sneakers = closet.first { it.id == "s_snk" }
        val heavyCoat = closet.first { it.id == "l_hvy" }
        val creamOvershirt = closet.first { it.id == "l_crm" }

        // Broken provider returns excluded sneakers + heavy coat in >24C weather
        val unsafeProvider = object : MorningFeedConstraintRepairProvider {
            override val priority: Int = 500

            override suspend fun repairOutfit(request: ConstraintRepairRequest): ConstraintRepairPlan {
                val unsafeCandidate = testCandidate(
                    top = top,
                    bottom = bottom,
                    footwear = sneakers,
                    layer = heavyCoat,
                    score = 95.0,
                )
                return ConstraintRepairPlan(
                    proposal = ClosetToolProposal(
                        proposalId = "unsafe_prop",
                        toolName = "atelier_repair",
                        summary = "Unsafe look",
                        actionButtonLabel = "Apply in Studio",
                        candidateOutfit = unsafeCandidate,
                        scoreAfter = 95.0,
                    ),
                    usedExternalAgent = true,
                )
            }
        }

        val coordinator = MorningFeedConstraintRepairCoordinator(
            providers = setOf(unsafeProvider),
            edgeAiAdvisor = null,
            scoringEngine = OutfitScoringEngine.Default,
            counterfactualEngine = AtelierCounterfactualEngine.Default,
        )

        val plan = coordinator.repair(
            ConstraintRepairRequest(
                prompt = "Client pitch, humid outside, then AC train, NO sneakers, keep cream overshirt",
                baseOutfit = testCandidate(top = top, bottom = bottom, footwear = sneakers, layer = creamOvershirt, score = 80.0),
                closet = closet,
                context = ScoringContext(
                    lane = OccasionLane.REGULAR,
                    weather = WeatherContext(tempC = 25.0, apparentTempC = 25.0, precipProb = 5.0),
                    nowEpochMs = 1_000_000L,
                ),
            ),
        )

        assertNotNull(plan)
        val verified = requireNotNull(plan)
        assertFalse(verified.usedExternalAgent)
        assertEquals("s_oxf", verified.proposal.candidateOutfit?.footwear?.id)
        assertEquals("l_crm", verified.proposal.candidateOutfit?.layer?.id)
    }

    @Test
    fun highestPriorityVerifiedExternalProviderWinsOverDeterministicFallback() = runTest {
        val closet = buildRichCloset()
        val top = closet.first { it.id == "t_nvy" }
        val bottom = closet.first { it.id == "b_bge" }
        val oxfords = closet.first { it.id == "s_oxf" }
        val creamOvershirt = closet.first { it.id == "l_crm" }
        val verifiedExternalCandidate = testCandidate(
            top = top,
            bottom = bottom,
            footwear = oxfords,
            layer = creamOvershirt,
            score = 91.5,
        )

        val lowPriorityProvider = object : MorningFeedConstraintRepairProvider {
            override val priority: Int = 10
            override suspend fun repairOutfit(request: ConstraintRepairRequest): ConstraintRepairPlan? = null
        }
        val highPriorityProvider = object : MorningFeedConstraintRepairProvider {
            override val priority: Int = 250
            override suspend fun repairOutfit(request: ConstraintRepairRequest): ConstraintRepairPlan =
                ConstraintRepairPlan(
                    proposal = ClosetToolProposal(
                        proposalId = "ext_verified",
                        toolName = "atelier_repair",
                        summary = "Swapped sneakers to Espresso Leather Oxford with Cream Linen Overshirt",
                        actionButtonLabel = "Apply in Studio",
                        mutations = listOf(
                            AgentDiffMutation(
                                actionLabel = "Swap Footwear",
                                slot = GarmentSlot.FOOTWEAR,
                                previousGarmentId = "s_snk",
                                previousLabel = "White Court Sneakers",
                                nextGarmentId = "s_oxf",
                                nextLabel = "Espresso Leather Oxford",
                                scoreDelta = 4.2,
                                reason = "Agent repair for pitch",
                            ),
                        ),
                        affectedGarmentIds = listOf("t_nvy", "b_bge", "s_oxf", "l_crm"),
                        candidateOutfit = verifiedExternalCandidate,
                        scoreAfter = 91.5,
                    ),
                    parsedLane = OccasionLane.COLLEGE,
                )
        }

        val edgeAdvisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability = EdgeAiCapability.AVAILABLE
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(lane = OccasionLane.COLLEGE)
            override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult? = null
        }

        val coordinator = MorningFeedConstraintRepairCoordinator(
            providers = setOf(lowPriorityProvider, highPriorityProvider),
            edgeAiAdvisor = edgeAdvisor,
        )

        val plan = coordinator.repair(
            ConstraintRepairRequest(
                prompt = "Client pitch, humid outside, then AC train, NO sneakers, keep cream overshirt",
                baseOutfit = null,
                closet = closet,
                context = ScoringContext(
                    lane = OccasionLane.REGULAR,
                    weather = WeatherContext(tempC = 26.0, apparentTempC = 26.0, precipProb = 5.0),
                    nowEpochMs = 1_000_000L,
                ),
            ),
        )

        assertNotNull(plan)
        val resolved = requireNotNull(plan)
        assertTrue(resolved.usedExternalAgent)
        assertEquals("ext_verified", resolved.proposal.proposalId)
        assertEquals("s_oxf", resolved.proposal.candidateOutfit?.footwear?.id)
    }

    @Test
    fun tasteRuleMatcherRespectsLaneScopeWhenFilteringCloset() {
        val closet = buildRichCloset()
        val collegeRule = TasteRule(
            id = "rule_no_sneakers_college",
            ruleKey = "exclude_sneaker_college",
            description = "Exclude sneakers for College",
            scopeLane = OccasionLane.COLLEGE,
            targetSlot = GarmentSlot.FOOTWEAR,
            isExclusion = true,
            isActive = true,
            createdAtEpochMs = 1_000L,
        )

        val collegeCloset = TasteRuleMatcher.filterExcludedGarments(closet, listOf(collegeRule), OccasionLane.COLLEGE)
        val regularCloset = TasteRuleMatcher.filterExcludedGarments(closet, listOf(collegeRule), OccasionLane.REGULAR)

        assertFalse(collegeCloset.any { it.id == "s_snk" })
        assertTrue(collegeCloset.any { it.id == "s_oxf" })
        assertTrue(regularCloset.any { it.id == "s_snk" })
    }
}
