package com.fitfolio.core.ml.agent

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.edgeai.LocalWildcardContextParser
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.ClosetToolProposal
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.DormantGemChallengeDay
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UnblockLaundryReport
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.EnumMap
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Bounded `Strategy -> Node -> Tool` wardrobe agent (`maxTurns = 4`) orchestrating FitFolio's
 * 6 high-utility workflows and quick-command / AppFunction requests.
 *
 * - Uses [LiteRtLmGenAiClient] (`FunctionGemma-270M` / `Gemma 4 E2B`) + [ClosetToolSet] when
 *   available and enabled.
 * - Falls back cleanly to [EdgeAiAdvisor] / deterministic Kotlin engines ([OutfitScoringEngine],
 *   [AtelierCounterfactualEngine], [SetCoverPackingSolver], [LocalWildcardContextParser]).
 * - Enforces deterministic Stage 1 + constraint judge verification on every LLM slot proposal,
 *   setting `requiresConfirmation = true`, zero silent DB writes, and Part 2 copy discipline.
 */
@Singleton
class AtelierAgent internal constructor(
    private val wardrobeRepository: WardrobeRepository,
    private val liteRtLmClient: LiteRtLmGenAiClient? = null,
    private val edgeAiAdvisor: EdgeAiAdvisor,
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine(scoringEngine),
    private val packingSolver: SetCoverPackingSolver = SetCoverPackingSolver(scoringEngine),
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Inject
    constructor(
        wardrobeRepository: WardrobeRepository,
        liteRtLmClient: LiteRtLmGenAiClient,
        edgeAiAdvisor: EdgeAiAdvisor,
        neuralScorer: NeuralCompatibilityScorer,
    ) : this(
        wardrobeRepository = wardrobeRepository,
        liteRtLmClient = liteRtLmClient,
        edgeAiAdvisor = edgeAiAdvisor,
        scoringEngine = OutfitScoringEngine(neuralScorer = neuralScorer),
    )

    /**
     * Workflow #3: Repairs or constructs an outfit satisfying compound natural-language constraints
     * (e.g., `"Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt"`).
     * Always passes any LLM candidate through the deterministic Stage 1 + constraint judge.
     */
    suspend fun repairOutfitWithConstraints(
        query: String,
        baselineOutfit: OutfitCandidate? = null,
        laneOverride: OccasionLane? = null,
        excludedGarmentIds: Set<String> = emptySet(),
        lockedGarmentIds: Set<String> = emptySet(),
        maxTurns: Int = DEFAULT_MAX_TURNS,
    ): OutfitRepairResult {
        val boundedTurns = maxTurns.coerceIn(1, MAX_TURNS_CAP)
        val now = clockMs()

        val initialState = RepairStrategyState(
            query = query,
            baselineOutfit = baselineOutfit,
            laneOverride = laneOverride,
            explicitExcludedIds = excludedGarmentIds,
            explicitLockedIds = lockedGarmentIds,
            nowEpochMs = now,
        )

        val strategy = BoundedStrategy<RepairStrategyState>(
            strategyName = "OutfitConstraintRepairStrategy",
            maxTurns = boundedTurns,
            nodes = listOf(
                object : AgentNode<RepairStrategyState> {
                    override val nodeName = "ContextGatherNode"
                    override suspend fun execute(state: RepairStrategyState): RepairStrategyState {
                        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, state.nowEpochMs)
                        val constraints = parseCompoundRepairConstraints(
                            query = state.query,
                            snapshot = snapshot,
                            laneOverride = state.laneOverride,
                            explicitExcludedIds = state.explicitExcludedIds,
                            explicitLockedIds = state.explicitLockedIds,
                        )
                        return state.copy(snapshot = snapshot, constraints = constraints)
                    }
                },
                object : AgentNode<RepairStrategyState> {
                    override val nodeName = "ToolLlmPlannerNode"
                    override suspend fun execute(state: RepairStrategyState): RepairStrategyState {
                        val snapshot = requireNotNull(state.snapshot)
                        val constraints = requireNotNull(state.constraints)
                        if (!canUseToolLlm()) {
                            return state
                        }
                        val toolBackend = ClosetToolBackend(
                            wardrobeRepository = wardrobeRepository,
                            scoringEngine = scoringEngine,
                            counterfactualEngine = counterfactualEngine,
                            packingSolver = packingSolver,
                            maxToolCalls = boundedTurns,
                            clockMs = clockMs,
                        )
                        val systemPrompt =
                            "You plan wardrobe swaps using tools. Never invent garment IDs. " +
                                "Reply ONLY with JSON keys (topId,bottomId,onePieceId,footwearId,layerId,accessoryId,summary)."
                        val userPrompt = buildRepairToolPrompt(state.query, constraints, state.baselineOutfit)
                        val rawReply = try {
                            liteRtLmClient?.runBoundedClosetAgentTurn(
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                                toolBackend = toolBackend,
                                maxTurns = boundedTurns,
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            null
                        }
                        val usedCalls = toolBackend.callCount().coerceAtMost(boundedTurns)
                        val parsedDto = rawReply?.let(::parseRepairJsonDto)
                        return state.copy(
                            usedLlm = rawReply != null || usedCalls > 0,
                            turnsUsed = maxOf(1, usedCalls),
                            toolCallsUsed = usedCalls,
                            llmProposalDto = parsedDto,
                        )
                    }
                },
                object : AgentNode<RepairStrategyState> {
                    override val nodeName = "DeterministicJudgeNode"
                    override suspend fun execute(state: RepairStrategyState): RepairStrategyState {
                        val snapshot = requireNotNull(state.snapshot)
                        val constraints = requireNotNull(state.constraints)
                        val repairContext = snapshot.buildScoringContext(
                            lane = constraints.lane,
                            weatherOverride = constraints.weather,
                        )
                        val nonDraftById = snapshot.nonDraftGarments.associateBy { it.id }

                        var rejectedLlm = false
                        var rejectionReason: String? = null
                        var judgedOutfit: OutfitCandidate? = null

                        val dto = state.llmProposalDto
                        if (dto != null) {
                            val verdict = judgeLlmRepairProposal(
                                dto = dto,
                                nonDraftById = nonDraftById,
                                constraints = constraints,
                                repairContext = repairContext,
                                snapshot = snapshot,
                            )
                            if (verdict.acceptedOutfit != null) {
                                judgedOutfit = verdict.acceptedOutfit
                            } else {
                                rejectedLlm = true
                                rejectionReason = verdict.rejectionReason
                            }
                        }

                        if (judgedOutfit == null) {
                            judgedOutfit = solveDeterministicRepair(
                                snapshot = snapshot,
                                constraints = constraints,
                                repairContext = repairContext,
                                baselineOutfit = state.baselineOutfit,
                            )
                        }

                        // Final hard Stage 1 invariant check before exposing any proposal
                        if (judgedOutfit != null && scoringEngine.checkVeto(judgedOutfit, repairContext) != null) {
                            judgedOutfit = null
                        }

                        return state.copy(
                            finalOutfit = judgedOutfit,
                            rejectedLlmProposal = rejectedLlm,
                            rejectionReason = rejectionReason,
                        )
                    }
                },
            ),
        )

        val finalState = strategy.run(
            initialState = initialState,
            turnCounter = { it.executedNodes.size },
            onNodeExecuted = { s, name -> s.copy(executedNodes = s.executedNodes + name) },
        )

        val snapshot = finalState.snapshot!!
        val constraints = finalState.constraints!!
        val finalOutfit = finalState.finalOutfit
        val mutations = if (finalOutfit != null) {
            buildRepairMutations(stateBaseline = baselineOutfit, nextOutfit = finalOutfit)
        } else {
            emptyList()
        }
        val deterministicSummary = buildRepairSummary(
            baselineOutfit = baselineOutfit,
            finalOutfit = finalOutfit,
            mutations = mutations,
            constraints = constraints,
        )
        val safeSummary = if (!finalState.rejectedLlmProposal) {
            AtelierCopySanitizer.sanitizeOrFallback(
                raw = finalState.llmProposalDto?.summary,
                fallback = deterministicSummary,
            )
        } else {
            deterministicSummary
        }

        val proposal = if (finalOutfit != null) {
            ClosetToolProposal(
                proposalId = "repair_${now}",
                toolName = "swapAndRepairOutfit",
                summary = safeSummary,
                actionButtonLabel = "Apply in Studio",
                mutations = mutations,
                affectedGarmentIds = finalOutfit.garments().map { it.id }.distinct(),
                candidateOutfit = finalOutfit,
                scoreAfter = finalOutfit.score.coerceIn(0.0, 100.0),
                verifiedVetoFree = true,
                requiresConfirmation = true,
            )
        } else {
            null
        }

        val briefing = if (proposal != null) {
            AgentBriefing(
                id = "briefing_repair_$now",
                type = AgentBriefingType.OUTFIT_REPAIR,
                status = AgentBriefingStatus.PENDING,
                title = "Outfit Repair (${constraints.lane.displayName})",
                summary = safeSummary,
                actionLabel = "Apply in Studio",
                targetGarmentIds = proposal.affectedGarmentIds,
                diffMutations = mutations,
                scoreImpact = proposal.scoreAfter,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } else {
            null
        }

        val turnsUsed = maxOf(1, finalState.turnsUsed).coerceAtMost(boundedTurns)
        return OutfitRepairResult(
            proposal = proposal,
            repairedOutfit = finalOutfit,
            appliedConstraints = constraints,
            briefingPreview = briefing,
            trace = AgentStrategyTrace(
                strategyName = strategy.strategyName,
                executedNodes = finalState.executedNodes,
                turnsUsed = turnsUsed,
                toolCallsUsed = finalState.toolCallsUsed,
                usedLlm = finalState.usedLlm,
                rejectedUnsafeLlmProposal = finalState.rejectedLlmProposal,
                rejectionReason = finalState.rejectionReason,
            ),
        )
    }

    /**
     * Workflow #2: Zero-LLM counterfactual "Unblock My Closet" laundry bottleneck analysis.
     */
    suspend fun analyzeLaundryBottleneck(
        lane: OccasionLane = OccasionLane.REGULAR,
        scoreThreshold: Double = UnblockLaundryReport.DEFAULT_SCORE_THRESHOLD,
        topK: Int = AtelierCounterfactualEngine.DEFAULT_UNBLOCK_TOP_K,
    ): LaundryBottleneckResult {
        val now = clockMs()
        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, now)
        val ctx = snapshot.buildScoringContext(lane)
        val report = counterfactualEngine.simulateUnblockLaundry(
            closet = snapshot.nonDraftGarments,
            context = ctx,
            scoreThreshold = scoreThreshold,
            topK = topK,
        )

        val best = report.bestCandidate
        val proposal = if (best != null) {
            val mutations = best.garmentsToClean.mapIndexed { idx, garment ->
                AgentDiffMutation(
                    actionLabel = "Mark Clean",
                    slot = garment.slot,
                    nextGarmentId = garment.id,
                    nextLabel = garment.name,
                    scoreDelta = if (idx == 0) best.unlockedHighScoreOutfitsDelta.toDouble() else 0.0,
                    reason = AtelierCopySanitizer.sanitize(best.summary),
                )
            }
            val safeSummary = AtelierCopySanitizer.sanitize(best.summary)
            ClosetToolProposal(
                proposalId = "laundry_unblock_${lane.name}_$now",
                toolName = "simulateUnblockLaundry",
                summary = safeSummary,
                actionButtonLabel = "Mark Clean",
                mutations = mutations,
                affectedGarmentIds = best.garmentsToClean.map { it.id },
                verifiedVetoFree = true,
                requiresConfirmation = true,
            )
        } else {
            null
        }

        val briefing = if (best != null && proposal != null) {
            AgentBriefing(
                id = "briefing_laundry_${lane.name}_$now",
                type = AgentBriefingType.LAUNDRY_UNBLOCK,
                status = AgentBriefingStatus.PENDING,
                title = "Unblock Closet (${lane.displayName})",
                summary = proposal.summary,
                actionLabel = "Mark Clean",
                targetGarmentIds = proposal.affectedGarmentIds,
                diffMutations = proposal.mutations,
                scoreImpact = best.unlockedHighScoreOutfitsDelta.toDouble(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } else {
            null
        }

        return LaundryBottleneckResult(
            report = report,
            proposal = proposal,
            briefing = briefing,
            trace = AgentStrategyTrace(
                strategyName = "LaundryUnblockerStrategy",
                executedNodes = listOf("ContextGatherNode", "CounterfactualSolverNode"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = false,
            ),
        )
    }

    /**
     * Workflow #4: Zero-LLM Overnight Weather-Shift Sentinel. Returns a silent null riskReport/briefing
     * when the planned outfit for [dateIso] remains Stage 1 valid.
     */
    suspend fun inspectTodayWeatherShift(
        dateIso: String,
        freshWeatherOverride: WeatherContext? = null,
    ): WeatherShiftInspectionResult {
        val now = clockMs()
        val planned = wardrobeRepository.getPlannedOutfit(dateIso)
        if (planned == null) {
            return WeatherShiftInspectionResult(
                plannedOutfit = null,
                riskReport = null,
                briefing = null,
                trace = AgentStrategyTrace(
                    strategyName = "WeatherShiftSentinelStrategy",
                    executedNodes = listOf("LoadPlannedOutfitNode"),
                    turnsUsed = 1,
                    toolCallsUsed = 0,
                    usedLlm = false,
                ),
            )
        }

        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, now)
        val forecastForDate = snapshot.weeklyForecasts.firstOrNull { it.dateIso == dateIso }?.toWeatherContext()
        val freshWeather = freshWeatherOverride ?: wardrobeRepository.getWeather() ?: forecastForDate ?: snapshot.weather
        val ctx = snapshot.buildScoringContext(planned.lane, weatherOverride = freshWeather)

        val risk = counterfactualEngine.evaluateWeatherShiftRisk(
            plannedOutfit = planned,
            closet = snapshot.nonDraftGarments,
            freshWeather = freshWeather,
            scoringContextTemplate = ctx,
        )

        val briefing = if (risk != null) {
            val safeSummary = AtelierCopySanitizer.sanitize(risk.summary)
            AgentBriefing(
                id = "briefing_weather_$dateIso",
                type = AgentBriefingType.WEATHER_SHIFT_ALERT,
                status = AgentBriefingStatus.PENDING,
                title = "Weather Shift Alert ($dateIso)",
                summary = safeSummary,
                actionLabel = if (risk.proposal != null) "Apply in Studio" else null,
                targetDateIso = dateIso,
                targetGarmentIds = risk.proposal?.affectedGarmentIds ?: risk.originalGarments.map { it.id },
                diffMutations = risk.proposal?.mutations.orEmpty(),
                scoreImpact = risk.repairedOutfit?.score,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } else {
            null
        }

        return WeatherShiftInspectionResult(
            plannedOutfit = planned,
            riskReport = risk,
            briefing = briefing,
            trace = AgentStrategyTrace(
                strategyName = "WeatherShiftSentinelStrategy",
                executedNodes = listOf("LoadPlannedOutfitNode", "WeatherRiskJudgeNode"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = false,
            ),
        )
    }

    /**
     * Workflow #5: Fitting-Room "Buy vs. Skip" critic computing near-duplicates (>0.85),
     * single-point dependency (>60%), price/wear math, and care risks.
     */
    suspend fun critiqueStoreCandidate(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray? = null,
        lane: OccasionLane = OccasionLane.REGULAR,
        retailPriceAmount: Double? = null,
        careTagInfo: CareTagInfo? = null,
        nearDuplicateThreshold: Float = NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD,
    ): StoreCritiqueResult {
        val now = clockMs()
        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, now)
        val effectiveCandidateEmb = candidateNormalizedEmbedding ?: snapshot.embeddingsById[candidate.id]?.let {
            if (it.vectorFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
                Float16Codec.decodeEmbedding(it.vectorFp16)
            } else {
                null
            }
        }
        val nearDuplicates = AgentDomainParsers.computeNearDuplicates(
            candidateId = candidate.id,
            candidateSlot = candidate.slot,
            candidateNormalizedEmbedding = effectiveCandidateEmb,
            closet = snapshot.nonDraftGarments,
            embeddingsById = snapshot.embeddingsById,
            threshold = nearDuplicateThreshold,
        )
        val ctx = snapshot.buildScoringContext(lane)
        val verdict = counterfactualEngine.evaluateFittingRoomVerdict(
            candidate = candidate,
            closet = snapshot.nonDraftGarments,
            context = ctx,
            nearDuplicates = nearDuplicates,
            retailPriceAmount = retailPriceAmount,
            careTagInfo = careTagInfo,
        )
        val safeRationale = AtelierCopySanitizer.sanitize(verdict.rationale)
        val cleanVerdict = if (safeRationale != verdict.rationale) {
            verdict.copy(rationale = safeRationale)
        } else {
            verdict
        }

        val proposal = ClosetToolProposal(
            proposalId = "store_audit_${candidate.id}_$now",
            toolName = "auditStoreCandidate",
            summary = "${cleanVerdict.headline}: ${cleanVerdict.rationale}",
            actionButtonLabel = cleanVerdict.headline,
            affectedGarmentIds = nearDuplicates.map { it.garment.id },
            verifiedVetoFree = true,
            requiresConfirmation = true,
        )

        val briefing = AgentBriefing(
            id = "briefing_store_${candidate.id}_$now",
            type = AgentBriefingType.STORE_AUDIT,
            status = AgentBriefingStatus.PENDING,
            title = "Store Verdict: ${cleanVerdict.headline}",
            summary = cleanVerdict.rationale,
            actionLabel = cleanVerdict.headline,
            targetGarmentIds = proposal.affectedGarmentIds,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        return StoreCritiqueResult(
            verdict = cleanVerdict,
            proposal = proposal,
            briefing = briefing,
            trace = AgentStrategyTrace(
                strategyName = "FittingRoomCriticStrategy",
                executedNodes = listOf("ContextGatherNode", "SimilarityCheckNode", "CounterfactualVerdictNode"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = false,
            ),
        )
    }

    /**
     * Workflow #6a: Parses natural trip itineraries and solves + audits a packing capsule.
     */
    suspend fun planAndAuditCapsule(
        itineraryPrompt: String,
        fallbackLane: OccasionLane = OccasionLane.REGULAR,
        defaultDays: Int = 3,
        useCachedWeeklyForecast: Boolean = true,
    ): CapsulePlanAuditResult {
        val now = clockMs()
        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, now)
        val defaultWeather = snapshot.weather
        val parsed = edgeAiAdvisor.parseWildcardContext(
            WildcardContextRequest(
                prompt = itineraryPrompt,
                fallbackLane = fallbackLane,
                defaultTempC = defaultWeather.tempC,
                defaultPrecipProb = defaultWeather.precipProb,
                defaultDays = defaultDays,
            ),
        )

        val days = (parsed.requestedDays ?: defaultDays).coerceIn(1, 30)
        val targetTempC = parsed.targetTempC ?: defaultWeather.tempC
        val precipProb = (parsed.precipProb ?: defaultWeather.precipProb).coerceIn(0.0, 100.0)
        val laneCounts = parsed.laneCounts.ifEmpty { mapOf(parsed.lane to days) }

        val request = TripPackRequest(
            days = days,
            targetTempC = targetTempC,
            precipProb = precipProb,
            laneCounts = laneCounts,
            title = AtelierCopySanitizer.sanitizeOrFallback(parsed.summary, "${days}-Day Capsule"),
        )
        val ctx = snapshot.buildScoringContext(
            lane = parsed.lane,
            weatherOverride = WeatherContext(
                tempC = targetTempC,
                precipProb = precipProb,
                humidity = defaultWeather.humidity,
            ),
        )
        val plan = packingSolver.solve(snapshot.nonDraftGarments, request, contextTemplate = ctx)
        val dailyForecasts: List<DailyWeatherForecast> = if (useCachedWeeklyForecast) {
            snapshot.weeklyForecasts.take(days)
        } else {
            emptyList()
        }
        val audit = counterfactualEngine.detectSinglePointRainFailure(
            plan = plan,
            request = request,
            dailyForecasts = dailyForecasts,
            closet = snapshot.nonDraftGarments,
        )

        val summary = audit.warnings.firstOrNull()?.let(AtelierCopySanitizer::sanitize)
            ?: "${plan.garments.size} pieces packed for $days days (${plan.estimatedBagSlots} bag slots)."

        val briefing = if (audit.warnings.isNotEmpty()) {
            AgentBriefing(
                id = "briefing_capsule_$now",
                type = AgentBriefingType.CAPSULE_AUDIT,
                status = AgentBriefingStatus.PENDING,
                title = "Capsule Packing Audit",
                summary = summary,
                actionLabel = if (audit.suggestedBackupGarments.isNotEmpty()) "Add Backup" else null,
                targetGarmentIds = audit.suggestedBackupGarments.map { it.id },
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } else {
            null
        }

        return CapsulePlanAuditResult(
            parsedContext = parsed,
            request = request,
            plan = plan,
            audit = audit,
            briefing = briefing,
            trace = AgentStrategyTrace(
                strategyName = "ItineraryCapsuleAuditStrategy",
                executedNodes = listOf("WildcardParseNode", "SetCoverPackingNode", "RainAuditNode"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = parsed.usedEdgeAi,
            ),
        )
    }

    /**
     * Workflow #6b: Generates a 1-to-3 day challenge for dormant (`totalWears == 0`) clean pieces.
     */
    suspend fun buildDormantChallenge(
        lane: OccasionLane = OccasionLane.REGULAR,
        maxDays: Int = DormantGemChallengeDay.MAX_CHALLENGE_DAYS,
        startDateIso: String? = null,
        dormantAgeThresholdDays: Long = AtelierCounterfactualEngine.DEFAULT_DORMANT_AGE_DAYS,
    ): DormantChallengeResult {
        val now = clockMs()
        val snapshot = ClosetSnapshotLoader.load(wardrobeRepository, now)
        val ctx = snapshot.buildScoringContext(lane)
        val validStartDate = startDateIso?.trim()?.takeIf { AgentDomainParsers.ISO_DATE_REGEX.matches(it) }
        val rawChallenge = counterfactualEngine.buildDormantGemChallenge(
            closet = snapshot.nonDraftGarments,
            context = ctx,
            maxDays = maxDays.coerceIn(1, DormantGemChallengeDay.MAX_CHALLENGE_DAYS),
            startDateIso = validStartDate,
            dormantAgeThresholdDays = dormantAgeThresholdDays,
        )
        val verifiedDays = rawChallenge.days.filter { day ->
            scoringEngine.checkVeto(day.outfit, ctx) == null
        }
        val challenge = if (verifiedDays.size != rawChallenge.days.size) {
            rawChallenge.copy(days = verifiedDays)
        } else {
            rawChallenge
        }

        val safeSummary = AtelierCopySanitizer.sanitize(challenge.summary)
        val mutations = challenge.days.map { day ->
            AgentDiffMutation(
                actionLabel = "Day ${day.dayNumber}",
                slot = day.dormantGarment.slot,
                nextGarmentId = day.dormantGarment.id,
                nextLabel = day.outfit.label(),
                scoreDelta = round(day.outfit.score * 10.0) / 10.0,
                reason = "${day.dormantGarment.name} (${day.ageDays}d unworn)",
            )
        }
        val proposal = if (challenge.days.isNotEmpty()) {
            ClosetToolProposal(
                proposalId = "dormant_challenge_${lane.name}_$now",
                toolName = "summarizeDormantGems",
                summary = safeSummary,
                actionButtonLabel = "Plan ${challenge.days.size}-Day",
                mutations = mutations,
                affectedGarmentIds = challenge.dormantGarments.map { it.id },
                candidateOutfit = challenge.days.first().outfit,
                scoreAfter = challenge.days.first().outfit.score.coerceIn(0.0, 100.0),
                verifiedVetoFree = true,
                requiresConfirmation = true,
            )
        } else {
            null
        }
        val briefing = if (proposal != null) {
            AgentBriefing(
                id = "briefing_dormant_${lane.name}_$now",
                type = AgentBriefingType.DORMANT_GEM_CHALLENGE,
                status = AgentBriefingStatus.PENDING,
                title = "Unworn Piece Challenge (${lane.displayName})",
                summary = safeSummary,
                actionLabel = proposal.actionButtonLabel,
                targetDateIso = validStartDate,
                targetGarmentIds = proposal.affectedGarmentIds,
                diffMutations = mutations,
                scoreImpact = proposal.scoreAfter,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        } else {
            null
        }

        return DormantChallengeResult(
            challenge = challenge,
            proposal = proposal,
            briefing = briefing,
            trace = AgentStrategyTrace(
                strategyName = "DormantChallengeStrategy",
                executedNodes = listOf("ContextGatherNode", "DormantChallengeNode", "DeterministicJudgeNode"),
                turnsUsed = 1,
                toolCallsUsed = 0,
                usedLlm = false,
            ),
        )
    }

    /**
     * Unified entry point for Long-Press Capture bar and Wave 3 Jetpack AppFunctions.
     */
    suspend fun handleQuickCommand(
        command: String,
        todayIso: String? = null,
        baselineOutfit: OutfitCandidate? = null,
        maxTurns: Int = DEFAULT_MAX_TURNS,
    ): AtelierCommandResponse {
        val trimmed = command.trim()
        val intent = classifyCommandIntent(trimmed, todayIso)
        return when (intent) {
            AtelierCommandIntent.LAUNDRY_UNBLOCK -> {
                val res = analyzeLaundryBottleneck(lane = detectLaneHint(trimmed))
                AtelierCommandResponse(
                    intent = intent,
                    headline = "Laundry Bottleneck",
                    summary = res.proposal?.summary ?: "No laundry items blocking outfits right now.",
                    diffMutations = res.proposal?.mutations.orEmpty(),
                    proposal = res.proposal,
                    briefing = res.briefing,
                    laundryResult = res,
                    trace = res.trace,
                )
            }
            AtelierCommandIntent.WEATHER_SHIFT -> {
                val date = todayIso?.takeIf { AgentDomainParsers.ISO_DATE_REGEX.matches(it) } ?: "1970-01-01"
                val res = inspectTodayWeatherShift(dateIso = date)
                val summary = res.riskReport?.summary?.let(AtelierCopySanitizer::sanitize)
                    ?: if (res.plannedOutfit == null) {
                        "No outfit pinned for $date."
                    } else {
                        "Planned outfit for $date passes current weather checks."
                    }
                AtelierCommandResponse(
                    intent = intent,
                    headline = "Weather Check",
                    summary = summary,
                    diffMutations = res.riskReport?.proposal?.mutations.orEmpty(),
                    proposal = res.riskReport?.proposal,
                    briefing = res.briefing,
                    weatherShiftResult = res,
                    trace = res.trace,
                )
            }
            AtelierCommandIntent.CAPSULE_AUDIT -> {
                val res = planAndAuditCapsule(itineraryPrompt = trimmed)
                val summary = res.audit.warnings.firstOrNull()?.let(AtelierCopySanitizer::sanitize)
                    ?: "${res.plan.garments.size} pieces packed for ${res.request.days} days (${res.plan.estimatedBagSlots} bag slots)."
                AtelierCommandResponse(
                    intent = intent,
                    headline = "Packing Capsule",
                    summary = summary,
                    briefing = res.briefing,
                    capsuleResult = res,
                    trace = res.trace,
                )
            }
            AtelierCommandIntent.DORMANT_CHALLENGE -> {
                val res = buildDormantChallenge(lane = detectLaneHint(trimmed), startDateIso = todayIso)
                AtelierCommandResponse(
                    intent = intent,
                    headline = "Unworn Challenge",
                    summary = AtelierCopySanitizer.sanitize(res.challenge.summary),
                    diffMutations = res.proposal?.mutations.orEmpty(),
                    proposal = res.proposal,
                    briefing = res.briefing,
                    dormantResult = res,
                    trace = res.trace,
                )
            }
            AtelierCommandIntent.OUTFIT_REPAIR, AtelierCommandIntent.STORE_CRITIC -> {
                val res = repairOutfitWithConstraints(
                    query = trimmed,
                    baselineOutfit = baselineOutfit,
                    maxTurns = maxTurns,
                )
                AtelierCommandResponse(
                    intent = AtelierCommandIntent.OUTFIT_REPAIR,
                    headline = "Outfit Repair",
                    summary = res.proposal?.summary ?: "No outfit matched all constraints.",
                    diffMutations = res.proposal?.mutations.orEmpty(),
                    proposal = res.proposal,
                    briefing = res.briefingPreview,
                    repairResult = res,
                    trace = res.trace,
                )
            }
        }
    }

    private suspend fun canUseToolLlm(): Boolean {
        val client = liteRtLmClient ?: return false
        if (!client.isToolModelAvailable()) return false
        return runCatching {
            edgeAiAdvisor.checkCapability() != EdgeAiCapability.DISABLED_BY_USER
        }.getOrDefault(true)
    }

    private fun parseCompoundRepairConstraints(
        query: String,
        snapshot: ClosetContextSnapshot,
        laneOverride: OccasionLane?,
        explicitExcludedIds: Set<String>,
        explicitLockedIds: Set<String>,
    ): ParsedRepairConstraints {
        val lower = query.lowercase(Locale.ROOT)
        val wildcard = LocalWildcardContextParser.parse(
            WildcardContextRequest(
                prompt = query,
                fallbackLane = laneOverride ?: OccasionLane.REGULAR,
                defaultTempC = snapshot.weather.tempC,
                defaultPrecipProb = snapshot.weather.precipProb,
            ),
        )

        val resolvedLane = laneOverride ?: when {
            lower.contains("pitch") || lower.contains("client") || lower.contains("meeting") -> OccasionLane.COLLEGE
            else -> wildcard.lane
        }

        val preferLayer = lower.contains("ac ") ||
            lower.contains("ac train") ||
            lower.contains("air condition") ||
            lower.contains("chilly") ||
            lower.contains("breezy")

        val tempC = when {
            wildcard.targetTempC != null && wildcard.targetTempC != snapshot.weather.tempC -> wildcard.targetTempC!!
            lower.contains("humid") -> maxOf(snapshot.weather.tempC, 25.0)
            else -> snapshot.weather.tempC
        }
        val precipProb = (wildcard.precipProb ?: snapshot.weather.precipProb).coerceIn(0.0, 100.0)
        val humidity = if (lower.contains("humid")) maxOf(snapshot.weather.humidity, 75.0) else snapshot.weather.humidity
        val effectiveWeather = WeatherContext(
            tempC = tempC,
            apparentTempC = tempC,
            precipProb = precipProb,
            humidity = humidity,
            fetchedAtEpochMs = snapshot.weather.fetchedAtEpochMs,
        )

        val formalityMin = when {
            wildcard.formalityMin != null -> wildcard.formalityMin
            lower.contains("pitch") || lower.contains("client") || lower.contains("meeting") -> 3
            else -> null
        }

        val excludedIds = LinkedHashSet<String>()
        excludedIds.addAll(explicitExcludedIds)
        excludedIds.addAll(snapshot.excludedGarmentIdsFor(resolvedLane))
        for (match in EXCLUSION_CLAUSE_REGEX.findAll(lower)) {
            val clause = match.groupValues[1].trim()
            val tokenGroups = extractSearchTokenGroups(clause)
            if (tokenGroups.isNotEmpty()) {
                for (garment in snapshot.nonDraftGarments) {
                    if (matchesAllTokenGroups(garment, tokenGroups)) {
                        excludedIds.add(garment.id)
                    }
                }
            }
        }

        val lockedIds = LinkedHashSet<String>()
        lockedIds.addAll(explicitLockedIds)
        val nonDraftClean = snapshot.nonDraftGarments.filter { !it.isOnCooldown(snapshot.nowEpochMs) && it.id !in excludedIds }
        for (match in LOCK_CLAUSE_REGEX.findAll(lower)) {
            val clause = match.groupValues[1].trim()
            val tokenGroups = extractSearchTokenGroups(clause)
            if (tokenGroups.isNotEmpty()) {
                val bestMatch = findBestGarmentMatch(nonDraftClean, tokenGroups)
                if (bestMatch != null) {
                    lockedIds.add(bestMatch.id)
                }
            }
        }
        lockedIds.removeAll(excludedIds)

        val summary = buildString {
            append(resolvedLane.displayName)
            append(" · ${effectiveWeather.tempC.roundToInt()}°C")
            if (preferLayer) append(" · layer-ready")
            if (excludedIds.isNotEmpty()) append(" · ${excludedIds.size} excluded")
            if (lockedIds.isNotEmpty()) append(" · ${lockedIds.size} locked")
        }

        return ParsedRepairConstraints(
            lane = resolvedLane,
            weather = effectiveWeather,
            formalityMin = formalityMin,
            preferLayer = preferLayer,
            excludedGarmentIds = excludedIds,
            lockedGarmentIds = lockedIds,
            summary = summary,
        )
    }

    private fun judgeLlmRepairProposal(
        dto: LlmRepairProposalDto,
        nonDraftById: Map<String, Garment>,
        constraints: ParsedRepairConstraints,
        repairContext: ScoringContext,
        snapshot: ClosetContextSnapshot,
    ): JudgeVerdict {
        val now = snapshot.nowEpochMs
        val footwearId = dto.footwearId?.trim()?.takeIf { it.isNotBlank() }
            ?: return JudgeVerdict.reject("Missing footwearId in LLM proposal")

        val footwear = nonDraftById[footwearId]
            ?: return JudgeVerdict.reject("Hallucinated footwearId '$footwearId'")
        if (footwear.slot != GarmentSlot.FOOTWEAR) {
            return JudgeVerdict.reject("Slot mismatch for footwearId '$footwearId': ${footwear.slot}")
        }

        val onePiece = dto.onePieceId?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
            nonDraftById[id] ?: return JudgeVerdict.reject("Hallucinated onePieceId '$id'")
        }
        val top = dto.topId?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
            nonDraftById[id] ?: return JudgeVerdict.reject("Hallucinated topId '$id'")
        }
        val bottom = dto.bottomId?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
            nonDraftById[id] ?: return JudgeVerdict.reject("Hallucinated bottomId '$id'")
        }
        val layer = dto.layerId?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
            nonDraftById[id] ?: return JudgeVerdict.reject("Hallucinated layerId '$id'")
        }
        val accessory = dto.accessoryId?.trim()?.takeIf { it.isNotBlank() }?.let { id ->
            nonDraftById[id] ?: return JudgeVerdict.reject("Hallucinated accessoryId '$id'")
        }

        val validShape = (onePiece != null && top == null && bottom == null) ||
            (onePiece == null && top != null && bottom != null)
        if (!validShape) {
            return JudgeVerdict.reject("Invalid outfit slot structure from LLM")
        }
        if (onePiece != null && onePiece.slot != GarmentSlot.ONE_PIECE) {
            return JudgeVerdict.reject("Slot mismatch for onePieceId '${onePiece.id}'")
        }
        if (top != null && top.slot != GarmentSlot.TOP) {
            return JudgeVerdict.reject("Slot mismatch for topId '${top.id}'")
        }
        if (bottom != null && bottom.slot != GarmentSlot.BOTTOM) {
            return JudgeVerdict.reject("Slot mismatch for bottomId '${bottom.id}'")
        }
        if (layer != null && layer.slot != GarmentSlot.LAYER) {
            return JudgeVerdict.reject("Slot mismatch for layerId '${layer.id}'")
        }
        if (accessory != null && accessory.slot != GarmentSlot.ACCESSORY) {
            return JudgeVerdict.reject("Slot mismatch for accessoryId '${accessory.id}'")
        }

        val pieces = listOfNotNull(onePiece, top, bottom, footwear, layer, accessory)
        for (piece in pieces) {
            if (piece.isOnCooldown(now)) {
                return JudgeVerdict.reject("Garment '${piece.id}' is in laundry cooldown")
            }
            if (piece.id in constraints.excludedGarmentIds) {
                return JudgeVerdict.reject("Garment '${piece.id}' violates exclusion constraint")
            }
        }

        if (constraints.lockedGarmentIds.isNotEmpty()) {
            val presentIds = pieces.mapTo(HashSet()) { it.id }
            val missingLocks = constraints.lockedGarmentIds.filter { it !in presentIds && nonDraftById[it]?.isOnCooldown(now) == false }
            if (missingLocks.isNotEmpty()) {
                return JudgeVerdict.reject("LLM omitted locked garments: ${missingLocks.joinToString()}")
            }
        }

        if (constraints.formalityMin != null) {
            val belowFloor = pieces.firstOrNull { piece ->
                piece.id !in constraints.lockedGarmentIds &&
                    piece.formality < constraints.formalityMin &&
                    !(piece.isVersatileBridge && piece.formality in 2..4) &&
                    snapshot.nonDraftGarments.any { alt ->
                        !alt.isOnCooldown(now) &&
                            alt.slot == piece.slot &&
                            alt.id !in constraints.excludedGarmentIds &&
                            (alt.formality >= constraints.formalityMin || (alt.isVersatileBridge && alt.formality in 2..4))
                    }
            }
            if (belowFloor != null) {
                return JudgeVerdict.reject("Garment '${belowFloor.id}' below formalityMin ${constraints.formalityMin}")
            }
        }

        val veto = if (onePiece != null) {
            scoringEngine.checkOnePieceVeto(onePiece, footwear, layer, accessory, repairContext)
        } else {
            scoringEngine.checkVeto(requireNotNull(top), requireNotNull(bottom), footwear, layer, accessory, repairContext)
        }
        if (veto != null) {
            return JudgeVerdict.reject("Stage 1 veto: ${veto.name}")
        }

        val scored = if (onePiece != null) {
            scoringEngine.scoreOnePieceOutfit(
                onePiece = onePiece,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = repairContext,
            )
        } else {
            scoringEngine.scoreOutfit(
                top = requireNotNull(top),
                bottom = requireNotNull(bottom),
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = repairContext,
            )
        }
        return JudgeVerdict.accept(scored)
    }

    private fun solveDeterministicRepair(
        snapshot: ClosetContextSnapshot,
        constraints: ParsedRepairConstraints,
        repairContext: ScoringContext,
        baselineOutfit: OutfitCandidate?,
    ): OutfitCandidate? {
        val now = snapshot.nowEpochMs
        val baseEligible = snapshot.nonDraftGarments.filter { g ->
            !g.isOnCooldown(now) && g.id !in constraints.excludedGarmentIds
        }
        if (baseEligible.isEmpty()) return null

        val strictFormalEligible = if (constraints.formalityMin != null) {
            baseEligible.filter { g ->
                g.id in constraints.lockedGarmentIds ||
                    g.formality >= constraints.formalityMin ||
                    (g.isVersatileBridge && g.formality in 2..4)
            }
        } else {
            baseEligible
        }

        val candidatePools = if (strictFormalEligible.size < baseEligible.size) {
            listOf(strictFormalEligible, baseEligible)
        } else {
            listOf(baseEligible)
        }

        val preferredIds = snapshot.preferredGarmentIdsFor(constraints.lane)
        for (pool in candidatePools) {
            val poolById = pool.associateBy { it.id }
            val lockedGarments = buildOrderedDistinctLocks(
                explicitLockIds = constraints.lockedGarmentIds,
                baselineOutfit = baselineOutfit,
                poolById = poolById,
            )

            // Try preserving explicit locks + compatible baseline pieces first, then explicit locks only, then unconstrained.
            val lockAttempts = buildList<List<Garment>> {
                if (lockedGarments.isNotEmpty()) add(lockedGarments)
                val explicitOnly = buildOrderedDistinctLocks(
                    explicitLockIds = constraints.lockedGarmentIds,
                    baselineOutfit = null,
                    poolById = poolById,
                )
                if (explicitOnly.isNotEmpty() && explicitOnly.size < lockedGarments.size) {
                    add(explicitOnly)
                }
                add(emptyList())
            }

            for (locks in lockAttempts) {
                val rawOutfits = if (locks.isNotEmpty()) {
                    scoringEngine.solveLockedItem(
                        closet = pool,
                        request = LockItemRequest(
                            lockedGarments = locks,
                            context = repairContext,
                            topK = 20,
                            diverse = false,
                            excludeGarmentIds = constraints.excludedGarmentIds,
                        ),
                    ).outfits
                } else {
                    scoringEngine.generateOutfits(
                        garments = pool,
                        context = repairContext,
                        topK = 20,
                        diverse = false,
                    ).outfits
                }
                val valid = rawOutfits.filter { scoringEngine.checkVeto(it, repairContext) == null }
                if (valid.isNotEmpty()) {
                    return selectBestRepairCandidate(valid, constraints, preferredIds)
                }
            }
        }
        return null
    }

    private fun selectBestRepairCandidate(
        candidates: List<OutfitCandidate>,
        constraints: ParsedRepairConstraints,
        preferredIds: Set<String>,
    ): OutfitCandidate {
        return candidates.maxWith(
            compareBy<OutfitCandidate> { cand ->
                if (constraints.preferLayer) {
                    when {
                        cand.layer != null && cand.layer?.warmth != WarmthTier.HEAVY -> 2
                        cand.layer != null -> 1
                        else -> 0
                    }
                } else {
                    0
                }
            }.thenBy { cand ->
                cand.garments().count { it.id in preferredIds }
            }.thenBy { cand ->
                cand.score
            },
        )
    }

    private fun buildOrderedDistinctLocks(
        explicitLockIds: Set<String>,
        baselineOutfit: OutfitCandidate?,
        poolById: Map<String, Garment>,
    ): List<Garment> {
        val seenSlots = HashSet<GarmentSlot>()
        val result = ArrayList<Garment>()
        fun tryAdd(garment: Garment?) {
            if (garment == null) return
            if (garment.slot == GarmentSlot.ONE_PIECE &&
                (GarmentSlot.TOP in seenSlots || GarmentSlot.BOTTOM in seenSlots)
            ) {
                return
            }
            if ((garment.slot == GarmentSlot.TOP || garment.slot == GarmentSlot.BOTTOM) &&
                GarmentSlot.ONE_PIECE in seenSlots
            ) {
                return
            }
            if (seenSlots.add(garment.slot)) {
                result.add(garment)
            }
        }

        for (id in explicitLockIds) {
            tryAdd(poolById[id])
        }
        if (baselineOutfit != null) {
            tryAdd(baselineOutfit.onePiece?.let { poolById[it.id] })
            tryAdd(baselineOutfit.top?.let { poolById[it.id] })
            tryAdd(baselineOutfit.bottom?.let { poolById[it.id] })
            tryAdd(baselineOutfit.layer?.let { poolById[it.id] })
            tryAdd(poolById[baselineOutfit.footwear.id])
            tryAdd(baselineOutfit.accessory?.let { poolById[it.id] })
        }
        return result
    }

    private fun buildRepairMutations(
        stateBaseline: OutfitCandidate?,
        nextOutfit: OutfitCandidate,
    ): List<AgentDiffMutation> {
        val slots = listOf(
            GarmentSlot.ONE_PIECE,
            GarmentSlot.TOP,
            GarmentSlot.BOTTOM,
            GarmentSlot.LAYER,
            GarmentSlot.FOOTWEAR,
            GarmentSlot.ACCESSORY,
        )
        if (stateBaseline == null) {
            val scoreRounded = round(nextOutfit.score * 10.0) / 10.0
            return slots.mapNotNull { slot ->
                val next = nextOutfit.slotGarment(slot) ?: return@mapNotNull null
                AgentDiffMutation(
                    actionLabel = "Select ${slotLabel(slot)}",
                    slot = slot,
                    nextGarmentId = next.id,
                    nextLabel = next.name,
                    scoreDelta = if (slot == GarmentSlot.TOP || slot == GarmentSlot.ONE_PIECE) scoreRounded else 0.0,
                    reason = "Matched constraints",
                )
            }
        }

        val delta = round((nextOutfit.score - stateBaseline.score) * 10.0) / 10.0
        val mutations = ArrayList<AgentDiffMutation>()
        for (slot in slots) {
            val prev = stateBaseline.slotGarment(slot)
            val next = nextOutfit.slotGarment(slot)
            if (prev?.id == next?.id) continue
            val label = when {
                prev == null && next != null -> "Add ${slotLabel(slot)}"
                prev != null && next == null -> "Remove ${slotLabel(slot)}"
                else -> "Swap ${slotLabel(slot)}"
            }
            mutations.add(
                AgentDiffMutation(
                    actionLabel = label,
                    slot = slot,
                    previousGarmentId = prev?.id,
                    previousLabel = prev?.name,
                    nextGarmentId = next?.id,
                    nextLabel = next?.name,
                    scoreDelta = if (mutations.isEmpty()) delta else 0.0,
                    reason = "Constraint repair",
                ),
            )
        }
        if (mutations.isEmpty()) {
            mutations.add(
                AgentDiffMutation(
                    actionLabel = "Keep Look",
                    nextGarmentId = nextOutfit.footwear.id,
                    nextLabel = nextOutfit.label(),
                    scoreDelta = 0.0,
                    reason = "Already satisfies all constraints",
                ),
            )
        }
        return mutations
    }

    private fun buildRepairSummary(
        baselineOutfit: OutfitCandidate?,
        finalOutfit: OutfitCandidate?,
        mutations: List<AgentDiffMutation>,
        constraints: ParsedRepairConstraints,
    ): String {
        if (finalOutfit == null) {
            return "No clean outfit in ${constraints.lane.displayName} satisfies all constraints."
        }
        if (baselineOutfit == null) {
            return "${finalOutfit.label()} (${finalOutfit.score.roundToInt()} pts)."
        }
        val diffParts = mutations.joinToString(" + ") { m ->
            when {
                m.previousLabel != null && m.nextLabel != null -> "${m.previousLabel} -> ${m.nextLabel}"
                m.nextLabel != null -> "Add ${m.nextLabel}"
                else -> "Remove ${m.previousLabel}"
            }
        }
        val delta = round((finalOutfit.score - baselineOutfit.score) * 10.0) / 10.0
        val sign = if (delta >= 0.0) "+" else ""
        return "$diffParts (${sign}${delta} pts)."
    }

    private fun buildRepairToolPrompt(
        query: String,
        constraints: ParsedRepairConstraints,
        baselineOutfit: OutfitCandidate?,
    ): String = buildString {
        append("Request: ").append(query.take(260)).append('\n')
        append("Target lane: ").append(constraints.lane.name)
        append(", tempC=").append(constraints.weather.tempC)
        append(", precipProb=").append(constraints.weather.precipProb)
        if (constraints.formalityMin != null) append(", formalityMin=").append(constraints.formalityMin)
        if (constraints.lockedGarmentIds.isNotEmpty()) {
            append(", lockedIds=").append(constraints.lockedGarmentIds.joinToString(","))
        }
        if (constraints.excludedGarmentIds.isNotEmpty()) {
            append(", excludedIds=").append(constraints.excludedGarmentIds.joinToString(","))
        }
        if (baselineOutfit != null) {
            append(", baselineIds=").append(baselineOutfit.garments().joinToString(",") { it.id })
        }
        append("\nCall swap_and_repair_outfit or query_clean_and_laundry, then return one JSON object.")
    }

    private fun parseRepairJsonDto(raw: String): LlmRepairProposalDto? = runCatching {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return@runCatching null
        json.decodeFromString(LlmRepairProposalDto.serializer(), raw.substring(start, end + 1))
    }.getOrNull()

    private fun classifyCommandIntent(
        command: String,
        todayIso: String?,
    ): AtelierCommandIntent {
        val lower = command.lowercase(Locale.ROOT)
        return when {
            lower.contains("laundry") || lower.contains("wash") || lower.contains("unblock") ->
                AtelierCommandIntent.LAUNDRY_UNBLOCK
            lower.contains("pack") || lower.contains("trip") || lower.contains("capsule") || lower.contains("itinerary") ->
                AtelierCommandIntent.CAPSULE_AUDIT
            lower.contains("dormant") || lower.contains("unworn") || lower.contains("challenge") || lower.contains("3-day") ->
                AtelierCommandIntent.DORMANT_CHALLENGE
            Regex("""\b\d+\s*-?\s*days?\b""").containsMatchIn(lower) ->
                AtelierCommandIntent.CAPSULE_AUDIT
            todayIso != null && (lower.contains("weather shift") || lower.contains("weather check") || lower.contains("overnight")) ->
                AtelierCommandIntent.WEATHER_SHIFT
            else -> AtelierCommandIntent.OUTFIT_REPAIR
        }
    }

    private fun detectLaneHint(text: String): OccasionLane {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("date") || lower.contains("dinner") -> OccasionLane.DATE
            lower.contains("gym") || lower.contains("workout") -> OccasionLane.GYM
            lower.contains("college") || lower.contains("pitch") || lower.contains("work") || lower.contains("office") ->
                OccasionLane.COLLEGE
            lower.contains("outing") || lower.contains("brunch") || lower.contains("weekend") -> OccasionLane.OUTING
            else -> OccasionLane.REGULAR
        }
    }

    private fun extractSearchTokenGroups(clause: String): List<Set<String>> {
        val rawTokens = TOKEN_REGEX.findAll(clause.lowercase(Locale.ROOT))
            .map { it.value }
            .filter { it.length >= 2 && it !in CLAUSE_STOPWORDS }
            .toList()
        if (rawTokens.isEmpty()) return emptyList()
        return rawTokens.map { token ->
            buildSet {
                add(token)
                add(singularizeSimple(token))
                COLOR_SYNONYMS[token]?.let { synonym -> add(synonym.name.lowercase(Locale.ROOT)) }
            }
        }
    }

    private fun matchesAllTokenGroups(garment: Garment, groups: List<Set<String>>): Boolean {
        val hay = garmentHaystack(garment)
        return groups.all { variants -> variants.any { hay.contains(it) } }
    }

    private fun findBestGarmentMatch(
        candidates: List<Garment>,
        groups: List<Set<String>>,
    ): Garment? {
        var best: Garment? = null
        var bestHits = 0
        for (g in candidates) {
            val hay = garmentHaystack(g)
            val hits = groups.count { variants -> variants.any { hay.contains(it) } }
            if (hits > bestHits) {
                bestHits = hits
                best = g
            }
        }
        return if (bestHits > 0) best else null
    }

    private fun garmentHaystack(garment: Garment): String = buildString {
        append(garment.name.lowercase(Locale.ROOT)).append(' ')
        append(garment.subCategory.lowercase(Locale.ROOT)).append(' ')
        append(garment.primaryColor.name.lowercase(Locale.ROOT)).append(' ')
        append(garment.fabric.name.lowercase(Locale.ROOT))
    }

    private fun slotLabel(slot: GarmentSlot): String = when (slot) {
        GarmentSlot.TOP -> "Top"
        GarmentSlot.BOTTOM -> "Bottom"
        GarmentSlot.LAYER -> "Layer"
        GarmentSlot.FOOTWEAR -> "Footwear"
        GarmentSlot.ONE_PIECE -> "One-Piece"
        GarmentSlot.ACCESSORY -> "Accessory"
    }

    private data class RepairStrategyState(
        val query: String,
        val baselineOutfit: OutfitCandidate?,
        val laneOverride: OccasionLane?,
        val explicitExcludedIds: Set<String>,
        val explicitLockedIds: Set<String>,
        val nowEpochMs: Long,
        val snapshot: ClosetContextSnapshot? = null,
        val constraints: ParsedRepairConstraints? = null,
        val usedLlm: Boolean = false,
        val turnsUsed: Int = 1,
        val toolCallsUsed: Int = 0,
        val llmProposalDto: LlmRepairProposalDto? = null,
        val finalOutfit: OutfitCandidate? = null,
        val rejectedLlmProposal: Boolean = false,
        val rejectionReason: String? = null,
        val executedNodes: List<String> = emptyList(),
    )

    private data class JudgeVerdict(
        val acceptedOutfit: OutfitCandidate?,
        val rejectionReason: String?,
    ) {
        companion object {
            fun accept(outfit: OutfitCandidate) = JudgeVerdict(outfit, null)
            fun reject(reason: String) = JudgeVerdict(null, reason)
        }
    }

    @Serializable
    private data class LlmRepairProposalDto(
        val topId: String? = null,
        val bottomId: String? = null,
        val onePieceId: String? = null,
        val footwearId: String? = null,
        val layerId: String? = null,
        val accessoryId: String? = null,
        val summary: String? = null,
    )

    companion object {
        const val DEFAULT_MAX_TURNS = 4
        const val MAX_TURNS_CAP = 4

        private val EXCLUSION_CLAUSE_REGEX = Regex(
            """\b(?:no|without|avoid|exclude|skip|drop)\s+([a-z0-9\s/-]{2,36}?)(?=(?:,|;|\.|then|\band\b|\bkeep\b|\bwith\b|$))""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCK_CLAUSE_REGEX = Regex(
            """\b(?:keep|retain|include|lock|wearing|pair\s+with)\s+(?:my|the|this)?\s*([a-z0-9\s/-]{2,40}?)(?=(?:,|;|\.|then|\bno\b|\bwithout\b|\bavoid\b|$))""",
            RegexOption.IGNORE_CASE,
        )
        private val TOKEN_REGEX = Regex("""[a-z0-9]+""")
        private val CLAUSE_STOPWORDS = setOf("my", "the", "this", "that", "a", "an", "for", "with")
        private val COLOR_SYNONYMS: Map<String, ColorBucket> = mapOf(
            "cream" to ColorBucket.OFF_WHITE_CREAM,
            "ecru" to ColorBucket.OFF_WHITE_CREAM,
            "ivory" to ColorBucket.OFF_WHITE_CREAM,
            "khaki" to ColorBucket.BEIGE_KHAKI,
            "beige" to ColorBucket.BEIGE_KHAKI,
            "tan" to ColorBucket.BROWN_TAN,
            "brown" to ColorBucket.BROWN_TAN,
            "burgundy" to ColorBucket.MAROON_BURGUNDY,
            "maroon" to ColorBucket.MAROON_BURGUNDY,
            "terracotta" to ColorBucket.RUST_TERRACOTTA,
            "rust" to ColorBucket.RUST_TERRACOTTA,
            "mustard" to ColorBucket.BRIGHT_YELLOW_MUSTARD,
        )
    }
}
