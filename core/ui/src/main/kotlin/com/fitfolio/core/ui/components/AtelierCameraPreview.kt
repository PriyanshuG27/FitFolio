package com.fitfolio.core.ui.components

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors

/**
 * Shared Compose CameraX preview wrapper using TextureView (`COMPATIBLE`) compositing so rounded
 * clips, segmented mode switches, overlay banners, and stage bounce transitions never freeze the
 * SurfaceView compositor, and unbinding only releases this view's own bound use cases.
 *
 * When [onFrameAnalyzed] is supplied, an additional [ImageAnalysis] stream (throttled to
 * [analysisIntervalMs]) delivers upright RGBA bitmaps; the callback owns recycling each bitmap.
 */
@Composable
fun AtelierCameraPreview(
    lensFacing: Int,
    onImageCaptureReady: (ImageCapture?) -> Unit,
    onBindFailed: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onFrameAnalyzed: ((Bitmap) -> Unit)? = null,
    analysisIntervalMs: Long = 220L,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCaptureCallback by rememberUpdatedState(onImageCaptureReady)
    val latestBindFailedCallback by rememberUpdatedState(onBindFailed)
    val latestFrameCallback by rememberUpdatedState(onFrameAnalyzed)
    val hasFrameAnalyzer = onFrameAnalyzed != null

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView, lensFacing, hasFrameAnalyzer, analysisIntervalMs) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = if (hasFrameAnalyzer) Executors.newSingleThreadExecutor() else null
        var isDisposed = false
        var boundProvider: ProcessCameraProvider? = null
        var boundPreview: Preview? = null
        var boundCapture: ImageCapture? = null
        var boundAnalysis: ImageAnalysis? = null

        cameraProviderFuture.addListener(
            {
                if (isDisposed) return@addListener
                runCatching {
                    val provider = cameraProviderFuture.get()
                    if (isDisposed) return@addListener

                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    val preview = Preview.Builder().build().apply {
                        surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val analysis = if (hasFrameAnalyzer && analysisExecutor != null) {
                        var lastAnalyzedMs = 0L
                        ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .build()
                            .apply {
                                setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        if (isDisposed) return@setAnalyzer
                                        val nowMs = SystemClock.elapsedRealtime()
                                        if (nowMs - lastAnalyzedMs < analysisIntervalMs) return@setAnalyzer
                                        lastAnalyzedMs = nowMs
                                        val raw = imageProxy.toBitmap()
                                        val rotation = imageProxy.imageInfo.rotationDegrees
                                        val upright = if (rotation != 0) {
                                            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                                            Bitmap.createBitmap(
                                                raw,
                                                0,
                                                0,
                                                raw.width,
                                                raw.height,
                                                matrix,
                                                true,
                                            ).also { rotated ->
                                                if (rotated !== raw && !raw.isRecycled) {
                                                    raw.recycle()
                                                }
                                            }
                                        } else {
                                            raw
                                        }
                                        latestFrameCallback?.invoke(upright)
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                    } else {
                        null
                    }

                    val useCases = listOfNotNull<UseCase>(preview, capture, analysis).toTypedArray()
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        *useCases,
                    )
                    if (isDisposed) {
                        runCatching { provider.unbind(*useCases) }
                        return@addListener
                    }

                    boundProvider = provider
                    boundPreview = preview
                    boundCapture = capture
                    boundAnalysis = analysis
                    latestCaptureCallback(capture)
                    latestBindFailedCallback(false)
                }.onFailure {
                    if (!isDisposed) {
                        latestCaptureCallback(null)
                        latestBindFailedCallback(true)
                    }
                }
            },
            executor,
        )

        onDispose {
            isDisposed = true
            latestCaptureCallback(null)
            boundAnalysis?.clearAnalyzer()
            val provider = boundProvider
            val useCases = listOfNotNull<UseCase>(boundPreview, boundCapture, boundAnalysis).toTypedArray()
            if (provider != null && useCases.isNotEmpty()) {
                runCatching { provider.unbind(*useCases) }
            }
            analysisExecutor?.shutdownNow()
            boundProvider = null
            boundPreview = null
            boundCapture = null
            boundAnalysis = null
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}
