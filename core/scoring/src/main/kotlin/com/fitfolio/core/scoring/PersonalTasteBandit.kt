package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorGroup
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserTasteModelState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin 48-dimensional contextual LinUCB personal taste bandit over projected
 * `Marqo-FashionSigLIP` visual embeddings, occasion/weather context, fit/layering,
 * and color/pattern/formality descriptors.
 *
 * Uses a deterministic Rademacher random projection (`768 -> 16`), Sherman-Morrison
 * rank-1 covariance inverse updates with exponential forgetting + congruence diagonal
 * capping, and zero-allocation hot-path feature assembly for `< 30 ms` combinatorial evaluation.
 */
object PersonalTasteBandit {
    const val FEATURE_DIM: Int = UserTasteModelState.FEATURE_DIM
    const val EMBEDDING_DIM: Int = 768
    const val EMBEDDING_BYTE_SIZE: Int = EMBEDDING_DIM * 2
    const val PROJECTED_VISUAL_DIM: Int = 16
    const val VISUAL_CONTRAST_DIM: Int = 8
    const val VISUAL_SUMMARY_DIM: Int = PROJECTED_VISUAL_DIM + VISUAL_CONTRAST_DIM

    const val DEFAULT_LAMBDA: Double = UserTasteModelState.DEFAULT_LAMBDA
    const val DEFAULT_FORGETTING_FACTOR: Double = 0.995
    const val DEFAULT_LINUCB_ALPHA: Double = 0.25
    const val MAX_BANDIT_PERSONAL_WEIGHT: Double = 0.60
    const val BANDIT_RAMP_UPDATES: Double = 25.0

    const val UNCERTAINTY_RULE_FLOOR: Double = TasteGraphEngine.UNTRIED_RULE_FLOOR
    const val MIN_REWARD: Double = -2.0
    const val MAX_REWARD: Double = 2.0
    const val MIN_COV_INV_DIAG: Double = 1e-6

    private const val LATENT_TANH_SCALE: Double = 1.5
    private const val PROJECTION_SEED: Long = 0x5F3759DF1234ABCDL
    private const val SPLITMIX_GAMMA: Long = -7046029254386353131L // 0x9E3779B97F4A7C15
    private const val SPLITMIX_MUL1: Long = -4658895280553007687L // 0xBF58476D1CE4E5B9
    private const val SPLITMIX_MUL2: Long = -7723592293110705685L // 0x94D049BB133111EB

    // Segment offsets in the 48-dim feature vector
    private const val IDX_CONTRAST_START: Int = PROJECTED_VISUAL_DIM // 16
    private const val IDX_CONTEXT_START: Int = VISUAL_SUMMARY_DIM // 24
    private const val IDX_TEMP_TIER: Int = 29
    private const val IDX_IS_RAINY: Int = 30
    private const val IDX_UPPER_FIT_START: Int = 31
    private const val IDX_BOTTOM_FIT_START: Int = 35
    private const val IDX_HAS_LAYER: Int = 39
    private const val IDX_COLOR_GROUP_START: Int = 40
    private const val IDX_HAS_SUBTLE: Int = 44
    private const val IDX_HAS_BUSY: Int = 45
    private const val IDX_MEAN_FORMALITY: Int = 46
    private const val IDX_LIGHTNESS_CONTRAST: Int = 47

    /**
     * Deterministic `16 x 768` scaled Rademacher random projection matrix (`+-1 / sqrt(16)`),
     * generated via SplitMix64 with a fixed seed in pure Kotlin.
     */
    internal val projectionMatrix: Array<FloatArray> = buildProjectionMatrix()

    private fun buildProjectionMatrix(): Array<FloatArray> {
        val scale = (1.0 / sqrt(PROJECTED_VISUAL_DIM.toDouble())).toFloat()
        var z = PROJECTION_SEED
        return Array(PROJECTED_VISUAL_DIM) {
            FloatArray(EMBEDDING_DIM) {
                z += SPLITMIX_GAMMA
                var x = z
                x = (x xor (x ushr 30)) * SPLITMIX_MUL1
                x = (x xor (x ushr 27)) * SPLITMIX_MUL2
                x = x xor (x ushr 31)
                if ((x ushr 63) == 0L) scale else -scale
            }
        }
    }

    /**
     * Pure-Kotlin little-endian IEEE-754 binary16 decoder for a 1536-byte 768-dim embedding.
     * Returns `null` if byte length != 1536, any decoded value is non-finite, or L2 norm is 0.
     */
    fun decodeEmbeddingFp16(bytes: ByteArray): FloatArray? {
        if (bytes.size != EMBEDDING_BYTE_SIZE) return null
        val out = FloatArray(EMBEDDING_DIM)
        return if (decodeEmbeddingFp16Into(bytes, out)) out else null
    }

