package com.fitfolio.core.ml.face

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.fitfolio.core.ml.capture.BitmapExifDecoder
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.UserColorProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FaceScanOutcome {
    data class Success(
        val profile: FaceUndertoneProfile,
        val colorProfiles: List<UserColorProfile>,
    ) : FaceScanOutcome

    data object NoFaceDetected : FaceScanOutcome
    data object ModelUnavailable : FaceScanOutcome
    data class Error(val message: String) : FaceScanOutcome
}

/**
 * Privacy-enforcing ephemeral selfie face-scan processor:
 * - Decodes & analyzes raw selfie images strictly in RAM (NEVER writes to `filesDir`, `cutouts/`,
 *   or gallery).
 * - Recycles all decoded/working [Bitmap] instances in `finally`.
 * - Immediately deletes any owned `cacheDir/camera_temp/` source URI in `finally`.
 */
@Singleton
class EphemeralFaceScanProcessor internal constructor(
    private val context: Context,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val faceLandmarkDetector: FaceLandmarkDetector,
    private val clockMs: () -> Long,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        cameraTempFileHelper: CameraTempFileHelper,
        faceLandmarkDetector: FaceLandmarkDetector,
    ) : this(
        context = context.applicationContext,
        cameraTempFileHelper = cameraTempFileHelper,
        faceLandmarkDetector = faceLandmarkDetector,
        clockMs = System::currentTimeMillis,
    )

    private val scanMutex = Mutex()

    suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            var uprightBitmap: Bitmap? = null
            try {
                if (!faceLandmarkDetector.isAvailable()) {
                    return@withContext FaceScanOutcome.ModelUnavailable
                }
                uprightBitmap = BitmapExifDecoder.decodeScaledUprightBitmap(
                    context = context,
                    sourceUri = sourceUri,
                    maxDimensionPx = MAX_SELFIE_DIMENSION_PX,
                    onError = { msg -> IllegalStateException(msg) },
                )
                analyzeInternal(uprightBitmap)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                FaceScanOutcome.Error(t.message ?: "Face scan failed")
            } finally {
                if (uprightBitmap != null && !uprightBitmap.isRecycled) {
                    uprightBitmap.recycle()
                }
                cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
            }
        }
    }

    suspend fun analyzeBitmapEphemerally(
        bitmap: Bitmap,
        recycleInput: Boolean = true,
    ): FaceScanOutcome = scanMutex.withLock {
        withContext(Dispatchers.Default) {
            try {
                if (!faceLandmarkDetector.isAvailable()) {
                    return@withContext FaceScanOutcome.ModelUnavailable
                }
                analyzeInternal(bitmap)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                FaceScanOutcome.Error(t.message ?: "Face scan failed")
            } finally {
                if (recycleInput && !bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    private suspend fun analyzeInternal(bitmap: Bitmap): FaceScanOutcome {
        val landmarks = faceLandmarkDetector.detectLandmarks(bitmap)
            ?: return FaceScanOutcome.NoFaceDetected
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return FaceScanOutcome.NoFaceDetected

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val analysis = CielabFaceSkinAnalyzer.analyze(
            pixelsArgb = pixels,
            width = width,
            height = height,
            landmarks = landmarks,
        ) ?: return FaceScanOutcome.NoFaceDetected

        return FaceScanOutcome.Success(
            profile = analysis.profile,
            colorProfiles = analysis.colorProfiles,
        )
    }

    companion object {
        const val MAX_SELFIE_DIMENSION_PX = 1024
    }
}
