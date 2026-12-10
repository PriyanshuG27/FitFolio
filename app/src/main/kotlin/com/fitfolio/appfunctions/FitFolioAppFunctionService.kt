package com.fitfolio.appfunctions

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.agent.AtelierCommandIntent
import com.fitfolio.core.ml.agent.AtelierCopySanitizer
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/**
 * Structured diff row returned by read/plan AppFunctions so external system assistants
 * can present explicit confirmation steps before any wardrobe mutation occurs.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionDiffRow(
    /** Short action verb and target label (for example `Swap Footwear`). */
    val actionLabel: String,
    /** Garment slot identifier when scoped to a single slot, or empty string. */
    val slotName: String,
    /** Previous garment title or empty string. */
    val previousLabel: String,
    /** Proposed replacement garment title or empty string. */
    val nextLabel: String,
    /** Numeric score change produced by this candidate adjustment. */
    val scoreDelta: Double,
    /** Concise explanation of why the adjustment helps. */
    val reason: String,
)

/**
 * Structured read-only outfit repair plan returned by [BaseFitFolioAppFunctionService.repairOutfitPlan].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionOutfitRepairResult(
    /** True when a veto-free repair proposal was verified. */
    val hasProposal: Boolean,
    /** Resolved occasion lane name (`REGULAR`, `WORK`, `FORMAL`, `DATE`). */
    val lane: String,
    /** Short editorial summary of the verified swap or constraint plan. */
    val summary: String,
    /** Verification score after applying the proposed swap (`0.0` when unavailable). */
    val scoreAfter: Double,
    /** Ordered garment IDs forming the repaired outfit candidate. */
    val garmentIds: List<String>,
    /** Hairline diff entries awaiting explicit user confirmation. */
    val diffRows: List<AppFunctionDiffRow>,
    /** Always true: FitFolio never mutates wardrobe state silently from AppFunctions. */
    val requiresConfirmation: Boolean,
)

/**
 * Counterfactual laundry bottleneck audit returned by [BaseFitFolioAppFunctionService.auditLaundryBottleneck].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionLaundryAuditResult(
    /** Resolved occasion lane name (`REGULAR`, `WORK`, `FORMAL`, `DATE`). */
    val lane: String,
    /** Baseline number of clean outfits at or above the requested score threshold. */
    val baselineHighScoreOutfitsCount: Int,
    /** Total number of garments currently marked in laundry. */
    val laundryGarmentCount: Int,
    /** Summary of the highest-impact 1-item or 2-item clean suggestion. */
    val summary: String,
    /** Garment IDs recommended for explicit mark-clean confirmation. */
    val recommendedGarmentIds: List<String>,
    /** Hairline diff rows summarizing unlocked outfit counts. */
    val diffRows: List<AppFunctionDiffRow>,
    /** Always true: marking garments clean requires explicit confirmation in the app. */
    val requiresConfirmation: Boolean,
)

/**
 * Today weather-shift inspection returned by [BaseFitFolioAppFunctionService.inspectTodayWeatherShift].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionWeatherShiftResult(
    /** ISO calendar date (`YYYY-MM-DD`) evaluated by the weather sentinel. */
    val dateIso: String,
    /** True when a scheduled outfit was found and triggered a weather veto. */
    val hasVetoRisk: Boolean,
    /** Veto reason enum name when triggered, or empty string when safe. */
    val vetoReason: String,
    /** Concise editorial inspection summary. */
    val summary: String,
    /** Proposed safe-weather garment IDs when a replacement outfit was found. */
    val repairedGarmentIds: List<String>,
    /** Hairline diff rows describing safe weather substitutions. */
    val diffRows: List<AppFunctionDiffRow>,
    /** Always true: schedule updates require explicit confirmation. */
    val requiresConfirmation: Boolean,
)

/**
 * Capsule packing plan and rain-resilience audit returned by
 * [BaseFitFolioAppFunctionService.planCapsuleAudit].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionCapsuleAuditResult(
    /** Solved trip length in days. */
    val tripDays: Int,
    /** Total number of unique outfits covered by the minimal capsule. */
    val totalUniqueOutfits: Int,
    /** Number of packed garments selected across slots. */
    val packedGarmentCount: Int,
    /** True when the packing plan contains a single-point footwear or rain risk. */
    val hasSinglePointRisk: Boolean,
    /** Audit warnings and backup notes. */
    val warnings: List<String>,
    /** IDs of packed garments in the proposed capsule checklist. */
    val packedGarmentIds: List<String>,
    /** Concise editorial summary of coverage and rain resilience. */
    val summary: String,
    /** Always true: saving or editing trip packs requires explicit confirmation. */
    val requiresConfirmation: Boolean,
)

