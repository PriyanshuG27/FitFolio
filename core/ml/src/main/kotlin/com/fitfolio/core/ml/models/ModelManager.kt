package com.fitfolio.core.ml.models

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.fitfolio.core.database.storage.StoragePaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class ModelDownloadState {
    NOT_DOWNLOADED,
    QUEUED_WIFI,
    DOWNLOADING,
    READY,
    FAILED,
}

data class MlModelsStatus(
    val activeVisionKind: ModelKind = ModelKind.FASHION_SIGLIP_Q4F16,
    val visionReady: Boolean = false,
    val outfitSplitterReady: Boolean = false,
    val downloadState: ModelDownloadState = ModelDownloadState.NOT_DOWNLOADED,
    val progressFraction: Float = 0f,
    val statusMessage: String? = null,
    val lumenCutoutReady: Boolean = false,
    val lumenCutoutEnabled: Boolean = false,
    val faceLandmarkerReady: Boolean = false,
    val edgeAiEnabled: Boolean = true,
) {
    val allRequiredReady: Boolean
        get() = visionReady && outfitSplitterReady
}

interface ModelManager {
    val status: StateFlow<MlModelsStatus>
    fun refreshStatus()
    fun getActiveVisionModelKind(): ModelKind
    fun setActiveVisionModelKind(kind: ModelKind)
    fun isLumenCutoutEnabled(): Boolean = false
    fun setLumenCutoutEnabled(enabled: Boolean) {}
    fun isEdgeAiEnabled(): Boolean = true
    fun setEdgeAiEnabled(enabled: Boolean) {}
    fun isModelPresentOnDisk(kind: ModelKind): Boolean
    fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean = true): File?
    fun enqueueWifiModelDownload(
        includeOutfitSplitter: Boolean = true,
        visionKind: ModelKind = getActiveVisionModelKind(),
    ): UUID
    fun enqueueOptionalModelDownload(kinds: Set<ModelKind>): UUID =
        throw UnsupportedOperationException("Optional model download not supported")
    fun enqueueLumenCutoutDownload(): UUID = enqueueOptionalModelDownload(setOf(ModelKind.LUMEN_CUTOUT))
    fun enqueueFaceLandmarkerDownload(): UUID = enqueueOptionalModelDownload(setOf(ModelKind.FACE_LANDMARKER))
    fun cancelDownloads()
    fun deleteDownloadedModels()
}

