package com.fitfolio.feature.wardrobe.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DormantGemChallenge
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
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
import java.util.Calendar
import java.util.Locale
import java.util.UUID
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
    val isSelectionMode: Boolean = false,
    val selectedGarmentIds: Set<String> = emptySet(),
    val tripPacks: List<TripPack> = emptyList(),
    val isBatchActionBusy: Boolean = false,
    val showBatchDeleteConfirm: Boolean = false,
    val showBatchPackPicker: Boolean = false,
    val dormantGemChallenge: DormantGemChallenge? = null,
    val isPlanningChallenge: Boolean = false,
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
    val isSelectionMode: Boolean = false,
    val selectedGarmentIds: Set<String> = emptySet(),
    val isBatchActionBusy: Boolean = false,
    val showBatchDeleteConfirm: Boolean = false,
    val showBatchPackPicker: Boolean = false,
    val isPlanningChallenge: Boolean = false,
)

private data class ClosetScoringInputs(
    val pairEdges: List<PairEdge> = emptyList(),
    val profiles: List<UserColorProfile> = emptyList(),
    val totalLoggedWears: Int = 0,
)

private data class WardrobeCombinedSnapshot(
    val garments: List<Garment>,
    val draftGarments: List<Garment>,
    val batchProgress: BatchIngestionProgress,
    val tripPacks: List<TripPack>,
    val scoringInputs: ClosetScoringInputs,
)