/**
 * 3-day dormant garment challenge returned by [BaseFitFolioAppFunctionService.buildDormantChallengePlan].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionDormantChallengeResult(
    /** Resolved occasion lane name (`REGULAR`, `WORK`, `FORMAL`, `DATE`). */
    val lane: String,
    /** Total clean garments with zero recorded wears. */
    val totalDormantCleanCount: Int,
    /** Count of dormant garments prioritized because age meets or exceeds 30 days. */
    val prioritized30DayCount: Int,
    /** IDs of the unworn garments featured across challenge days. */
    val dormantGarmentIds: List<String>,
    /** Concise editorial summary of the challenge days. */
    val summary: String,
    /** Hairline diff rows summarizing the featured challenge outfits. */
    val diffRows: List<AppFunctionDiffRow>,
    /** Always true: scheduling a challenge requires explicit confirmation. */
    val requiresConfirmation: Boolean,
)

/**
 * Unified quick closet query result returned by [BaseFitFolioAppFunctionService.runQuickClosetQuery].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AppFunctionQuickQueryResult(
    /** Resolved intent name from `AtelierCommandIntent`. */
    val intent: String,
    /** Short uppercase editorial headline. */
    val headline: String,
    /** Concise summary of the read/plan evaluation. */
    val summary: String,
    /** Action button label describing the explicit confirmation step inside FitFolio. */
    val actionLabel: String,
    /** Candidate or affected garment IDs surfaced by the query. */
    val affectedGarmentIds: List<String>,
    /** Hairline diff entries awaiting confirmation. */
    val diffRows: List<AppFunctionDiffRow>,
    /** Always true: external AppFunction queries never mutate closet state silently. */
    val requiresConfirmation: Boolean,
)

/**
 * Entry point for Android AppFunctions backed by FitFolio's bounded local [AtelierAgent].
 *
 * KSP generates the concrete `com.fitfolio.appfunctions.FitFolioAppFunctionService` class and
 * `assets/fitfolio_app_functions.xml` schema declared in `AndroidManifest.xml`.
 * Every exposed function performs read-only planning/evaluation and returns structured diff
 * proposals (`requiresConfirmation = true`) with zero silent database writes.
 */
@RequiresApi(36)
@AndroidEntryPoint(AppFunctionService::class)
@AppFunctionServiceEntryPoint(
    serviceName = "FitFolioAppFunctionService",
    appFunctionXmlFileName = "fitfolio_app_functions",
)
abstract class BaseFitFolioAppFunctionService : Hilt_BaseFitFolioAppFunctionService() {

    @Inject
    lateinit var atelierAgent: AtelierAgent

