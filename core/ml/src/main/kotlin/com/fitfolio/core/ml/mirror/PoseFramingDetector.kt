package com.fitfolio.core.ml.mirror

import android.graphics.Bitmap

data class PoseFramingAssessment(
    val isFullBodyVisible: Boolean,
    val confidence: Float,
    val stabilityProgress: Float = 0f,
    val message: String = "",
)

/**
 * On-device full-body framing check for Live Mirror Check mode.
 */
interface PoseFramingDetector {
    fun isAvailable(): Boolean
    suspend fun assessFraming(bitmap: Bitmap): PoseFramingAssessment

    object NoOp : PoseFramingDetector {
        override fun isAvailable(): Boolean = false
        override suspend fun assessFraming(bitmap: Bitmap): PoseFramingAssessment =
            PoseFramingAssessment(
                isFullBodyVisible = true,
                confidence = 1f,
                stabilityProgress = 1f,
                message = "Framing bypassed",
            )
    }
}
