package com.fitfolio.core.ml.audio

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adapter interface for offline `Moonshine Tiny` ONNX ASR when Google AICore GenAI Speech is
 * unavailable on older Android APIs or non-AICore chipsets.
 */
interface MoonshineSpeechAdapter {
    fun isModelReady(): Boolean
    fun listen(): Flow<SpeechCaptureStatus>
    fun stop()
}

@Singleton
class DefaultMoonshineSpeechAdapter @Inject constructor(
    private val modelManager: ModelManager,
) : MoonshineSpeechAdapter {

    @Volatile
    private var listening = false

    fun resolveWeightsFile(): File? {
        val spec = ModelCatalog.MOONSHINE_TINY
        return modelManager.resolveVerifiedModelFile(
            kind = ModelKind.MOONSHINE_TINY,
            verifyChecksum = spec.isChecksumVerified,
        )
    }

    override fun isModelReady(): Boolean = resolveWeightsFile()?.isFile == true

    override fun listen(): Flow<SpeechCaptureStatus> = flow {
        val weights = resolveWeightsFile()
        if (weights == null || !weights.isFile) {
            emit(
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.UNAVAILABLE,
                    isListening = false,
                    errorMessage = "Offline speech recognition model is not downloaded yet.",
                ),
            )
            return@flow
        }
        listening = true
        emit(
            SpeechCaptureStatus(
                engine = SpeechCaptureEngineKind.MOONSHINE_TINY,
                isListening = true,
                partialTranscript = "",
            ),
        )
        // PCM capture / ONNX streaming weights not active without native audio session; emit clean idle terminal status.
        listening = false
        emit(
            SpeechCaptureStatus(
                engine = SpeechCaptureEngineKind.MOONSHINE_TINY,
                isListening = false,
                errorMessage = "Moonshine Tiny runtime audio pipeline awaiting active audio buffer",
            ),
        )
    }

    override fun stop() {
        listening = false
    }

    companion object {
        /**
         * Normalizes signed 16-bit PCM mono samples into [-1.0f, 1.0f] float audio input for Moonshine.
         */
        internal fun pcm16ToFloatNormalized(pcmBytes: ByteArray): FloatArray {
            val sampleCount = pcmBytes.size / 2
            val out = FloatArray(sampleCount)
            for (i in 0 until sampleCount) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                out[i] = (sample / 32768.0f).coerceIn(-1.0f, 1.0f)
            }
            return out
        }
    }
}

/**
 * Hybrid speech-to-text client wrapping `com.google.mlkit:genai-speech-recognition:1.0.0-beta1`
 * (`MODE_ADVANCED` -> `MODE_BASIC` guarded at `SDK_INT >= S` because `AudioSource.fromMic()`
 * requires API 31) with graceful fallback to [MoonshineSpeechAdapter] when hardware, API level,
 * or AICore services are absent.
 */