@Singleton
class DefaultModelManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val storagePaths: StoragePaths,
    private val downloader: ModelFileDownloader,
) : ModelManager {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(computeFastDiskStatus())
    override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

    override fun refreshStatus() {
        val fast = computeFastDiskStatus()
        _status.update { current ->
            val preservedState = when {
                fast.allRequiredReady -> ModelDownloadState.READY
                current.downloadState == ModelDownloadState.QUEUED_WIFI ||
                    current.downloadState == ModelDownloadState.DOWNLOADING -> current.downloadState
                fast.visionReady -> ModelDownloadState.READY
                else -> ModelDownloadState.NOT_DOWNLOADED
            }
            fast.copy(
                downloadState = preservedState,
                progressFraction = if (preservedState == ModelDownloadState.READY) 1f else current.progressFraction,
            )
        }
    }

    override fun getActiveVisionModelKind(): ModelKind {
        val raw = prefs.getString(KEY_ACTIVE_VISION_KIND, null)
        return when (raw) {
            ModelKind.FASHION_SIGLIP_INT8.name -> ModelKind.FASHION_SIGLIP_INT8
            else -> ModelKind.FASHION_SIGLIP_Q4F16
        }
    }

    override fun setActiveVisionModelKind(kind: ModelKind) {
        require(kind == ModelKind.FASHION_SIGLIP_Q4F16 || kind == ModelKind.FASHION_SIGLIP_INT8) {
            "Active vision model must be FASHION_SIGLIP_Q4F16 or FASHION_SIGLIP_INT8, got $kind"
        }
        prefs.edit().putString(KEY_ACTIVE_VISION_KIND, kind.name).apply()
        refreshStatus()
    }

    override fun isLumenCutoutEnabled(): Boolean =
        prefs.getBoolean(KEY_LUMEN_CUTOUT_ENABLED, false)

    override fun setLumenCutoutEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LUMEN_CUTOUT_ENABLED, enabled).apply()
        refreshStatus()
    }

    override fun isEdgeAiEnabled(): Boolean =
        prefs.getBoolean(KEY_EDGE_AI_ENABLED, true)

    override fun setEdgeAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EDGE_AI_ENABLED, enabled).apply()
        refreshStatus()
    }

    override fun isModelPresentOnDisk(kind: ModelKind): Boolean {
        val spec = ModelCatalog.specFor(kind)
        val file = runCatching { downloader.resolveModelFile(spec.fileName) }.getOrNull() ?: return false
        if (!file.isFile) return false
        val len = file.length()
        return spec.allAcceptedChecksums.any { it.expectedSizeBytes == len }
    }

    override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? {
        val spec = ModelCatalog.specFor(kind)
        return if (verifyChecksum) {
            downloader.verifyExistingFile(spec)
        } else {
            if (isModelPresentOnDisk(kind)) downloader.resolveModelFile(spec.fileName) else null
        }
    }

    override fun enqueueWifiModelDownload(
        includeOutfitSplitter: Boolean,
        visionKind: ModelKind,
    ): UUID {
        require(visionKind == ModelKind.FASHION_SIGLIP_Q4F16 || visionKind == ModelKind.FASHION_SIGLIP_INT8) {
            "Vision download kind must be a FashionSigLIP variant, got $visionKind"
        }
        val kinds: Array<String?> = buildList<String?> {
            add(visionKind.name)
            if (includeOutfitSplitter) {
                add(ModelKind.SEGFORMER_B0_CLOTHES.name)
            }
        }.toTypedArray()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()

        val inputData = Data.Builder()
            .putStringArray(ModelDownloadWorker.KEY_MODEL_KINDS, kinds)
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
            .addTag(WORK_TAG)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)

        _status.update {
            it.copy(
                activeVisionKind = visionKind,
                downloadState = ModelDownloadState.QUEUED_WIFI,
                statusMessage = "Queued verified models for download (Wi-Fi or mobile data).",
            )
        }
        return request.id
    }

    override fun enqueueOptionalModelDownload(kinds: Set<ModelKind>): UUID {
        require(kinds.isNotEmpty()) { "At least one optional ModelKind must be requested" }
        val verifiedKinds = kinds.filter { kind ->
            val spec = ModelCatalog.specFor(kind)
            spec.isChecksumVerified
        }
        require(verifiedKinds.isNotEmpty()) {
            "Requested optional models lack verified upstream SHA-256 checksums"
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()

        val inputData = Data.Builder()
            .putStringArray(
                ModelDownloadWorker.KEY_MODEL_KINDS,
                verifiedKinds.map { it.name }.toTypedArray(),
            )
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
            .addTag(WORK_TAG)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(OPTIONAL_UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)

        _status.update {
            it.copy(
                downloadState = ModelDownloadState.QUEUED_WIFI,
                statusMessage = "Queued optional ML model for download (Wi-Fi or mobile data).",
            )
        }
        return request.id
    }

    override fun cancelDownloads() {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(UNIQUE_WORK_NAME)
        wm.cancelUniqueWork(OPTIONAL_UNIQUE_WORK_NAME)
        refreshStatus()
    }

    override fun deleteDownloadedModels() {
        storagePaths.modelsDir.listFiles().orEmpty().forEach { file ->
            if (file.isFile && (
                    file.name.endsWith(".onnx") ||
                        file.name.endsWith(".tflite") ||
                        file.name.endsWith(".task") ||
                        file.name.endsWith(".part")
                    )
            ) {
                file.delete()
            }
        }
        _status.value = computeFastDiskStatus().copy(
            downloadState = ModelDownloadState.NOT_DOWNLOADED,
            progressFraction = 0f,
            statusMessage = null,
        )
    }

    internal fun onWorkerProgress(
        state: ModelDownloadState,
        progressFraction: Float,
        message: String? = null,
    ) {
        val fast = computeFastDiskStatus()
        _status.value = fast.copy(
            downloadState = state,
            progressFraction = progressFraction.coerceIn(0f, 1f),
            statusMessage = message,
        )
    }

    internal fun mapWorkInfoState(info: WorkInfo): ModelDownloadState = when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> ModelDownloadState.QUEUED_WIFI
        WorkInfo.State.RUNNING -> ModelDownloadState.DOWNLOADING
        WorkInfo.State.SUCCEEDED -> ModelDownloadState.READY
        WorkInfo.State.FAILED -> ModelDownloadState.FAILED
        WorkInfo.State.CANCELLED -> {
            if (isModelPresentOnDisk(getActiveVisionModelKind())) {
                ModelDownloadState.READY
            } else {
                ModelDownloadState.NOT_DOWNLOADED
            }
        }
    }

    private fun computeFastDiskStatus(): MlModelsStatus {
        val activeKind = getActiveVisionModelKind()
        val visionReady = isModelPresentOnDisk(activeKind)
        val splitterReady = isModelPresentOnDisk(ModelKind.SEGFORMER_B0_CLOTHES)
        val lumenReady = isModelPresentOnDisk(ModelKind.LUMEN_CUTOUT)
        val faceReady = isModelPresentOnDisk(ModelKind.FACE_LANDMARKER)
        val downloadState = if (visionReady && splitterReady) {
            ModelDownloadState.READY
        } else {
            ModelDownloadState.NOT_DOWNLOADED
        }
        return MlModelsStatus(
            activeVisionKind = activeKind,
            visionReady = visionReady,
            outfitSplitterReady = splitterReady,
            downloadState = downloadState,
            progressFraction = if (downloadState == ModelDownloadState.READY) 1f else 0f,
            lumenCutoutReady = lumenReady,
            lumenCutoutEnabled = isLumenCutoutEnabled(),
            faceLandmarkerReady = faceReady,
            edgeAiEnabled = isEdgeAiEnabled(),
        )
    }

    companion object {
        const val PREFS_NAME = "fitfolio_ml_model_prefs"
        const val UNIQUE_WORK_NAME = "fitfolio_wifi_model_download"
        const val OPTIONAL_UNIQUE_WORK_NAME = "fitfolio_optional_wifi_model_download"
        const val WORK_TAG = "fitfolio_model_download"
        private const val KEY_ACTIVE_VISION_KIND = "active_vision_kind"
        private const val KEY_LUMEN_CUTOUT_ENABLED = "lumen_cutout_enabled"
        private const val KEY_EDGE_AI_ENABLED = "edge_ai_enabled"
    }
}
