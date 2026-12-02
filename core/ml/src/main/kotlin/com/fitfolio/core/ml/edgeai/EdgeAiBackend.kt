package com.fitfolio.core.ml.edgeai

import android.graphics.Bitmap
import com.fitfolio.core.model.EdgeAiCapability

/**
 * Capability probe for zero-cost on-device Edge-LLM support (Google AICore / ML Kit GenAI).
 */
fun interface EdgeAiCapabilityProbe {
    suspend fun probeCapability(): EdgeAiCapability
}

/**
 * Abstract on-device GenAI prompt runner so JVM/Robolectric tests never depend on AICore APK.
 */
interface OnDeviceGenAiClient {
    suspend fun generateStructuredJson(prompt: String): String?
    suspend fun generateOneLineTip(prompt: String): String?
    suspend fun generateStructuredJsonWithImage(prompt: String, bitmap: Bitmap): String? =
        generateStructuredJson(prompt)
    suspend fun prepareModel(): EdgeAiCapability = EdgeAiCapability.UNAVAILABLE
}
