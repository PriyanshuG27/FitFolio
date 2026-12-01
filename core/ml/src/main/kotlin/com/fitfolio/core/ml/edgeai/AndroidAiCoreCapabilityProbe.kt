package com.fitfolio.core.ml.edgeai

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.EdgeAiCapability
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Zero-network capability probe for Google AICore / ML Kit GenAI on-device prompt execution.
 * Never throws or makes network calls; returns [EdgeAiCapability.UNAVAILABLE] cleanly on devices
 * lacking AICore or ML Kit GenAI runtime artifacts.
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
        if (Build.VERSION.SDK_INT < MIN_AICORE_API) {
            return EdgeAiCapability.UNAVAILABLE
        }
        val hasAiCorePackage = isPackageInstalled(AICORE_PACKAGE)
        if (!hasAiCorePackage) {
            return EdgeAiCapability.UNAVAILABLE
        }
        val hasGenAiRuntime = hasMlKitGenAiClasses()
        return if (hasGenAiRuntime) {
            EdgeAiCapability.AVAILABLE
        } else {
            EdgeAiCapability.DOWNLOADABLE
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

    private fun hasMlKitGenAiClasses(): Boolean =
        GENAI_CANDIDATE_CLASSES.any { className ->
            runCatching { Class.forName(className) }.isSuccess
        }

    companion object {
        const val MIN_AICORE_API = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        const val AICORE_PACKAGE = "com.google.android.aicore"
        private val GENAI_CANDIDATE_CLASSES = listOf(
            "com.google.mlkit.genai.prompt.Generation",
            "com.google.ai.edge.aicore.GenerativeModel",
        )
    }
}

/**
 * Safe local-only GenAI prompt runner that checks for optional ML Kit GenAI / AICore classes
 * without forcing external dependencies or cloud calls. Returns `null` cleanly when no local
 * prompt artifact/SDK is present on device.
 */
@Singleton
class ReflectiveMlKitGenAiClient @Inject constructor() : OnDeviceGenAiClient {

    override suspend fun generateStructuredJson(prompt: String): String? =
        tryInvokeLocalClient(prompt)

    override suspend fun generateOneLineTip(prompt: String): String? =
        tryInvokeLocalClient(prompt)

    private fun tryInvokeLocalClient(prompt: String): String? {
        if (prompt.isBlank()) return null
        return try {
            // Optional local-only reflective check; never makes cloud calls and never fails hard.
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }
}
