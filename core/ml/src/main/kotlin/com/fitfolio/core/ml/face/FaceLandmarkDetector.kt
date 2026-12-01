package com.fitfolio.core.ml.face

import android.graphics.Bitmap

/**
 * Normalized 3D facial landmark returned by MediaPipe FaceLandmarker (`x, y` in `[0f, 1f]`).
 */
data class NormalizedFaceLandmark(
    val x: Float,
    val y: Float,
    val z: Float = 0f,
)

/**
 * Abstraction for MediaPipe `FaceLandmarker` (478 3D landmarks) so Robolectric/JVM host tests
 * never load native JNI `.so` binaries unless explicitly testing the MediaPipe wrapper.
 */
interface FaceLandmarkDetector {
    /**
     * Returns true when a verified `face_landmarker.task` model is available on disk or in assets.
     */
    fun isAvailable(): Boolean = true

    /**
     * Detects 478 normalized 3D landmarks from an upright ARGB [bitmap], or returns `null` when
     * no face is detected or the model cannot run. Callers own [bitmap] lifecycle.
     */
    suspend fun detectLandmarks(bitmap: Bitmap): List<NormalizedFaceLandmark>?
}
