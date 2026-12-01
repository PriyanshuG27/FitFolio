package com.fitfolio.core.ml.ort

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import android.util.Log
import kotlin.math.min

/**
 * Shared ONNX Runtime session options & lifecycle builder enforcing:
 * - QNN Hexagon NPU EP when supported on Snapdragon devices (caught cleanly if unavailable)
 * - XNNPACK + CPU fallback, with automatic plain-CPU downgrade if graph compilation fails
 * - NEVER calling deprecated NNAPI (`addNnapi()`), per Android 15+ / Doc 02 guidelines
 * - NEVER closing the process-wide [OrtEnvironment] singleton between sequential model passes.
 */
internal object OrtSessionFactory {

    fun createSessionOptions(
        availableProviders: Set<OrtProvider> = safeAvailableProviders(),
    ): OrtSession.SessionOptions {
        val threads = min(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(threads)
        options.setInterOpNumThreads(1)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)

        if (OrtProvider.QNN in availableProviders) {
            runCatching {
                options.addQnn(mapOf("backend_path" to "libQnnHtp.so"))
            }
        }
        if (OrtProvider.XNNPACK in availableProviders) {
            runCatching {
                options.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
            }
        }
        runCatching {
            options.addCPU(true)
        }
        return options
    }

    fun createCpuOnlyOptions(): OrtSession.SessionOptions {
        val threads = min(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        return OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            runCatching { addCPU(true) }
        }
    }

    inline fun <T> withOrtSession(
        modelPath: String,
        tag: String = "FitFolioORT",
        block: (env: OrtEnvironment, session: OrtSession) -> T,
    ): T {
        val env = OrtEnvironment.getEnvironment()
        var options: OrtSession.SessionOptions? = null
        var session: OrtSession? = null
        try {
            options = createSessionOptions()
            session = try {
                env.createSession(modelPath, options)
            } catch (t: Throwable) {
                Log.w(tag, "Primary ORT session failed ($modelPath), retrying CPU fallback: ${t.message}")
                runCatching { options.close() }
                options = createCpuOnlyOptions()
                env.createSession(modelPath, options)
            }
            return block(env, session)
        } finally {
            runCatching { session?.close() }
            runCatching { options?.close() }
        }
    }

    private fun safeAvailableProviders(): Set<OrtProvider> =
        runCatching { OrtEnvironment.getAvailableProviders() }.getOrDefault(emptySet())
}