@HiltViewModel
class WardrobeGridViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val clockMs: () -> Long,
    private val batchGateway: BatchIngestionGateway? = null,
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        batchGateway: BatchIngestionGateway,
    ) : this(
        repository = repository,
        clockMs = System::currentTimeMillis,
        batchGateway = batchGateway,
        counterfactualEngine = AtelierCounterfactualEngine.Default,
    )

    internal constructor(
        repository: WardrobeRepository,
        clockMs: () -> Long,
    ) : this(
        repository = repository,
        clockMs = clockMs,
        batchGateway = null,
        counterfactualEngine = AtelierCounterfactualEngine.Default,
    )

    private val filterState = MutableStateFlow(GridFilterState())

    private val batchProgressFlow: Flow<BatchIngestionProgress> =
        batchGateway?.observeBatchProgress() ?: flowOf(BatchIngestionProgress())

    private val closetScoringInputsFlow: Flow<ClosetScoringInputs> = combine(
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeTotalWoreCount(),
    ) { edges, profiles, totalWears ->
        ClosetScoringInputs(
            pairEdges = edges,
            profiles = profiles,
            totalLoggedWears = totalWears,
        )
    }

    private val combinedSnapshotFlow: Flow<WardrobeCombinedSnapshot> = combine(
        repository.observeGarments(),
        repository.observeDraftGarments(),
        batchProgressFlow,
        repository.observeTripPacks(),
        closetScoringInputsFlow,
    ) { garments, rawDrafts, batchProgress, tripPacks, scoringInputs ->
        WardrobeCombinedSnapshot(
            garments = garments,
            draftGarments = rawDrafts,
            batchProgress = batchProgress,
            tripPacks = tripPacks,
            scoringInputs = scoringInputs,
        )
    }

    val uiState: StateFlow<WardrobeGridUiState> = combine(
        combinedSnapshotFlow,
        filterState,
    ) { snapshot, filters ->
        val garments = snapshot.garments
        val rawDrafts = snapshot.draftGarments
        val batchProgress = snapshot.batchProgress
        val tripPacks = snapshot.tripPacks
        val scoringInputs = snapshot.scoringInputs
        val now = clockMs()
        val confirmedGarments = garments.filterNot { it.isDraft }
        val confirmedIds = confirmedGarments.mapTo(HashSet()) { it.id }
        val activeSelectedIds = filters.selectedGarmentIds.filterTo(LinkedHashSet()) { it in confirmedIds }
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
        val challengeContext = ScoringContext.fromProfiles(
            lane = filters.selectedLane ?: OccasionLane.REGULAR,
            weather = WeatherContext(),
            nowEpochMs = now,
            profiles = scoringInputs.profiles,
            pairEdges = scoringInputs.pairEdges,
            totalLoggedWears = scoringInputs.totalLoggedWears,
        )
        val challenge = counterfactualEngine.buildDormantGemChallenge(
            closet = confirmedGarments,
            context = challengeContext,
            startDateIso = formatEpochAsIsoDate(now),
        ).takeIf { it.days.isNotEmpty() }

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
            isSelectionMode = filters.isSelectionMode || activeSelectedIds.isNotEmpty(),
            selectedGarmentIds = activeSelectedIds,
            tripPacks = tripPacks.sortedByDescending { it.createdAtEpochMs },
            isBatchActionBusy = filters.isBatchActionBusy,
            showBatchDeleteConfirm = filters.showBatchDeleteConfirm && activeSelectedIds.isNotEmpty(),
            showBatchPackPicker = filters.showBatchPackPicker && activeSelectedIds.isNotEmpty(),
            dormantGemChallenge = challenge,
            isPlanningChallenge = filters.isPlanningChallenge,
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

    fun enterSelectionMode(initialGarmentId: String? = null) {
        if (uiState.value.allItems.isEmpty()) return
        filterState.update { state ->
            val nextIds = if (initialGarmentId != null &&
                uiState.value.allItems.any { it.garment.id == initialGarmentId }
            ) {
                state.selectedGarmentIds + initialGarmentId
            } else {
                state.selectedGarmentIds
            }
            state.copy(
                isSelectionMode = true,
                selectedGarmentIds = nextIds,
                showBatchDeleteConfirm = false,
                showBatchPackPicker = false,
            )
        }
    }

    fun toggleGarmentSelection(garmentId: String) {
        if (uiState.value.allItems.none { it.garment.id == garmentId }) return
        filterState.update { state ->
            val nextIds = if (garmentId in state.selectedGarmentIds) {
                state.selectedGarmentIds - garmentId
            } else {
                state.selectedGarmentIds + garmentId
            }
            state.copy(
                isSelectionMode = true,
                selectedGarmentIds = nextIds,
            )
        }
    }

    fun selectAllVisible() {
        val visibleIds = uiState.value.filteredItems.map { it.garment.id }
        if (visibleIds.isEmpty()) return
        filterState.update { state ->
            state.copy(
                isSelectionMode = true,
                selectedGarmentIds = state.selectedGarmentIds + visibleIds,
            )
        }
    }

    fun clearSelection() {
        filterState.update {
            it.copy(
                isSelectionMode = false,
                selectedGarmentIds = emptySet(),
                showBatchDeleteConfirm = false,
                showBatchPackPicker = false,
            )
        }
    }

    fun markSelectedClean() = setSelectedCleanState(needsLaundry = false)

    fun markSelectedInLaundry() = setSelectedCleanState(needsLaundry = true)

    private fun resolveSelectedActiveIds(): List<String> {
        val activeIds = uiState.value.allItems.mapTo(HashSet()) { it.garment.id }
        return filterState.value.selectedGarmentIds.filter { it in activeIds }
    }

    fun setSelectedCleanState(needsLaundry: Boolean) {
        if (filterState.value.isBatchActionBusy) return
        val targetIds = resolveSelectedActiveIds()
        if (targetIds.isEmpty()) return
        val itemsById = uiState.value.allItems.associateBy { it.garment.id }

        filterState.update { it.copy(isBatchActionBusy = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                if (needsLaundry) {
                    val now = clockMs()
                    val cooldownUntil = now + FIVE_DAYS_MS
                    for (id in targetIds) {
                        val current = itemsById[id]?.garment ?: repository.getGarmentById(id, now)
                        if (current != null && !current.isDraft) {
                            repository.upsertGarment(
                                garment = current.copy(
                                    inLaundry = true,
                                    cooldownUntilEpochMs = maxOf(current.cooldownUntilEpochMs, cooldownUntil),
                                ),
                                embeddingFp16 = null,
                            )
                        }
                    }
                } else {
                    for (id in targetIds) {
                        repository.markCleanNow(id)
                    }
                }
                val count = targetIds.size
                val msg = if (needsLaundry) {
                    "Moved $count item${if (count == 1) "" else "s"} to laundry."
                } else {
                    "Marked $count item${if (count == 1) "" else "s"} clean."
                }
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        isSelectionMode = false,
                        selectedGarmentIds = emptySet(),
                        showBatchDeleteConfirm = false,
                        showBatchPackPicker = false,
                        statusMessage = msg,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        statusMessage = if (needsLaundry) {
                            "Unable to move selected items to laundry."
                        } else {
                            "Unable to mark selected items clean."
                        },
                    )
                }
            }
        }
    }

    fun requestBatchPack() {
        if (filterState.value.isBatchActionBusy) return
        if (resolveSelectedActiveIds().isEmpty()) return
        val packs = uiState.value.tripPacks
        if (packs.size <= 1) {
            packSelectedIntoTrip(packs.firstOrNull()?.id)
        } else {
            filterState.update { it.copy(showBatchPackPicker = true) }
        }
    }

    fun dismissBatchPackPicker() {
        filterState.update { it.copy(showBatchPackPicker = false) }
    }

    fun packSelectedIntoTrip(tripPackId: String?) {
        if (filterState.value.isBatchActionBusy) return
        val targetIds = resolveSelectedActiveIds()
        if (targetIds.isEmpty()) return
        val packsById = uiState.value.tripPacks.associateBy { it.id }

        filterState.update {
            it.copy(
                isBatchActionBusy = true,
                showBatchPackPicker = false,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val existing = if (tripPackId != null) {
                    repository.getTripPack(tripPackId) ?: packsById[tripPackId]
                } else {
                    null
                }
                val targetPack = if (existing != null) {
                    existing.copy(garmentIds = (existing.garmentIds + targetIds).distinct())
                } else {
                    TripPack(
                        id = UUID.randomUUID().toString(),
                        title = "Closet Trip Pack",
                        days = 3,
                        targetTempC = 21.0,
                        garmentIds = targetIds.distinct(),
                        createdAtEpochMs = clockMs(),
                    )
                }
                repository.saveTripPack(targetPack)
                val count = targetIds.size
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        isSelectionMode = false,
                        selectedGarmentIds = emptySet(),
                        showBatchPackPicker = false,
                        statusMessage = "Added $count item${if (count == 1) "" else "s"} to \"${targetPack.title}\".",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        statusMessage = "Unable to pack selected items.",
                    )
                }
            }
        }
    }

    fun requestBatchDelete() {
        if (filterState.value.isBatchActionBusy) return
        if (resolveSelectedActiveIds().isEmpty()) return
        filterState.update { it.copy(showBatchDeleteConfirm = true) }
    }

    fun dismissBatchDelete() {
        filterState.update { it.copy(showBatchDeleteConfirm = false) }
    }

    fun confirmBatchDelete() {
        if (filterState.value.isBatchActionBusy) return
        val targetIds = resolveSelectedActiveIds()
        if (targetIds.isEmpty()) return

        filterState.update {
            it.copy(
                isBatchActionBusy = true,
                showBatchDeleteConfirm = false,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                for (id in targetIds) {
                    repository.deleteGarment(id)
                }
                val count = targetIds.size
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        isSelectionMode = false,
                        selectedGarmentIds = emptySet(),
                        showBatchDeleteConfirm = false,
                        statusMessage = "Deleted $count item${if (count == 1) "" else "s"} from Closet.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isBatchActionBusy = false,
                        statusMessage = "Unable to delete selected items.",
                    )
                }
            }
        }
    }

    fun planDormantGemChallenge() {
        if (filterState.value.isPlanningChallenge) return
        val existingChallenge = uiState.value.dormantGemChallenge
        filterState.update { it.copy(isPlanningChallenge = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                val now = clockMs()
                val challenge = existingChallenge ?: run {
                    val garments = repository.getAllGarments(now).filterNot { it.isDraft }
                    val ctx = ScoringContext.fromProfiles(
                        lane = filterState.value.selectedLane ?: OccasionLane.REGULAR,
                        weather = repository.getWeather() ?: WeatherContext(),
                        nowEpochMs = now,
                        profiles = repository.getColorProfiles(),
                        pairEdges = repository.getAllPairEdges(),
                        totalLoggedWears = repository.getTotalWoreCount(),
                    )
                    counterfactualEngine.buildDormantGemChallenge(
                        closet = garments,
                        context = ctx,
                        startDateIso = formatEpochAsIsoDate(now),
                    )
                }
                val plannedDays = challenge.days.mapNotNull { it.plannedOutfit }
                if (plannedDays.isEmpty()) {
                    filterState.update {
                        it.copy(
                            isPlanningChallenge = false,
                            statusMessage = "No 0-wear pieces available to schedule.",
                        )
                    }
                    return@launch
                }
                for (planned in plannedDays) {
                    repository.upsertPlannedOutfit(planned)
                }
                filterState.update {
                    it.copy(
                        isPlanningChallenge = false,
                        statusMessage = "Planned ${plannedDays.size}-day challenge for dormant pieces.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                filterState.update {
                    it.copy(
                        isPlanningChallenge = false,
                        statusMessage = "Could not plan dormant piece rotation.",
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
        internal const val FIVE_DAYS_MS = 5L * DAY_MS

        fun formatEpochAsIsoDate(epochMs: Long): String {
            val cal = Calendar.getInstance()
            cal.timeInMillis = epochMs.coerceAtLeast(0L)
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        }

        fun computeDaysRemaining(cooldownUntilEpochMs: Long, nowEpochMs: Long): Int {
            if (cooldownUntilEpochMs <= nowEpochMs) return 0
            val diff = cooldownUntilEpochMs - nowEpochMs
            return ((diff + DAY_MS - 1L) / DAY_MS).toInt().coerceAtLeast(1)
        }
    }
}
