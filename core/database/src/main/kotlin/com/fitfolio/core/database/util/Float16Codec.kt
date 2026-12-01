package com.fitfolio.core.database.util

import kotlin.math.sqrt

/**
 * Pure-Kotlin IEEE-754 binary16 (float16, little-endian) encoder/decoder for
 * 768-dimensional `Marqo-FashionSigLIP` embeddings stored as 1536-byte Room BLOBs,
 * plus L2 normalization and cosine similarity utilities.
 * Works across all API levels (minSdk 24+) and JVM host tests without `android.util.Half`.
 */
object Float16Codec {
    const val EMBEDDING_DIMENSIONS = 768
    const val EMBEDDING_BYTE_SIZE = EMBEDDING_DIMENSIONS * 2

    fun encodeEmbedding(vector: FloatArray): ByteArray {
        require(vector.size == EMBEDDING_DIMENSIONS) {
            "Expected $EMBEDDING_DIMENSIONS-dim embedding, got ${vector.size}"
        }
        return encode(vector)
    }

    fun decodeEmbedding(bytes: ByteArray): FloatArray {
        require(bytes.size == EMBEDDING_BYTE_SIZE) {
            "Expected $EMBEDDING_BYTE_SIZE-byte float16 embedding, got ${bytes.size}"
        }
        return decode(bytes)
    }

    /**
     * Returns an L2-normalized copy of [vector] using double-precision accumulation.
     * Returns an all-zero array of the same length when [vector] has zero L2 norm.
     */
    fun l2Normalize(vector: FloatArray): FloatArray {
        if (vector.isEmpty()) return FloatArray(0)
        var sumSq = 0.0
        for (value in vector) {
            require(value.isFinite()) { "Cannot L2-normalize non-finite embedding value: $value" }
            val d = value.toDouble()
            sumSq += d * d
        }
        if (sumSq <= 0.0) {
            return FloatArray(vector.size)
        }
        val invNorm = 1.0 / sqrt(sumSq)
        return FloatArray(vector.size) { index ->
            (vector[index].toDouble() * invNorm).toFloat()
        }
    }

    /**
     * Computes cosine similarity in `[-1f, 1f]` between equal-length vectors [a] and [b].
     * Returns `0f` when vectors are empty or either has zero L2 norm.
     */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) {
            "Vectors must have equal length for cosine similarity (${a.size} != ${b.size})"
        }
        if (a.isEmpty()) return 0f
        var dot = 0.0
        var normASq = 0.0
        var normBSq = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            require(av.isFinite() && bv.isFinite()) {
                "Non-finite value at index $i during cosine similarity"
            }
            dot += av * bv
            normASq += av * av
            normBSq += bv * bv
        }
        if (normASq <= 0.0 || normBSq <= 0.0) return 0f
        val similarity = dot / (sqrt(normASq) * sqrt(normBSq))
        return similarity.coerceIn(-1.0, 1.0).toFloat()
    }

    fun encode(values: FloatArray): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val h = floatToHalfBits(values[i])
            out[i * 2] = (h and 0xFF).toByte()
            out[i * 2 + 1] = ((h ushr 8) and 0xFF).toByte()
        }
        return out
    }

    fun decode(bytes: ByteArray): FloatArray {
        require(bytes.size % 2 == 0) {
            "Float16 byte array length must be even, got ${bytes.size}"
        }
        val out = FloatArray(bytes.size / 2)
        for (i in out.indices) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt() and 0xFF
            out[i] = halfBitsToFloat(lo or (hi shl 8))
        }
        return out
    }

    internal fun floatToHalfBits(value: Float): Int {
        val fBits = value.toRawBits()
        val sign = (fBits ushr 16) and 0x8000
        var valBits = (fBits and 0x7FFFFFFF) + 0x1000

        if (valBits >= 0x47800000) {
            if ((fBits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) {
                    return sign or 0x7C00
                }
                return sign or 0x7C00 or ((fBits and 0x007FFFFF) ushr 13)
            }
            return sign or 0x7BFF
        }
        if (valBits >= 0x38800000) {
            return sign or ((valBits - 0x38000000) ushr 13)
        }
        if (valBits < 0x33000000) {
            return sign
        }
        valBits = (fBits and 0x7FFFFFFF) ushr 23
        val mantissa = ((fBits and 0x007FFFFF) or 0x00800000) + (0x00800000 ushr (valBits - 102))
        return sign or (mantissa ushr (126 - valBits))
    }

    internal fun halfBitsToFloat(halfBits: Int): Float {
        var mant = halfBits and 0x03FF
        var exp = halfBits and 0x7C00
        if (exp == 0x7C00) {
            exp = 0x3FC00
        } else if (exp != 0) {
            exp += 0x1C000
            if (mant == 0 && exp > 0x1C400) {
                val bits = ((halfBits and 0x8000) shl 16) or (exp shl 13) or 0x03FF
                return Float.fromBits(bits)
            }
        } else if (mant != 0) {
            exp = 0x1C400
            do {
                mant = mant shl 1
                exp -= 0x400
            } while ((mant and 0x0400) == 0)
            mant = mant and 0x03FF
        }
        val bits = ((halfBits and 0x8000) shl 16) or ((exp or mant) shl 13)
        return Float.fromBits(bits)
    }
}
