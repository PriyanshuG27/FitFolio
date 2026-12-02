package com.fitfolio.feature.wardrobe.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val modelsStatus: MlModelsStatus = MlModelsStatus(),
    val edgeAiCapability: EdgeAiCapability = EdgeAiCapability.UNAVAILABLE,
    val isPreparingEdgeAi: Boolean = false,
    val autoScanColorCount: Int = 0,
    val manualOverrideColorCount: Int = 0,
    val savedTripPackCount: Int = 0,
    val statusMessage: String? = null,
)

private data class SettingsControlsState(
    val edgeAiCapability: EdgeAiCapability = EdgeAiCapability.UNAVAILABLE,
    val isPreparingEdgeAi: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: WardrobeRepository,
    private val modelManager: ModelManager,
    private val edgeAiAdvisor: EdgeAiAdvisor,
) : ViewModel() {

    private val controls = MutableStateFlow(SettingsControlsState())

    init {
        modelManager.refreshStatus()
        refreshEdgeAiStatus()
        viewModelScope.launch {
            var lastVlmReady = modelManager.status.value.smolVlmReady
            var lastEdgeEnabled = modelManager.status.value.edgeAiEnabled
            modelManager.status.collect { latest ->
                if (latest.smolVlmReady != lastVlmReady || latest.edgeAiEnabled != lastEdgeEnabled) {
                    lastVlmReady = latest.smolVlmReady
                    lastEdgeEnabled = latest.edgeAiEnabled
                    refreshEdgeAiStatus()
                }
            }
        }
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        modelManager.status,
        repository.observeColorProfiles(),
        repository.observeTripPacks(),
        controls,
    ) { modelsStatus, profiles, tripPacks, ctrl ->
        SettingsUiState(
            modelsStatus = modelsStatus,
            edgeAiCapability = ctrl.edgeAiCapability,
            isPreparingEdgeAi = ctrl.isPreparingEdgeAi,
            autoScanColorCount = profiles.count { it.source == ColorProfileSource.AUTO_SCAN },
            manualOverrideColorCount = profiles.count { it.source == ColorProfileSource.USER_OVERRIDE },
            savedTripPackCount = tripPacks.size,
            statusMessage = ctrl.statusMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(modelsStatus = modelManager.status.value),
    )

    fun refreshEdgeAiStatus() {
        viewModelScope.launch {
            val cap = runCatching { edgeAiAdvisor.checkCapability() }
                .getOrDefault(EdgeAiCapability.UNAVAILABLE)
            controls.update { it.copy(edgeAiCapability = cap) }
        }
    }

    fun toggleLumenCutout(enabled: Boolean) {
        modelManager.setLumenCutoutEnabled(enabled)
        var queuedAutoDownload = false
        if (enabled && !modelManager.status.value.lumenCutoutReady) {
            queuedAutoDownload = runCatching { modelManager.enqueueLumenCutoutDownload() }.isSuccess
        }
        controls.update {
            it.copy(
                statusMessage = when {
                    enabled && modelManager.status.value.lumenCutoutReady ->
                        "Lumen Cutout High-Res enabled."
                    enabled && queuedAutoDownload ->
                        "Lumen Cutout enabled — queued (~63.6 MB) download (using ML Kit fallback until ready)."
                    enabled ->
                        "Lumen Cutout enabled (using ML Kit fallback until downloaded)."
                    else ->
                        "Using ML Kit Subject Segmentation for garment cutouts."
                },
            )
        }
    }

    fun toggleEdgeAi(enabled: Boolean) {
        modelManager.setEdgeAiEnabled(enabled)
        viewModelScope.launch {
            val cap = runCatching { edgeAiAdvisor.checkCapability() }
                .getOrDefault(EdgeAiCapability.UNAVAILABLE)
            controls.update {
                it.copy(
                    edgeAiCapability = cap,
                    statusMessage = when {
                        !enabled -> "Edge-AI hooks disabled."
                        cap == EdgeAiCapability.AVAILABLE -> "Edge-AI (AICore / SmolVLM2) is active on this device."
                        cap == EdgeAiCapability.DOWNLOADABLE -> "Offline Edge-VLM (SmolVLM2 ~346 MB) is downloadable — tap Download to prepare."
                        else -> "Edge-AI is unavailable on this device."
                    },
                )
            }
        }
    }

    fun prepareEdgeAiModel() {
        if (controls.value.isPreparingEdgeAi) return
        controls.update {
            it.copy(
                isPreparingEdgeAi = true,
                statusMessage = "Downloading / preparing offline Edge-AI model...",
            )
        }
        viewModelScope.launch {
            val cap = runCatching { edgeAiAdvisor.prepareModel() }
                .getOrDefault(EdgeAiCapability.UNAVAILABLE)
            controls.update {
                it.copy(
                    edgeAiCapability = cap,
                    isPreparingEdgeAi = false,
                    statusMessage = when (cap) {
                        EdgeAiCapability.AVAILABLE -> "Edge-AI (AICore / SmolVLM2) ready on device."
                        EdgeAiCapability.DOWNLOADABLE -> "Queued SmolVLM2 (~346 MB) Edge-VLM download on Wi-Fi / data."
                        EdgeAiCapability.DISABLED_BY_USER -> "Enable Edge-AI toggle first."
                        EdgeAiCapability.UNAVAILABLE -> "Edge-AI is unavailable on this device."
                    },
                )
            }
        }
    }

    fun downloadLumenCutoutOnWifi() {
        runCatching { modelManager.enqueueLumenCutoutDownload() }
            .onSuccess {
                controls.update { it.copy(statusMessage = "Queued Lumen Cutout (~63.6 MB) download.") }
            }
            .onFailure {
                controls.update { it.copy(statusMessage = "Could not queue Lumen Cutout download.") }
            }
    }

    fun downloadCoreVisionOnWifi() {
        runCatching { modelManager.enqueueWifiModelDownload(includeOutfitSplitter = true) }
            .onSuccess {
                controls.update { it.copy(statusMessage = "Queued core FashionSigLIP + Splitter download.") }
            }
    }

    fun downloadFaceLandmarkerOnWifi() {
        runCatching { modelManager.enqueueFaceLandmarkerDownload() }
            .onSuccess {
                controls.update { it.copy(statusMessage = "Queued MediaPipe Face Landmarker download.") }
            }
    }

    fun downloadAllModelsOnWifi() {
        runCatching { modelManager.enqueueAllRecommendedDownloads() }
            .onSuccess {
                controls.update {
                    it.copy(statusMessage = "Queued full AI suite (Vision INT8, Lumen Cutout, Face, SmolVLM2).")
                }
            }
            .onFailure {
                controls.update { it.copy(statusMessage = "Could not queue full AI suite download.") }
            }
    }

    fun cancelModelDownloads() {
        modelManager.cancelDownloads()
        controls.update { it.copy(statusMessage = "Cancelled pending model downloads.") }
    }

    fun deleteDownloadedModels() {
        modelManager.deleteDownloadedModels()
        controls.update { it.copy(statusMessage = "Deleted optional downloaded model files.") }
    }

    fun dismissStatus() {
        controls.update { it.copy(statusMessage = null) }
    }
}
