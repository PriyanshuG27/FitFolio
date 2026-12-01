package com.fitfolio.core.ml.neural

import com.fitfolio.core.database.util.Float16Codec

data class VictorRawOutput(
    val compatScore: Float,
    val mismatchProbs: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VictorRawOutput) return false
        return compatScore == other.compatScore && mismatchProbs.contentEquals(other.mismatchProbs)
    }

    override fun hashCode(): Int = 31 * compatScore.hashCode() + mismatchProbs.contentHashCode()
}

/**
 * Backend abstraction over LiteRT 2.4.0 `CompiledModel` for VICTOR[MTL] compatibility & MID inference.
 * Allows Robolectric/JVM unit tests to exercise scoring and dimension/fallback guards without native `.so`.
 */
interface VictorHeadBackend : AutoCloseable {
    val isLoaded: Boolean
    val expectedEmbeddingDim: Int
        get() = Float16Codec.EMBEDDING_DIMENSIONS

    fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput?

    override fun close() {}
}
