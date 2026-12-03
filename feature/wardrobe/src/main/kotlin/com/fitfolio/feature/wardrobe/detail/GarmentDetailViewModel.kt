package com.fitfolio.feature.wardrobe.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.feature.wardrobe.add.MAX_GARMENT_NAME_LENGTH
import com.fitfolio.feature.wardrobe.add.sanitizeGarmentNameInput
import com.fitfolio.feature.wardrobe.grid.WardrobeGridViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GarmentDetailUiState(
    val garment: Garment? = null,
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val isInLaundry: Boolean = false,
    val daysRemainingInLaundry: Int = 0,
    val isSaving: Boolean = false,
    val showDeleteConfirmation: Boolean = false,
    val showMannequinFitModal: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class GarmentDetailViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val clockMs: () -> Long,
) : ViewModel() {

    @Inject
    constructor(repository: WardrobeRepository) : this(
        repository = repository,
        clockMs = System::currentTimeMillis,
    )

    private val _uiState = MutableStateFlow(GarmentDetailUiState())
    val uiState: StateFlow<GarmentDetailUiState> = _uiState.asStateFlow()

    private var activeGarmentId: String? = null

    fun loadGarment(garmentId: String) {
        if (activeGarmentId == garmentId && _uiState.value.garment != null) return
        activeGarmentId = garmentId
        _uiState.update {
            it.copy(
                isLoading = true,
                notFound = false,
                showMannequinFitModal = false,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            refreshLoadedGarment(garmentId)
        }
    }

    fun updateName(name: String) {
        val sanitized = sanitizeGarmentNameInput(name)
        updateGarment { it.copy(name = sanitized) }
    }

    fun updateStockCount(stockCount: Int) {
        updateGarment {
            it.copy(stockCount = stockCount.coerceIn(1, IngestionResult.MAX_STOCK_COUNT))
        }
    }

    fun updatePrimaryColor(color: ColorBucket) {
        updateGarment { garment ->
            val nextSecondary = if (garment.secondaryColor == color) null else garment.secondaryColor
            garment.copy(
                primaryColor = color,
                secondaryColor = nextSecondary,
                lightnessTier = color.defaultLightness,
            )
        }
    }

    fun updateSecondaryColor(color: ColorBucket?) {
        updateGarment { garment ->
            val sanitized = if (color == garment.primaryColor) null else color
            garment.copy(secondaryColor = sanitized)
        }
    }

    fun updateFit(fit: GarmentFit) {
        updateGarment { it.copy(fit = fit) }
    }

    fun updateFabric(fabric: FabricClass) {
        updateGarment { it.copy(fabric = fabric) }
    }

    fun updateSlot(slot: GarmentSlot) {
        updateGarment { garment ->
            if (garment.slot == slot) {
                garment
            } else {
                val preset = CategoryDefaults.forSlot(slot).firstOrNull()
                if (preset != null) {
                    garment.copy(
                        slot = slot,
                        subCategory = preset.subCategory,
                        fit = preset.fit,
                        fabric = preset.fabric,
                        warmth = preset.warmth,
                        formality = preset.formality,
                        occasions = preset.occasions,
                        wearLimit = preset.wearLimit,
                        isVersatileBridge = preset.isVersatileBridge,
                        rainSensitive = preset.rainSensitive,
                    )
                } else {
                    garment.copy(slot = slot)
                }
            }
        }
    }

    fun selectCategoryPreset(preset: CategoryDefault) {
        updateGarment { garment ->
            garment.copy(
                slot = preset.slot,
                subCategory = preset.subCategory,
                fit = preset.fit,
                fabric = preset.fabric,
                warmth = preset.warmth,
                formality = preset.formality,
                occasions = preset.occasions,
                wearLimit = preset.wearLimit,
                isVersatileBridge = preset.isVersatileBridge,
                rainSensitive = preset.rainSensitive,
            )
        }
    }

    fun updatePattern(pattern: GarmentPattern) {
        updateGarment { it.copy(pattern = pattern) }
    }

    fun updateWarmth(warmth: WarmthTier) {
        updateGarment { it.copy(warmth = warmth) }
    }

    fun updateFormality(formality: Int) {
        updateGarment { it.copy(formality = formality.coerceIn(1, 5)) }
    }

    fun toggleOccasion(lane: OccasionLane) {
        updateGarment { garment ->
            val updated = garment.occasions.toMutableSet()
            if (lane in updated) {
                if (updated.size > 1) updated.remove(lane)
            } else {
                updated.add(lane)
            }
            garment.copy(occasions = updated)
        }
    }

    fun toggleVersatileBridge() {
        updateGarment { it.copy(isVersatileBridge = !it.isVersatileBridge) }
    }

    fun toggleRainSensitive() {
        updateGarment { it.copy(rainSensitive = !it.rainSensitive) }
    }

    fun markCleanNow() {
        val garment = _uiState.value.garment ?: return
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.markCleanNow(garment.id)
                refreshLoadedGarment(garment.id, message = "Marked clean and ready to wear.")
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isSaving = false, statusMessage = "Failed to update laundry status.")
                }
            }
        }
    }

    fun openMannequinFitModal() {
        _uiState.update { it.copy(showMannequinFitModal = true) }
    }

    fun dismissMannequinFitModal() {
        _uiState.update { it.copy(showMannequinFitModal = false) }
    }

    fun updateMannequinOffset(
        offsetX: Float,
        offsetY: Float,
        scale: Float,
        rotationDegrees: Float = 0f,
    ) {
        val coerced = MannequinAnchorOffset.coerce(
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            rotationDegrees = rotationDegrees,
        )
        updateGarment { it.copy(mannequinOffset = coerced) }
    }

    fun resetMannequinOffset() {
        updateGarment { it.copy(mannequinOffset = MannequinAnchorOffset.IDENTITY) }
    }

    fun saveMannequinFit(
        offsetX: Float,
        offsetY: Float,
        scale: Float,
        rotationDegrees: Float = 0f,
    ) {
        val garment = _uiState.value.garment ?: return
        if (_uiState.value.isSaving) return
        val coerced = MannequinAnchorOffset.coerce(
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            rotationDegrees = rotationDegrees,
        )
        val sanitized = sanitizeForPersistence(garment.copy(mannequinOffset = coerced))
        _uiState.update {
            it.copy(
                garment = sanitized,
                isSaving = true,
                showMannequinFitModal = false,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                repository.upsertGarment(sanitized)
                refreshLoadedGarment(sanitized.id, message = "Mannequin fit saved.")
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isSaving = false, statusMessage = "Unable to save mannequin fit.")
                }
            }
        }
    }

    fun saveChanges() {
        val garment = _uiState.value.garment ?: return
        if (_uiState.value.isSaving) return
        val sanitized = sanitizeForPersistence(garment)
        _uiState.update { it.copy(isSaving = true, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.upsertGarment(sanitized)
                refreshLoadedGarment(sanitized.id, message = "Changes saved.")
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isSaving = false, statusMessage = "Unable to save garment changes.")
                }
            }
        }
    }

    private fun sanitizeForPersistence(garment: Garment): Garment {
        val safeName = sanitizeGarmentNameInput(garment.name)
            .trim()
            .ifBlank { garment.subCategory }
            .take(MAX_GARMENT_NAME_LENGTH)
        return garment.copy(
            name = safeName,
            stockCount = garment.stockCount.coerceIn(1, IngestionResult.MAX_STOCK_COUNT),
            formality = garment.formality.coerceIn(1, 5),
        )
    }

    fun requestDeleteConfirmation() {
        _uiState.update { it.copy(showDeleteConfirmation = true) }
    }

    fun dismissDeleteConfirmation() {
        _uiState.update { it.copy(showDeleteConfirmation = false) }
    }

    fun confirmDelete(onDeleted: () -> Unit) {
        val garment = _uiState.value.garment ?: return
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, showDeleteConfirmation = false, statusMessage = null) }
        viewModelScope.launch {
            try {
                repository.deleteGarment(garment.id)
                onDeleted()
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isSaving = false, statusMessage = "Unable to delete garment.")
                }
            }
        }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private suspend fun refreshLoadedGarment(garmentId: String, message: String? = null) {
        val now = clockMs()
        val fetched = repository.getGarmentById(garmentId, nowEpochMs = now)
        if (fetched == null) {
            _uiState.update {
                it.copy(
                    garment = null,
                    isLoading = false,
                    notFound = true,
                    isSaving = false,
                    statusMessage = message,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    garment = fetched,
                    isLoading = false,
                    notFound = false,
                    isInLaundry = fetched.isOnCooldown(now),
                    daysRemainingInLaundry = WardrobeGridViewModel.computeDaysRemaining(
                        fetched.cooldownUntilEpochMs,
                        now,
                    ),
                    isSaving = false,
                    statusMessage = message,
                )
            }
        }
    }

    private inline fun updateGarment(transform: (Garment) -> Garment) {
        _uiState.update { state ->
            val current = state.garment ?: return@update state
            state.copy(garment = transform(current))
        }
    }
}
