package com.fitfolio.core.ml.edgeai

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local multimodal Edge-VLM / Edge-LLM runner powered by `litertlm-android:0.20.0`.
 * Supports `SmolVLM2-500M` (`Apache 2.0`), `Gemma 4 E2B` (multimodal vision + audio via
 * `audioBackend` & [Content.AudioBytes]), and `FunctionGemma 270M` with hardware backend
 * fallback (`GOOGLE_TENSOR` / `NPU` -> `GPU` -> `CPU`) and `ComponentCallbacks2` memory trimming.
 */
@Singleton
class LiteRtLmGenAiClient @Inject constructor(
    @param:ApplicationContext context: Context,
    private val modelManager: ModelManager,
) {
    private val appContext: Context = context.applicationContext
    private val engineMutex = Mutex()

    @Volatile
    private var cachedEngine: Engine? = null

    @Volatile
    private var cachedModelPath: String? = null

    @Volatile
    private var cachedModelKind: ModelKind? = null

    @Volatile
    private var tensorInitFailed = false

    @Volatile
    private var npuInitFailed = false

    @Volatile
    private var gpuInitFailed = false

    @Suppress("DEPRECATION")
    private val trimCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            handleTrimMemory(level)
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            handleTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
    }

    init {
        runCatching { appContext.registerComponentCallbacks(trimCallbacks) }
    }

    fun isModelAvailable(): Boolean = resolveActiveModelFile() != null

    suspend fun generateStructuredJson(prompt: String): String? =
        runPrompt(
            systemPrompt = "You are a concise wardrobe JSON API. Reply ONLY with one valid JSON object.",
            userContents = Contents.of(Content.Text(prompt)),
            temperature = 0.12,
        )

    suspend fun generateOneLineTip(prompt: String): String? =
        runPrompt(
            systemPrompt = "You are a concise wardrobe stylist. Reply in one short plain-text sentence (under 140 chars).",
            userContents = Contents.of(Content.Text(prompt)),
            temperature = 0.35,
        )

    suspend fun generateStructuredJsonWithImage(prompt: String, bitmap: Bitmap): String? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return generateStructuredJson(prompt)
        }
        val jpegBytes = encodeBoundedJpeg(bitmap) ?: return generateStructuredJson(prompt)
        return runPrompt(
            systemPrompt = "You inspect garment cutouts and reply ONLY with one valid JSON object matching the schema.",
            userContents = Contents.of(
                Content.ImageBytes(jpegBytes),
                Content.Text(prompt),
            ),
            temperature = 0.12,
        )
    }

    /**
     * Multimodal audio+text JSON generation for Gemma 4 E2B (`audioBackend` enabled on engine init).
     * Returns `null` if audio bytes are empty or no audio-capable LiteRT-LM model is available.
     */
    suspend fun generateStructuredJsonWithAudio(
        prompt: String,
        audioBytes: ByteArray,
    ): String? {
        if (audioBytes.isEmpty()) return null
        return runPrompt(
            systemPrompt = "You inspect spoken user requests and reply ONLY with one valid JSON object matching the schema.",
            userContents = Contents.of(
                Content.AudioBytes(audioBytes),
                Content.Text(prompt),
            ),
            temperature = 0.12,
            preferredKind = ModelKind.GEMMA_4_E2B,
        )
    }

    internal fun handleTrimMemory(level: Int) {
        if (level >= TRIM_MEMORY_THRESHOLD_LEVEL) {
            Log.i(TAG, "onTrimMemory($level) received, closing active LiteRT-LM engine")
            closeEngine()
        }
    }

    /**
     * Non-suspending teardown called on memory pressure (`onTrimMemory`) and BEFORE acquiring
     * `GarmentIngestionProcessor.pipelineMutex` so heavy ONNX/MediaPipe graphs never contend
     * with an active multi-hundred-MB LiteRT-LM KV cache.
     */
    fun closeEngine() {
        val active = cachedEngine
        cachedEngine = null
        cachedModelPath = null
        cachedModelKind = null
        runCatching { active?.close() }
    }

    private fun resolveActiveModelFile(preferredKind: ModelKind? = null): Pair<ModelKind, File>? {
        val candidates = if (preferredKind != null) {
            listOf(preferredKind)
        } else {
            listOf(ModelKind.GEMMA_4_E2B, ModelKind.SMOLVLM2_500M, ModelKind.FUNCTION_GEMMA_270M)
        }
        for (kind in candidates) {
            val spec = ModelCatalog.specFor(kind)
            val file = modelManager.resolveVerifiedModelFile(
                kind = kind,
                verifyChecksum = spec.isChecksumVerified,
            )
            if (file != null && file.isFile) {
                return kind to file
            }
        }
        return null
    }

    private suspend fun runPrompt(
        systemPrompt: String,
        userContents: Contents,
        temperature: Double,
        preferredKind: ModelKind? = null,
    ): String? = withContext(Dispatchers.Default) {
        engineMutex.withLock {
            val engine = getOrInitializeEngineLocked(preferredKind) ?: return@withLock null
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(Content.Text(systemPrompt)),
                samplerConfig = SamplerConfig(
                    topK = 32,
                    topP = 0.90,
                    temperature = temperature,
                    seed = 42,
                ),
            )
            var conversation: com.google.ai.edge.litertlm.Conversation? = null
            try {
                conversation = engine.createConversation(convConfig)
                val reply = conversation.sendMessage(userContents)
                val text = reply.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString(separator = "") { it.text }
                    .ifBlank { reply.contents.toString() }
                    .trim()
                text.takeIf { it.isNotBlank() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "LiteRT-LM generation failed (${t.message}), resetting engine handle")
                closeEngine()
                null
            } finally {
                runCatching { conversation?.close() }
            }
        }
    }

    private fun getOrInitializeEngineLocked(preferredKind: ModelKind? = null): Engine? {
        val resolved = resolveActiveModelFile(preferredKind) ?: return null
        val (kind, modelFile) = resolved
        val path = modelFile.absolutePath
        val current = cachedEngine
        if (current != null && cachedModelPath == path && cachedModelKind == kind && current.isInitialized()) {
            return current
        }
        closeEngine()

        val cacheDir = runCatching { appContext.noBackupFilesDir.absolutePath }
            .getOrElse { appContext.filesDir.absolutePath }
        val candidateKinds = selectBackendOrder(
            preferGoogleTensor = isGoogleTensorSoc() && !tensorInitFailed,
            allowNpu = !npuInitFailed,
            allowGpu = !gpuInitFailed,
        )
        val audioBackend = if (kind == ModelKind.GEMMA_4_E2B) instantiateBackend(LiteRtBackendKind.CPU) else null
        val visionBackend = if (kind == ModelKind.FUNCTION_GEMMA_270M) null else instantiateBackend(LiteRtBackendKind.CPU)

        for (backendKind in candidateKinds) {
            val backend = instantiateBackend(backendKind) ?: continue
            var engine: Engine? = null
            try {
                val cfg = EngineConfig(
                    modelPath = path,
                    backend = backend,
                    visionBackend = visionBackend,
                    audioBackend = audioBackend,
                    maxNumTokens = MAX_NUM_TOKENS,
                    maxNumImages = if (visionBackend != null) 1 else 0,
                    cacheDir = cacheDir,
                )
                engine = Engine(cfg)
                engine.initialize()
                cachedEngine = engine
                cachedModelPath = path
                cachedModelKind = kind
                Log.i(TAG, "${kind.name} initialized via LiteRT-LM (${backend.name})")
                return engine
            } catch (t: Throwable) {
                when (backendKind) {
                    LiteRtBackendKind.GOOGLE_TENSOR -> tensorInitFailed = true
                    LiteRtBackendKind.NPU -> npuInitFailed = true
                    LiteRtBackendKind.GPU -> gpuInitFailed = true
                    LiteRtBackendKind.CPU -> Unit
                }
                Log.w(TAG, "LiteRT-LM init failed on ${backend.name}: ${t.message}")
                runCatching { engine?.close() }
            }
        }
        return null
    }

    private fun encodeBoundedJpeg(source: Bitmap): ByteArray? = runCatching {
        val maxSide = maxOf(source.width, source.height)
        val scaled = if (maxSide > 512) {
            val scale = 512f / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            source
        }
        try {
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            }
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
    }.getOrNull()

    companion object {
        private const val TAG = "FitFolioLiteRtLM"
        private const val MAX_NUM_TOKENS = 512
        @Suppress("DEPRECATION")
        internal const val TRIM_MEMORY_THRESHOLD_LEVEL = ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW

        internal fun isGoogleTensorSoc(
            hardware: String = Build.HARDWARE.orEmpty(),
            board: String = Build.BOARD.orEmpty(),
            manufacturer: String = Build.MANUFACTURER.orEmpty(),
        ): Boolean {
            val combined = "$hardware $board".lowercase(Locale.ROOT)
            val mfg = manufacturer.lowercase(Locale.ROOT)
            if (mfg != "google") return false
            return combined.contains("tensor") ||
                combined.contains("gs") ||
                combined.contains("zuma") ||
                combined.contains("zumapro") ||
                combined.contains("laguna") ||
                combined.contains("oriole") ||
                combined.contains("raven") ||
                combined.contains("cheetah") ||
                combined.contains("panther") ||
                combined.contains("husky") ||
                combined.contains("shiba") ||
                combined.contains("tokay") ||
                combined.contains("caiman") ||
                combined.contains("komodo")
        }

        internal enum class LiteRtBackendKind {
            GOOGLE_TENSOR,
            NPU,
            GPU,
            CPU,
        }

        internal fun instantiateBackend(kind: LiteRtBackendKind): Backend? = try {
            when (kind) {
                LiteRtBackendKind.GOOGLE_TENSOR -> Backend.GOOGLE_TENSOR()
                LiteRtBackendKind.NPU -> Backend.NPU()
                LiteRtBackendKind.GPU -> Backend.GPU()
                LiteRtBackendKind.CPU -> Backend.CPU(threadCount = 4)
            }
        } catch (_: Throwable) {
            null
        }

        internal fun selectBackendOrder(
            preferGoogleTensor: Boolean,
            allowNpu: Boolean,
            allowGpu: Boolean,
        ): List<LiteRtBackendKind> = buildList {
            if (preferGoogleTensor) add(LiteRtBackendKind.GOOGLE_TENSOR)
            if (allowNpu) add(LiteRtBackendKind.NPU)
            if (allowGpu) add(LiteRtBackendKind.GPU)
            add(LiteRtBackendKind.CPU)
        }
    }
}
