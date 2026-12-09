package com.fitfolio.core.ml.mirror

import android.content.Context
import android.graphics.Bitmap
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * On-device MediaPipe `PoseLandmarker` implementation verifying head-to-shoe full-body framing
 * for Live Mirror Check mode. Gracefully returns unavailable/fallback when `pose_landmarker_lite.task`
 * is absent or when MediaPipe native libraries are missing on JVM.
 */
@Singleton
class MediaPipePoseFramingDetector @Inject constructor(
    @ApplicationContext context: Context,
    private val modelManager: ModelManager,
) : PoseFramingDetector {

    private val appContext: Context = context.applicationContext

    override fun isAvailable(): Boolean =
        resolveModelFile() != null || findBundledAssetName() != null

    override suspend fun assessFraming(bitmap: Bitmap): PoseFramingAssessment =
        withContext(Dispatchers.Default) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                return@withContext PoseFramingAssessment(
                    isFullBodyVisible = false,
                    confidence = 0f,
                    stabilityProgress = 0f,
                    message = "Invalid camera frame",
                )
            }
            if (!isAvailable()) {
                return@withContext PoseFramingAssessment(
                    isFullBodyVisible = false,
                    confidence = 0f,
                    stabilityProgress = 0f,
                    message = "Pose landmarker weights unavailable",
                )
            }

            val delegates = if (gpuDelegateFailed) listOf(Delegate.CPU) else listOf(Delegate.GPU, Delegate.CPU)
            for (delegate in delegates) {
                val baseOptions = buildBaseOptions(delegate) ?: return@withContext PoseFramingAssessment(
                    isFullBodyVisible = false,
                    confidence = 0f,
                    stabilityProgress = 0f,
                    message = "Pose landmarker model could not be opened",
                )
                var landmarker: PoseLandmarker? = null
                var mpImage: MPImage? = null
                var scratchBitmap: Bitmap? = null
                try {
                    scratchBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        ?: return@withContext PoseFramingAssessment(false, 0f, 0f, "Frame copy failed")
                    val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                        .setBaseOptions(baseOptions)
                        .setRunningMode(RunningMode.IMAGE)
                        .setNumPoses(1)
                        .setMinPoseDetectionConfidence(MIN_CONFIDENCE)
                        .setMinPosePresenceConfidence(MIN_CONFIDENCE)
                        .setMinTrackingConfidence(MIN_CONFIDENCE)
                        .build()
                    landmarker = PoseLandmarker.createFromOptions(appContext, options)
                    mpImage = BitmapImageBuilder(scratchBitmap).build()
                    scratchBitmap = null

                    val result = landmarker.detect(mpImage)
                    val rawPose = result.landmarks().firstOrNull().orEmpty()
                    val points = rawPose.map { lm ->
                        val vis = if (lm.visibility().isPresent) lm.visibility().get() else 1.0f
                        PosePoint(x = lm.x(), y = lm.y(), visibility = vis)
                    }
                    return@withContext evaluateFullBodyFraming(points)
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
            PoseFramingAssessment(
                isFullBodyVisible = false,
                confidence = 0f,
                stabilityProgress = 0f,
                message = "Pose detection unavailable on this device",
            )
        }

    private fun resolveModelFile(): File? {
        val spec = ModelCatalog.POSE_LANDMARKER
        return modelManager.resolveVerifiedModelFile(
            kind = ModelKind.POSE_LANDMARKER,
            verifyChecksum = spec.isChecksumVerified,
        )
    }

    private fun findBundledAssetName(): String? {
        for (candidate in BUNDLED_ASSET_CANDIDATES) {
            val exists = runCatching {
                appContext.assets.openFd(candidate).use { }
                true
            }.getOrElse {
                runCatching {
                    appContext.assets.open(candidate).use { }
                    true
                }.getOrDefault(false)
            }
            if (exists) return candidate
        }
        return null
    }

    private fun buildBaseOptions(delegate: Delegate): BaseOptions? {
        val file = resolveModelFile()
        if (file != null) {
            return runCatching {
                val bytes = file.readBytes()
                val buf = ByteBuffer.allocateDirect(bytes.size).apply {
                    put(bytes)
                    rewind()
                }
                BaseOptions.builder()
                    .setModelAssetBuffer(buf)
                    .setDelegate(delegate)
                    .build()
            }.getOrNull()
        }
        val asset = findBundledAssetName() ?: return null
        return runCatching {
            BaseOptions.builder()
                .setModelAssetPath(asset)
                .setDelegate(delegate)
                .build()
        }.getOrNull()
    }

    data class PosePoint(
        val x: Float,
        val y: Float,
        val visibility: Float = 1.0f,
    )

    companion object {
        private const val MIN_CONFIDENCE = 0.5f
        private const val MIN_POSE_LANDMARKS = 29
        private val BUNDLED_ASSET_CANDIDATES = listOf(
            "pose_landmarker_lite.task",
            "models/pose_landmarker_lite.task",
        )

        // Canonical MediaPipe BlazePose 33-point indices
        private const val IDX_LEFT_SHOULDER = 11
        private const val IDX_RIGHT_SHOULDER = 12
        private const val IDX_LEFT_HIP = 23
        private const val IDX_RIGHT_HIP = 24
        private const val IDX_LEFT_ANKLE = 27
        private const val IDX_RIGHT_ANKLE = 28

        @Volatile
        private var gpuDelegateFailed = false

        internal fun evaluateFullBodyFraming(landmarks: List<PosePoint>): PoseFramingAssessment {
            if (landmarks.size < MIN_POSE_LANDMARKS) {
                return PoseFramingAssessment(
                    isFullBodyVisible = false,
                    confidence = 0f,
                    stabilityProgress = 0f,
                    message = "Step back so your full outfit (shoulders to shoes) is visible",
                )
            }

            val ls = landmarks[IDX_LEFT_SHOULDER]
            val rs = landmarks[IDX_RIGHT_SHOULDER]
            val lh = landmarks[IDX_LEFT_HIP]
            val rh = landmarks[IDX_RIGHT_HIP]
            val la = landmarks[IDX_LEFT_ANKLE]
            val ra = landmarks[IDX_RIGHT_ANKLE]

            val shoulderConf = (ls.visibility + rs.visibility) * 0.5f
            val hipConf = (lh.visibility + rh.visibility) * 0.5f
            val ankleConf = maxOf(la.visibility, ra.visibility)
            val confidence = min(shoulderConf, min(hipConf, ankleConf)).coerceIn(0f, 1f)

            val shoulderInFrame = shoulderConf >= 0.45f &&
                min(ls.y, rs.y) in 0.02f..0.60f
            val hipInFrame = hipConf >= 0.45f &&
                (lh.y + rh.y) * 0.5f in 0.25f..0.85f
            val bestAnkleY = if (la.visibility >= ra.visibility) la.y else ra.y
            val ankleInFrame = ankleConf >= 0.40f &&
                bestAnkleY in 0.50f..0.98f

            val horizontallyCentered = listOf(ls, rs, lh, rh).all { it.x in 0.05f..0.95f }

            val visible = shoulderInFrame && hipInFrame && ankleInFrame && horizontallyCentered
            val message = when {
                visible -> "Full outfit framed cleanly"
                !ankleInFrame -> "Step back so your footwear and ankles fit in the mirror frame"
                !shoulderInFrame -> "Adjust distance so your shoulders and top are fully visible"
                !horizontallyCentered -> "Center yourself in the mirror frame"
                else -> "Hold steady with full outfit visible"
            }
            val progress = when {
                visible -> 1.0f
                shoulderInFrame && hipInFrame -> 0.6f
                else -> 0.2f
            }
            return PoseFramingAssessment(
                isFullBodyVisible = visible,
                confidence = confidence,
                stabilityProgress = progress,
                message = message,
            )
        }
    }
}