    /**
     * Decodes [bytes] (1536 bytes) into [dst768] and L2-normalizes in-place.
     * Returns `false` if invalid length, non-finite values, or zero L2 norm.
     */
    internal fun decodeEmbeddingFp16Into(bytes: ByteArray, dst768: FloatArray): Boolean {
        if (bytes.size != EMBEDDING_BYTE_SIZE || dst768.size != EMBEDDING_DIM) return false
        var sumSq = 0.0
        for (i in 0 until EMBEDDING_DIM) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt() and 0xFF
            val value = halfBitsToFloat(lo or (hi shl 8))
            if (!value.isFinite()) return false
            dst768[i] = value
            val d = value.toDouble()
            sumSq += d * d
        }
        if (sumSq <= 0.0) return false
        val invNorm = (1.0 / sqrt(sumSq)).toFloat()
        for (i in 0 until EMBEDDING_DIM) {
            dst768[i] *= invNorm
        }
        return true
    }

    /**
     * Converts a 16-bit IEEE-754 binary16 bit pattern to IEEE-754 binary32 [Float].
     */
    internal fun halfBitsToFloat(halfBits: Int): Float {
        val sign = (halfBits and 0x8000) shl 16
        val exp = (halfBits ushr 10) and 0x1F
        val mant = halfBits and 0x03FF
        return when (exp) {
            0 -> {
                if (mant == 0) {
                    Float.fromBits(sign)
                } else {
                    var m = mant
                    var e = 113 // 127 - 14
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    m = m and 0x03FF
                    Float.fromBits(sign or (e shl 23) or (m shl 13))
                }
            }
            0x1F -> Float.fromBits(sign or 0x7F800000 or (mant shl 13))
            else -> Float.fromBits(sign or ((exp + 112) shl 23) or (mant shl 13))
        }
    }

    /**
     * Returns an L2-normalized copy of [vector] (or all-zero copy if norm is zero).
     */
    fun l2Normalize(vector: FloatArray): FloatArray {
        val copy = vector.copyOf()
        l2NormalizeInPlace(copy)
        return copy
    }

    /**
     * L2-normalizes [vector] in-place; leaves all zeros if L2 norm <= 0.
     * Returns `true` if norm > 0, `false` otherwise.
     */
    internal fun l2NormalizeInPlace(vector: FloatArray): Boolean {
        var sumSq = 0.0
        for (i in vector.indices) {
            val v = vector[i].toDouble()
            if (!v.isFinite()) return false
            sumSq += v * v
        }
        if (sumSq <= 0.0) return false
        val invNorm = (1.0 / sqrt(sumSq)).toFloat()
        for (i in vector.indices) {
            vector[i] *= invNorm
        }
        return true
    }

    /**
     * Decodes a garment's 1536-byte float16 embedding, L2-normalizes it in 768-dim space,
     * projects it via the deterministic `16 x 768` Rademacher matrix, and L2-normalizes
     * the resulting 16-dim vector. Returns `null` if absent or invalid.
     */
    fun projectEmbedding(embedding: GarmentEmbedding?): FloatArray? {
        if (embedding == null) return null
        return projectEmbeddingInto(embedding, FloatArray(EMBEDDING_DIM))
    }

    internal fun projectEmbeddingInto(embedding: GarmentEmbedding?, scratch768: FloatArray): FloatArray? {
        if (embedding == null) return null
        if (!decodeEmbeddingFp16Into(embedding.vectorFp16, scratch768)) return null
        val projected = FloatArray(PROJECTED_VISUAL_DIM)
        val matrix = projectionMatrix
        var normSq = 0.0
        for (r in 0 until PROJECTED_VISUAL_DIM) {
            val row = matrix[r]
            var acc = 0.0
            for (c in 0 until EMBEDDING_DIM) {
                acc += row[c].toDouble() * scratch768[c].toDouble()
            }
            val p = acc.toFloat()
            projected[r] = p
            normSq += p.toDouble() * p.toDouble()
        }
        if (normSq <= 1e-12) return null
        val invNorm = (1.0 / sqrt(normSq)).toFloat()
        for (r in 0 until PROJECTED_VISUAL_DIM) {
            projected[r] *= invNorm
        }
        return projected
    }

    /**
     * Extracts the 48-dimensional L2-normalized LinUCB feature vector for a 2-piece outfit tuple and context.
     */
    fun extractFeatures(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        context: ScoringContext,
    ): FloatArray = extractFeatures(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        accessory = null,
        context = context,
    )

    fun extractFeatures(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
    ): FloatArray {
        val out = FloatArray(FEATURE_DIM)
        extractFeaturesInto(
            out = out,
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            context = context,
        )
        return out
    }

    /**
     * Extracts the 48-dimensional L2-normalized LinUCB feature vector for a 1-piece outfit tuple and context.
     */
    fun extractOnePieceFeatures(
        onePiece: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
        context: ScoringContext,
    ): FloatArray {
        val out = FloatArray(FEATURE_DIM)
        extractOnePieceFeaturesInto(
            out = out,
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            context = context,
        )
        return out
    }

    fun extractFeatures(
        outfit: OutfitCandidate,
        context: ScoringContext,
    ): FloatArray {
        val out = FloatArray(FEATURE_DIM)
        extractFeaturesInto(out = out, outfit = outfit, context = context)
        return out
    }

    /**
     * Populates caller-provided [out] (`size == 48`) with the L2-normalized LinUCB feature vector.
     */
    fun extractFeaturesInto(
        out: FloatArray,
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        context: ScoringContext,
    ) {
        extractFeaturesInto(
            out = out,
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = null,
            context = context,
        )
    }

    fun extractFeaturesInto(
        out: FloatArray,
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
    ) {
        val embeddings = context.embeddingsByGarmentId
        val topVec: FloatArray?
        val bottomVec: FloatArray?
        val footwearVec: FloatArray?
        val layerVec: FloatArray?
        val accessoryVec: FloatArray?
        if (embeddings.isEmpty()) {
            topVec = null
            bottomVec = null
            footwearVec = null
            layerVec = null
            accessoryVec = null
        } else {
            val scratch768 = FloatArray(EMBEDDING_DIM)
            topVec = projectEmbeddingInto(embeddings[top.id], scratch768)
            bottomVec = projectEmbeddingInto(embeddings[bottom.id], scratch768)
            footwearVec = projectEmbeddingInto(embeddings[footwear.id], scratch768)
            layerVec = if (layer != null) projectEmbeddingInto(embeddings[layer.id], scratch768) else null
            accessoryVec = if (accessory != null) projectEmbeddingInto(embeddings[accessory.id], scratch768) else null
        }
        if (accessory == null) {
            assembleTwoPieceCoreFeaturesInto(
                out = out,
                top = top,
                bottom = bottom,
                footwear = footwear,
                layer = layer,
                topVec = topVec,
                bottomVec = bottomVec,
                footwearVec = footwearVec,
                layerVec = layerVec,
                lane = context.lane,
                tempC = context.weather.tempC,
                precipProb = context.weather.precipProb,
            )
        } else {
            assembleExtendedFeaturesInto(
                out = out,
                top = top,
                bottom = bottom,
                onePiece = null,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                topVec = topVec,
                bottomVec = bottomVec,
                onePieceVec = null,
                footwearVec = footwearVec,
                layerVec = layerVec,
                accessoryVec = accessoryVec,
                lane = context.lane,
                tempC = context.weather.tempC,
                precipProb = context.weather.precipProb,
            )
        }
    }

    fun extractOnePieceFeaturesInto(
        out: FloatArray,
        onePiece: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
        context: ScoringContext,
    ) {
        val embeddings = context.embeddingsByGarmentId
        val onePieceVec: FloatArray?
        val footwearVec: FloatArray?
        val layerVec: FloatArray?
        val accessoryVec: FloatArray?
        if (embeddings.isEmpty()) {
            onePieceVec = null
            footwearVec = null
            layerVec = null
            accessoryVec = null
        } else {
            val scratch768 = FloatArray(EMBEDDING_DIM)
            onePieceVec = projectEmbeddingInto(embeddings[onePiece.id], scratch768)
            footwearVec = projectEmbeddingInto(embeddings[footwear.id], scratch768)
            layerVec = if (layer != null) projectEmbeddingInto(embeddings[layer.id], scratch768) else null
            accessoryVec = if (accessory != null) projectEmbeddingInto(embeddings[accessory.id], scratch768) else null
        }
        assembleExtendedFeaturesInto(
            out = out,
            top = null,
            bottom = null,
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            topVec = null,
            bottomVec = null,
            onePieceVec = onePieceVec,
            footwearVec = footwearVec,
            layerVec = layerVec,
            accessoryVec = accessoryVec,
            lane = context.lane,
            tempC = context.weather.tempC,
            precipProb = context.weather.precipProb,
        )
    }

    fun extractFeaturesInto(
        out: FloatArray,
        outfit: OutfitCandidate,
        context: ScoringContext,
    ) {
        val op = outfit.onePiece
        if (op != null) {
            extractOnePieceFeaturesInto(
                out = out,
                onePiece = op,
                footwear = outfit.footwear,
                layer = outfit.layer,
                accessory = outfit.accessory,
                context = context,
            )
        } else {
            extractFeaturesInto(
                out = out,
                top = requireNotNull(outfit.top),
                bottom = requireNotNull(outfit.bottom),
                footwear = outfit.footwear,
                layer = outfit.layer,
                accessory = outfit.accessory,
                context = context,
            )
        }
    }

    /**
     * Pure-Kotlin synthetic Style Quiz feature vector builder requiring zero database garments
     * or vision embeddings, matching dimensions `[24..47]` of [assembleFeaturesInto] 1:1.
     */
    fun extractSyntheticFeatures(
        lane: OccasionLane,
        upperFit: GarmentFit,
        lowerFit: GarmentFit,
        upperColorGroup: ColorGroup,
        lowerColorGroup: ColorGroup,
        accessoryColorGroup: ColorGroup? = null,
        hasLayer: Boolean = false,
        hasSubtlePattern: Boolean = false,
        hasBusyPattern: Boolean = false,
        meanFormality: Double = 3.0,
        lightnessContrast: Double = 0.5,
        tempC: Double = 21.0,
        precipProb: Double = 0.0,
    ): FloatArray {
        val out = FloatArray(FEATURE_DIM)
        assembleNonVisualFeaturesInto(
            out = out,
            lane = lane,
            tempC = tempC,
            precipProb = precipProb,
            upperFit = upperFit,
            lowerFit = lowerFit,
            hasLayer = hasLayer,
            upperColorGroup = upperColorGroup,
            lowerColorGroup = lowerColorGroup,
            accessoryColorGroup = accessoryColorGroup,
            hasSubtle = hasSubtlePattern,
            hasBusy = hasBusyPattern,
            avgFormality = meanFormality.toFloat(),
            lightnessContrast = lightnessContrast.toFloat(),
        )
        l2NormalizeInPlace(out)
        return out
    }

    /** Returns the default 10-card pure-Kotlin Style Quiz archetype deck. */
    fun defaultStyleQuizDeck(): List<StyleQuizArchetype> = StyleQuizSeeder.defaultDeck

    /**
     * Seeds [initialState] from Style Quiz archetype responses purely in memory without
     * inserting fake garments or wear logs into persistence.
     */
    fun seedFromStyleQuiz(
        initialState: UserTasteModelState = UserTasteModelState.initial(),
        responses: Iterable<StyleQuizResponse>,
        forgettingFactor: Double = DEFAULT_FORGETTING_FACTOR,
        lambda: Double = DEFAULT_LAMBDA,
    ): UserTasteModelState {
        var state = initialState
        val scratch = FloatArray(FEATURE_DIM)
        for (response in responses) {
            extractFeaturesInto(scratch, response.archetype.outfit, response.archetype.context)
            state = update(
                state = state,
                features = scratch,
                reward = response.reward,
                forgettingFactor = forgettingFactor,
                lambda = lambda,
            )
        }
        return state
    }

    /**
     * Compact flat fast-path feature assembler for standard 2-piece outfits without accessories,
     * sized for HotSpot C2 inlining across 25,000+ combinatorial evaluations.
     */
    internal fun assembleTwoPieceCoreFeaturesInto(
        out: FloatArray,
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        topVec: FloatArray?,
        bottomVec: FloatArray?,
        footwearVec: FloatArray?,
        layerVec: FloatArray?,
        lane: OccasionLane,
        tempC: Double,
        precipProb: Double,
    ) {
        require(out.size == FEATURE_DIM) {
            "out buffer must have size $FEATURE_DIM, got ${out.size}"
        }
        out.fill(0f)

        val upper = layer ?: top
        val upperVec = if (layer != null) layerVec else topVec

        val hasTop = topVec != null
        val hasBottom = bottomVec != null
        val hasFootwear = footwearVec != null
        val hasLayerVec = layer != null && layerVec != null
        val presentCount = (if (hasTop) 1 else 0) +
            (if (hasBottom) 1 else 0) +
            (if (hasFootwear) 1 else 0) +
            (if (hasLayerVec) 1 else 0)

        if (presentCount > 0) {
            val poolCount = (if (upperVec != null) 1 else 0) +
                (if (hasBottom) 1 else 0) +
                (if (hasFootwear) 1 else 0)
            val invPoolCount = if (poolCount > 0) 1f / poolCount.toFloat() else 0f
            val invPresentCount = 1f / presentCount.toFloat()

            var tbDot = 0f
            var ufDot = 0f
            var tlDot = 0f
            var bfDot = 0f
            var ubDistSq = 0f
            var topDistSq = 0f
            var bottomDistSq = 0f
            var footwearDistSq = 0f
            var layerDistSq = 0f

            for (d in 0 until PROJECTED_VISUAL_DIM) {
                val tv = if (hasTop) topVec[d] else 0f
                val bv = if (hasBottom) bottomVec[d] else 0f
                val fv = if (hasFootwear) footwearVec[d] else 0f
                val lv = if (hasLayerVec) layerVec[d] else 0f
                val uv = if (layer != null) lv else tv

                if (poolCount > 0) {
                    out[d] = (uv + bv + fv) * invPoolCount
                }

                tbDot += tv * bv
                ufDot += uv * fv
                tlDot += tv * lv
                bfDot += bv * fv

                if (upperVec != null && hasBottom) {
                    val diffUb = uv - bv
                    ubDistSq += diffUb * diffUb
                }

                if (presentCount > 1) {
                    val muD = (tv + bv + fv + lv) * invPresentCount
                    if (hasTop) {
                        val diff = tv - muD
                        topDistSq += diff * diff
                    }
                    if (hasBottom) {
                        val diff = bv - muD
                        bottomDistSq += diff * diff
                    }
                    if (hasFootwear) {
                        val diff = fv - muD
                        footwearDistSq += diff * diff
                    }
                    if (hasLayerVec) {
                        val diff = lv - muD
                        layerDistSq += diff * diff
                    }
                }
            }

            out[IDX_CONTRAST_START] = if (hasTop && hasBottom) tbDot.coerceIn(-1f, 1f) else 0f
            out[IDX_CONTRAST_START + 1] = if (upperVec != null && hasFootwear) ufDot.coerceIn(-1f, 1f) else 0f
            out[IDX_CONTRAST_START + 2] = if (hasTop && hasLayerVec) tlDot.coerceIn(-1f, 1f) else 0f
            out[IDX_CONTRAST_START + 3] = if (hasBottom && hasFootwear) bfDot.coerceIn(-1f, 1f) else 0f

            val slotCount = if (layer != null) 4f else 3f
            out[IDX_CONTRAST_START + 4] = presentCount.toFloat() / slotCount

            if (presentCount > 1) {
                out[IDX_CONTRAST_START + 5] =
                    (topDistSq + bottomDistSq + footwearDistSq + layerDistSq) * invPresentCount

                val weightedSpreadSum =
                    (if (hasTop) (top.formality / 5f) * sqrt(topDistSq) else 0f) +
                        (if (hasBottom) (bottom.formality / 5f) * sqrt(bottomDistSq) else 0f) +
                        (if (hasFootwear) (footwear.formality / 5f) * sqrt(footwearDistSq) else 0f) +
                        (if (hasLayerVec) (layer.formality / 5f) * sqrt(layerDistSq) else 0f)
                out[IDX_CONTRAST_START + 7] = weightedSpreadSum * invPresentCount
            }

            out[IDX_CONTRAST_START + 6] =
                if (upperVec != null && hasBottom) sqrt(max(0f, ubDistSq)) else 0f
        }

        out[IDX_CONTEXT_START + lane.ordinal] = 1f
        out[IDX_TEMP_TIER] = when {
            tempC < 16.0 -> -1f
            tempC > 24.0 -> 1f
            else -> 0f
        }
        out[IDX_IS_RAINY] = if (precipProb > 50.0) 1f else 0f

        out[IDX_UPPER_FIT_START + upper.fit.ordinal] = 1f
        out[IDX_BOTTOM_FIT_START + bottom.fit.ordinal] = 1f
        out[IDX_HAS_LAYER] = if (layer != null) 1f else 0f

        out[IDX_COLOR_GROUP_START + upper.primaryColor.group.ordinal] += 0.5f
        out[IDX_COLOR_GROUP_START + bottom.primaryColor.group.ordinal] += 0.5f

        val hasSubtle = top.pattern == GarmentPattern.SUBTLE ||
            bottom.pattern == GarmentPattern.SUBTLE ||
            footwear.pattern == GarmentPattern.SUBTLE ||
            (layer != null && layer.pattern == GarmentPattern.SUBTLE)
        val hasBusy = top.pattern == GarmentPattern.BUSY ||
            bottom.pattern == GarmentPattern.BUSY ||
            footwear.pattern == GarmentPattern.BUSY ||
            (layer != null && layer.pattern == GarmentPattern.BUSY)
        out[IDX_HAS_SUBTLE] = if (hasSubtle) 1f else 0f
        out[IDX_HAS_BUSY] = if (hasBusy) 1f else 0f

        val itemCount = if (layer != null) 4f else 3f
        val sumFormality = top.formality + bottom.formality + footwear.formality + (layer?.formality ?: 0)
        val avgFormality = sumFormality.toFloat() / itemCount
        out[IDX_MEAN_FORMALITY] = ((avgFormality - 1f) / 4f).coerceIn(0f, 1f)
        out[IDX_LIGHTNESS_CONTRAST] = abs(upper.lightnessTier.rank - bottom.lightnessTier.rank) / 2f

        l2NormalizeInPlace(out)
    }

    /**
     * Extended feature assembler handling `ONE_PIECE` and/or `ACCESSORY` outfits.
     */
    internal fun assembleExtendedFeaturesInto(
        out: FloatArray,
        top: Garment?,
        bottom: Garment?,
        onePiece: Garment?,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        topVec: FloatArray?,
        bottomVec: FloatArray?,
        onePieceVec: FloatArray?,
        footwearVec: FloatArray?,
        layerVec: FloatArray?,
        accessoryVec: FloatArray?,
        lane: OccasionLane,
        tempC: Double,
        precipProb: Double,
    ) {
        require(out.size == FEATURE_DIM) {
            "out buffer must have size $FEATURE_DIM, got ${out.size}"
        }
        out.fill(0f)

        val isOnePiece = onePiece != null
        val primaryUpper = onePiece ?: requireNotNull(top)
        val lower = onePiece ?: requireNotNull(bottom)
        val upper = layer ?: primaryUpper
        val primaryUpperVec = if (isOnePiece) onePieceVec else topVec
        val upperVec = if (layer != null) layerVec else primaryUpperVec

        val hasPrimaryUpper = primaryUpperVec != null
        val hasBottom = !isOnePiece && bottomVec != null
        val hasFootwear = footwearVec != null
        val hasLayerVec = layer != null && layerVec != null
        val hasAccessoryVec = accessory != null && accessoryVec != null
        val presentCount = (if (hasPrimaryUpper) 1 else 0) +
            (if (hasBottom) 1 else 0) +
            (if (hasFootwear) 1 else 0) +
            (if (hasLayerVec) 1 else 0) +
            (if (hasAccessoryVec) 1 else 0)

        if (presentCount > 0) {
            val poolCount = if (!isOnePiece) {
                (if (upperVec != null) 1 else 0) +
                    (if (hasBottom) 1 else 0) +
                    (if (hasFootwear) 1 else 0) +
                    (if (hasAccessoryVec) 1 else 0)
            } else {
                (if (upperVec != null) 1 else 0) +
                    (if (layer != null && hasPrimaryUpper) 1 else 0) +
                    (if (hasFootwear) 1 else 0) +
                    (if (hasAccessoryVec) 1 else 0)
            }
            val invPoolCount = if (poolCount > 0) 1f / poolCount.toFloat() else 0f
            val invPresentCount = 1f / presentCount.toFloat()

            var tbDot = 0f
            var ufDot = 0f
            var tlDot = 0f
            var bfDot = 0f
            var ubDistSq = 0f
            var primaryDistSq = 0f
            var bottomDistSq = 0f
            var footwearDistSq = 0f
            var layerDistSq = 0f
            var accDistSq = 0f

            for (d in 0 until PROJECTED_VISUAL_DIM) {
                val pv = if (hasPrimaryUpper) primaryUpperVec[d] else 0f
                val bv = if (hasBottom) bottomVec[d] else 0f
                val fv = if (hasFootwear) footwearVec[d] else 0f
                val lv = if (hasLayerVec) layerVec[d] else 0f
                val av = if (hasAccessoryVec) accessoryVec[d] else 0f
                val uv = if (layer != null) lv else pv

                if (poolCount > 0) {
                    if (!isOnePiece) {
                        out[d] = (uv + bv + fv + av) * invPoolCount
                    } else {
                        val baseExtra = if (layer != null) pv else 0f
                        out[d] = (uv + baseExtra + fv + av) * invPoolCount
                    }
                }

                if (!isOnePiece) {
                    tbDot += pv * bv
                    bfDot += bv * fv
                    if (upperVec != null && hasBottom) {
                        val diffUb = uv - bv
                        ubDistSq += diffUb * diffUb
                    }
                } else {
                    bfDot += pv * fv
                    if (layer != null && upperVec != null && hasPrimaryUpper) {
                        val diffUb = uv - pv
                        ubDistSq += diffUb * diffUb
                    } else if (layer == null && hasPrimaryUpper && hasFootwear) {
                        val diffUb = pv - fv
                        ubDistSq += diffUb * diffUb
                    }
                }
                ufDot += uv * fv
                tlDot += pv * lv

                if (presentCount > 1) {
                    val muD = (pv + bv + fv + lv + av) * invPresentCount
                    if (hasPrimaryUpper) {
                        val diff = pv - muD
                        primaryDistSq += diff * diff
                    }
                    if (hasBottom) {
                        val diff = bv - muD
                        bottomDistSq += diff * diff
                    }
                    if (hasFootwear) {
                        val diff = fv - muD
                        footwearDistSq += diff * diff
                    }
                    if (hasLayerVec) {
                        val diff = lv - muD
                        layerDistSq += diff * diff
                    }
                    if (hasAccessoryVec) {
                        val diff = av - muD
                        accDistSq += diff * diff
                    }
                }
            }

            out[IDX_CONTRAST_START] = if (!isOnePiece && hasPrimaryUpper && hasBottom) tbDot.coerceIn(-1f, 1f) else 0f
            out[IDX_CONTRAST_START + 1] = if (upperVec != null && hasFootwear) ufDot.coerceIn(-1f, 1f) else 0f
            out[IDX_CONTRAST_START + 2] = if (hasPrimaryUpper && hasLayerVec) tlDot.coerceIn(-1f, 1f) else 0f
            val baseForFootDot = if (!isOnePiece) hasBottom else hasPrimaryUpper
            out[IDX_CONTRAST_START + 3] = if (baseForFootDot && hasFootwear) bfDot.coerceIn(-1f, 1f) else 0f

            val slotCount = (if (isOnePiece) 2f else 3f) +
                (if (layer != null) 1f else 0f) +
                (if (accessory != null) 1f else 0f)
            out[IDX_CONTRAST_START + 4] = presentCount.toFloat() / slotCount

            if (presentCount > 1) {
                out[IDX_CONTRAST_START + 5] =
                    (primaryDistSq + bottomDistSq + footwearDistSq + layerDistSq + accDistSq) * invPresentCount

                val bottomFormality = if (hasBottom && bottom != null) bottom.formality else 0
                val layerFormality = if (hasLayerVec) layer.formality else 0
                val accFormality = if (hasAccessoryVec) accessory.formality else 0
                val weightedSpreadSum =
                    (if (hasPrimaryUpper) (primaryUpper.formality / 5f) * sqrt(primaryDistSq) else 0f) +
                        (if (hasBottom) (bottomFormality / 5f) * sqrt(bottomDistSq) else 0f) +
                        (if (hasFootwear) (footwear.formality / 5f) * sqrt(footwearDistSq) else 0f) +
                        (if (hasLayerVec) (layerFormality / 5f) * sqrt(layerDistSq) else 0f) +
                        (if (hasAccessoryVec) (accFormality / 5f) * sqrt(accDistSq) else 0f)
                out[IDX_CONTRAST_START + 7] = weightedSpreadSum * invPresentCount
            }

            out[IDX_CONTRAST_START + 6] = sqrt(max(0f, ubDistSq))
        }

        val hasSubtle = primaryUpper.pattern == GarmentPattern.SUBTLE ||
            (bottom != null && bottom.pattern == GarmentPattern.SUBTLE) ||
            footwear.pattern == GarmentPattern.SUBTLE ||
            (layer != null && layer.pattern == GarmentPattern.SUBTLE) ||
            (accessory != null && accessory.pattern == GarmentPattern.SUBTLE)
        val hasBusy = primaryUpper.pattern == GarmentPattern.BUSY ||
            (bottom != null && bottom.pattern == GarmentPattern.BUSY) ||
            footwear.pattern == GarmentPattern.BUSY ||
            (layer != null && layer.pattern == GarmentPattern.BUSY) ||
            (accessory != null && accessory.pattern == GarmentPattern.BUSY)

        val itemCount = (if (isOnePiece) 2f else 3f) +
            (if (layer != null) 1f else 0f) +
            (if (accessory != null) 1f else 0f)
        val sumFormality = primaryUpper.formality +
            (bottom?.formality ?: 0) +
            footwear.formality +
            (layer?.formality ?: 0) +
            (accessory?.formality ?: 0)
        val avgFormality = sumFormality.toFloat() / itemCount
        val lightnessContrast = if (onePiece == null) {
            abs(upper.lightnessTier.rank - requireNotNull(bottom).lightnessTier.rank) / 2f
        } else if (layer != null) {
            abs(layer.lightnessTier.rank - onePiece.lightnessTier.rank) / 2f
        } else {
            abs(onePiece.lightnessTier.rank - footwear.lightnessTier.rank) / 2f
        }

        assembleNonVisualFeaturesInto(
            out = out,
            lane = lane,
            tempC = tempC,
            precipProb = precipProb,
            upperFit = upper.fit,
            lowerFit = lower.fit,
            hasLayer = layer != null,
            upperColorGroup = upper.primaryColor.group,
            lowerColorGroup = lower.primaryColor.group,
            accessoryColorGroup = accessory?.primaryColor?.group,
            hasSubtle = hasSubtle,
            hasBusy = hasBusy,
            avgFormality = avgFormality,
            lightnessContrast = lightnessContrast,
        )

        // Final L2 normalization across all 48 dimensions
        l2NormalizeInPlace(out)
    }

    private fun assembleNonVisualFeaturesInto(
        out: FloatArray,
        lane: OccasionLane,
        tempC: Double,
        precipProb: Double,
        upperFit: GarmentFit,
        lowerFit: GarmentFit,
        hasLayer: Boolean,
        upperColorGroup: ColorGroup,
        lowerColorGroup: ColorGroup,
        accessoryColorGroup: ColorGroup?,
        hasSubtle: Boolean,
        hasBusy: Boolean,
        avgFormality: Float,
        lightnessContrast: Float,
    ) {
        // [24..30]: Context & Occasion (7 dims)
        out[IDX_CONTEXT_START + lane.ordinal] = 1f
        out[IDX_TEMP_TIER] = when {
            tempC < 16.0 -> -1f
            tempC > 24.0 -> 1f
            else -> 0f
        }
        out[IDX_IS_RAINY] = if (precipProb > 50.0) 1f else 0f

        // [31..39]: Fit, Silhouette & Layering (9 dims)
        out[IDX_UPPER_FIT_START + upperFit.ordinal] = 1f
        out[IDX_BOTTOM_FIT_START + lowerFit.ordinal] = 1f
        out[IDX_HAS_LAYER] = if (hasLayer) 1f else 0f

        // [40..47]: Color, Pattern & Formality (8 dims)
        if (accessoryColorGroup == null) {
            out[IDX_COLOR_GROUP_START + upperColorGroup.ordinal] += 0.5f
            out[IDX_COLOR_GROUP_START + lowerColorGroup.ordinal] += 0.5f
        } else {
            out[IDX_COLOR_GROUP_START + upperColorGroup.ordinal] += 0.4f
            out[IDX_COLOR_GROUP_START + lowerColorGroup.ordinal] += 0.4f
            out[IDX_COLOR_GROUP_START + accessoryColorGroup.ordinal] += 0.2f
        }

        out[IDX_HAS_SUBTLE] = if (hasSubtle) 1f else 0f
        out[IDX_HAS_BUSY] = if (hasBusy) 1f else 0f
        out[IDX_MEAN_FORMALITY] = ((avgFormality - 1f) / 4f).coerceIn(0f, 1f)
        out[IDX_LIGHTNESS_CONTRAST] = lightnessContrast.coerceIn(0f, 1f)
    }

    /**
     * Incremental Sherman-Morrison LinUCB state update with exponential forgetting and congruence
     * diagonal capping so PSD & symmetry hold across thousands of updates without drift on
     * unvisited axes.
     */
    fun update(
        state: UserTasteModelState,
        features: FloatArray,
        reward: Double,
        forgettingFactor: Double = DEFAULT_FORGETTING_FACTOR,
        lambda: Double = DEFAULT_LAMBDA,
    ): UserTasteModelState {
        require(features.size == FEATURE_DIM) {
            "features size must be $FEATURE_DIM, got ${features.size}"
        }
        for (i in 0 until FEATURE_DIM) {
            require(features[i].isFinite()) {
                "features[$i] must be finite, got ${features[i]}"
            }
        }
        require(reward.isFinite() && reward in MIN_REWARD..MAX_REWARD) {
            "reward must be finite and in [$MIN_REWARD, $MAX_REWARD], got $reward"
        }
        require(forgettingFactor.isFinite() && forgettingFactor > 0.0 && forgettingFactor <= 1.0) {
            "forgettingFactor must be finite and in (0.0, 1.0], got $forgettingFactor"
        }
        require(lambda.isFinite() && lambda > 0.0) {
            "lambda must be finite and > 0.0, got $lambda"
        }

        val d = FEATURE_DIM
        val covInvScaled = DoubleArray(d * d)
        val invGamma = 1.0 / forgettingFactor

        // Symmetrize incoming covInv while applying 1/gamma forgetting in Double precision.
        for (i in 0 until d) {
            val rowOff = i * d
            covInvScaled[rowOff + i] = state.covInv[rowOff + i].toDouble() * invGamma
            for (j in i + 1 until d) {
                val avg = 0.5 * (state.covInv[rowOff + j].toDouble() + state.covInv[j * d + i].toDouble()) * invGamma
                covInvScaled[rowOff + j] = avg
                covInvScaled[j * d + i] = avg
            }
        }

        // Apply congruence diagonal cap: s_i = min(1.0, sqrt((1/lambda) / max(diag_i, 1e-12))).
        // For gamma == 1.0 starting from prior 1/lambda, s_i == 1.0 everywhere so Sherman-Morrison
        // matches exact ridge regression without tiny float32 ULP scaling artifacts.
        val maxDiag = 1.0 / lambda
        val scaleDiag = DoubleArray(d) { 1.0 }
        var anyScaled = false
        for (i in 0 until d) {
            val diagI = max(covInvScaled[i * d + i], 1e-12)
            val threshold = if (forgettingFactor < 1.0) maxDiag else maxDiag * (1.0 + 1e-5)
            if (diagI > threshold) {
                scaleDiag[i] = min(1.0, sqrt(maxDiag / diagI))
                anyScaled = true
            }
        }
        if (anyScaled) {
            for (i in 0 until d) {
                val si = scaleDiag[i]
                val rowOff = i * d
                for (j in 0 until d) {
                    covInvScaled[rowOff + j] *= si * scaleDiag[j]
                }
            }
        }

        // u = covInvScaled * x
        val x = DoubleArray(d) { features[it].toDouble() }
        val u = DoubleArray(d)
        var xDotU = 0.0
        for (i in 0 until d) {
            val rowOff = i * d
            var sum = 0.0
            for (j in 0 until d) {
                sum += covInvScaled[rowOff + j] * x[j]
            }
            u[i] = sum
            xDotU += x[i] * sum
        }

        val denom = max(1e-12, 1.0 + xDotU)
        val invDenom = 1.0 / denom

        // Rank-1 Sherman-Morrison covariance inverse update + symmetrization + diagonal floor
        val covInvNew = FloatArray(d * d)
        for (i in 0 until d) {
            val rowOff = i * d
            val ui = u[i]
            val diagRaw = covInvScaled[rowOff + i] - (ui * ui) * invDenom
            covInvNew[rowOff + i] = max(MIN_COV_INV_DIAG, diagRaw).toFloat()
            for (j in i + 1 until d) {
                val mIJ = covInvScaled[rowOff + j] - (ui * u[j]) * invDenom
                val mJI = covInvScaled[j * d + i] - (u[j] * ui) * invDenom
                val sym = (0.5 * (mIJ + mJI)).toFloat()
                covInvNew[rowOff + j] = sym
                covInvNew[j * d + i] = sym
            }
        }

        // RLS weight update: thetaNew = theta + (u / denom) * (reward - dot(x, theta))
        var xDotTheta = 0.0
        for (i in 0 until d) {
            xDotTheta += x[i] * state.weights[i].toDouble()
        }
        val residual = reward - xDotTheta
        val weightsNew = FloatArray(d) { i ->
            (state.weights[i].toDouble() + (u[i] * invDenom) * residual).toFloat()
        }

        val nextCount = if (state.updateCount == Int.MAX_VALUE) Int.MAX_VALUE else state.updateCount + 1
        return UserTasteModelState(
            weights = weightsNew,
            covInv = covInvNew,
            updateCount = nextCount,
        )
    }

    /**
     * Computes `dot(weights, features)` in double precision.
     */
    fun dotWeights(weights: FloatArray, features: FloatArray): Double {
        require(weights.size == FEATURE_DIM) {
            "weights size must be $FEATURE_DIM, got ${weights.size}"
        }
        require(features.size == FEATURE_DIM) {
            "features size must be $FEATURE_DIM, got ${features.size}"
        }
        var sum = 0.0
        for (i in 0 until FEATURE_DIM) {
            sum += weights[i].toDouble() * features[i].toDouble()
        }
        return sum
    }

    /**
     * Maps latent LinUCB score `(mu)` or `(mu + sigma)` into `[0.0, 100.0]` via
     * `50.0 + 50.0 * tanh(1.5 * latentScore)`.
     */
    fun scoreFromLatent(latentScore: Double): Double {
        if (!latentScore.isFinite()) return 50.0
        return (50.0 + 50.0 * tanh(LATENT_TANH_SCALE * latentScore)).coerceIn(0.0, 100.0)
    }

    /**
     * Expected preference score `50.0 + 50.0 * tanh(1.5 * dot(w, x))` in `[0.0, 100.0]`.
     */
    fun scoreExpectedPreference(
        state: UserTasteModelState,
        features: FloatArray,
    ): Double = scoreFromLatent(dotWeights(state.weights, features))

    /**
     * LinUCB exploration bonus `alphaLin * sqrt(max(0.0, x^T A_inv x))`, strictly gated to
     * `0.0` whenever `ruleScore < 75.0`.
     */
    fun computeUncertaintyBonus(
        state: UserTasteModelState,
        features: FloatArray,
        ruleScore: Double,
        alphaLin: Double = DEFAULT_LINUCB_ALPHA,
    ): Double {
        require(features.size == FEATURE_DIM) {
            "features size must be $FEATURE_DIM, got ${features.size}"
        }
        require(alphaLin.isFinite() && alphaLin >= 0.0) {
            "alphaLin must be finite and >= 0.0, got $alphaLin"
        }
        if (!ruleScore.isFinite() || ruleScore < UNCERTAINTY_RULE_FLOOR || alphaLin == 0.0) {
            return 0.0
        }
        val covInv = state.covInv
        var quad = 0.0
        for (i in 0 until FEATURE_DIM) {
            val xi = features[i].toDouble()
            if (xi == 0.0) continue
            val rowOff = i * FEATURE_DIM
            var rowDot = 0.0
            for (j in 0 until FEATURE_DIM) {
                rowDot += covInv[rowOff + j].toDouble() * features[j].toDouble()
            }
            quad += xi * rowDot
        }
        return alphaLin * sqrt(max(0.0, quad))
    }

    /**
     * Full LinUCB bandit score `(50.0 + 50.0 * tanh(1.5 * (mu + sigma))).coerceIn(0.0, 100.0)`.
     */
    fun scoreBandit(
        state: UserTasteModelState,
        features: FloatArray,
        ruleScore: Double,
        includeUncertainty: Boolean = true,
        alphaLin: Double = DEFAULT_LINUCB_ALPHA,
    ): Double {
        val mu = dotWeights(state.weights, features)
        val sigma = if (includeUncertainty) {
            computeUncertaintyBonus(
                state = state,
                features = features,
                ruleScore = ruleScore,
                alphaLin = alphaLin,
            )
        } else {
            0.0
        }
        return scoreFromLatent(mu + sigma)
    }

    /**
     * Smooth ramp weight `beta = min(0.60, updateCount / 25.0 * 0.60)` shifting `S_personal`
     * from exact pair-graph affinity toward generalized LinUCB taste as ratings accumulate.
     */
    fun banditPersonalWeight(updateCount: Int): Double {
        if (updateCount <= 0) return 0.0
        return min(
            MAX_BANDIT_PERSONAL_WEIGHT,
            (updateCount.toDouble() / BANDIT_RAMP_UPDATES) * MAX_BANDIT_PERSONAL_WEIGHT,
        )
    }
}

