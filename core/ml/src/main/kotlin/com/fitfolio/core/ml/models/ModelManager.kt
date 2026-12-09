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
    val smolVlmReady: Boolean = false,
    val yoloSplitterReady: Boolean = false,
    val segformerB3Ready: Boolean = false,
) {
    val allRequiredReady: Boolean
        get() = visionReady && outfitSplitterReady

    val allFullStackReady: Boolean
        get() = visionReady && outfitSplitterReady && lumenCutoutReady && faceLandmarkerReady && smolVlmReady
}

interface ModelManager {
    val status: StateFlow<MlModelsStatus>
    fun refreshStatus()
    fun getActiveVisionModelKind(): ModelKind
    fun setActiveVisionModelKind(kind: ModelKind)
    fun isLumenCutoutEnabled(): Boolean = false
    fun isLumenCutoutDisabledByUser(): Boolean = false
    fun setLumenCutoutEnabled(enabled: Boolean) {}
    fun isEdgeAiEnabled(): Boolean = true
    fun setEdgeAiEnabled(enabled: Boolean) {}
    fun hasCompletedModelOnboarding(): Boolean = false
    fun setModelOnboardingCompleted(completed: Boolean) {}
    fun isModelPresentOnDisk(kind: ModelKind): Boolean
    fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean = true): File?
    fun enqueueWifiModelDownload(
        includeOutfitSplitter: Boolean = true,
        visionKind: ModelKind = getActiveVisionModelKind(),
    ): UUID
    fun enqueueOptionalModelDownload(kinds: Set<ModelKind>): UUID =
        throw UnsupportedOperationException("Optional model download not supported")
    fun enqueueAllRecommendedDownloads(): UUID =
        enqueueWifiModelDownload(includeOutfitSplitter = true, visionKind = ModelKind.FASHION_SIGLIP_INT8)
    fun enqueueLumenCutoutDownload(): UUID = enqueueOptionalModelDownload(setOf(ModelKind.LUMEN_CUTOUT))
    fun enqueueFaceLandmarkerDownload(): UUID = enqueueOptionalModelDownload(setOf(ModelKind.FACE_LANDMARKER))
    fun enqueueSmolVlmDownload(): UUID = enqueueOptionalModelDownload(setOf(ModelKind.SMOLVLM2_500M))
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

    private val assetUnpackLock = Any()

    private val _status = MutableStateFlow(computeFastDiskStatus())
    override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

    override fun refreshStatus() {
        refreshStatusInternal(preserveActiveTransfer = true)
    }

    private fun refreshStatusInternal(preserveActiveTransfer: Boolean) {
        val fast = computeFastDiskStatus()
        _status.update { current ->
            val isTransferActive = current.downloadState == ModelDownloadState.QUEUED_WIFI ||
                current.downloadState == ModelDownloadState.DOWNLOADING
            val keepTransferState = preserveActiveTransfer && isTransferActive
            val preservedState = when {
                keepTransferState -> current.downloadState
                fast.allRequiredReady -> ModelDownloadState.READY
                fast.visionReady -> ModelDownloadState.READY
                else -> ModelDownloadState.NOT_DOWNLOADED
            }
            fast.copy(
                downloadState = preservedState,
                progressFraction = when {
                    keepTransferState -> current.progressFraction
                    preservedState == ModelDownloadState.READY -> 1f
                    else -> 0f
                },
                statusMessage = if (keepTransferState) current.statusMessage else null,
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

    override fun isLumenCutoutDisabledByUser(): Boolean =
        prefs.contains(KEY_LUMEN_CUTOUT_ENABLED) &&
            !prefs.getBoolean(KEY_LUMEN_CUTOUT_ENABLED, true)

    override fun isLumenCutoutEnabled(): Boolean {
        if (prefs.contains(KEY_LUMEN_CUTOUT_ENABLED)) {
            return prefs.getBoolean(KEY_LUMEN_CUTOUT_ENABLED, false)
        }
        return isModelPresentOnDisk(ModelKind.LUMEN_CUTOUT)
    }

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

    override fun hasCompletedModelOnboarding(): Boolean =
        prefs.getBoolean(KEY_MODEL_ONBOARDING_DONE, false)

    override fun setModelOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_MODEL_ONBOARDING_DONE, completed).apply()
    }

    override fun isModelPresentOnDisk(kind: ModelKind): Boolean {
        val spec = ModelCatalog.specFor(kind)
        val file = runCatching { downloader.resolveModelFile(spec.fileName) }.getOrNull()
        if (file != null && file.isFile) {
            val len = file.length()
            if (spec.allAcceptedChecksums.any { it.expectedSizeBytes == len }) {
                return true
            }
        }
        val bundledPath = spec.bundledAssetPath
        return bundledPath != null && hasBundledAsset(bundledPath)
    }

    override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? {
        val spec = ModelCatalog.specFor(kind)
        val existing = if (verifyChecksum) {
            downloader.verifyExistingFile(spec)
        } else {
            val f = runCatching { downloader.resolveModelFile(spec.fileName) }.getOrNull()
            if (f != null && f.isFile && spec.allAcceptedChecksums.any { it.expectedSizeBytes == f.length() }) f else null
        }
        if (existing != null) return existing
        val bundledPath = spec.bundledAssetPath ?: return null
        return unpackBundledAsset(spec, bundledPath, verifyChecksum)
    }

    private fun hasBundledAsset(assetPath: String): Boolean =
        runCatching {
            context.applicationContext.assets.openFd(assetPath).use { }
            true
        }.getOrElse {
            runCatching {
                context.applicationContext.assets.open(assetPath).use { }
                true
            }.getOrDefault(false)
        }

    private fun unpackBundledAsset(
        spec: ModelSpec,
        assetPath: String,
        verifyChecksum: Boolean,
    ): File? = synchronized(assetUnpackLock) {
        if (verifyChecksum) {
            downloader.verifyExistingFile(spec)?.let { return@synchronized it }
        }
        val targetFile = runCatching { downloader.resolveModelFile(spec.fileName) }.getOrNull()
            ?: return@synchronized null
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${spec.fileName}.asset.part")
        try {
            context.applicationContext.assets.open(assetPath).use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (_: Throwable) {
            tempFile.delete()
            return@synchronized null
        }
        if (verifyChecksum) downloader.verifyExistingFile(spec) else targetFile
    }

    internal fun buildWifiModelKinds(
        includeOutfitSplitter: Boolean,
        visionKind: ModelKind,
    ): List<ModelKind> = buildList {
        add(visionKind)
        if (includeOutfitSplitter) {
            add(ModelKind.SEGFORMER_B0_CLOTHES)
        }
        if (isLumenCutoutEnabled()) {
            add(ModelKind.LUMEN_CUTOUT)
        }
    }

    override fun enqueueWifiModelDownload(
        includeOutfitSplitter: Boolean,
        visionKind: ModelKind,
    ): UUID {
        require(visionKind == ModelKind.FASHION_SIGLIP_Q4F16 || visionKind == ModelKind.FASHION_SIGLIP_INT8) {
            "Vision download kind must be a FashionSigLIP variant, got $visionKind"
        }
        val kinds: Array<String?> = buildWifiModelKinds(includeOutfitSplitter, visionKind)
            .map { it.name }
            .toTypedArray()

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

    override fun enqueueAllRecommendedDownloads(): UUID {
        prefs.edit()
            .putString(KEY_ACTIVE_VISION_KIND, ModelKind.FASHION_SIGLIP_INT8.name)
            .putBoolean(KEY_LUMEN_CUTOUT_ENABLED, true)
            .putBoolean(KEY_EDGE_AI_ENABLED, true)
            .apply()

        val allKinds = linkedSetOf(
            ModelKind.FASHION_SIGLIP_INT8,
            ModelKind.LUMEN_CUTOUT,
            ModelKind.FACE_LANDMARKER,
            ModelKind.SMOLVLM2_500M,
        )
        val kindsArray: Array<String?> = allKinds.map { it.name }.toTypedArray()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()

        val inputData = Data.Builder()
            .putStringArray(ModelDownloadWorker.KEY_MODEL_KINDS, kindsArray)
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
                activeVisionKind = ModelKind.FASHION_SIGLIP_INT8,
                lumenCutoutEnabled = true,
                edgeAiEnabled = true,
                downloadState = ModelDownloadState.QUEUED_WIFI,
                progressFraction = 0f,
                statusMessage = "Queued full AI model suite (Vision INT8, Lumen Cutout, Face Landmarker, SmolVLM2).",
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
        refreshStatusInternal(preserveActiveTransfer = false)
    }

    override fun deleteDownloadedModels() {
        storagePaths.modelsDir.listFiles().orEmpty().forEach { file ->
            if (file.isFile && (
                    file.name.endsWith(".onnx") ||
                        file.name.endsWith(".tflite") ||
                        file.name.endsWith(".task") ||
                        file.name.endsWith(".litertlm") ||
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
        val yoloReady = isModelPresentOnDisk(ModelKind.YOLO_FASHION_SEG)
        val b3Ready = isModelPresentOnDisk(ModelKind.SEGFORMER_B3_FASHION)
        val splitterReady = yoloReady || b3Ready || isModelPresentOnDisk(ModelKind.SEGFORMER_B0_CLOTHES)
        val lumenReady = isModelPresentOnDisk(ModelKind.LUMEN_CUTOUT)
        val faceReady = isModelPresentOnDisk(ModelKind.FACE_LANDMARKER)
        val smolVlmReady = isModelPresentOnDisk(ModelKind.SMOLVLM2_500M)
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
            smolVlmReady = smolVlmReady,
            yoloSplitterReady = yoloReady,
            segformerB3Ready = b3Ready,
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
        private const val KEY_MODEL_ONBOARDING_DONE = "model_onboarding_done"
    }
}
