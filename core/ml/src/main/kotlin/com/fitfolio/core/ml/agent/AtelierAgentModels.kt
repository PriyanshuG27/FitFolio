package com.fitfolio.core.ml.agent

import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.CapsuleAuditReport
import com.fitfolio.core.model.ClosetToolProposal
import com.fitfolio.core.model.DormantGemChallenge
import com.fitfolio.core.model.FittingRoomVerdict
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UnblockLaundryReport
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WeatherShiftRiskReport
import com.fitfolio.core.model.WildcardContextResult

/**
 * Intent routes handled by [AtelierAgent.handleQuickCommand] and Wave 3 AppFunctions.
 */
enum class AtelierCommandIntent {
    OUTFIT_REPAIR,
    LAUNDRY_UNBLOCK,
    WEATHER_SHIFT,
    STORE_CRITIC,
    CAPSULE_AUDIT,
    DORMANT_CHALLENGE,
}

/**
 * Structured constraints extracted from a 1-line user repair request.
 */
data class ParsedRepairConstraints(
    val lane: OccasionLane,
    val weather: WeatherContext,
    val formalityMin: Int? = null,
    val preferLayer: Boolean = false,
    val excludedGarmentIds: Set<String> = emptySet(),
    val lockedGarmentIds: Set<String> = emptySet(),
    val summary: String = "",
)

/**
 * Telemetry captured by the bounded `Strategy -> Node -> Tool` orchestrator.
 */
data class AgentStrategyTrace(
    val strategyName: String,
    val executedNodes: List<String>,
    val turnsUsed: Int,
    val toolCallsUsed: Int,
    val usedLlm: Boolean,
    val rejectedUnsafeLlmProposal: Boolean = false,
    val rejectionReason: String? = null,
)

data class OutfitRepairResult(
    val proposal: ClosetToolProposal?,
    val repairedOutfit: OutfitCandidate?,
    val appliedConstraints: ParsedRepairConstraints,
    val briefingPreview: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class LaundryBottleneckResult(
    val report: UnblockLaundryReport,
    val proposal: ClosetToolProposal?,
    val briefing: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class WeatherShiftInspectionResult(
    val plannedOutfit: PlannedOutfit?,
    val riskReport: WeatherShiftRiskReport?,
    val briefing: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class StoreCritiqueResult(
    val verdict: FittingRoomVerdict,
    val proposal: ClosetToolProposal?,
    val briefing: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class CapsulePlanAuditResult(
    val parsedContext: WildcardContextResult,
    val request: TripPackRequest,
    val plan: TripPackPlan,
    val audit: CapsuleAuditReport,
    val briefing: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class DormantChallengeResult(
    val challenge: DormantGemChallenge,
    val proposal: ClosetToolProposal?,
    val briefing: AgentBriefing?,
    val trace: AgentStrategyTrace,
)

data class AtelierCommandResponse(
    val intent: AtelierCommandIntent,
    val headline: String,
    val summary: String,
    val diffMutations: List<AgentDiffMutation> = emptyList(),
    val proposal: ClosetToolProposal? = null,
    val briefing: AgentBriefing? = null,
    val repairResult: OutfitRepairResult? = null,
    val laundryResult: LaundryBottleneckResult? = null,
    val weatherShiftResult: WeatherShiftInspectionResult? = null,
    val capsuleResult: CapsulePlanAuditResult? = null,
    val dormantResult: DormantChallengeResult? = null,
    val trace: AgentStrategyTrace,
)

/**
 * Typed `Strategy -> Node -> Tool` building blocks enforcing bounded execution (`maxTurns = 4`).
 */
internal interface AgentNode<S> {
    val nodeName: String
    suspend fun execute(state: S): S
}

internal class BoundedStrategy<S>(
    val strategyName: String,
    private val maxTurns: Int,
    private val nodes: List<AgentNode<S>>,
) {
    init {
        require(maxTurns >= 1) { "maxTurns must be >= 1, got $maxTurns" }
    }

    suspend fun run(
        initialState: S,
        turnCounter: (S) -> Int,
        onNodeExecuted: (S, String) -> S,
    ): S {
        var current = initialState
        for (node in nodes) {
            if (turnCounter(current) >= maxTurns) {
                break
            }
            current = node.execute(current)
            current = onNodeExecuted(current, node.nodeName)
        }
        return current
    }
}

/**
 * Enforces Part 2 Rule 7 copy discipline: strips or rejects hype clichés (`curated`, `magic`,
 * `$0`, `sparkles`, etc.) from any LLM or generated briefing copy.
 */
object AtelierCopySanitizer {
    private val BANNED_PATTERNS: List<Regex> = listOf(
        Regex("""\bcurated\b""", RegexOption.IGNORE_CASE),
        Regex("""\bmagical?\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsparkles?\b""", RegexOption.IGNORE_CASE),
        Regex("""✨"""),
        Regex("""\$0\b"""),
        Regex("""\bfree\s+forever\b""", RegexOption.IGNORE_CASE),
        Regex("""\bunleash\b""", RegexOption.IGNORE_CASE),
        Regex("""\bquiet\s+luxury\b""", RegexOption.IGNORE_CASE),
        Regex("""\blayered\s+atelier\b""", RegexOption.IGNORE_CASE),
        Regex("""\bprivate\s+atelier\b""", RegexOption.IGNORE_CASE),
        Regex("""\bzero-cloud\s+vault\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwardrobe\s+intelligence\b""", RegexOption.IGNORE_CASE),
    )

    fun containsBannedCopy(text: String): Boolean {
        if (text.isBlank()) return false
        return BANNED_PATTERNS.any { it.containsMatchIn(text) }
    }

    fun sanitizeOrFallback(raw: String?, fallback: String): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank() || containsBannedCopy(trimmed)) {
            return sanitize(fallback)
        }
        return trimmed
    }

    fun sanitize(text: String): String {
        if (text.isBlank()) return ""
        var out = text
        for (pattern in BANNED_PATTERNS) {
            out = pattern.replace(out, "")
        }
        return out.replace(Regex("""\s{2,}"""), " ")
            .replace(Regex("""\s+([,.;:!?])"""), "$1")
            .trim()
    }
}
