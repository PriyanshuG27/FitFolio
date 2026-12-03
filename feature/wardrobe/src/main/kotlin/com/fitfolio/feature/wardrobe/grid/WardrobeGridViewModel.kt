package com.fitfolio.feature.wardrobe.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.feature.wardrobe.add.MAX_GARMENT_NAME_LENGTH
import com.fitfolio.feature.wardrobe.add.sanitizeGarmentNameInput
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WardrobeGridItemUi(
    val garment: Garment,
    val isInLaundry: Boolean,
    val daysRemainingInLaundry: Int,
    val cleanWearsRemaining: Int?,
)

data class WardrobeGridUiState(
    val allItems: List<WardrobeGridItemUi> = emptyList(),
    val filteredItems: List<WardrobeGridItemUi> = emptyList(),
    val draftGarments: List<Garment> = emptyList(),
    val activeDraftIndex: Int = 0,
    val isDraftReviewOpen: Boolean = false,
    val isProcessingDraftAction: Boolean = false,
    val batchProgress: BatchIngestionProgress = BatchIngestionProgress(),
    val selectedSlot: GarmentSlot? = null,
    val selectedLane: OccasionLane? = null,
    val laundryOnly: Boolean = false,
    val inLaundryCount: Int = 0,
    val totalStockUnits: Int = 0,
    val isUpdatingLaundry: Boolean = false,
    val isLoading: Boolean = true,
    val statusMessage: String? = null,
) {
    val activeDraft: Garment?
        get() = draftGarments.getOrNull(activeDraftIndex)
}

private data class DraftEditRecord(
    val garment: Garment,
    val hasCustomName: Boolean,
)

private data class GridFilterState(
    val selectedSlot: GarmentSlot? = null,
    val selectedLane: OccasionLane? = null,
    val laundryOnly: Boolean = false,
    val isUpdatingLaundry: Boolean = false,
    val statusMessage: String? = null,
    val focusedDraftId: String? = null,
    val isDraftReviewOpen: Boolean = false,
    val isProcessingDraftAction: Boolean = false,
    val draftEditsById: Map<String, DraftEditRecord> = emptyMap(),
)

