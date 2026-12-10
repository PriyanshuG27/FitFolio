package com.fitfolio.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.agent.AtelierAgent
import com.fitfolio.core.ml.agent.AtelierCommandIntent
import com.fitfolio.core.ml.agent.AtelierCommandResponse
import com.fitfolio.core.ml.agent.AtelierCopySanitizer
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.OutfitCandidate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

internal sealed interface DockCommandConfirmAction {
    data class ApplyOutfitInStudio(val outfit: OutfitCandidate) : DockCommandConfirmAction
    data class MarkLaundryClean(val garmentIds: List<String>) : DockCommandConfirmAction
    data object OpenPacking : DockCommandConfirmAction
    data object OpenCloset : DockCommandConfirmAction
    data object OpenMorningFeed : DockCommandConfirmAction
    data object None : DockCommandConfirmAction
}

internal data class DockAgentCommandUiState(
    val isLoading: Boolean = false,
    val lastQuery: String = "",
    val response: AtelierCommandResponse? = null,
    val sanitizedHeadline: String = "",
    val sanitizedSummary: String = "",
    val diffRows: List<AgentDiffMutation> = emptyList(),
    val actionKind: DockCommandConfirmAction = DockCommandConfirmAction.None,
    val actionLabel: String = "",
    val statusNotice: String? = null,
    val errorMessage: String? = null,
)

internal data class DockAgentCommandCallbacks(
    val uiState: DockAgentCommandUiState,
    val onSubmitQuery: (String) -> Unit,
    val onConfirmAction: () -> Unit,
    val onDismissProposal: () -> Unit,
)

internal fun mapAtelierCommandResponseToUiState(
    query: String,
    response: AtelierCommandResponse,
): DockAgentCommandUiState {
    val (actionKind, fallbackActionLabel) = resolveConfirmAction(response)
    val sanitizedHeadline = AtelierCopySanitizer.sanitizeOrFallback(
        raw = response.headline,
        fallback = "CLOSET PLAN",
    )
    val sanitizedSummary = AtelierCopySanitizer.sanitizeOrFallback(
        raw = response.summary,
        fallback = "Prepared a local wardrobe plan awaiting confirmation.",
    )
    val sanitizedDiffs = response.diffMutations.map { diff ->
        diff.copy(
            actionLabel = AtelierCopySanitizer.sanitizeOrFallback(diff.actionLabel, "Adjust"),
            previousLabel = diff.previousLabel?.let { AtelierCopySanitizer.sanitize(it) },
            nextLabel = diff.nextLabel?.let { AtelierCopySanitizer.sanitize(it) },
            reason = AtelierCopySanitizer.sanitize(diff.reason),
        )
    }
    val actionLabel = if (actionKind == DockCommandConfirmAction.None) {
        ""
    } else {
        fallbackActionLabel
    }
    return DockAgentCommandUiState(
        isLoading = false,
        lastQuery = query,
        response = response,
        sanitizedHeadline = sanitizedHeadline,
        sanitizedSummary = sanitizedSummary,
        diffRows = sanitizedDiffs,
        actionKind = actionKind,
        actionLabel = actionLabel,
        statusNotice = null,
        errorMessage = null,
    )
}

private fun resolveConfirmAction(
    response: AtelierCommandResponse,
): Pair<DockCommandConfirmAction, String> = when (response.intent) {
    AtelierCommandIntent.OUTFIT_REPAIR -> {
        val candidate = response.proposal?.candidateOutfit ?: response.repairResult?.repairedOutfit
        if (candidate != null) {
            DockCommandConfirmAction.ApplyOutfitInStudio(candidate) to "Apply in Studio"
        } else {
            DockCommandConfirmAction.OpenCloset to "Open Closet"
        }
    }

    AtelierCommandIntent.WEATHER_SHIFT -> {
        val repaired = response.weatherShiftResult?.riskReport?.repairedOutfit
            ?: response.proposal?.candidateOutfit
        if (repaired != null) {
            DockCommandConfirmAction.ApplyOutfitInStudio(repaired) to "Apply in Studio"
        } else {
            DockCommandConfirmAction.OpenMorningFeed to "Open Closet"
        }
    }

    AtelierCommandIntent.LAUNDRY_UNBLOCK -> {
        val cleanIds = response.proposal?.affectedGarmentIds
            ?.filter { it.isNotBlank() }
            ?.takeIf { it.isNotEmpty() }
            ?: response.laundryResult?.report?.bestCandidate?.garmentsToClean
                ?.map { it.id }
                .orEmpty()
        if (cleanIds.isNotEmpty()) {
            DockCommandConfirmAction.MarkLaundryClean(cleanIds) to "Mark Clean"
        } else {
            DockCommandConfirmAction.OpenCloset to "Open Closet"
        }
    }

    AtelierCommandIntent.CAPSULE_AUDIT -> {
        DockCommandConfirmAction.OpenPacking to "Open Packing"
    }

    AtelierCommandIntent.DORMANT_CHALLENGE -> {
        val challengeOutfit = response.dormantResult?.challenge?.challengeOutfits?.firstOrNull()
            ?: response.proposal?.candidateOutfit
        if (challengeOutfit != null) {
            DockCommandConfirmAction.ApplyOutfitInStudio(challengeOutfit) to "Apply in Studio"
        } else {
            DockCommandConfirmAction.OpenCloset to "Open Closet"
        }
    }

    AtelierCommandIntent.STORE_CRITIC -> {
        DockCommandConfirmAction.OpenCloset to "Open Closet"
    }
}

@HiltViewModel
internal class DockAgentCommandViewModel @Inject constructor(
    private val atelierAgent: AtelierAgent,
    private val wardrobeRepository: WardrobeRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DockAgentCommandUiState())
    val uiState: StateFlow<DockAgentCommandUiState> = _uiState.asStateFlow()

    fun submitQuickCommand(
        query: String,
        todayIso: String = currentLocalIsoDate(),
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            executeQuickCommand(trimmed, todayIso)
        }
    }

    suspend fun executeQuickCommand(
        query: String,
        todayIso: String = currentLocalIsoDate(),
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        _uiState.value = DockAgentCommandUiState(
            isLoading = true,
            lastQuery = trimmed,
        )
        try {
            val response = atelierAgent.handleQuickCommand(
                command = trimmed,
                todayIso = todayIso,
            )
            _uiState.value = mapAtelierCommandResponseToUiState(trimmed, response)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            _uiState.value = DockAgentCommandUiState(
                isLoading = false,
                lastQuery = trimmed,
                errorMessage = "Unable to run command right now.",
            )
        }
    }

    fun confirmMarkClean(garmentIds: List<String>) {
        val distinctIds = garmentIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinctIds.isEmpty()) return
        viewModelScope.launch {
            executeConfirmMarkClean(distinctIds)
        }
    }

    suspend fun executeConfirmMarkClean(garmentIds: List<String>) {
        val distinctIds = garmentIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinctIds.isEmpty()) return
        try {
            for (id in distinctIds) {
                wardrobeRepository.markCleanNow(id)
            }
            val label = if (distinctIds.size == 1) {
                "Marked 1 garment clean."
            } else {
                "Marked ${distinctIds.size} garments clean."
            }
            _uiState.value = DockAgentCommandUiState(
                statusNotice = label,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            _uiState.value = _uiState.value.copy(
                errorMessage = "Could not mark garments clean.",
            )
        }
    }

    fun dismissProposal() {
        _uiState.value = DockAgentCommandUiState()
    }

    private companion object {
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
    }
}
