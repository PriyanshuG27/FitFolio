package com.fitfolio.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WaveCModelsTest {

    @Test
    fun `taste rule and agent briefing models enforce validation bounds and defaults`() {
        val rule = TasteRule(
            id = "rule_1",
            ruleKey = "exclude_sneakers_date",
            description = "Avoid athletic sneakers on date nights",
            scopeLane = OccasionLane.DATE,
            targetSlot = GarmentSlot.FOOTWEAR,
            targetGarmentId = "s_running",
            isExclusion = true,
            weight = -1.5,
            isActive = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 2_000L,
        )
        assertEquals(OccasionLane.DATE, rule.scopeLane)
        assertEquals(-1.5, rule.weight, 1e-6)

        assertThrows(IllegalArgumentException::class.java) { rule.copy(id = "  ") }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(ruleKey = "") }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(description = " ") }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(targetGarmentId = " ") }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(weight = -2.1) }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(weight = 2.1) }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(weight = Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(createdAtEpochMs = -1L) }
        assertThrows(IllegalArgumentException::class.java) { rule.copy(updatedAtEpochMs = -1L) }

        val mutation = AgentDiffMutation(
            actionLabel = "Swap Footwear",
            slot = GarmentSlot.FOOTWEAR,
            previousGarmentId = "s_loafers",
            previousLabel = "Suede Loafers",
            nextGarmentId = "s_boots",
            nextLabel = "Chelsea Boots",
            scoreDelta = -1.0,
            reason = "Rain probability 75%",
        )
        assertThrows(IllegalArgumentException::class.java) { mutation.copy(actionLabel = " ") }
        assertThrows(IllegalArgumentException::class.java) { mutation.copy(previousGarmentId = "") }
        assertThrows(IllegalArgumentException::class.java) { mutation.copy(nextGarmentId = "  ") }
        assertThrows(IllegalArgumentException::class.java) { mutation.copy(scoreDelta = Double.POSITIVE_INFINITY) }

        val briefing = AgentBriefing(
            id = "brief_1",
            type = AgentBriefingType.WEATHER_SHIFT_ALERT,
            status = AgentBriefingStatus.PENDING,
            title = "Weather Shift Alert",
            summary = "Rain expected today — swap Suede Loafers for Chelsea Boots.",
            actionLabel = "Apply Swap",
            targetDateIso = "2026-12-10",
            targetGarmentIds = listOf("s_loafers", "s_boots"),
            diffMutations = listOf(mutation),
            scoreImpact = -1.0,
            createdAtEpochMs = 5_000L,
            updatedAtEpochMs = 5_000L,
            expiresAtEpochMs = 10_000L,
        )
        assertEquals(AgentBriefingStatus.PENDING, briefing.status)
        assertEquals(7, AgentBriefingType.entries.size)
        assertEquals(4, AgentBriefingStatus.entries.size)

        assertThrows(IllegalArgumentException::class.java) { briefing.copy(id = "") }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(title = " ") }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(summary = "") }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(actionLabel = " ") }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(targetDateIso = "2026/12/10") }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(targetGarmentIds = listOf("ok", " ")) }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(scoreImpact = Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(createdAtEpochMs = -5L) }
        assertThrows(IllegalArgumentException::class.java) { briefing.copy(expiresAtEpochMs = -1L) }

        val proposal = ClosetToolProposal(
            proposalId = "prop_1",
            toolName = "swapAndRepairOutfit",
            summary = "Loafers -> Chelsea Boots (-1 pt, rain-safe)",
            actionButtonLabel = "Apply in Studio",
            mutations = listOf(mutation),
            affectedGarmentIds = listOf("s_boots"),
            scoreAfter = 88.5,
        )
        assertTrue(proposal.verifiedVetoFree)
        assertTrue(proposal.requiresConfirmation)
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(proposalId = " ") }
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(toolName = "") }
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(summary = " ") }
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(actionButtonLabel = "") }
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(affectedGarmentIds = listOf("")) }
        assertThrows(IllegalArgumentException::class.java) { proposal.copy(scoreAfter = 101.0) }
    }

    @Test
    fun `laundry unblock, cross-photo cluster, fitting room, capsule audit, and dormant challenge validate bounds`() {
        val top = sampleGarment("t1", "White Tee", GarmentSlot.TOP)
        val bottom = sampleGarment("b1", "Charcoal Chinos", GarmentSlot.BOTTOM)
        val shoe = sampleGarment("s1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val outfit = OutfitCandidate(
            top = top,
            bottom = bottom,
            footwear = shoe,
            score = 89.0,
            ruleScore = 89.0,
            colorScore = 90.0,
            silhouetteScore = 88.0,
            footwearScore = 90.0,
            faceScore = 85.0,
            untriedMatch = UntriedMatchMetadata(isUntried = true),
        )

        val laundryCand = UnblockLaundryCandidate(
            garmentsToClean = listOf(bottom, shoe),
            unlockedHighScoreOutfitsDelta = 16,
            unlockedTotalOutfitsDelta = 18,
            totalHighScoreOutfitsAfter = 16,
            freedDormantTopCount = 3,
            freedDormantGarmentIds = listOf("t1"),
            summary = "Washing Charcoal Chinos + White Sneakers unlocks 16 outfits >= 85 and frees 3 unworn tops",
        )
        val laundryReport = UnblockLaundryReport(
            lane = OccasionLane.COLLEGE,
            baselineHighScoreOutfitsCount = 0,
            baselineTotalOutfitsCount = 0,
            laundryGarmentCount = 2,
            topCandidates = listOf(laundryCand),
        )
        assertEquals(laundryCand, laundryReport.bestCandidate)
        assertEquals(85.0, laundryReport.scoreThreshold, 1e-6)
        assertThrows(IllegalArgumentException::class.java) {
            laundryCand.copy(garmentsToClean = listOf(bottom, bottom))
        }
        assertThrows(IllegalArgumentException::class.java) {
            laundryCand.copy(garmentsToClean = listOf(top, bottom, shoe))
        }
        assertThrows(IllegalArgumentException::class.java) {
            laundryReport.copy(scoreThreshold = 105.0)
        }

        val cluster = CrossPhotoCluster(
            clusterId = "cluster_1",
            representativeUri = "content://media/1",
            memberUris = listOf("content://media/1", "content://media/2"),
            inferredSlot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.OLIVE,
            subCategory = "Overshirt/Shacket",
            averageCosineSimilarity = 0.91f,
            matchedOwnedGarmentId = "l_owned",
            matchedOwnedCosine = 0.87f,
        )
        assertEquals(2, cluster.occurrenceCount)
        assertThrows(IllegalArgumentException::class.java) { cluster.copy(memberUris = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { cluster.copy(averageCosineSimilarity = 1.2f) }
        assertThrows(IllegalArgumentException::class.java) { cluster.copy(matchedOwnedGarmentId = " ") }

        val dup = NearDuplicateMatch(garment = top, cosineSimilarity = 0.88f, totalWears = 12)
        assertTrue(dup.isStrongDuplicate)
        assertFalse(dup.copy(cosineSimilarity = 0.85f).isStrongDuplicate)

        val dep = SinglePointDependencyWarning(
            bottleneckGarment = bottom,
            dependentOutfitCount = 8,
            totalUnlockedOutfitsCount = 10,
            dependencySharePct = 80.0,
            message = "80% of unlocked outfits depend on Charcoal Chinos.",
        )
        assertTrue(dep.isOverThreshold)
        assertFalse(dep.copy(dependentOutfitCount = 6, dependencySharePct = 60.0).isOverThreshold)
        assertThrows(IllegalArgumentException::class.java) {
            dep.copy(dependentOutfitCount = 11, totalUnlockedOutfitsCount = 10)
        }

        val verdict = FittingRoomVerdict(
            candidate = top.copy(id = "cand_top"),
            tier = FittingRoomVerdictTier.SLEEP_ON_IT,
            rationale = "80% of unlocked outfits depend on Charcoal Chinos.",
            unlockedHighScoreOutfitsCount = 8,
            totalCleanOutfitsCount = 10,
            versatilityPct = 64,
            nearDuplicates = listOf(dup),
            singlePointDependency = dep,
            projectedCostPerWear = 4.5,
            projectedWearsPerYear = 12,
            careRiskWarnings = listOf("Dry clean only"),
            proofOutfits = listOf(outfit),
        )
        assertEquals("SLEEP ON IT", verdict.headline)
        assertEquals("BUY", FittingRoomVerdictTier.BUY.headline)
        assertEquals("SKIP", FittingRoomVerdictTier.SKIP.headline)
        assertThrows(IllegalArgumentException::class.java) { verdict.copy(versatilityPct = 101) }
        assertThrows(IllegalArgumentException::class.java) { verdict.copy(projectedCostPerWear = -1.0) }

        val audit = CapsuleAuditReport(
            tripDays = 5,
            maxPrecipProbPct = 60.0,
            rainyDaysCount = 2,
            packedFootwearCount = 1,
            singleFootwearReliance = shoe,
            rainSensitiveFootwear = listOf(shoe),
            hasSinglePointRainFailure = true,
            hasSinglePointFootwearReliance = true,
            warnings = listOf("100% of 5 days depend on White Sneakers despite 60% rain."),
        )
        assertTrue(audit.hasSinglePointRainFailure)
        assertThrows(IllegalArgumentException::class.java) { audit.copy(tripDays = 0) }
        assertThrows(IllegalArgumentException::class.java) { audit.copy(maxPrecipProbPct = 110.0) }

        val day = DormantGemChallengeDay(
            dayNumber = 1,
            dormantGarment = top,
            outfit = outfit,
            ageDays = 34,
            targetDateIso = "2026-12-11",
        )
        val challenge = DormantGemChallenge(
            lane = OccasionLane.COLLEGE,
            days = listOf(day),
            prioritized30DayCount = 1,
            totalDormantCleanCount = 2,
            summary = "1-day dormant piece challenge",
        )
        assertEquals(listOf(top), challenge.dormantGarments)
        assertEquals(listOf(outfit), challenge.challengeOutfits)
        assertThrows(IllegalArgumentException::class.java) { day.copy(dayNumber = 4) }
        assertThrows(IllegalArgumentException::class.java) {
            challenge.copy(days = listOf(day, day, day, day))
        }

        val weatherReport = WeatherShiftRiskReport(
            plannedDateIso = "2026-12-10",
            lane = OccasionLane.COLLEGE,
            vetoReason = VetoReason.RAIN_SENSITIVE_FOOTWEAR,
            originalGarments = listOf(top, bottom, shoe),
            originalScore = 88.0,
            repairedOutfit = outfit,
            proposal = null,
            summary = "Forecast shows 75% rain; swap footwear.",
        )
        assertNull(weatherReport.proposal)
        assertThrows(IllegalArgumentException::class.java) {
            weatherReport.copy(originalGarments = emptyList())
        }
    }

    private fun sampleGarment(id: String, name: String, slot: GarmentSlot) = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = "Test",
        primaryColor = ColorBucket.WHITE,
        lightnessTier = LightnessTier.LIGHT,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
    )
}
