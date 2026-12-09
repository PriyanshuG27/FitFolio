package com.fitfolio.core.ml.audio

import kotlinx.coroutines.flow.Flow

enum class SpeechCaptureEngineKind {
    GENAI_AICORE,
    MOONSHINE_TINY,
    UNAVAILABLE,
}

data class SpeechCaptureStatus(
    val engine: SpeechCaptureEngineKind,
    val isListening: Boolean,
    val partialTranscript: String = "",
    val finalTranscript: String? = null,
    val errorMessage: String? = null,
)

/**
 * On-device voice capture & speech-to-text contract (`ML Kit GenAI Speech` primary with
 * `Moonshine Tiny` offline fallback) exposed to Closet & Voice Search features.
 */
interface SpeechCaptureClient {
    val activeEngine: SpeechCaptureEngineKind
    suspend fun isAvailable(): Boolean
    fun listen(): Flow<SpeechCaptureStatus>
    fun stop()
}
