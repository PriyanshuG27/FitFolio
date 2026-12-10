package com.fitfolio.core.ml

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.agent.ClosetToolBackend
import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.agent.AtelierCommandIntent
import com.fitfolio.core.ml.agent.AtelierCopySanitizer
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.edgeai.EdgeAiCapabilityProbe
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.edgeai.OnDeviceGenAiClient
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.FittingRoomVerdictTier
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AtelierAgentAndToolSetTest {

    private val baseNowMs = 1_800_000_000_000L

    @Test
    fun closetToolBackendExecutesAllSixToolsAndEnforcesMaxFourToolCallBudget() = runBlocking {
        val repo = seedStandardClosetRepo()
        val backend = ClosetToolBackend(
            wardrobeRepository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            maxToolCalls = 4,
            clockMs = { baseNowMs },
        )

        val readsBeforeLoop = repo.readCallCount.get()
        val r1 = backend.queryCleanAndLaundry()
        assertEquals("OK", r1["status"])
        assertEquals(3, backend.remainingToolCalls())

        val r2 = backend.simulateUnblockLaundry(lane = "REGULAR", topK = 2)
        assertEquals("OK", r2["status"])

        val r3 = backend.swapAndRepairOutfit(
            lane = "COLLEGE",
            formalityMin = 3,
            targetTempC = 26.0,
            precipProb = 0.0,
        )
        assertEquals("OK", r3["status"])

        val r4 = backend.auditStoreCandidate(
            slot = "TOP",
            subCategory = "Oxford Button-Down",
            primaryColor = "WHITE",
            retailPrice = 85.0,
        )
        assertEquals("OK", r4["status"])
        assertTrue(backend.isBudgetExhausted())
        assertEquals(0, backend.remainingToolCalls())

        val readsAfterCall4 = repo.readCallCount.get()
        assertTrue(readsAfterCall4 > readsBeforeLoop)

        // Call #5 must halt immediately with BUDGET_EXCEEDED without extra repo work or DB writes
        val r5 = backend.summarizeDormantGems()
        assertEquals("BUDGET_EXCEEDED", r5["status"])
        assertEquals(readsAfterCall4, repo.readCallCount.get())
        assertEquals(0, repo.writeCallCount.get())

        // Fresh budget verifies solveMultiStopCapsule and summarizeDormantGems return OK cleanly
        val capsuleBackend = ClosetToolBackend(
            wardrobeRepository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            maxToolCalls = 4,
            clockMs = { baseNowMs },
        )
        val rCapsule = capsuleBackend.solveMultiStopCapsule(days = 3, targetTempC = 18.0)
        assertEquals("OK", rCapsule["status"])
        val rDormant = capsuleBackend.summarizeDormantGems()
        assertEquals("OK", rDormant["status"])
        assertEquals(0, repo.writeCallCount.get())
    }

    @Test
    fun liteRtLmGenAiClientEnforcesBoundedToolTurnsAndOfflineAvailability() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val fakeManager = createFakeModelManager()
        var capturedMaxTurns = -1
        var toolInvokedInTransport = false

        val transport = object : LiteRtLmGenAiClient.ClosetToolAgentTransport {
            override suspend fun runClosetToolConversation(
                systemPrompt: String,
                userPrompt: String,
                toolBackend: ClosetToolBackend,
                maxTurns: Int,
                preferredKind: ModelKind?,
            ): String {
                capturedMaxTurns = maxTurns
                toolInvokedInTransport = toolBackend.queryCleanAndLaundry()["status"] == "OK"
                return """{"topId":"top_linen","bottomId":"bot_chinos","footwearId":"shoe_loafers"}"""
            }
        }

        val client = LiteRtLmGenAiClient(context, fakeManager, transport)
        assertTrue(client.isToolModelAvailable())

        val repo = seedStandardClosetRepo()
        val backend = ClosetToolBackend(repo, clockMs = { baseNowMs })

        val response = client.runBoundedClosetAgentTurn(
            systemPrompt = "Use closet tools.",
            userPrompt = "Repair outfit",
            toolBackend = backend,
            maxTurns = 99,
        )
        assertNotNull(response)
        assertEquals(4, capturedMaxTurns)
        assertTrue(toolInvokedInTransport)
        assertEquals(1, backend.callCount())

        client.runBoundedClosetAgentTurn(
            systemPrompt = "Use closet tools.",
            userPrompt = "Min turn",
            toolBackend = backend,
            maxTurns = 1,
        )
        assertEquals(1, capturedMaxTurns)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                client.runBoundedClosetAgentTurn(
                    systemPrompt = "Use closet tools.",
                    userPrompt = "Invalid turn",
                    toolBackend = backend,
                    maxTurns = 0,
                )
            }
        }

        // Default un-mocked client on test device without downloaded models reports unavailable cleanly
        val offlineClient = LiteRtLmGenAiClient(context, fakeManager)
        assertFalse(offlineClient.isToolModelAvailable())
        assertNull(offlineClient.runBoundedClosetAgentTurn("sys", "usr", backend, maxTurns = 4))
    }

    @Test
    fun atelierAgentRepairsCompoundQueryOfflineAndEnforcesConstraintsWithZeroDbWrites() = runBlocking {
        val repo = seedStandardClosetRepo()
        val agent = createAgent(repo = repo, transport = null)
        val byId = repo.garments.associateBy { it.id }

        val baseline = OutfitCandidate(
            top = byId.getValue("top_linen"),
            bottom = byId.getValue("bot_chinos"),
            footwear = byId.getValue("shoe_sneakers"),
            score = 79.0,
            ruleScore = 79.0,
            colorScore = 80.0,
            silhouetteScore = 80.0,
            footwearScore = 78.0,
            faceScore = 80.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )

        val result = agent.repairOutfitWithConstraints(
            query = "Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt",
            baselineOutfit = baseline,
            maxTurns = 4,
        )

        assertFalse(result.trace.usedLlm)
        assertTrue(result.trace.turnsUsed <= 4)
        assertNotNull(result.repairedOutfit)
        val repaired = result.repairedOutfit!!
        assertEquals("layer_cream", repaired.layer?.id)
        assertTrue("shoe_sneakers" in result.appliedConstraints.excludedGarmentIds)
        assertFalse(repaired.footwear.id == "shoe_sneakers")
        assertEquals("shoe_loafers", repaired.footwear.id)

        val proposal = result.proposal
        assertNotNull(proposal)
        assertTrue(proposal!!.requiresConfirmation)
        assertTrue(proposal.verifiedVetoFree)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(proposal.summary))
        assertEquals(0, repo.writeCallCount.get())
    }

    @Test
    fun atelierAgentJudgeRejectsVetoedAndHallucinatedLlmProposalsAndSanitizesCopy() = runBlocking {
        val repo = seedStandardClosetRepo()
        repo.weather = WeatherContext(tempC = 17.0, precipProb = 85.0, humidity = 88.0)

        // Case 1: LLM proposes rain-sensitive suede chelsea boots in 85% rain -> Stage 1 veto rejects it
        val vetoTransport = object : LiteRtLmGenAiClient.ClosetToolAgentTransport {
            override suspend fun runClosetToolConversation(
                systemPrompt: String,
                userPrompt: String,
                toolBackend: ClosetToolBackend,
                maxTurns: Int,
                preferredKind: ModelKind?,
            ): String {
                toolBackend.queryCleanAndLaundry(lane = "REGULAR")
                return """
                    {"topId":"top_linen","bottomId":"bot_chinos","footwearId":"shoe_suede","layerId":"layer_cream","summary":"Great rain look."}
                """.trimIndent()
            }
        }
        val vetoAgent = createAgent(repo = repo, transport = vetoTransport)
        val vetoResult = vetoAgent.repairOutfitWithConstraints(
            query = "Rainy commute tomorrow, NO sneakers",
            maxTurns = 4,
        )
        assertTrue(vetoResult.trace.usedLlm)
        assertEquals(1, vetoResult.trace.toolCallsUsed)
        assertTrue(vetoResult.trace.rejectedUnsafeLlmProposal)
        assertNotNull(vetoResult.trace.rejectionReason)
        val vetoRepaired = vetoResult.repairedOutfit!!
        assertFalse(vetoRepaired.footwear.rainSensitive)
        assertTrue(vetoRepaired.footwear.id in setOf("shoe_loafers", "shoe_rain_boots"))
        assertFalse(vetoRepaired.footwear.id == "shoe_suede")
        assertFalse(vetoRepaired.footwear.id == "shoe_sneakers")
        val proposal = vetoResult.proposal!!
        assertTrue(proposal.verifiedVetoFree)
        assertTrue(proposal.requiresConfirmation)

        // Case 2: LLM hallucinates an ID not present in non-draft closet
        val hallucinatingTransport = object : LiteRtLmGenAiClient.ClosetToolAgentTransport {
            override suspend fun runClosetToolConversation(
                systemPrompt: String,
                userPrompt: String,
                toolBackend: ClosetToolBackend,
                maxTurns: Int,
                preferredKind: ModelKind?,
            ): String = """
                {"topId":"top_linen","bottomId":"bot_chinos","footwearId":"fake_shoe_999","summary":"Hallucinated."}
            """.trimIndent()
        }
        val hallucinatingAgent = createAgent(repo = repo, transport = hallucinatingTransport)
        val hallResult = hallucinatingAgent.repairOutfitWithConstraints("Walk to coffee")
        assertTrue(hallResult.trace.rejectedUnsafeLlmProposal)
        assertTrue(hallResult.trace.rejectionReason?.contains("Hallucinated") == true)
        assertNotNull(hallResult.repairedOutfit)

        // Case 3: LLM produces valid Stage-1-clean look but injects Part 2 banned copy -> sanitized
        repo.weather = WeatherContext(tempC = 22.0, precipProb = 5.0, humidity = 45.0)
        val bannedCopyTransport = object : LiteRtLmGenAiClient.ClosetToolAgentTransport {
            override suspend fun runClosetToolConversation(
                systemPrompt: String,
                userPrompt: String,
                toolBackend: ClosetToolBackend,
                maxTurns: Int,
                preferredKind: ModelKind?,
            ): String = """
                {"topId":"top_linen","bottomId":"bot_chinos","footwearId":"shoe_loafers","layerId":"layer_cream","summary":"Curated magic look with sparkles ✨ for $0."}
            """.trimIndent()
        }
        val copyAgent = createAgent(repo = repo, transport = bannedCopyTransport)
        val copyResult = copyAgent.repairOutfitWithConstraints("Client meeting", maxTurns = 4)
        assertFalse(copyResult.trace.rejectedUnsafeLlmProposal)
        assertEquals("shoe_loafers", copyResult.repairedOutfit?.footwear?.id)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(copyResult.proposal!!.summary))
        assertFalse(AtelierCopySanitizer.containsBannedCopy(copyResult.briefingPreview!!.summary))
        assertEquals(0, repo.writeCallCount.get())
    }

    @Test
    fun atelierAgentRespectsActiveTasteRuleExclusionsInOfflineAndLlmJudgment() = runBlocking {
        val repo = seedStandardClosetRepo()
        repo.tasteRules.add(
            TasteRule(
                id = "rule_exclude_loafers",
                ruleKey = "exclude_loafers_test",
                description = "Do not wear leather loafers this week",
                targetGarmentId = "shoe_loafers",
                targetSlot = GarmentSlot.FOOTWEAR,
                scopeLane = OccasionLane.REGULAR,
                isExclusion = true,
                weight = -1.5,
                isActive = true,
                createdAtEpochMs = baseNowMs,
                updatedAtEpochMs = baseNowMs,
            ),
        )

        val agent = createAgent(repo = repo, transport = null)
        val result = agent.repairOutfitWithConstraints(
            query = "Casual office morning, NO sneakers",
            laneOverride = OccasionLane.REGULAR,
        )
        assertNotNull(result.repairedOutfit)
        val tasteRepaired = result.repairedOutfit!!
        assertFalse(tasteRepaired.footwear.id == "shoe_loafers")
        assertFalse(tasteRepaired.footwear.id == "shoe_sneakers")
        assertEquals(0, repo.writeCallCount.get())
    }

    @Test
    fun atelierAgentRunsAllRemainingWorkflowsAndQuickCommandsCleanlyWithZeroWrites() = runBlocking {
        val repo = seedStandardClosetRepo()
        val agent = createAgent(repo = repo, transport = null)

        // 1. Laundry bottleneck
        val laundry = agent.analyzeLaundryBottleneck(lane = OccasionLane.REGULAR)
        assertTrue(laundry.report.topCandidates.isNotEmpty())
        assertEquals(
            "top_chambray_wash",
            laundry.report.bestCandidate!!.garmentsToClean.first().id,
        )
        assertEquals(true, laundry.proposal?.requiresConfirmation)
        assertNotNull(laundry.briefing)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(laundry.proposal!!.summary))

        // 2. Weather shift sentinel: clear initially -> null riskReport; sudden rain -> alert + repair
        repo.plannedOutfits["2026-12-11"] = PlannedOutfit(
            dateIso = "2026-12-11",
            lane = OccasionLane.REGULAR,
            topId = "top_linen",
            bottomId = "bot_chinos",
            footwearId = "shoe_suede",
            layerId = "layer_cream",
            createdAtEpochMs = baseNowMs,
        )
        val clearCheck = agent.inspectTodayWeatherShift(
            dateIso = "2026-12-11",
            freshWeatherOverride = WeatherContext(tempC = 21.0, precipProb = 0.0, humidity = 40.0),
        )
        assertNull(clearCheck.riskReport)
        assertNull(clearCheck.briefing)

        val rainShiftCheck = agent.inspectTodayWeatherShift(
            dateIso = "2026-12-11",
            freshWeatherOverride = WeatherContext(tempC = 17.0, precipProb = 85.0, humidity = 88.0),
        )
        val rainRisk = rainShiftCheck.riskReport!!
        assertEquals(AgentBriefingType.WEATHER_SHIFT_ALERT, rainShiftCheck.briefing?.type)
        assertEquals(true, rainRisk.proposal?.requiresConfirmation)
        assertFalse(rainRisk.repairedOutfit?.footwear?.rainSensitive == true)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(rainRisk.summary))

        // 3. Fitting-room store critic: owned twin (> 0.85) detection
        val twinVec = unitVector(dim0 = 0.99f, dim1 = 0.14f)
        val storeCandidate = Garment(
            id = "store_white_tee",
            name = "Store Linen Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
        )
        val critique = agent.critiqueStoreCandidate(
            candidate = storeCandidate,
            candidateNormalizedEmbedding = twinVec,
            lane = OccasionLane.REGULAR,
            retailPriceAmount = 75.0,
        )
        assertTrue(critique.verdict.nearDuplicates.isNotEmpty())
        assertEquals("top_linen", critique.verdict.nearDuplicates.first().garment.id)
        assertTrue(critique.verdict.nearDuplicates.first().cosineSimilarity > 0.85f)
        assertTrue(critique.verdict.tier in FittingRoomVerdictTier.entries)
        assertTrue(critique.verdict.headline.isNotBlank())
        assertFalse(AtelierCopySanitizer.containsBannedCopy(critique.verdict.rationale))

        // 4. Multi-stop capsule planning & audit
        val capsule = agent.planAndAuditCapsule(
            itineraryPrompt = "3-day Tokyo conference chilly drizzle",
            fallbackLane = OccasionLane.COLLEGE,
            defaultDays = 3,
        )
        assertTrue(capsule.plan.garments.isNotEmpty())
        capsule.audit.warnings.forEach { warning ->
            assertFalse(AtelierCopySanitizer.containsBannedCopy(warning))
        }

        // 5. Dormant gem challenge
        val dormant = agent.buildDormantChallenge(
            lane = OccasionLane.REGULAR,
            maxDays = 3,
            startDateIso = "2026-12-12",
            dormantAgeThresholdDays = 30L,
        )
        assertTrue(dormant.challenge.days.isNotEmpty())
        assertTrue(dormant.challenge.days.size <= 3)
        assertEquals(AgentBriefingType.DORMANT_GEM_CHALLENGE, dormant.briefing?.type)
        assertEquals(true, dormant.proposal?.requiresConfirmation)
        assertFalse(AtelierCopySanitizer.containsBannedCopy(dormant.challenge.summary))

        // 6. Quick command routing
        val laundryCmd = agent.handleQuickCommand("what laundry unlocks outfits")
        assertEquals(AtelierCommandIntent.LAUNDRY_UNBLOCK, laundryCmd.intent)
        val capsuleCmd = agent.handleQuickCommand("pack 3-day trip")
        assertEquals(AtelierCommandIntent.CAPSULE_AUDIT, capsuleCmd.intent)
        val dormantCmd = agent.handleQuickCommand("dormant unworn challenge")
        assertEquals(AtelierCommandIntent.DORMANT_CHALLENGE, dormantCmd.intent)
        val repairCmd = agent.handleQuickCommand("client pitch NO sneakers keep cream overshirt")
        assertEquals(AtelierCommandIntent.OUTFIT_REPAIR, repairCmd.intent)
        assertEquals(true, repairCmd.proposal?.requiresConfirmation)
        assertEquals(0, repo.writeCallCount.get())
    }

    private fun createAgent(
        repo: FakeClosetRepository,
        transport: LiteRtLmGenAiClient.ClosetToolAgentTransport?,
    ): AtelierAgent {
        val context: Context = ApplicationProvider.getApplicationContext()
        val fakeManager = createFakeModelManager()
        val client = if (transport != null) {
            LiteRtLmGenAiClient(context, fakeManager, transport)
        } else {
            LiteRtLmGenAiClient(context, fakeManager)
        }
        val offlineGenAi = object : OnDeviceGenAiClient {
            override suspend fun generateStructuredJson(prompt: String): String = ""
            override suspend fun generateOneLineTip(prompt: String): String = ""
        }
        val advisor = DefaultEdgeAiAdvisor(
            modelManager = fakeManager,
            capabilityProbe = EdgeAiCapabilityProbe {
                if (transport != null) EdgeAiCapability.AVAILABLE else EdgeAiCapability.DISABLED_BY_USER
            },
            genAiClient = offlineGenAi,
        )
        return AtelierAgent(
            wardrobeRepository = repo,
            liteRtLmClient = client,
            edgeAiAdvisor = advisor,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { baseNowMs },
        )
    }

    private fun createFakeModelManager(): ModelManager {
        val statusFlow = MutableStateFlow(MlModelsStatus(edgeAiEnabled = true))
        return object : ModelManager {
            override val status: StateFlow<MlModelsStatus> = statusFlow.asStateFlow()
            override fun refreshStatus() {}
            override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_INT8
            override fun setActiveVisionModelKind(kind: ModelKind) {}
            override fun isLumenCutoutEnabled(): Boolean = true
            override fun setLumenCutoutEnabled(enabled: Boolean) {}
            override fun isEdgeAiEnabled(): Boolean = statusFlow.value.edgeAiEnabled
            override fun setEdgeAiEnabled(enabled: Boolean) {
                statusFlow.value = statusFlow.value.copy(edgeAiEnabled = enabled)
            }
            override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false
            override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
            override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID =
                UUID.randomUUID()
            override fun cancelDownloads() {}
            override fun deleteDownloadedModels() {}
        }
    }

    private fun seedStandardClosetRepo(): FakeClosetRepository {
        val dayMs = 86_400_000L
        val dormantCreatedMs = baseNowMs - (48L * dayMs)
        val repo = FakeClosetRepository(
            initialWeather = WeatherContext(tempC = 23.0, precipProb = 5.0, humidity = 55.0),
            initialForecasts = listOf(
                DailyWeatherForecast(
                    dateIso = "2026-12-11",
                    tempMinC = 14.0,
                    tempMaxC = 22.0,
                    precipProbPct = 15,
                ),
                DailyWeatherForecast(
                    dateIso = "2026-12-12",
                    tempMinC = 10.0,
                    tempMaxC = 17.0,
                    precipProbPct = 60,
                ),
            ),
        )

        val topLinen = Garment(
            id = "top_linen",
            name = "White Linen Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            totalWears = 12,
            createdAtEpochMs = baseNowMs - (20L * dayMs),
        )
        val topChambrayLaundry = Garment(
            id = "top_chambray_wash",
            name = "Chambray Work Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.MID_DENIM,
            lightnessTier = LightnessTier.MID,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            cooldownUntilEpochMs = baseNowMs + (3L * dayMs),
            isVersatileBridge = true,
            totalWears = 18,
            createdAtEpochMs = baseNowMs - (20L * dayMs),
        )
        val topDormantPolo = Garment(
            id = "top_dormant_olive",
            name = "Olive Knit Polo",
            slot = GarmentSlot.TOP,
            subCategory = "Polo Shirt",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.OUTING, OccasionLane.COLLEGE),
            totalWears = 0,
            createdAtEpochMs = dormantCreatedMs,
        )
        val botChinos = Garment(
            id = "bot_chinos",
            name = "Navy Pleated Chinos",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Chinos",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            totalWears = 10,
            createdAtEpochMs = dormantCreatedMs,
        )
        val layerCream = Garment(
            id = "layer_cream",
            name = "Cream Overshirt",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.MID,
            isVersatileBridge = true,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            totalWears = 0,
            createdAtEpochMs = dormantCreatedMs,
        )
        val shoeSneakers = Garment(
            id = "shoe_sneakers",
            name = "White Leather Sneakers",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Low-Top Sneakers",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_DRESS,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.GYM),
        )
        val shoeLoafers = Garment(
            id = "shoe_loafers",
            name = "Brown Leather Loafers",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Loafers",
            primaryColor = ColorBucket.BROWN_TAN,
            lightnessTier = LightnessTier.MID,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_DRESS,
            warmth = WarmthTier.LIGHT,
            rainSensitive = false,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.DATE, OccasionLane.OUTING),
        )
        val shoeSuede = Garment(
            id = "shoe_suede",
            name = "Sand Suede Chelsea Boots",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Chelsea Boots",
            primaryColor = ColorBucket.BEIGE_KHAKI,
            lightnessTier = LightnessTier.LIGHT,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_SUEDE,
            warmth = WarmthTier.MID,
            rainSensitive = true,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.DATE),
        )
        val shoeRainBoots = Garment(
            id = "shoe_rain_boots",
            name = "Black Weatherproof Boots",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Chelsea Boots",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 4,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_DRESS,
            warmth = WarmthTier.MID,
            rainSensitive = false,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
        )
        val draftTee = Garment(
            id = "draft_hidden",
            name = "Draft Unconfirmed Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
            isDraft = true,
        )

        repo.garments.addAll(
            listOf(
                topLinen,
                topChambrayLaundry,
                topDormantPolo,
                botChinos,
                layerCream,
                shoeSneakers,
                shoeLoafers,
                shoeSuede,
                shoeRainBoots,
                draftTee,
            ),
        )

        val unit0 = unitVector(dim0 = 1.0f, dim1 = 0.0f)
        repo.embeddings.add(
            GarmentEmbedding(
                garmentId = "top_linen",
                vectorFp16 = Float16Codec.encodeEmbedding(unit0),
            ),
        )
        repo.colorProfiles.add(
            UserColorProfile(
                colorBucket = ColorBucket.WHITE,
                faceModifier = 1.0,
                source = ColorProfileSource.USER_OVERRIDE,
            ),
        )
        repo.pairEdges.add(
            PairEdge(
                itemAId = "bot_chinos",
                itemBId = "top_chambray_wash",
                pairWearCount = 6,
                affinityScore = 1.8,
            ),
        )
        return repo
    }

    private fun unitVector(dim0: Float, dim1: Float): FloatArray {
        val raw = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS)
        raw[0] = dim0
        raw[1] = dim1
        return Float16Codec.l2Normalize(raw)
    }

    private class FakeClosetRepository(
        initialWeather: WeatherContext? = null,
        initialForecasts: List<DailyWeatherForecast> = emptyList(),
    ) : WardrobeRepository {
        val garments = mutableListOf<Garment>()
        val embeddings = mutableListOf<GarmentEmbedding>()
        val pairEdges = mutableListOf<PairEdge>()
        val colorProfiles = mutableListOf<UserColorProfile>()
        var weather: WeatherContext? = initialWeather
        var forecasts: List<DailyWeatherForecast> = initialForecasts
        val plannedOutfits = mutableMapOf<String, PlannedOutfit>()
        val tripPacks = mutableMapOf<String, TripPack>()
        val favoriteOutfits = mutableMapOf<String, FavoriteOutfit>()
        val wishlist = mutableMapOf<String, StoreWishlistItem>()
        val tasteRules = mutableListOf<TasteRule>()
        val agentBriefings = mutableListOf<AgentBriefing>()
        var tasteModel: UserTasteModelState? = null
        var totalWoreCount: Int = 10

        val readCallCount = AtomicInteger(0)
        val writeCallCount = AtomicInteger(0)

        override fun observeGarments(): Flow<List<Garment>> = flowOf(garments.toList())
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
            flowOf(garments.filter { !it.isOnCooldown(nowEpochMs) && !it.isDraft })

        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> {
            readCallCount.incrementAndGet()
            return garments.toList()
        }

        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> {
            readCallCount.incrementAndGet()
            return garments.filter { !it.isOnCooldown(nowEpochMs) && !it.isDraft }
        }

        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? =
            garments.firstOrNull { it.id == id }

        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteGarment(id: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun updateStockCount(id: String, stockCount: Int) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? =
            embeddings.firstOrNull { it.garmentId == id }

        override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddings.toList()

        override suspend fun saveEmbedding(embedding: GarmentEmbedding) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun markDidLaundry() {
            writeCallCount.incrementAndGet()
        }

        override suspend fun markCleanNow(garmentId: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {
            writeCallCount.incrementAndGet()
        }

        override fun observePairEdges(): Flow<List<PairEdge>> = flowOf(pairEdges.toList())
        override suspend fun getAllPairEdges(): List<PairEdge> = pairEdges.toList()
        override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? = null
        override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = flowOf(emptyList())
        override fun observeTotalWoreCount(): Flow<Int> = flowOf(totalWoreCount)
        override suspend fun getTotalWoreCount(): Int = totalWoreCount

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
            writeCallCount.incrementAndGet()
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
            writeCallCount.incrementAndGet()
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
            writeCallCount.incrementAndGet()
        }

        override fun observeColorProfiles(): Flow<List<UserColorProfile>> = flowOf(colorProfiles.toList())
        override suspend fun getColorProfiles(): List<UserColorProfile> = colorProfiles.toList()
        override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {
            writeCallCount.incrementAndGet()
        }

        override fun observeWeather(): Flow<WeatherContext?> = flowOf(weather)
        override suspend fun getWeather(): WeatherContext? = weather
        override suspend fun saveWeather(weather: WeatherContext) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getWeeklyForecastCache(): List<DailyWeatherForecast> = forecasts
        override suspend fun saveWeeklyForecastCache(forecasts: List<DailyWeatherForecast>) {
            writeCallCount.incrementAndGet()
        }

        override fun observeTripPacks(): Flow<List<TripPack>> = flowOf(tripPacks.values.toList())
        override suspend fun getTripPack(id: String): TripPack? = tripPacks[id]
        override suspend fun saveTripPack(tripPack: TripPack) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteTripPack(id: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getPlannedOutfits(): List<PlannedOutfit> = plannedOutfits.values.toList()
        override suspend fun getPlannedOutfit(dateIso: String): PlannedOutfit? = plannedOutfits[dateIso]
        override suspend fun upsertPlannedOutfit(plannedOutfit: PlannedOutfit) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deletePlannedOutfit(dateIso: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getFavoriteOutfits(): List<FavoriteOutfit> = favoriteOutfits.values.toList()
        override suspend fun getFavoriteOutfit(id: String): FavoriteOutfit? = favoriteOutfits[id]
        override suspend fun upsertFavoriteOutfit(favoriteOutfit: FavoriteOutfit) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteFavoriteOutfit(id: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getWishlistItems(): List<StoreWishlistItem> = wishlist.values.toList()
        override suspend fun getWishlistItem(id: String): StoreWishlistItem? = wishlist[id]
        override suspend fun upsertWishlistItem(item: StoreWishlistItem) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteWishlistItem(id: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getUserTasteModel(): UserTasteModelState? = tasteModel
        override suspend fun saveUserTasteModel(state: UserTasteModelState) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getTasteRules(): List<TasteRule> = tasteRules.toList()
        override suspend fun getActiveTasteRules(): List<TasteRule> = tasteRules.filter { it.isActive }
        override suspend fun getTasteRule(id: String): TasteRule? = tasteRules.firstOrNull { it.id == id }
        override suspend fun upsertTasteRule(rule: TasteRule) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun setTasteRuleActive(id: String, isActive: Boolean, nowEpochMs: Long) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteTasteRule(id: String) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun getAgentBriefings(): List<AgentBriefing> = agentBriefings.toList()
        override suspend fun getPendingAgentBriefings(): List<AgentBriefing> =
            agentBriefings.filter { it.status == AgentBriefingStatus.PENDING }

        override suspend fun getAgentBriefing(id: String): AgentBriefing? =
            agentBriefings.firstOrNull { it.id == id }

        override suspend fun upsertAgentBriefing(briefing: AgentBriefing) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun upsertAgentBriefings(briefings: List<AgentBriefing>) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun updateAgentBriefingStatus(
            id: String,
            status: AgentBriefingStatus,
            nowEpochMs: Long,
        ) {
            writeCallCount.incrementAndGet()
        }

        override suspend fun deleteAgentBriefing(id: String) {
            writeCallCount.incrementAndGet()
        }
    }
}
