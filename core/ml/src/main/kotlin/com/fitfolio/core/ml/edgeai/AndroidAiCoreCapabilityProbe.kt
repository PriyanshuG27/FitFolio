package com.fitfolio.core.ml.edgeai

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.EdgeAiCapability
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerationConfig
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.ModelConfig
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Zero-network capability probe for Google AICore / ML Kit GenAI (`genai-prompt:1.0.0-beta5`).
 * Probes `Generation.getClient().checkStatus()` on API >= 34 with `com.google.android.aicore`
 * installed, safely degrading to [EdgeAiCapability.UNAVAILABLE] on older Android releases,
 * unsupported chipsets, or JVM/Robolectric unit tests.
 */
@Singleton
class AndroidAiCoreCapabilityProbe @Inject constructor(
    @ApplicationContext context: Context,
    private val modelManager: ModelManager,
) : EdgeAiCapabilityProbe {

    private val appContext: Context = context.applicationContext

    override suspend fun probeCapability(): EdgeAiCapability {
        if (!modelManager.isEdgeAiEnabled()) {
            return EdgeAiCapability.DISABLED_BY_USER
        }
        val aiCoreStatus = if (Build.VERSION.SDK_INT >= MIN_AICORE_API && isPackageInstalled(AICORE_PACKAGE)) {
            Api26GenAiBridge.probeStatus()
        } else {
            EdgeAiCapability.UNAVAILABLE
        }
        if (aiCoreStatus == EdgeAiCapability.AVAILABLE) {
            return EdgeAiCapability.AVAILABLE
        }
        if (modelManager.isModelPresentOnDisk(ModelKind.GEMMA_4_E2B) ||
            modelManager.isModelPresentOnDisk(ModelKind.SMOLVLM2_500M) ||
            modelManager.isModelPresentOnDisk(ModelKind.FUNCTION_GEMMA_270M)
        ) {
            return EdgeAiCapability.AVAILABLE
        }
        if (aiCoreStatus == EdgeAiCapability.DOWNLOADABLE) {
            return EdgeAiCapability.DOWNLOADABLE
        }
        // Fallback offline VLM (SmolVLM2-500M via LiteRT-LM) supports all Android 7+ arm64/x86_64 builds.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            EdgeAiCapability.DOWNLOADABLE
        } else {
            EdgeAiCapability.UNAVAILABLE
        }
    }

    private fun isPackageInstalled(packageName: String): Boolean =
        runCatching {
            val pm = appContext.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)

    companion object {
        const val MIN_AICORE_API = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        const val AICORE_PACKAGE = "com.google.android.aicore"
    }
}

/**
 * Local-only hybrid Edge-VLM runner: uses Google AICore / Gemini Nano when available on supported
 * hardware, and falls back seamlessly to `SmolVLM2-500M.litertlm` via [LiteRtLmGenAiClient] on
 * devices where AICore blocks on-device downloads (e.g. 8 GiB Pixel A-series).
 */
