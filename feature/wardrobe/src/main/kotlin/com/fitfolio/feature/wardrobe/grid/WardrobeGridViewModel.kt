package com.fitfolio.feature.wardrobe.grid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val selectedSlot: GarmentSlot? = null,
    val selectedLane: OccasionLane? = null,
    val laundryOnly: Boolean = false,
    val inLaundryCount: Int = 0,
    val totalStockUnits: Int = 0,
    val isUpdatingLaundry: Boolean = false,
    val isLoading: Boolean = true,
    val statusMessage: String? = null,
)

private data class GridFilterState(
    val selectedSlot: GarmentSlot? = null,
    val selectedLane: OccasionLane? = null,
    val laundryOnly: Boolean = false,
    val isUpdatingLaundry: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class WardrobeGridViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val clockMs: () -> Long,
) : ViewModel() {

    @Inject
    constructor(repository: WardrobeRepository) : this(
        repository = repository,
        clockMs = System::currentTimeMillis,
    )

    private val filterState = MutableStateFlow(GridFilterState())

    val uiState: StateFlow<WardrobeGridUiState> = combine(
        repository.observeGarments(),
        filterState,
    ) { garments, filters ->
        val now = clockMs()
        val items = garments.map { garment ->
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
        WardrobeGridUiState(
            allItems = items,
            filteredItems = filtered,
            selectedSlot = filters.selectedSlot,
            selectedLane = filters.selectedLane,
            laundryOnly = filters.laundryOnly,
            inLaundryCount = items.count { it.isInLaundry },
            totalStockUnits = garments.sumOf { it.stockCount },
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
