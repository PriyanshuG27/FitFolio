package com.fitfolio.core.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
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

/**
 * Shared Compose CameraX preview wrapper using TextureView (`COMPATIBLE`) compositing so rounded
 * clips, segmented mode switches, overlay banners, and stage bounce transitions never freeze the
 * SurfaceView compositor, and unbinding only releases this view's own bound use cases.
 */
@Composable
fun AtelierCameraPreview(
    lensFacing: Int,
    onImageCaptureReady: (ImageCapture?) -> Unit,
    onBindFailed: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCaptureCallback by rememberUpdatedState(onImageCaptureReady)
    val latestBindFailedCallback by rememberUpdatedState(onBindFailed)

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView, lensFacing) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var isDisposed = false
        var boundProvider: ProcessCameraProvider? = null
        var boundPreview: Preview? = null
        var boundCapture: ImageCapture? = null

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

                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        capture,
                    )
                    if (isDisposed) {
                        runCatching { provider.unbind(preview, capture) }
                        return@addListener
                    }

                    boundProvider = provider
                    boundPreview = preview
                    boundCapture = capture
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
            val provider = boundProvider
            val useCases = listOfNotNull(boundPreview, boundCapture).toTypedArray()
            if (provider != null && useCases.isNotEmpty()) {
                runCatching { provider.unbind(*useCases) }
            }
            boundProvider = null
            boundPreview = null
            boundCapture = null
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}