@HiltViewModel
class WardrobeGridViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val clockMs: () -> Long,
    private val batchGateway: BatchIngestionGateway? = null,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        batchGateway: BatchIngestionGateway,
    ) : this(
        repository = repository,
        clockMs = System::currentTimeMillis,
        batchGateway = batchGateway,
    )

    internal constructor(
        repository: WardrobeRepository,
        clockMs: () -> Long,
    ) : this(
        repository = repository,
        clockMs = clockMs,
        batchGateway = null,
    )

    private val filterState = MutableStateFlow(GridFilterState())

    private val batchProgressFlow: Flow<BatchIngestionProgress> =
        batchGateway?.observeBatchProgress() ?: flowOf(BatchIngestionProgress())

    val uiState: StateFlow<WardrobeGridUiState> = combine(
        repository.observeGarments(),
        repository.observeDraftGarments(),
        batchProgressFlow,
        filterState,
    ) { garments, rawDrafts, batchProgress, filters ->
        val now = clockMs()
        val confirmedGarments = garments.filterNot { it.isDraft }
        val items = confirmedGarments.map { garment ->
            val onCooldown = garment.isOnCooldown(now)
            val daysLeft = computeDaysRemaining(garment.cooldownUntilEpochMs, now)
            val effectiveWearsSinceWash = if (garment.cooldownUntilEpochMs in 1..now) {
                0
            } else {
                garment.wearsSinceWash
            }
            val cleanLeft = if (garment.wearLimit <= 0) {
                null
            } else {
                (garment.totalCleanWearsCapacity - effectiveWearsSinceWash).coerceAtLeast(0)
            }
            WardrobeGridItemUi(
                garment = garment,
                isInLaundry = onCooldown,
                daysRemainingInLaundry = daysLeft,
                cleanWearsRemaining = cleanLeft,
            )
        }
        val filtered = items.filter { item ->
            val slotMatch = filters.selectedSlot == null || item.garment.slot == filters.selectedSlot
            val laneMatch = filters.selectedLane == null || item.garment.supportsLane(filters.selectedLane)
            val laundryMatch = !filters.laundryOnly || item.isInLaundry
            slotMatch && laneMatch && laundryMatch
        }
        val drafts = rawDrafts
            .filter { it.isDraft }
            .map { draft -> filters.draftEditsById[draft.id]?.garment ?: draft }
        val resolvedDraftIndex = if (drafts.isEmpty()) {
            0
        } else {
            val matched = filters.focusedDraftId?.let { id ->
                drafts.indexOfFirst { it.id == id }
            } ?: -1
            if (matched >= 0) matched else 0
        }

        WardrobeGridUiState(
            allItems = items,
            filteredItems = filtered,
            draftGarments = drafts,
            activeDraftIndex = resolvedDraftIndex,
            isDraftReviewOpen = filters.isDraftReviewOpen && drafts.isNotEmpty(),
            isProcessingDraftAction = filters.isProcessingDraftAction,
            batchProgress = batchProgress,
            selectedSlot = filters.selectedSlot,
            selectedLane = filters.selectedLane,
            laundryOnly = filters.laundryOnly,
            inLaundryCount = items.count { it.isInLaundry },
            totalStockUnits = confirmedGarments.sumOf { it.stockCount },
            isUpdatingLaundry = filters.isUpdatingLaundry,
            isLoading = false,
            statusMessage = filters.statusMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = WardrobeGridUiState(),
    )

    fun selectSlotFilter(slot: GarmentSlot?) {
        filterState.update { it.copy(selectedSlot = if (it.selectedSlot == slot) null else slot) }
    }

    fun selectLaneFilter(lane: OccasionLane?) {
        filterState.update { it.copy(selectedLane = if (it.selectedLane == lane) null else lane) }
    }

    fun toggleLaundryOnly() {
        filterState.update { it.copy(laundryOnly = !it.laundryOnly) }
    }

    fun clearFilters() {
        filterState.update {
            it.copy(
                selectedSlot = null,
                selectedLane = null,
                laundryOnly = false,
            )
        }
    }

    fun openDraftReview() {
        if (uiState.value.draftGarments.isEmpty()) return
        filterState.update { state ->
            val currentId = state.focusedDraftId ?: uiState.value.draftGarments.firstOrNull()?.id
            state.copy(isDraftReviewOpen = true, focusedDraftId = currentId)
        }
    }

    fun dismissDraftReview() {
        filterState.update { it.copy(isDraftReviewOpen = false) }
    }

    fun selectDraftIndex(index: Int) {
        val drafts = uiState.value.draftGarments
        val target = drafts.getOrNull(index) ?: return
        filterState.update { it.copy(focusedDraftId = target.id) }
    }

    fun nextDraft() {
        val drafts = uiState.value.draftGarments
        if (drafts.size <= 1) return
        val nextIdx = (uiState.value.activeDraftIndex + 1) % drafts.size
        filterState.update { it.copy(focusedDraftId = drafts[nextIdx].id) }
    }

    fun previousDraft() {
        val drafts = uiState.value.draftGarments
        if (drafts.size <= 1) return
        val prevIdx = (uiState.value.activeDraftIndex - 1 + drafts.size) % drafts.size
        filterState.update { it.copy(focusedDraftId = drafts[prevIdx].id) }
    }

    fun updateDraftName(draftId: String, name: String) {
        val sanitized = sanitizeGarmentNameInput(name)
        editDraft(draftId) { record ->
            record.copy(
                garment = record.garment.copy(name = sanitized),
                hasCustomName = sanitized.isNotBlank(),
            )
        }
    }

    fun updateDraftSlot(draftId: String, slot: GarmentSlot) {
        val firstPreset = CategoryDefaults.forSlot(slot).firstOrNull()
        if (firstPreset != null) {
            updateDraftCategoryPreset(draftId, firstPreset)
        } else {
            editDraft(draftId) { record ->
                record.copy(garment = record.garment.copy(slot = slot))
            }
        }
    }

    fun updateDraftCategoryPreset(draftId: String, preset: CategoryDefault) {
        editDraft(draftId) { record ->
            val current = record.garment
            val nextName = if (record.hasCustomName) {
                current.name
            } else {
                sanitizeGarmentNameInput("${current.primaryColor.displayName()} ${preset.subCategory}")
            }
            record.copy(
                garment = current.copy(
                    slot = preset.slot,
                    subCategory = preset.subCategory,
                    name = nextName,
                    fit = preset.fit,
                    fabric = preset.fabric,
                    warmth = preset.warmth,
                    formality = preset.formality,
                    occasions = preset.occasions,
                    wearLimit = preset.wearLimit,
                    isVersatileBridge = preset.isVersatileBridge,
                    rainSensitive = preset.rainSensitive,
                ),
            )
        }
    }

    fun updateDraftPrimaryColor(draftId: String, color: ColorBucket) {
        editDraft(draftId) { record ->
            val current = record.garment
            val nextName = if (record.hasCustomName) {
                current.name
            } else {
                sanitizeGarmentNameInput("${color.displayName()} ${current.subCategory}")
            }
            val nextSecondary = if (current.secondaryColor == color) null else current.secondaryColor
            record.copy(
                garment = current.copy(
                    primaryColor = color,
                    secondaryColor = nextSecondary,
                    lightnessTier = color.defaultLightness,
                    name = nextName,
                ),
            )
        }
    }

    fun confirmDraft(draftId: String) {
        if (filterState.value.isProcessingDraftAction) return
        val drafts = uiState.value.draftGarments
        val target = filterState.value.draftEditsById[draftId]?.garment
            ?: drafts.firstOrNull { it.id == draftId }
            ?: return
        val nextFocusId = nextFocusedIdAfterRemoval(drafts, draftId)
        val sanitized = sanitizeConfirmedDraft(target)

        filterState.update { it.copy(isProcessingDraftAction = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.confirmDraftGarment(sanitized)
                filterState.update { state ->
                    val remainingEdits = state.draftEditsById - draftId
                    state.copy(
                        isProcessingDraftAction = false,
                        focusedDraftId = nextFocusId,
                        isDraftReviewOpen = state.isDraftReviewOpen && drafts.size > 1,
                        draftEditsById = remainingEdits,
                        statusMessage = "Confirmed \"${sanitized.name}\" into Closet.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isProcessingDraftAction = false,
                        statusMessage = "Unable to confirm draft garment.",
                    )
                }
            }
        }
    }

    fun confirmAllDrafts() {
        if (filterState.value.isProcessingDraftAction) return
        val drafts = uiState.value.draftGarments
        if (drafts.isEmpty()) return

        val editsSnapshot = filterState.value.draftEditsById
        val editedDrafts = drafts
            .filter { it.id in editsSnapshot }
            .map { sanitizeConfirmedDraft(editsSnapshot.getValue(it.id).garment) }
        val uneditedIds = drafts.filterNot { it.id in editsSnapshot }.map { it.id }

        filterState.update { it.copy(isProcessingDraftAction = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                for (edited in editedDrafts) {
                    repository.confirmDraftGarment(edited)
                }
                if (uneditedIds.isNotEmpty()) {
                    repository.confirmDraftGarments(uneditedIds)
                }
                val count = drafts.size
                filterState.update { state ->
                    state.copy(
                        isProcessingDraftAction = false,
                        focusedDraftId = null,
                        isDraftReviewOpen = false,
                        draftEditsById = emptyMap(),
                        statusMessage = "Confirmed $count draft${if (count == 1) "" else "s"} into Closet.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isProcessingDraftAction = false,
                        statusMessage = "Unable to confirm all drafts.",
                    )
                }
            }
        }
    }

    fun discardDraft(draftId: String) {
        if (filterState.value.isProcessingDraftAction) return
        val drafts = uiState.value.draftGarments
        if (drafts.none { it.id == draftId }) return
        val nextFocusId = nextFocusedIdAfterRemoval(drafts, draftId)

        filterState.update { it.copy(isProcessingDraftAction = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.discardDraftGarment(draftId)
                filterState.update { state ->
                    state.copy(
                        isProcessingDraftAction = false,
                        focusedDraftId = nextFocusId,
                        isDraftReviewOpen = state.isDraftReviewOpen && drafts.size > 1,
                        draftEditsById = state.draftEditsById - draftId,
                        statusMessage = "Draft discarded.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isProcessingDraftAction = false,
                        statusMessage = "Unable to discard draft garment.",
                    )
                }
            }
        }
    }

    fun cancelBatchImport() {
        batchGateway?.cancelBatch()
    }

    private inline fun editDraft(
        draftId: String,
        transform: (DraftEditRecord) -> DraftEditRecord,
    ) {
        val base = uiState.value.draftGarments.firstOrNull { it.id == draftId } ?: return
        filterState.update { state ->
            val currentRecord = state.draftEditsById[draftId] ?: DraftEditRecord(
                garment = base,
                hasCustomName = false,
            )
            val updated = transform(currentRecord)
            state.copy(
                focusedDraftId = draftId,
                draftEditsById = state.draftEditsById + (draftId to updated),
            )
        }
    }

    private fun nextFocusedIdAfterRemoval(drafts: List<Garment>, removedId: String): String? {
        val removedIdx = drafts.indexOfFirst { it.id == removedId }
        val remaining = drafts.filterNot { it.id == removedId }
        if (remaining.isEmpty()) return null
        return remaining.getOrElse(removedIdx.coerceAtMost(remaining.lastIndex)) { remaining.first() }.id
    }

    private fun sanitizeConfirmedDraft(draft: Garment): Garment {
        val safeName = sanitizeGarmentNameInput(draft.name)
            .trim()
            .ifBlank { draft.subCategory }
            .take(MAX_GARMENT_NAME_LENGTH)
        return draft.copy(
            name = safeName,
            isDraft = false,
        )
    }

    fun markDidLaundry() {
        if (filterState.value.isUpdatingLaundry) return
        filterState.update { it.copy(isUpdatingLaundry = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.markDidLaundry()
                filterState.update {
                    it.copy(
                        isUpdatingLaundry = false,
                        laundryOnly = false,
                        statusMessage = "All laundry marked clean and back in rotation.",
                    )
                }
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isUpdatingLaundry = false,
                        statusMessage = "Unable to reset laundry status.",
                    )
                }
            }
        }
    }

    fun markCleanNow(garmentId: String) {
        if (filterState.value.isUpdatingLaundry) return
        filterState.update { it.copy(isUpdatingLaundry = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.markCleanNow(garmentId)
                filterState.update {
                    it.copy(
                        isUpdatingLaundry = false,
                        statusMessage = "Marked clean and ready to wear.",
                    )
                }
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isUpdatingLaundry = false,
                        statusMessage = "Unable to update garment laundry status.",
                    )
                }
            }
        }
    }

    fun dismissStatusMessage() {
        filterState.update { it.copy(statusMessage = null) }
    }

    internal companion object {
        private const val DAY_MS = 24L * 60L * 60L * 1000L

        fun computeDaysRemaining(cooldownUntilEpochMs: Long, nowEpochMs: Long): Int {
            if (cooldownUntilEpochMs <= nowEpochMs) return 0
            val diff = cooldownUntilEpochMs - nowEpochMs
            return ((diff + DAY_MS - 1L) / DAY_MS).toInt().coerceAtLeast(1)
        }
    }
}