@Singleton
class ReflectiveMlKitGenAiClient @Inject constructor(
    private val modelManager: ModelManager? = null,
    private val liteRtLmClient: LiteRtLmGenAiClient? = null,
) : OnDeviceGenAiClient {

    constructor() : this(modelManager = null, liteRtLmClient = null)

    override suspend fun generateStructuredJson(prompt: String): String? {
        if (prompt.isBlank()) return null
        val aiCoreReply = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Api26GenAiBridge.generateText(prompt = prompt, maxTokens = 256, temperature = 0.15f)
        } else {
            null
        }
        return aiCoreReply ?: liteRtLmClient?.generateStructuredJson(prompt)
    }

    override suspend fun generateOneLineTip(prompt: String): String? {
        if (prompt.isBlank()) return null
        val aiCoreReply = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Api26GenAiBridge.generateText(prompt = prompt, maxTokens = 64, temperature = 0.4f)
        } else {
            null
        }
        return aiCoreReply ?: liteRtLmClient?.generateOneLineTip(prompt)
    }

    override suspend fun generateStructuredJsonWithImage(prompt: String, bitmap: Bitmap): String? {
        if (prompt.isBlank()) return null
        val aiCoreReply = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Api26GenAiBridge.generateWithOptionalImage(
                prompt = prompt,
                bitmap = bitmap,
                maxTokens = 256,
                temperature = 0.15f,
            )
        } else {
            null
        }
        return aiCoreReply ?: liteRtLmClient?.generateStructuredJsonWithImage(prompt, bitmap)
    }

    override suspend fun prepareModel(): EdgeAiCapability {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val aiCorePrepared = Api26GenAiBridge.prepareModel()
            if (aiCorePrepared == EdgeAiCapability.AVAILABLE) {
                return EdgeAiCapability.AVAILABLE
            }
        }
        val manager = modelManager ?: return EdgeAiCapability.UNAVAILABLE
        if (manager.isModelPresentOnDisk(ModelKind.SMOLVLM2_500M)) {
            return EdgeAiCapability.AVAILABLE
        }
        return runCatching {
            manager.enqueueSmolVlmDownload()
            EdgeAiCapability.DOWNLOADABLE
        }.getOrDefault(EdgeAiCapability.UNAVAILABLE)
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private object Api26GenAiBridge {
    private const val TAG = "FitFolioGenAi"

    private data class CandidateTier(
        val label: String,
        val releaseStage: Int,
        val preference: Int,
    )

    // Probe Stable Full (Feature 636) -> Stable Fast (645) -> Preview Full (647) -> Preview Fast (646)
    // so 8 GiB Pixel A-series / preview-provisioned AICore builds work seamlessly.
    private val CANDIDATE_TIERS = listOf(
        CandidateTier("STABLE_FULL", ModelReleaseStage.STABLE, ModelPreference.FULL),
        CandidateTier("STABLE_FAST", ModelReleaseStage.STABLE, ModelPreference.FAST),
        CandidateTier("PREVIEW_FULL", ModelReleaseStage.PREVIEW, ModelPreference.FULL),
        CandidateTier("PREVIEW_FAST", ModelReleaseStage.PREVIEW, ModelPreference.FAST),
    )

    @Volatile
    private var resolvedTier: CandidateTier? = null

    @Volatile
    private var multimodalUnsupported: Boolean = false

    private fun createClient(tier: CandidateTier): GenerativeModel {
        val modelCfg = ModelConfig.Builder().apply {
            releaseStage = tier.releaseStage
            preference = tier.preference
        }.build()
        val generationConfig = GenerationConfig.Builder().apply {
            modelConfig = modelCfg
        }.build()
        return Generation.getClient(generationConfig)
    }

    private fun orderedTiers(): List<CandidateTier> {
        val cached = resolvedTier ?: return CANDIDATE_TIERS
        return listOf(cached) + CANDIDATE_TIERS.filter { it != cached }
    }

    private suspend fun openAvailableClient(): GenerativeModel? {
        for (tier in orderedTiers()) {
            val model = try {
                createClient(tier)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: continue
            val status = try {
                model.checkStatus()
            } catch (ce: CancellationException) {
                runCatching { model.close() }
                throw ce
            } catch (_: Throwable) {
                runCatching { model.close() }
                continue
            }
            if (status == FeatureStatus.AVAILABLE) {
                resolvedTier = tier
                return model
            }
            runCatching { model.close() }
        }
        return null
    }

    suspend fun probeStatus(): EdgeAiCapability = withContext(Dispatchers.Default) {
        var downloadableTier: CandidateTier? = null
        for (tier in orderedTiers()) {
            val model = try {
                createClient(tier)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.d(TAG, "ML Kit GenAI client (${tier.label}) init unavailable: ${t.message}")
                continue
            }
            try {
                when (val status = model.checkStatus()) {
                    FeatureStatus.AVAILABLE -> {
                        resolvedTier = tier
                        Log.i(TAG, "AICore active tier=${tier.label}")
                        return@withContext EdgeAiCapability.AVAILABLE
                    }
                    FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                        if (downloadableTier == null) {
                            downloadableTier = tier
                            Log.i(TAG, "AICore downloadable/downloading tier=${tier.label} status=$status")
                        }
                    }
                    else -> Log.d(TAG, "AICore tier=${tier.label} status=$status")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.d(TAG, "AICore tier=${tier.label} probe failed: ${t.message}")
            } finally {
                runCatching { model.close() }
            }
        }
        if (downloadableTier != null) {
            resolvedTier = downloadableTier
            EdgeAiCapability.DOWNLOADABLE
        } else {
            EdgeAiCapability.UNAVAILABLE
        }
    }

    suspend fun prepareModel(): EdgeAiCapability = withContext(Dispatchers.Default) {
        for (tier in orderedTiers()) {
            val model = try {
                createClient(tier)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                continue
            }
            try {
                val status = model.checkStatus()
                if (status == FeatureStatus.AVAILABLE) {
                    resolvedTier = tier
                    return@withContext EdgeAiCapability.AVAILABLE
                }
                if (status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING) {
                    resolvedTier = tier
                    model.download().collect { dl ->
                        when (dl) {
                            is DownloadStatus.DownloadStarted ->
                                Log.i(TAG, "AICore download started (${tier.label}): ${dl.bytesToDownload} bytes")
                            is DownloadStatus.DownloadProgress ->
                                Log.d(TAG, "AICore download progress (${tier.label}): ${dl.totalBytesDownloaded} bytes")
                            is DownloadStatus.DownloadCompleted ->
                                Log.i(TAG, "AICore download completed (${tier.label})")
                            is DownloadStatus.DownloadFailed ->
                                Log.w(TAG, "AICore download failed (${tier.label}): ${dl.e.message}")
                        }
                    }
                    if (model.checkStatus() == FeatureStatus.AVAILABLE) {
                        return@withContext EdgeAiCapability.AVAILABLE
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "AICore download/prepare failed (${tier.label}): ${t.message}")
            } finally {
                runCatching { model.close() }
            }
        }
        probeStatus()
    }

    suspend fun generateText(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
    ): String? = withContext(Dispatchers.Default) {
        val model = openAvailableClient() ?: return@withContext null
        try {
            val request = generateContentRequest(TextPart(prompt)) {
                this.temperature = temperature
                this.maxOutputTokens = maxTokens
            }
            val response = model.generateContent(request)
            response.candidates.firstOrNull()?.text?.takeIf { it.isNotBlank() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "AICore text prompt failed: ${t.message}")
            null
        } finally {
            runCatching { model.close() }
        }
    }

    suspend fun generateWithOptionalImage(
        prompt: String,
        bitmap: Bitmap,
        maxTokens: Int,
        temperature: Float,
    ): String? = withContext(Dispatchers.Default) {
        val model = openAvailableClient() ?: return@withContext null
        try {
            if (!multimodalUnsupported && !bitmap.isRecycled) {
                try {
                    val mmRequest = generateContentRequest(ImagePart(bitmap), TextPart(prompt)) {
                        this.temperature = temperature
                        this.maxOutputTokens = maxTokens
                    }
                    val mmText = model.generateContent(mmRequest)
                        .candidates
                        .firstOrNull()
                        ?.text
                        ?.takeIf { it.isNotBlank() }
                    if (mmText != null) return@withContext mmText
                } catch (ce: CancellationException) {
                    throw ce
                } catch (mmErr: Throwable) {
                    multimodalUnsupported = true
                    Log.w(TAG, "AICore multimodal prompt unsupported/rejected, falling back to text-only: ${mmErr.message}")
                }
            }
            val textRequest = generateContentRequest(TextPart(prompt)) {
                this.temperature = temperature
                this.maxOutputTokens = maxTokens
            }
            model.generateContent(textRequest).candidates.firstOrNull()?.text?.takeIf { it.isNotBlank() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "AICore prompt failed: ${t.message}")
            null
        } finally {
            runCatching { model.close() }
        }
    }
}