    /**
     * Evaluate constraints in a 1-line outfit query (e.g., "work rain formal no sneakers")
     * and propose a verified swap plan without saving changes to the wardrobe database.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun repairOutfitPlan(
        /** Natural-language styling constraint or swap prompt. */
        query: String,
        /** Optional occasion lane override (`REGULAR`, `COLLEGE`, `OUTING`, `DATE`, `GYM`, `ETHNIC_FORMAL`). */
        lane: String? = null,
        /** Garment IDs to exclude from the repaired outfit. */
        excludeGarmentIds: List<String> = emptyList(),
        /** Garment IDs to lock in the repaired outfit. */
        lockGarmentIds: List<String> = emptyList(),
    ): AppFunctionOutfitRepairResult {
        val laneOverride = lane?.let(::parseOccasionLaneOrNull)
        val result = atelierAgent.repairOutfitWithConstraints(
            query = query,
            laneOverride = laneOverride,
            excludedGarmentIds = excludeGarmentIds.filter { it.isNotBlank() }.toSet(),
            lockedGarmentIds = lockGarmentIds.filter { it.isNotBlank() }.toSet(),
        )
        val proposal = result.proposal
        val candidate = result.repairedOutfit ?: proposal?.candidateOutfit
        val summary = AtelierCopySanitizer.sanitizeOrFallback(
            raw = proposal?.summary ?: result.appliedConstraints.summary,
            fallback = "Prepared an outfit repair plan awaiting confirmation.",
        )
        return AppFunctionOutfitRepairResult(
            hasProposal = proposal != null,
            lane = result.appliedConstraints.lane.name,
            summary = summary,
            scoreAfter = proposal?.scoreAfter ?: candidate?.score ?: 0.0,
            garmentIds = candidate.orderedIds(),
            diffRows = (proposal?.mutations ?: result.briefingPreview?.diffMutations).orEmpty()
                .map { it.toAppFunctionDiffRow() },
            requiresConfirmation = true,
        )
    }

    /**
     * Run a counterfactual laundry bottleneck audit to compute which 1 or 2 soiled pieces
     * unlock the most outfits without changing clean/laundry state automatically.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun auditLaundryBottleneck(
        /** Target occasion lane (`REGULAR`, `WORK`, `FORMAL`, `DATE`). */
        lane: String? = null,
        /** Minimum outfit score threshold in `[0.0, 100.0]`. */
        scoreThreshold: Double? = null,
    ): AppFunctionLaundryAuditResult {
        val resolvedLane = lane?.let(::parseOccasionLaneOrNull) ?: OccasionLane.REGULAR
        val boundedThreshold = scoreThreshold?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 85.0
        val result = atelierAgent.analyzeLaundryBottleneck(
            lane = resolvedLane,
            scoreThreshold = boundedThreshold,
        )
        val proposal = result.proposal
        val summary = AtelierCopySanitizer.sanitizeOrFallback(
            raw = proposal?.summary ?: result.report.bestCandidate?.summary,
            fallback = "Audited ${result.report.laundryGarmentCount} pieces in laundry.",
        )
        return AppFunctionLaundryAuditResult(
            lane = result.report.lane.name,
            baselineHighScoreOutfitsCount = result.report.baselineHighScoreOutfitsCount,
            laundryGarmentCount = result.report.laundryGarmentCount,
            summary = summary,
            recommendedGarmentIds = proposal?.affectedGarmentIds
                ?: result.report.bestCandidate?.garmentsToClean?.map { it.id }.orEmpty(),
            diffRows = proposal?.mutations.orEmpty().map { it.toAppFunctionDiffRow() },
            requiresConfirmation = true,
        )
    }

    /**
     * Check a scheduled outfit date against current weather forecasts and surface any rain or
     * temperature risk with a dry-weather swap proposal when needed.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun inspectTodayWeatherShift(
        /** ISO date (`YYYY-MM-DD`) to inspect; defaults to today's local calendar date when null/blank. */
        dateIso: String? = null,
    ): AppFunctionWeatherShiftResult {
        val resolvedDate = dateIso?.trim()?.takeIf { ISO_DATE_REGEX.matches(it) } ?: currentLocalIsoDate()
        val result = atelierAgent.inspectTodayWeatherShift(dateIso = resolvedDate)
        val report = result.riskReport
        val summary = AtelierCopySanitizer.sanitizeOrFallback(
            raw = report?.summary ?: result.briefing?.summary,
            fallback = if (result.plannedOutfit == null) {
                "No outfit scheduled for $resolvedDate."
            } else {
                "Scheduled outfit for $resolvedDate passes current weather rules."
            },
        )
        return AppFunctionWeatherShiftResult(
            dateIso = resolvedDate,
            hasVetoRisk = report != null,
            vetoReason = report?.vetoReason?.name.orEmpty(),
            summary = summary,
            repairedGarmentIds = report?.repairedOutfit.orderedIds(),
            diffRows = (report?.proposal?.mutations ?: result.briefing?.diffMutations).orEmpty()
                .map { it.toAppFunctionDiffRow() },
            requiresConfirmation = true,
        )
    }

    /**
     * Build a minimal trip packing capsule and inspect single-point footwear or rain risks
     * without saving a new trip pack automatically.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun planCapsuleAudit(
        /** Natural-language trip description (for example `4 days Tokyo conference rainy`). */
        itineraryPrompt: String,
        /** Fallback trip length in days if not detected in [itineraryPrompt]. */
        defaultDays: Int? = null,
    ): AppFunctionCapsuleAuditResult {
        val result = atelierAgent.planAndAuditCapsule(
            itineraryPrompt = itineraryPrompt,
            defaultDays = (defaultDays ?: 3).coerceAtLeast(1),
        )
        val summary = AtelierCopySanitizer.sanitizeOrFallback(
            raw = result.briefing?.summary,
            fallback = "Planned ${result.plan.garments.size} garments covering " +
                "${result.plan.totalUniqueOutfits} outfits across ${result.audit.tripDays} days.",
        )
        return AppFunctionCapsuleAuditResult(
            tripDays = result.audit.tripDays,
            totalUniqueOutfits = result.plan.totalUniqueOutfits,
            packedGarmentCount = result.plan.garments.size,
            hasSinglePointRisk = result.audit.hasSinglePointRainFailure ||
                result.audit.hasSinglePointFootwearReliance,
            warnings = result.audit.warnings.map { AtelierCopySanitizer.sanitize(it) }
                .filter { it.isNotBlank() },
            packedGarmentIds = result.plan.garments.map { it.id },
            summary = summary,
            requiresConfirmation = true,
        )
    }

    /**
     * Assemble up to 3 ready-to-wear outfits highlighting clean garments with zero recorded wears.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun buildDormantChallengePlan(
        /** Target occasion lane (`REGULAR`, `WORK`, `FORMAL`, `DATE`). */
        lane: String? = null,
        /** Maximum number of challenge days (`1..3`). */
        maxDays: Int? = null,
    ): AppFunctionDormantChallengeResult {
        val resolvedLane = lane?.let(::parseOccasionLaneOrNull) ?: OccasionLane.REGULAR
        val result = atelierAgent.buildDormantChallenge(
            lane = resolvedLane,
            maxDays = (maxDays ?: 3).coerceIn(1, 3),
        )
        val summary = AtelierCopySanitizer.sanitizeOrFallback(
            raw = result.challenge.summary.ifBlank { result.briefing?.summary },
            fallback = "Identified ${result.challenge.totalDormantCleanCount} unworn clean pieces.",
        )
        return AppFunctionDormantChallengeResult(
            lane = result.challenge.lane.name,
            totalDormantCleanCount = result.challenge.totalDormantCleanCount,
            prioritized30DayCount = result.challenge.prioritized30DayCount,
            dormantGarmentIds = result.challenge.dormantGarments.map { it.id },
            summary = summary,
            diffRows = (result.proposal?.mutations ?: result.briefing?.diffMutations).orEmpty()
                .map { it.toAppFunctionDiffRow() },
            requiresConfirmation = true,
        )
    }

    /**
     * Route a short natural-language closet command through FitFolio's bounded agent and return
     * confirmable hairline diff rows with zero silent database writes.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun runQuickClosetQuery(
        /** Natural-language closet query (e.g., `unblock laundry`, `pack 3 days NYC`, `rain work outfit`). */
        query: String,
        /** Optional ISO calendar date (`YYYY-MM-DD`) context for weather inspection. */
        dateIso: String? = null,
    ): AppFunctionQuickQueryResult {
        val resolvedDate = dateIso?.trim()?.takeIf { ISO_DATE_REGEX.matches(it) } ?: currentLocalIsoDate()
        val response = atelierAgent.handleQuickCommand(
            command = query,
            todayIso = resolvedDate,
        )
        val defaultAction = when (response.intent) {
            AtelierCommandIntent.OUTFIT_REPAIR,
            AtelierCommandIntent.WEATHER_SHIFT -> "Apply in Studio"
            AtelierCommandIntent.LAUNDRY_UNBLOCK -> "Mark Clean"
            AtelierCommandIntent.CAPSULE_AUDIT -> "Open Packing"
            AtelierCommandIntent.DORMANT_CHALLENGE -> "Open Studio"
            AtelierCommandIntent.STORE_CRITIC -> "Review Check"
        }
        val affectedIds = response.proposal?.affectedGarmentIds
            ?.takeIf { it.isNotEmpty() }
            ?: response.repairResult?.repairedOutfit?.orderedIds()
            ?: response.briefing?.targetGarmentIds
            ?: emptyList()
        return AppFunctionQuickQueryResult(
            intent = response.intent.name,
            headline = AtelierCopySanitizer.sanitizeOrFallback(response.headline, "CLOSET PLAN"),
            summary = AtelierCopySanitizer.sanitizeOrFallback(
                raw = response.summary,
                fallback = "Prepared a local wardrobe plan awaiting confirmation.",
            ),
            actionLabel = AtelierCopySanitizer.sanitizeOrFallback(
                raw = response.proposal?.actionButtonLabel ?: response.briefing?.actionLabel,
                fallback = defaultAction,
            ),
            affectedGarmentIds = affectedIds,
            diffRows = response.diffMutations.map { it.toAppFunctionDiffRow() },
            requiresConfirmation = true,
        )
    }

    private companion object {
        val ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

        fun parseOccasionLaneOrNull(raw: String): OccasionLane? {
            val normalized = raw.trim().uppercase(Locale.US)
            if (normalized.isEmpty()) return null
            return OccasionLane.entries.firstOrNull { it.name == normalized }
        }

        fun currentLocalIsoDate(): String {
            val cal = Calendar.getInstance()
            return String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
        }

        fun OutfitCandidate?.orderedIds(): List<String> {
            if (this == null) return emptyList()
            return listOfNotNull(
                onePiece?.id,
                top?.id,
                bottom?.id,
                footwear.id,
                layer?.id,
                accessory?.id,
            )
        }

        fun AgentDiffMutation.toAppFunctionDiffRow(): AppFunctionDiffRow = AppFunctionDiffRow(
            actionLabel = AtelierCopySanitizer.sanitizeOrFallback(actionLabel, "Adjust Outfit"),
            slotName = slot?.name.orEmpty(),
            previousLabel = AtelierCopySanitizer.sanitize(previousLabel.orEmpty()),
            nextLabel = AtelierCopySanitizer.sanitize(nextLabel.orEmpty()),
            scoreDelta = scoreDelta,
            reason = AtelierCopySanitizer.sanitize(reason),
        )
    }
}