/**
 * Per-query precomputed embedding projections and context values for zero-allocation
 * combinatorial evaluation in [OutfitScoringEngine].
 */
internal class BanditFeatureEvaluator(
    val state: UserTasteModelState,
    tops: List<Garment>,
    bottoms: List<Garment>,
    footwears: List<Garment>,
    layerChoices: Array<Garment?>,
    context: ScoringContext,
    onePieces: List<Garment> = emptyList(),
    accessories: List<Garment> = emptyList(),
) {
    private val lane: OccasionLane = context.lane
    private val tempC: Double = context.weather.tempC
    private val precipProb: Double = context.weather.precipProb

    private val topVecs: Array<FloatArray?>
    private val bottomVecs: Array<FloatArray?>
    private val onePieceVecs: Array<FloatArray?>
    private val footwearVecs: Array<FloatArray?>
    private val layerVecs: Array<FloatArray?>
    private val accessoryVecs: Array<FloatArray?>

    init {
        val embeddings = context.embeddingsByGarmentId
        if (embeddings.isEmpty()) {
            topVecs = arrayOfNulls(tops.size)
            bottomVecs = arrayOfNulls(bottoms.size)
            onePieceVecs = arrayOfNulls(onePieces.size)
            footwearVecs = arrayOfNulls(footwears.size)
            layerVecs = arrayOfNulls(layerChoices.size)
            accessoryVecs = arrayOfNulls(accessories.size)
        } else {
            val scratch768 = FloatArray(PersonalTasteBandit.EMBEDDING_DIM)
            val totalSlots = tops.size + bottoms.size + onePieces.size +
                footwears.size + layerChoices.size + accessories.size
            val cache = HashMap<String, FloatArray?>(
                minOf(embeddings.size, totalSlots) * 2 + 4,
            )
            fun resolve(garment: Garment?): FloatArray? {
                if (garment == null) return null
                val emb = embeddings[garment.id] ?: return null
                return cache.getOrPut(garment.id) {
                    PersonalTasteBandit.projectEmbeddingInto(emb, scratch768)
                }
            }
            topVecs = Array(tops.size) { resolve(tops[it]) }
            bottomVecs = Array(bottoms.size) { resolve(bottoms[it]) }
            onePieceVecs = Array(onePieces.size) { resolve(onePieces[it]) }
            footwearVecs = Array(footwears.size) { resolve(footwears[it]) }
            layerVecs = Array(layerChoices.size) { resolve(layerChoices[it]) }
            accessoryVecs = Array(accessories.size) { resolve(accessories[it]) }
        }
    }

    fun extractFeaturesInto(
        out: FloatArray,
        topIdx: Int,
        bottomIdx: Int,
        footwearIdx: Int,
        layerIdx: Int,
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessoryIdx: Int = -1,
        accessory: Garment? = null,
    ) {
        if (accessory == null) {
            PersonalTasteBandit.assembleTwoPieceCoreFeaturesInto(
                out = out,
                top = top,
                bottom = bottom,
                footwear = footwear,
                layer = layer,
                topVec = topVecs[topIdx],
                bottomVec = bottomVecs[bottomIdx],
                footwearVec = footwearVecs[footwearIdx],
                layerVec = layerVecs[layerIdx],
                lane = lane,
                tempC = tempC,
                precipProb = precipProb,
            )
        } else {
            PersonalTasteBandit.assembleExtendedFeaturesInto(
                out = out,
                top = top,
                bottom = bottom,
                onePiece = null,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                topVec = topVecs[topIdx],
                bottomVec = bottomVecs[bottomIdx],
                onePieceVec = null,
                footwearVec = footwearVecs[footwearIdx],
                layerVec = layerVecs[layerIdx],
                accessoryVec = if (accessoryIdx >= 0) accessoryVecs[accessoryIdx] else null,
                lane = lane,
                tempC = tempC,
                precipProb = precipProb,
            )
        }
    }

    fun extractOnePieceFeaturesInto(
        out: FloatArray,
        onePieceIdx: Int,
        footwearIdx: Int,
        layerIdx: Int,
        onePiece: Garment,
        footwear: Garment,
        layer: Garment?,
        accessoryIdx: Int = -1,
        accessory: Garment? = null,
    ) {
        PersonalTasteBandit.assembleExtendedFeaturesInto(
            out = out,
            top = null,
            bottom = null,
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            topVec = null,
            bottomVec = null,
            onePieceVec = onePieceVecs[onePieceIdx],
            footwearVec = footwearVecs[footwearIdx],
            layerVec = layerVecs[layerIdx],
            accessoryVec = if (accessory != null && accessoryIdx >= 0) accessoryVecs[accessoryIdx] else null,
            lane = lane,
            tempC = tempC,
            precipProb = precipProb,
        )
    }
}
