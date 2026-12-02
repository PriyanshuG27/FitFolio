package com.fitfolio.core.ml.face

import android.content.Context
import android.graphics.Bitmap
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device MediaPipe `tasks-vision:0.10.35` 478-point `FaceLandmarker` implementation.
 * Loads either a SHA-256-verified downloaded `face_landmarker.task` from `noBackupFilesDir/models`
 * or an optional bundled asset, executes once in `RunningMode.IMAGE`, and closes all native handles
 * deterministically in `finally`.
 */
@Singleton
class MediaPipeFaceLandmarkDetector @Inject constructor(
    @ApplicationContext context: Context,
    private val modelManager: ModelManager,
) : FaceLandmarkDetector {

    private val appContext: Context = context.applicationContext

    override fun isAvailable(): Boolean =
        resolveDownloadedTaskFile() != null || hasBundledAsset()

    override suspend fun detectLandmarks(bitmap: Bitmap): List<NormalizedFaceLandmark>? =
        withContext(Dispatchers.Default) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@withContext null
            val delegates = if (gpuDelegateFailed) {
                listOf(Delegate.CPU)
            } else {
                listOf(Delegate.GPU, Delegate.CPU)
            }
            for (delegate in delegates) {
                val baseOptions = buildBaseOptions(delegate) ?: return@withContext null
                var landmarker: FaceLandmarker? = null
                var mpImage: MPImage? = null
                // Copy to a scratch ARGB_8888 bitmap because MPImage.close() recycles its backing Bitmap.
                var scratchBitmap: Bitmap? = null
                try {
                    scratchBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext null
                    val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(baseOptions)
                        .setRunningMode(RunningMode.IMAGE)
                        .setNumFaces(1)
                        .setMinFaceDetectionConfidence(MIN_CONFIDENCE)
                        .setMinFacePresenceConfidence(MIN_CONFIDENCE)
                        .setMinTrackingConfidence(MIN_CONFIDENCE)
                        .build()

                    landmarker = FaceLandmarker.createFromOptions(appContext, options)
                    mpImage = BitmapImageBuilder(scratchBitmap).build()
                    scratchBitmap = null
                    val result = landmarker.detect(mpImage)
                    val face = result.faceLandmarks().firstOrNull() ?: return@withContext null
                    if (face.size < MIN_LANDMARK_COUNT) return@withContext null
                    return@withContext face.map { lm ->
                        NormalizedFaceLandmark(x = lm.x(), y = lm.y(), z = lm.z())
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (delegate == Delegate.GPU) {
                        gpuDelegateFailed = true
                    }
                } finally {
                    runCatching { mpImage?.close() }
                    if (scratchBitmap != null && !scratchBitmap.isRecycled) {
                        scratchBitmap.recycle()
                    }
                    runCatching { landmarker?.close() }
                }
            }
            null
        }

    private fun buildBaseOptions(delegate: Delegate): BaseOptions? {
        val verifiedFile = resolveDownloadedTaskFile()
        if (verifiedFile != null) {
            return runCatching {
                val bytes = verifiedFile.readBytes()
                val buffer = ByteBuffer.allocateDirect(bytes.size).apply {
                    put(bytes)
                    rewind()
                }
                BaseOptions.builder()
                    .setModelAssetBuffer(buffer)
                    .setDelegate(delegate)
                    .build()
            }.getOrNull()
        }
        if (hasBundledAsset()) {
            return runCatching {
                BaseOptions.builder()
                    .setModelAssetPath(ASSET_NAME)
                    .setDelegate(delegate)
                    .build()
            }.getOrNull()
        }
        return null
    }

    private fun resolveDownloadedTaskFile(): File? =
        modelManager.resolveVerifiedModelFile(ModelKind.FACE_LANDMARKER, verifyChecksum = true)

    private fun hasBundledAsset(): Boolean =
        runCatching {
            appContext.assets.openFd(ASSET_NAME).use { }
            true
        }.getOrElse {
            runCatching {
                appContext.assets.open(ASSET_NAME).use { }
                true
            }.getOrDefault(false)
        }

    companion object {
        const val ASSET_NAME = "face_landmarker.task"
        private const val MIN_CONFIDENCE = 0.5f
        private const val MIN_LANDMARK_COUNT = 468

        @Volatile
        private var gpuDelegateFailed = false
    }
}
