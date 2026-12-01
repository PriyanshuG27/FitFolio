package com.fitfolio.core.database.util

import com.fitfolio.core.model.UserTasteModelState
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Little-endian IEEE-754 float32 codec for persisting [UserTasteModelState] weights (`theta_blob`)
 * and inverse covariance matrix (`cov_inv_blob`) in Room BLOB columns and validating backups.
 */
object TasteModelBlobCodec {
    const val FEATURE_DIM: Int = UserTasteModelState.FEATURE_DIM
    const val COV_INV_ELEMENTS: Int = FEATURE_DIM * FEATURE_DIM
    const val THETA_BYTE_SIZE: Int = FEATURE_DIM * Float.SIZE_BYTES
    const val COV_INV_BYTE_SIZE: Int = COV_INV_ELEMENTS * Float.SIZE_BYTES

    fun encodeWeights(weights: FloatArray): ByteArray =
        encodeFloat32Array(weights, FEATURE_DIM, "theta_blob")

    fun encodeCovInv(covInv: FloatArray): ByteArray =
        encodeFloat32Array(covInv, COV_INV_ELEMENTS, "cov_inv_blob")

    fun decodeWeights(bytes: ByteArray): FloatArray =
        decodeFloat32Array(bytes, FEATURE_DIM, "theta_blob")

    fun decodeCovInv(bytes: ByteArray): FloatArray =
        decodeFloat32Array(bytes, COV_INV_ELEMENTS, "cov_inv_blob")

    private fun encodeFloat32Array(
        values: FloatArray,
        expectedElementCount: Int,
        fieldName: String,
    ): ByteArray {
        require(values.size == expectedElementCount) {
            "$fieldName requires $expectedElementCount float32 elements, got ${values.size}"
        }
        val buffer = ByteBuffer
            .allocate(expectedElementCount * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (index in values.indices) {
            val value = values[index]
            require(value.isFinite()) {
                "$fieldName contains non-finite float32 at index $index: $value"
            }
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    private fun decodeFloat32Array(
        bytes: ByteArray,
        expectedElementCount: Int,
        fieldName: String,
    ): FloatArray {
        val expectedByteSize = expectedElementCount * Float.SIZE_BYTES
        require(bytes.size == expectedByteSize) {
            "$fieldName requires $expectedByteSize bytes, got ${bytes.size}"
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(expectedElementCount) { index ->
            val value = buffer.getFloat()
            require(value.isFinite()) {
                "$fieldName contains non-finite float32 at index $index: $value"
            }
            value
        }
    }
}