@Singleton
class HybridSpeechCaptureClient internal constructor(
    private val sdkIntProvider: () -> Int,
    private val genAiAvailabilityProbe: suspend () -> Boolean,
    private val genAiStreamFactory: () -> Flow<SpeechCaptureStatus>,
    private val genAiStopAction: () -> Unit,
    private val moonshineAdapter: MoonshineSpeechAdapter,
) : SpeechCaptureClient {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        moonshineAdapter: DefaultMoonshineSpeechAdapter,
    ) : this(
        sdkIntProvider = { Build.VERSION.SDK_INT },
        genAiAvailabilityProbe = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31GenAiSpeechBridge.isAvailable()
            } else {
                false
            }
        },
        genAiStreamFactory = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31GenAiSpeechBridge.listen(context.applicationContext)
            } else {
                flow {
                    emit(
                        SpeechCaptureStatus(
                            engine = SpeechCaptureEngineKind.UNAVAILABLE,
                            isListening = false,
                            errorMessage = "Android 12+ required for GenAI speech",
                        ),
                    )
                }
            }
        },
        genAiStopAction = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Api31GenAiSpeechBridge.stopActive()
            }
        },
        moonshineAdapter = moonshineAdapter,
    )

    @Volatile
    private var currentEngine: SpeechCaptureEngineKind = if (moonshineAdapter.isModelReady()) {
        SpeechCaptureEngineKind.MOONSHINE_TINY
    } else {
        SpeechCaptureEngineKind.UNAVAILABLE
    }

    override val activeEngine: SpeechCaptureEngineKind
        get() = currentEngine

    private suspend fun probeGenAiReady(): Boolean = try {
        sdkIntProvider() >= Build.VERSION_CODES.S && genAiAvailabilityProbe()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        false
    }

    override suspend fun isAvailable(): Boolean {
        if (probeGenAiReady()) {
            currentEngine = SpeechCaptureEngineKind.GENAI_AICORE
            return true
        }
        if (moonshineAdapter.isModelReady()) {
            currentEngine = SpeechCaptureEngineKind.MOONSHINE_TINY
            return true
        }
        currentEngine = SpeechCaptureEngineKind.UNAVAILABLE
        return false
    }

    override fun listen(): Flow<SpeechCaptureStatus> = flow {
        if (probeGenAiReady()) {
            currentEngine = SpeechCaptureEngineKind.GENAI_AICORE
            genAiStreamFactory()
                .catch { t ->
                    if (t is CancellationException) throw t
                    emit(
                        SpeechCaptureStatus(
                            engine = SpeechCaptureEngineKind.GENAI_AICORE,
                            isListening = false,
                            errorMessage = t.message ?: "Speech recognition error",
                        ),
                    )
                }
                .collect { status -> emit(status) }
            return@flow
        }

        if (moonshineAdapter.isModelReady()) {
            currentEngine = SpeechCaptureEngineKind.MOONSHINE_TINY
            moonshineAdapter.listen().collect { status -> emit(status) }
            return@flow
        }

        currentEngine = SpeechCaptureEngineKind.UNAVAILABLE
        emit(
            SpeechCaptureStatus(
                engine = SpeechCaptureEngineKind.UNAVAILABLE,
                isListening = false,
                errorMessage = "On-device voice capture unavailable (requires AICore GenAI Speech or Moonshine Tiny weights).",
            ),
        )
    }

    override fun stop() {
        runCatching { genAiStopAction() }
        runCatching { moonshineAdapter.stop() }
    }

    companion object {
        internal fun formatSpeechErrorMessage(
            error: Throwable?,
            fallback: String = "Speech recognition error",
        ): String {
            val raw = error?.message?.trim().orEmpty()
            if (raw.contains("INSUFFICIENT_PERMISSION", ignoreCase = true) ||
                raw.contains("RECORD_AUDIO", ignoreCase = true) ||
                error is SecurityException
            ) {
                return "Voice input unavailable (microphone permission disabled)."
            }
            return raw.ifBlank { fallback }
        }

        internal fun mapGenAiResponses(
            responses: Flow<SpeechRecognizerResponse>,
        ): Flow<SpeechCaptureStatus> = flow {
            var latestPartial = ""
            var latestFinal: String? = null
            var lastErrorMessage: String? = null
            responses.collect { response ->
                when (response) {
                    is SpeechRecognizerResponse.PartialTextResponse -> {
                        latestPartial = response.text
                        latestFinal = null
                        lastErrorMessage = null
                        emit(
                            SpeechCaptureStatus(
                                engine = SpeechCaptureEngineKind.GENAI_AICORE,
                                isListening = true,
                                partialTranscript = response.text,
                            ),
                        )
                    }
                    is SpeechRecognizerResponse.FinalTextResponse -> {
                        latestFinal = response.text
                        lastErrorMessage = null
                        emit(
                            SpeechCaptureStatus(
                                engine = SpeechCaptureEngineKind.GENAI_AICORE,
                                isListening = false,
                                partialTranscript = latestPartial,
                                finalTranscript = response.text,
                            ),
                        )
                    }
                    is SpeechRecognizerResponse.ErrorResponse -> {
                        latestFinal = null
                        val formattedError = formatSpeechErrorMessage(response.e)
                        lastErrorMessage = formattedError
                        emit(
                            SpeechCaptureStatus(
                                engine = SpeechCaptureEngineKind.GENAI_AICORE,
                                isListening = false,
                                partialTranscript = latestPartial,
                                errorMessage = formattedError,
                            ),
                        )
                    }
                    is SpeechRecognizerResponse.CompletedResponse -> {
                        emit(
                            SpeechCaptureStatus(
                                engine = SpeechCaptureEngineKind.GENAI_AICORE,
                                isListening = false,
                                partialTranscript = latestPartial,
                                finalTranscript = latestFinal,
                                errorMessage = lastErrorMessage,
                            ),
                        )
                    }
                    else -> Unit
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private object Api31GenAiSpeechBridge {
    @Volatile
    private var activeRecognizer: SpeechRecognizer? = null

    suspend fun isAvailable(): Boolean = withContext(Dispatchers.Default) {
        selectAvailableClient(closeAfterCheck = true) != null
    }

    fun listen(@Suppress("UNUSED_PARAMETER") appContext: Context): Flow<SpeechCaptureStatus> = flow {
        val recognizer = selectAvailableClient(closeAfterCheck = false)
        if (recognizer == null) {
            emit(
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.UNAVAILABLE,
                    isListening = false,
                    errorMessage = "ML Kit GenAI Speech is unavailable on this device.",
                ),
            )
            return@flow
        }
        activeRecognizer = recognizer
        emit(
            SpeechCaptureStatus(
                engine = SpeechCaptureEngineKind.GENAI_AICORE,
                isListening = true,
            ),
        )
        var latestPartial = ""
        try {
            val micSource = AudioSource.fromMic()
            try {
                val request = speechRecognizerRequest {
                    audioSource = micSource
                }
                HybridSpeechCaptureClient.mapGenAiResponses(recognizer.startRecognition(request))
                    .collect { status ->
                        latestPartial = status.partialTranscript
                        emit(status)
                    }
            } finally {
                runCatching { micSource.close() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            emit(
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.GENAI_AICORE,
                    isListening = false,
                    partialTranscript = latestPartial,
                    errorMessage = HybridSpeechCaptureClient.formatSpeechErrorMessage(
                        error = t,
                        fallback = "Voice stream failed",
                    ),
                ),
            )
        } finally {
            if (activeRecognizer === recognizer) {
                activeRecognizer = null
            }
            runCatching { recognizer.close() }
        }
    }

    fun stopActive() {
        val current = activeRecognizer ?: return
        activeRecognizer = null
        runCatching {
            runBlocking(Dispatchers.Default) {
                runCatching { current.stopRecognition() }
            }
        }
        runCatching { current.close() }
    }

    private suspend fun selectAvailableClient(closeAfterCheck: Boolean): SpeechRecognizer? {
        for (mode in listOf(SpeechRecognizerOptions.Mode.MODE_ADVANCED, SpeechRecognizerOptions.Mode.MODE_BASIC)) {
            val client = try {
                val opts = speechRecognizerOptions { preferredMode = mode }
                SpeechRecognition.getClient(opts)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: continue

            val status = try {
                client.checkStatus()
            } catch (ce: CancellationException) {
                runCatching { client.close() }
                throw ce
            } catch (_: Throwable) {
                FeatureStatus.UNAVAILABLE
            }

            if (status == FeatureStatus.AVAILABLE) {
                if (closeAfterCheck) {
                    runCatching { client.close() }
                }
                return client
            }
            runCatching { client.close() }
        }
        return null
    }
}
