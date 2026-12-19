package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.GarmentSlot
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin/Android post-processor for `segformer_b0_clothes` (`[1, 18, 128, 128]` logits)
 * and NCHW ImageNet preprocessing (`[1, 3, 512, 512]`).
 *
 * Defaults to direct `512x512` resizing matching `Xenova/segformer_b0_clothes`'s training
 * geometry (`FULL_FRAME`) while supporting optional aspect-preserving letterboxing, plus
 * slot-aware 8-connected-component & CIELAB color coherence island reassignment (fixing
 * trouser/shirt leakage without erasing waistbands or 2-shoe pairs), `LABEL_BELT` bridging,
 * and face/skin-gated single-garment filtering.
 */
object SegformerPostProcessor {
    const val INPUT_SIZE = 512
    const val LOGIT_SIZE = 128
    const val NUM_LABELS = 18
    const val CHANNELS = 3

    const val LABEL_HAT = 1
    const val LABEL_HAIR = 2
    const val LABEL_SUNGLASSES = 3
    const val LABEL_UPPER_CLOTHES = 4
    const val LABEL_SKIRT = 5
    const val LABEL_PANTS = 6
    const val LABEL_DRESS = 7
    const val LABEL_BELT = 8
    const val LABEL_LEFT_SHOE = 9
    const val LABEL_RIGHT_SHOE = 10
    const val LABEL_FACE = 11
    const val LABEL_LEFT_LEG = 12
    const val LABEL_RIGHT_LEG = 13
    const val LABEL_LEFT_ARM = 14
    const val LABEL_RIGHT_ARM = 15
    const val LABEL_BAG = 16
    const val LABEL_SCARF = 17
    const val LABEL_LAYER = 18
    const val LAYER_NUM_LABELS = 19

    const val MIN_MASK_PIXELS_128 = 96
    const val MIN_ACCESSORY_MASK_PIXELS_128 = 48
    const val MIN_MASK_SPAN_128 = 4
    const val MIN_CUTOUT_FOREGROUND_PIXELS = 32
    private const val BBOX_PAD_FRACTION = 0.045f
    private const val BBOX_PAD_FRACTION_FG = 0.07f
    private const val FG_HARD_CUTOFF = 0.04f
    private const val SPATIAL_SIGMA_INV = 0.70f
    private const val JBU_COLOR_INV = 1f / 4200f
    private const val ISLAND_COLOR_DIFF_DELTA_E_SQ = 324.0
    private const val ISLAND_COLOR_MATCH_DELTA_E_SQ = 625.0
    private const val POST_JBU_COLOR_OUTLIER_DELTA_E_SQ = 520.0

    private data class LogitGridTransform(
        val validX0: Int,
        val validY0: Int,
        val validX1: Int,
        val validY1: Int,
        val contentScaleX: Float,
        val contentScaleY: Float,
        val contentOffX128: Float,
        val contentOffY128: Float,
    ) {
        companion object {
            fun from(letterbox: LetterboxSpec): LogitGridTransform {
                val vx0 = floor(letterbox.offsetX * 0.25f).toInt().coerceIn(0, LOGIT_SIZE - 1)
                val vy0 = floor(letterbox.offsetY * 0.25f).toInt().coerceIn(0, LOGIT_SIZE - 1)
                val vx1 = (ceil((letterbox.offsetX + letterbox.contentW) * 0.25f).toInt() - 1)
                    .coerceIn(vx0, LOGIT_SIZE - 1)
                val vy1 = (ceil((letterbox.offsetY + letterbox.contentH) * 0.25f).toInt() - 1)
                    .coerceIn(vy0, LOGIT_SIZE - 1)
                return LogitGridTransform(
                    validX0 = vx0,
                    validY0 = vy0,
                    validX1 = vx1,
                    validY1 = vy1,
                    contentScaleX = max(1f, letterbox.contentW * 0.25f),
                    contentScaleY = max(1f, letterbox.contentH * 0.25f),
                    contentOffX128 = letterbox.offsetX * 0.25f,
                    contentOffY128 = letterbox.offsetY * 0.25f,
                )
            }
        }
    }

    data class LetterboxSpec(
        val srcW: Int,
        val srcH: Int,
        val offsetX: Int,
        val offsetY: Int,
        val contentW: Int,
        val contentH: Int,
    ) {
        val isFullFrame: Boolean
            get() = offsetX == 0 && offsetY == 0 && contentW == INPUT_SIZE && contentH == INPUT_SIZE

        companion object {
            val FULL_FRAME = LetterboxSpec(
                srcW = INPUT_SIZE,
                srcH = INPUT_SIZE,
                offsetX = 0,
                offsetY = 0,
                contentW = INPUT_SIZE,
                contentH = INPUT_SIZE,
            )

            fun forSource(srcW: Int, srcH: Int): LetterboxSpec {
                val w = srcW.coerceAtLeast(1)
                val h = srcH.coerceAtLeast(1)
                if (w == h) {
                    return LetterboxSpec(w, h, 0, 0, INPUT_SIZE, INPUT_SIZE)
                }
                val scale = min(INPUT_SIZE.toFloat() / w.toFloat(), INPUT_SIZE.toFloat() / h.toFloat())
                val cw = (w * scale).roundToInt().coerceIn(1, INPUT_SIZE)
                val ch = (h * scale).roundToInt().coerceIn(1, INPUT_SIZE)
                val ox = (INPUT_SIZE - cw) / 2
                val oy = (INPUT_SIZE - ch) / 2
                return LetterboxSpec(w, h, ox, oy, cw, ch)
            }
        }
    }

    fun isClothingLabel(label: Int): Boolean = when (label) {
        LABEL_UPPER_CLOTHES,
        LABEL_SKIRT,
        LABEL_PANTS,
        LABEL_DRESS,
        LABEL_BELT,
        LABEL_LEFT_SHOE,
        LABEL_RIGHT_SHOE,
        LABEL_SCARF,
        LABEL_LAYER -> true
        else -> false
    }

    fun isExcludedHeadOrSkinLabel(label: Int): Boolean = when (label) {
        LABEL_HAT,
        LABEL_HAIR,
        LABEL_SUNGLASSES,
        LABEL_FACE,
        LABEL_LEFT_LEG,
        LABEL_RIGHT_LEG,
        LABEL_LEFT_ARM,
        LABEL_RIGHT_ARM -> true
        else -> false
    }

    private val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    private val LETTERBOX_FILL_COLOR = Color.rgb(124, 116, 104)

    private data class SlotLabelSpec(
        val slotHint: GarmentSlot,
        val labelIndices: IntArray,
    )

    private val BASE_SLOT_SPECS = listOf(
        SlotLabelSpec(GarmentSlot.TOP, intArrayOf(LABEL_UPPER_CLOTHES)),
        SlotLabelSpec(GarmentSlot.ONE_PIECE, intArrayOf(LABEL_DRESS)),
        SlotLabelSpec(GarmentSlot.BOTTOM, intArrayOf(LABEL_SKIRT, LABEL_PANTS)),
        SlotLabelSpec(GarmentSlot.FOOTWEAR, intArrayOf(LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE)),
    )

    private val LAYER_SLOT_SPECS = listOf(
        SlotLabelSpec(GarmentSlot.LAYER, intArrayOf(LABEL_LAYER)),
        SlotLabelSpec(GarmentSlot.TOP, intArrayOf(LABEL_UPPER_CLOTHES)),
        SlotLabelSpec(GarmentSlot.ONE_PIECE, intArrayOf(LABEL_DRESS)),
        SlotLabelSpec(GarmentSlot.BOTTOM, intArrayOf(LABEL_SKIRT, LABEL_PANTS)),
        SlotLabelSpec(GarmentSlot.FOOTWEAR, intArrayOf(LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE)),
    )

    private val ACCESSORY_AWARE_SLOT_SPECS = listOf(
        SlotLabelSpec(GarmentSlot.TOP, intArrayOf(LABEL_UPPER_CLOTHES)),
        SlotLabelSpec(GarmentSlot.ONE_PIECE, intArrayOf(LABEL_DRESS)),
        SlotLabelSpec(GarmentSlot.BOTTOM, intArrayOf(LABEL_SKIRT, LABEL_PANTS)),
        SlotLabelSpec(GarmentSlot.FOOTWEAR, intArrayOf(LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_BAG)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_SCARF)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_BELT)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_HAT)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_SUNGLASSES)),
    )

    private val LAYER_AND_ACCESSORY_SLOT_SPECS = listOf(
        SlotLabelSpec(GarmentSlot.LAYER, intArrayOf(LABEL_LAYER)),
        SlotLabelSpec(GarmentSlot.TOP, intArrayOf(LABEL_UPPER_CLOTHES)),
        SlotLabelSpec(GarmentSlot.ONE_PIECE, intArrayOf(LABEL_DRESS)),
        SlotLabelSpec(GarmentSlot.BOTTOM, intArrayOf(LABEL_SKIRT, LABEL_PANTS)),
        SlotLabelSpec(GarmentSlot.FOOTWEAR, intArrayOf(LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_BAG)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_SCARF)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_BELT)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_HAT)),
        SlotLabelSpec(GarmentSlot.ACCESSORY, intArrayOf(LABEL_SUNGLASSES)),
    )

    /**
     * Converts [sourceBitmap] to normalized `[1, 3, 512, 512]` NCHW float array for
     * `Xenova/segformer_b0_clothes`. Defaults to direct `512x512` resize matching HuggingFace
     * `preprocessor_config.json` (which empirically preserves small footwear and garment detail
     * far better than gray-bar letterboxing on portrait outfits), while still supporting optional
     * aspect-preserving letterboxing (`preserveAspect = true`) for coordinate mapping tests.
     */
    fun toLetterboxedNchw(
        sourceBitmap: Bitmap,
        preserveAspect: Boolean = false,
    ): Pair<FloatArray, LetterboxSpec> {
        val spec = if (preserveAspect) {
            LetterboxSpec.forSource(sourceBitmap.width, sourceBitmap.height)
        } else {
            LetterboxSpec.FULL_FRAME
        }
        val canvasBmp = if (sourceBitmap.width == INPUT_SIZE && sourceBitmap.height == INPUT_SIZE) {
            sourceBitmap
        } else if (spec.isFullFrame) {
            Bitmap.createScaledBitmap(sourceBitmap, INPUT_SIZE, INPUT_SIZE, true)
        } else {
            Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888).also { dst ->
                val canvas = Canvas(dst)
                canvas.drawColor(LETTERBOX_FILL_COLOR)
                val dstRect = RectF(
                    spec.offsetX.toFloat(),
                    spec.offsetY.toFloat(),
                    (spec.offsetX + spec.contentW).toFloat(),
                    (spec.offsetY + spec.contentH).toFloat(),
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(sourceBitmap, null, dstRect, paint)
            }
        }
        val nchw = try {
            val plane = INPUT_SIZE * INPUT_SIZE
            val pixels = IntArray(plane)
            canvasBmp.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val arr = FloatArray(CHANNELS * plane)
            val gOffset = plane
            val bOffset = plane * 2
            val inv255 = 1.0f / 255.0f

            if (spec.isFullFrame) {
                for (idx in 0 until plane) {
                    val argb = pixels[idx]
                    val r = ((argb ushr 16) and 0xFF) * inv255
                    val g = ((argb ushr 8) and 0xFF) * inv255
                    val b = (argb and 0xFF) * inv255
                    arr[idx] = (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
                    arr[gOffset + idx] = (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
                    arr[bOffset + idx] = (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
                }
            } else {
                val xStart = spec.offsetX
                val xEnd = spec.offsetX + spec.contentW
                val yStart = spec.offsetY
                val yEnd = spec.offsetY + spec.contentH
                for (y in 0 until INPUT_SIZE) {
                    val row = y * INPUT_SIZE
                    val inY = y in yStart until yEnd
                    for (x in 0 until INPUT_SIZE) {
                        val idx = row + x
                        if (!inY || x !in xStart until xEnd) {
                            // Pad with zero post-normalization so letterbox borders remain neutral.
                            continue
                        }
                        val argb = pixels[idx]
                        val r = ((argb ushr 16) and 0xFF) * inv255
                        val g = ((argb ushr 8) and 0xFF) * inv255
                        val b = (argb and 0xFF) * inv255
                        arr[idx] = (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
                        arr[gOffset + idx] = (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
                        arr[bOffset + idx] = (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
                    }
                }
            }
            arr
        } finally {
            if (canvasBmp !== sourceBitmap && !canvasBmp.isRecycled) {
                canvasBmp.recycle()
            }
        }
        return nchw to spec
    }

    fun toNormalizedNchw(sourceBitmap: Bitmap): FloatArray =
        toLetterboxedNchw(sourceBitmap, preserveAspect = false).first

    private fun resolveChannelCount(logitsSize: Int, spatial: Int): Int =
        if (logitsSize >= LAYER_NUM_LABELS * spatial) LAYER_NUM_LABELS else NUM_LABELS

    fun computeArgmaxLabels(logitsNchw: FloatArray): IntArray {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(logitsNchw.size >= NUM_LABELS * spatial) {
            "Expected ${NUM_LABELS * spatial} logits, got ${logitsNchw.size}"
        }
        val numClasses = resolveChannelCount(logitsNchw.size, spatial)
        val labels = IntArray(spatial)
        for (pos in 0 until spatial) {
            var bestClass = 0
            var bestScore = logitsNchw[pos]
            for (c in 1 until numClasses) {
                val score = logitsNchw[c * spatial + pos]
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            labels[pos] = bestClass
        }
        return labels
    }

    fun extractPartsFromLabelMap(
        sourceBitmap: Bitmap,
        labelMap128: IntArray,
        minMaskPixels: Int = MIN_MASK_PIXELS_128,
        letterbox: LetterboxSpec = LetterboxSpec.FULL_FRAME,
        includeAccessories: Boolean = false,
    ): List<SegmentedOutfitPart> {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(labelMap128.size == spatial) {
            "Expected ${LOGIT_SIZE}x$LOGIT_SIZE label map, got ${labelMap128.size}"
        }
        val supportsLayer = labelMap128.any { it == LABEL_LAYER }
        val numClasses = if (supportsLayer) LAYER_NUM_LABELS else NUM_LABELS
        val softmaxProbs = FloatArray(numClasses * spatial)
        for (i in 0 until spatial) {
            val c = labelMap128[i]
            if (c in 0 until numClasses) {
                softmaxProbs[c * spatial + i] = 1f
            } else {
                softmaxProbs[i] = 1f
            }
        }
        return extractPartsCore(
            sourceBitmap = sourceBitmap,
            softmaxProbs = softmaxProbs,
            hardLabels128 = labelMap128,
            foregroundMask = null,
            minMaskPixels = minMaskPixels,
            letterbox = letterbox,
            includeAccessories = includeAccessories,
            supportsLayer = supportsLayer,
        )
    }

    fun extractSmoothParts(
        sourceBitmap: Bitmap,
        logitsNchw: FloatArray,
        foregroundMask: Bitmap? = null,
        minMaskPixels: Int = MIN_MASK_PIXELS_128,
        letterbox: LetterboxSpec = LetterboxSpec.FULL_FRAME,
        includeAccessories: Boolean = false,
        extraBagExcl128: FloatArray? = null,
    ): List<SegmentedOutfitPart> {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(logitsNchw.size >= NUM_LABELS * spatial) {
            "Expected ${NUM_LABELS * spatial} logits, got ${logitsNchw.size}"
        }
        val numClasses = resolveChannelCount(logitsNchw.size, spatial)
        val softmaxProbs = FloatArray(numClasses * spatial)
        val argmax = IntArray(spatial)
        for (pos in 0 until spatial) {
            var maxLogit = logitsNchw[pos]
            var bestClass = 0
            for (c in 1 until numClasses) {
                val v = logitsNchw[c * spatial + pos]
                if (v > maxLogit) {
                    maxLogit = v
                    bestClass = c
                }
            }
            argmax[pos] = bestClass
            var expSum = 0f
            for (c in 0 until numClasses) {
                val e = kotlin.math.exp((logitsNchw[c * spatial + pos] - maxLogit).coerceIn(-30f, 0f))
                softmaxProbs[c * spatial + pos] = e
                expSum += e
            }
            val invSum = if (expSum > 1e-6f) 1f / expSum else 1f
            for (c in 0 until numClasses) {
                softmaxProbs[c * spatial + pos] *= invSum
            }
        }
        return extractPartsCore(
            sourceBitmap = sourceBitmap,
            softmaxProbs = softmaxProbs,
            hardLabels128 = argmax,
            foregroundMask = foregroundMask,
            minMaskPixels = minMaskPixels,
            letterbox = letterbox,
            includeAccessories = includeAccessories,
            supportsLayer = numClasses == LAYER_NUM_LABELS,
            extraBagExcl128 = extraBagExcl128,
        )
    }

    private fun extractPartsCore(
        sourceBitmap: Bitmap,
        softmaxProbs: FloatArray,
        hardLabels128: IntArray,
        foregroundMask: Bitmap?,
        minMaskPixels: Int,
        letterbox: LetterboxSpec,
        includeAccessories: Boolean,
        supportsLayer: Boolean,
        extraBagExcl128: FloatArray? = null,
    ): List<SegmentedOutfitPart> {
        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW <= 0 || srcH <= 0) return emptyList()

        val slotSpecs = when {
            supportsLayer && includeAccessories -> LAYER_AND_ACCESSORY_SLOT_SPECS
            supportsLayer -> LAYER_SLOT_SPECS
            includeAccessories -> ACCESSORY_AWARE_SLOT_SPECS
            else -> BASE_SLOT_SPECS
        }
        val layerIdx = slotSpecs.indexOfFirst { it.slotHint == GarmentSlot.LAYER }
        val topIdx = slotSpecs.indexOfFirst { it.slotHint == GarmentSlot.TOP }
        val bottomIdx = slotSpecs.indexOfFirst { it.slotHint == GarmentSlot.BOTTOM }
        val footwearIdx = slotSpecs.indexOfFirst { it.slotHint == GarmentSlot.FOOTWEAR }

        val spatial = LOGIT_SIZE * LOGIT_SIZE
        val srcPixels = IntArray(srcW * srcH)
        sourceBitmap.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val guideRgb128 = buildGuideRgb128FromBitmap(sourceBitmap, letterbox)
        val fgPixels = extractAlignedForegroundAlpha(foregroundMask, srcW, srcH)
        val hasFg = fgPixels != null

        val grid = LogitGridTransform.from(letterbox)
        val validX0 = grid.validX0
        val validY0 = grid.validY0
        val validX1 = grid.validX1
        val validY1 = grid.validY1

        val rawExcl128 = FloatArray(spatial)
        val rawBag128 = FloatArray(spatial)
        val slotFields = Array(slotSpecs.size) { FloatArray(spatial) }
        val hardSlot128 = IntArray(spatial) { -1 }

        for (y in validY0..validY1) {
            val row = y * LOGIT_SIZE
            for (x in validX0..validX1) {
                val i = row + x
                val segBag = softmaxProbs[LABEL_BAG * spatial + i]
                val yoloBag = extraBagExcl128?.getOrNull(i) ?: 0f
                val bagProb = max(segBag, yoloBag)
                rawBag128[i] = bagProb

                val bodyExcl = softmaxProbs[LABEL_HAIR * spatial + i] +
                    softmaxProbs[LABEL_FACE * spatial + i] +
                    softmaxProbs[LABEL_LEFT_LEG * spatial + i] +
                    softmaxProbs[LABEL_RIGHT_LEG * spatial + i] +
                    softmaxProbs[LABEL_LEFT_ARM * spatial + i] +
                    softmaxProbs[LABEL_RIGHT_ARM * spatial + i]
                rawExcl128[i] = if (includeAccessories) {
                    bodyExcl + yoloBag
                } else {
                    bodyExcl +
                        softmaxProbs[LABEL_HAT * spatial + i] +
                        softmaxProbs[LABEL_SUNGLASSES * spatial + i] +
                        bagProb +
                        softmaxProbs[LABEL_SCARF * spatial + i]
                }

                for (sIdx in slotSpecs.indices) {
                    var sum = 0f
                    for (labelIdx in slotSpecs[sIdx].labelIndices) {
                        sum += softmaxProbs[labelIdx * spatial + i]
                    }
                    slotFields[sIdx][i] = sum
                }

                // When accessories are not extracted separately, bridge LABEL_BELT seamlessly into BOTTOM
                // to prevent destructive waistband bites while never forcing belts onto TOP.
                val beltProb = if (!includeAccessories && bottomIdx >= 0) {
                    softmaxProbs[LABEL_BELT * spatial + i]
                } else {
                    0f
                }
                if (bottomIdx >= 0 && !includeAccessories && (beltProb > 0.05f || hardLabels128[i] == LABEL_BELT)) {
                    slotFields[bottomIdx][i] = (slotFields[bottomIdx][i] + beltProb).coerceAtMost(1f)
                }

                var bestSlot = -1
                var bestSlotProb = 0.35f
                for (sIdx in slotSpecs.indices) {
                    if (containsLabel(slotSpecs[sIdx].labelIndices, hardLabels128[i]) ||
                        (!includeAccessories && sIdx == bottomIdx && hardLabels128[i] == LABEL_BELT)
                    ) {
                        bestSlot = sIdx
                        bestSlotProb = max(bestSlotProb, slotFields[sIdx][i])
                        break
                    }
                    if (slotFields[sIdx][i] > bestSlotProb) {
                        bestSlotProb = slotFields[sIdx][i]
                        bestSlot = sIdx
                    }
                }
                hardSlot128[i] = bestSlot
            }
        }

        // Stage A: Slot-aware 8-CC + CIELAB/RGB coherence outlier reassignment across 128x128 grid.
        // Reassigns stray detached leg/hem islands (e.g., jeans leg captured under TOP) back into their true slot!
        reassignDetachedIslands128(
            slotSpecs = slotSpecs,
            topIdx = topIdx,
            bottomIdx = bottomIdx,
            footwearIdx = footwearIdx,
            slotFields = slotFields,
            hardSlot128 = hardSlot128,
            guideRgb128 = guideRgb128,
            validX0 = validX0,
            validY0 = validY0,
            validX1 = validX1,
            validY1 = validY1,
        )

        val totalCloth128 = FloatArray(spatial)
        for (i in 0 until spatial) {
            var total = 0f
            for (sIdx in slotSpecs.indices) {
                total += slotFields[sIdx][i]
            }
            totalCloth128[i] = total
        }
        val smoothExcl128 = gaussianSmooth128(rawExcl128)
        val layerProtoLab = if (supportsLayer && layerIdx >= 0) {
            estimateSlotMedianLab128(slotFields[layerIdx], guideRgb128, minProb = 0.62f, minCount = 24)
        } else {
            null
        }
        val topProtoLab = if (supportsLayer && topIdx >= 0) {
            estimateSlotMedianLab128(slotFields[topIdx], guideRgb128, minProb = 0.56f, minCount = 14)
        } else {
            null
        }

        val parts = ArrayList<SegmentedOutfitPart>(slotSpecs.size)
        val contentScaleX = grid.contentScaleX
        val contentScaleY = grid.contentScaleY
        val contentOffX128 = grid.contentOffX128
        val contentOffY128 = grid.contentOffY128

        for (sIdx in slotSpecs.indices) {
            val spec = slotSpecs[sIdx]
            val rawSlot128 = slotFields[sIdx]
            val rawOther128 = FloatArray(spatial) { idx ->
                (totalCloth128[idx] - rawSlot128[idx]).coerceAtLeast(0f)
            }

            var count = 0
            var minX = LOGIT_SIZE
            var minY = LOGIT_SIZE
            var maxX = -1
            var maxY = -1
            for (y in validY0..validY1) {
                val row = y * LOGIT_SIZE
                for (x in validX0..validX1) {
                    val idx = row + x
                    if (hardSlot128[idx] == sIdx || rawSlot128[idx] >= 0.45f) {
                        count++
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }

            val effectiveMinPixels = when {
                spec.slotHint == GarmentSlot.ACCESSORY ->
                    min(minMaskPixels, max(MIN_ACCESSORY_MASK_PIXELS_128, minMaskPixels / 2))
                supportsLayer && spec.slotHint == GarmentSlot.TOP ->
                    min(minMaskPixels, max(MIN_ACCESSORY_MASK_PIXELS_128, minMaskPixels / 2))
                else -> minMaskPixels
            }
            if (count < effectiveMinPixels) continue
            if ((maxX - minX + 1) < MIN_MASK_SPAN_128 || (maxY - minY + 1) < MIN_MASK_SPAN_128) continue

            val closedSlot128 = morphCloseAndBridge128(
                field = rawSlot128,
                excl = rawExcl128,
                otherCloth = rawOther128,
                expandIntoForeground = hasFg,
            )
            val smoothSlot128 = gaussianSmooth128(closedSlot128)
            val smoothOther128 = gaussianSmooth128(rawOther128)

            val padFrac = if (hasFg) BBOX_PAD_FRACTION_FG else BBOX_PAD_FRACTION
            val spanW128 = (maxX - minX + 1).toFloat()
            val spanH128 = (maxY - minY + 1).toFloat()
            val padX = spanW128 * padFrac
            val padY = spanH128 * padFrac

            val left = max(0, floor(((minX - padX - contentOffX128) / contentScaleX) * srcW).toInt())
            val top = max(0, floor(((minY - padY - contentOffY128) / contentScaleY) * srcH).toInt())
            val right = min(srcW, ceil(((maxX + 1 + padX - contentOffX128) / contentScaleX) * srcW).toInt())
            val bottom = min(srcH, ceil(((maxY + 1 + padY - contentOffY128) / contentScaleY) * srcH).toInt())
            val cropW = right - left
            val cropH = bottom - top
            if (cropW <= 2 || cropH <= 2) continue

            // 1. 3x3 Color-guided Joint Bilateral Upsampling + Foreground Mask edge snapping
            val rawAlphas = FloatArray(cropW * cropH)
            val jbuSlotBuf = FloatArray(cropW * cropH)
            val jbuOtherBuf = FloatArray(cropW * cropH)
            val jbuBagBuf = FloatArray(cropW * cropH)
            for (cy in 0 until cropH) {
                val sy = top + cy
                val gy = (contentOffY128 + ((sy.toFloat() + 0.5f) / srcH.toFloat()) * contentScaleY - 0.5f)
                    .coerceIn(validY0.toFloat(), validY1.toFloat())
                val cy128 = gy.roundToIntCompat().coerceIn(validY0, validY1)
                val srcRow = sy * srcW
                val dstRow = cy * cropW

                for (cx in 0 until cropW) {
                    val sx = left + cx
                    val fgA = if (fgPixels != null) fgPixels[srcRow + sx] else 1f
                    if (fgA <= FG_HARD_CUTOFF) continue

                    val srcRgb = srcPixels[srcRow + sx]
                    val sr = (srcRgb ushr 16) and 0xFF
                    val sg = (srcRgb ushr 8) and 0xFF
                    val sb = srcRgb and 0xFF

                    val gx = (contentOffX128 + ((sx.toFloat() + 0.5f) / srcW.toFloat()) * contentScaleX - 0.5f)
                        .coerceIn(validX0.toFloat(), validX1.toFloat())
                    val cx128 = gx.roundToIntCompat().coerceIn(validX0, validX1)

                    var wSum = 0f
                    var wSlot = 0f
                    var wExcl = 0f
                    var wOther = 0f
                    var wBag = 0f

                    val nyStart = max(validY0, cy128 - 1)
                    val nyEnd = min(validY1, cy128 + 1)
                    val nxStart = max(validX0, cx128 - 1)
                    val nxEnd = min(validX1, cx128 + 1)

                    for (ny in nyStart..nyEnd) {
                        val dy = ny - gy
                        val dySq = dy * dy
                        val nRow = ny * LOGIT_SIZE
                        for (nx in nxStart..nxEnd) {
                            val dx = nx - gx
                            val spatialW = 1f / (1f + (dx * dx + dySq) * SPATIAL_SIGMA_INV)
                            val nIdx = nRow + nx
                            val gRgb = guideRgb128[nIdx]
                            val dr = sr - ((gRgb ushr 16) and 0xFF)
                            val dg = sg - ((gRgb ushr 8) and 0xFF)
                            val db = sb - (gRgb and 0xFF)
                            val colorDistSq = (dr * dr + dg * dg + db * db).toFloat()
                            val rangeW = 1f / (1f + colorDistSq * JBU_COLOR_INV)
                            val w = spatialW * rangeW
                            wSum += w
                            wSlot += w * smoothSlot128[nIdx]
                            wExcl += w * smoothExcl128[nIdx]
                            wOther += w * smoothOther128[nIdx]
                            wBag += w * rawBag128[nIdx]
                        }
                    }

                    val invW = if (wSum > 1e-6f) 1f / wSum else 1f
                    val gSlot = wSlot * invW
                    val gExcl = wExcl * invW
                    val gOther = wOther * invW
                    val gBag = wBag * invW
                    jbuSlotBuf[dstRow + cx] = gSlot
                    jbuOtherBuf[dstRow + cx] = gOther
                    jbuBagBuf[dstRow + cx] = gBag

                    rawAlphas[dstRow + cx] = if (hasFg) {
                        val totalSubject = gSlot + gExcl * 1.15f + gOther * 0.90f
                        val semanticShare = if (totalSubject > 0.05f) {
                            (gSlot / totalSubject).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val semanticAlpha = smoothstep(0.30f, 0.65f, semanticShare)
                        val fgEdge = smoothstep(0.06f, 0.85f, fgA)
                        min(fgEdge, semanticAlpha)
                    } else {
                        val netCloth = (gSlot - gExcl * 0.90f - gOther * 0.72f).coerceIn(0f, 1f)
                        smoothstep(0.28f, 0.70f, netCloth)
                    }
                }
            }

            // 2. Smooth 3x3 separable feather pass so boundary pixels anti-alias cleanly
            val feathered = smoothEdgesAlphaBuffer(rawAlphas, cropW, cropH)

            // 3. Build initial ARGB cutout
            val outBuffer = IntArray(cropW * cropH)
            for (cy in 0 until cropH) {
                val srcRow = (top + cy) * srcW
                val dstRow = cy * cropW
                for (cx in 0 until cropW) {
                    val aFloat = smoothstep(0.14f, 0.84f, feathered[dstRow + cx])
                    val alpha = (aFloat * 255f).toInt().coerceIn(0, 255)
                    if (alpha > 16) {
                        val rgb = srcPixels[srcRow + left + cx] and 0x00FFFFFF
                        outBuffer[dstRow + cx] = (alpha shl 24) or rgb
                    }
                }
            }

            // Stage B0: High-resolution semantic color/chroma boundary refinement,
            // bag strap rim & small matching-color hole repair, and center necklace bib cleanup.
            if (supportsLayer || rawBag128.any { it >= 0.25f }) {
                refineCutoutSemanticColors(
                    argbPixels = outBuffer,
                    srcPixels = srcPixels,
                    srcW = srcW,
                    cropLeft = left,
                    cropTop = top,
                    cropW = cropW,
                    cropH = cropH,
                    slotHint = spec.slotHint,
                    jbuSlot = jbuSlotBuf,
                    jbuOther = jbuOtherBuf,
                    jbuBag = jbuBagBuf,
                    layerProtoLab = layerProtoLab,
                    topProtoLab = topProtoLab,
                )
            }

            // Stage B: Post-JBU 8-CC denoising + slot-aware & CIELAB coherence island cleanup
            pruneCutoutOutlierComponents(
                argbPixels = outBuffer,
                width = cropW,
                height = cropH,
                slotHint = spec.slotHint,
            )

            // 4. Tight crop after denoising
            var tightMinX = cropW
            var tightMinY = cropH
            var tightMaxX = -1
            var tightMaxY = -1
            var foregroundCount = 0
            for (cy in 0 until cropH) {
                val dstRow = cy * cropW
                for (cx in 0 until cropW) {
                    val alpha = (outBuffer[dstRow + cx] ushr 24) and 0xFF
                    if (alpha > CielabColorExtractor.FOREGROUND_ALPHA_THRESHOLD) {
                        foregroundCount++
                    }
                    if (alpha > 20) {
                        if (cx < tightMinX) tightMinX = cx
                        if (cx > tightMaxX) tightMaxX = cx
                        if (cy < tightMinY) tightMinY = cy
                        if (cy > tightMaxY) tightMaxY = cy
                    }
                }
            }

            if (foregroundCount < MIN_CUTOUT_FOREGROUND_PIXELS || tightMaxX <= tightMinX || tightMaxY <= tightMinY) {
                continue
            }

            val tightSpanW = tightMaxX - tightMinX + 1
            val tightSpanH = tightMaxY - tightMinY + 1
            val tPad = max(2, (max(tightSpanW, tightSpanH) * 0.03f).toInt())
            val tLeft = max(0, tightMinX - tPad)
            val tTop = max(0, tightMinY - tPad)
            val tRight = min(cropW, tightMaxX + 1 + tPad)
            val tBottom = min(cropH, tightMaxY + 1 + tPad)
            val finalW = tRight - tLeft
            val finalH = tBottom - tTop
            if (finalW <= 2 || finalH <= 2) continue

            val finalPixels = if (tLeft == 0 && tTop == 0 && finalW == cropW && finalH == cropH) {
                outBuffer
            } else {
                IntArray(finalW * finalH).also { dst ->
                    for (fy in 0 until finalH) {
                        System.arraycopy(outBuffer, (tTop + fy) * cropW + tLeft, dst, fy * finalW, finalW)
                    }
                }
            }

            val cropBitmap = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
            cropBitmap.setPixels(finalPixels, 0, finalW, 0, 0, finalW, finalH)
            parts.add(
                SegmentedOutfitPart(
                    slotHint = spec.slotHint,
                    cutoutBitmap = cropBitmap,
                    boundingBoxLeft = left + tLeft,
                    boundingBoxTop = top + tTop,
                    boundingBoxRight = left + tRight,
                    boundingBoxBottom = top + tBottom,
                    pixelCount = foregroundCount,
                ),
            )
        }
        return parts
    }

    private data class ConnectedComponent(
        val cells: IntArray,
        val minY: Int,
        val maxY: Int,
        val meanR: Float,
        val meanG: Float,
        val meanB: Float,
    ) {
        val area: Int get() = cells.size

        fun toLab(): CielabColorExtractor.LabColor =
            CielabColorExtractor.rgbToLab(meanR.toDouble(), meanG.toDouble(), meanB.toDouble())
    }

    private fun verticalOverlapFraction(a: ConnectedComponent, b: ConnectedComponent): Float {
        val overlapSpan = min(a.maxY, b.maxY) - max(a.minY, b.minY) + 1
        if (overlapSpan <= 0) return 0f
        val aSpan = max(1, a.maxY - a.minY + 1)
        val bSpan = max(1, b.maxY - b.minY + 1)
        return overlapSpan.toFloat() / min(aSpan, bSpan).toFloat()
    }

    private inline fun extractConnectedComponents(
        stride: Int,
        totalHeight: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        crossinline isActive: (idx: Int) -> Boolean,
        crossinline rgbAt: (idx: Int) -> Int,
    ): List<ConnectedComponent> {
        val total = stride * totalHeight
        if (total <= 0) return emptyList()
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val components = ArrayList<ConnectedComponent>()

        for (y in y0..y1) {
            val startRow = y * stride
            for (x in x0..x1) {
                val start = startRow + x
                if (!isActive(start) || visited[start]) continue
                var head = 0
                var tail = 0
                queue[tail++] = start
                visited[start] = true
                var minY = y
                var maxY = y
                var sumR = 0.0
                var sumG = 0.0
                var sumB = 0.0
                while (head < tail) {
                    val pos = queue[head++]
                    val py = pos / stride
                    val px = pos % stride
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py
                    val rgb = rgbAt(pos)
                    sumR += (rgb ushr 16) and 0xFF
                    sumG += (rgb ushr 8) and 0xFF
                    sumB += rgb and 0xFF

                    for (dy in -1..1) {
                        val ny = py + dy
                        if (ny !in y0..y1) continue
                        val nRow = ny * stride
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = px + dx
                            if (nx !in x0..x1) continue
                            val nIdx = nRow + nx
                            if (!visited[nIdx] && isActive(nIdx)) {
                                visited[nIdx] = true
                                queue[tail++] = nIdx
                            }
                        }
                    }
                }
                val invN = 1f / tail.toFloat()
                components.add(
                    ConnectedComponent(
                        cells = queue.copyOf(tail),
                        minY = minY,
                        maxY = maxY,
                        meanR = (sumR * invN).toFloat(),
                        meanG = (sumG * invN).toFloat(),
                        meanB = (sumB * invN).toFloat(),
                    ),
                )
            }
        }
        components.sortByDescending { it.area }
        return components
    }

    private fun reassignDetachedIslands128(
        slotSpecs: List<SlotLabelSpec>,
        topIdx: Int,
        bottomIdx: Int,
        footwearIdx: Int,
        slotFields: Array<FloatArray>,
        hardSlot128: IntArray,
        guideRgb128: IntArray,
        validX0: Int,
        validY0: Int,
        validX1: Int,
        validY1: Int,
    ) {
        // 1. Snapshot TOP and BOTTOM connected components before mutating slot fields so
        // island transfers verify destination existence, vertical alignment, and CIELAB coherence.
        if (topIdx >= 0 && bottomIdx >= 0) {
            val pairIndices = intArrayOf(topIdx, bottomIdx)
            val compsByPair = Array(2) { p ->
                val sIdx = pairIndices[p]
                extractConnectedComponents(
                    stride = LOGIT_SIZE,
                    totalHeight = LOGIT_SIZE,
                    x0 = validX0,
                    y0 = validY0,
                    x1 = validX1,
                    y1 = validY1,
                    isActive = { i -> hardSlot128[i] == sIdx || slotFields[sIdx][i] >= 0.42f },
                    rgbAt = { i -> guideRgb128[i] },
                )
            }
            val labsByPair = Array(2) { p -> compsByPair[p].firstOrNull()?.toLab() }

            for (p in 0..1) {
                val sIdx = pairIndices[p]
                val comps = compsByPair[p]
                if (comps.size <= 1) continue
                val main = comps[0]
                val mainLab = labsByPair[p] ?: continue
                val otherPair = 1 - p
                val otherSlotIdx = pairIndices[otherPair]
                val otherMain = compsByPair[otherPair].firstOrNull()
                val otherLab = labsByPair[otherPair]

                for (cIdx in 1 until comps.size) {
                    val comp = comps[cIdx]
                    if (comp.area < 4) {
                        for (cell in comp.cells) {
                            slotFields[sIdx][cell] = 0f
                            if (hardSlot128[cell] == sIdx) hardSlot128[cell] = -1
                        }
                        continue
                    }
                    if (comp.area > (main.area * 0.65f)) continue

                    val overlapSelf = verticalOverlapFraction(main, comp)
                    val compLab = comp.toLab()
                    val dSelfSq = compLab.squaredDistanceTo(mainLab)
                    val dOtherSq = otherLab?.let { compLab.squaredDistanceTo(it) } ?: Double.MAX_VALUE
                    val verticalNearOther = otherMain != null &&
                        comp.maxY >= otherMain.minY - 4 &&
                        comp.minY <= otherMain.maxY + 4

                    val isBelowTop = p == 0 && comp.minY >= main.maxY - 2 && overlapSelf < 0.25f
                    val isAboveBottom = p == 1 && comp.maxY <= main.minY + 2 && overlapSelf < 0.25f
                    val matchesOtherBetter = otherMain != null &&
                        verticalNearOther &&
                        dSelfSq > ISLAND_COLOR_DIFF_DELTA_E_SQ &&
                        dOtherSq <= ISLAND_COLOR_MATCH_DELTA_E_SQ &&
                        dOtherSq * 1.44 < dSelfSq
                    val isDisjointOutlier = overlapSelf < 0.20f && dSelfSq > ISLAND_COLOR_DIFF_DELTA_E_SQ

                    if (isBelowTop || isAboveBottom || matchesOtherBetter || isDisjointOutlier) {
                        val moveToOther = otherMain != null &&
                            verticalNearOther &&
                            (matchesOtherBetter ||
                                ((isBelowTop || isAboveBottom) &&
                                    (dOtherSq <= ISLAND_COLOR_MATCH_DELTA_E_SQ || dOtherSq <= dSelfSq * 1.25)))
                        for (cell in comp.cells) {
                            val movedMass = slotFields[sIdx][cell]
                            slotFields[sIdx][cell] = 0f
                            if (moveToOther) {
                                slotFields[otherSlotIdx][cell] = (slotFields[otherSlotIdx][cell] + movedMass).coerceAtMost(1f)
                                hardSlot128[cell] = otherSlotIdx
                            } else if (hardSlot128[cell] == sIdx) {
                                hardSlot128[cell] = -1
                            }
                        }
                    }
                }
            }
        }

        // 2. Drop tiny floating specks (< 4 px) in ONE_PIECE / ACCESSORY slots.
        for (sIdx in slotSpecs.indices) {
            val slot = slotSpecs[sIdx].slotHint
            if (slot != GarmentSlot.ONE_PIECE && slot != GarmentSlot.ACCESSORY) continue
            val comps = extractConnectedComponents(
                stride = LOGIT_SIZE,
                totalHeight = LOGIT_SIZE,
                x0 = validX0,
                y0 = validY0,
                x1 = validX1,
                y1 = validY1,
                isActive = { i -> hardSlot128[i] == sIdx || slotFields[sIdx][i] >= 0.42f },
                rgbAt = { i -> guideRgb128[i] },
            )
            for (comp in comps) {
                if (comp.area < 4) {
                    for (cell in comp.cells) {
                        slotFields[sIdx][cell] = 0f
                        if (hardSlot128[cell] == sIdx) hardSlot128[cell] = -1
                    }
                }
            }
        }

        // 3. Clean FOOTWEAR: keep up to 2 main shoes (area >= 4), drop tiny floating specks.
        if (footwearIdx >= 0) {
            val shoeComps = extractConnectedComponents(
                stride = LOGIT_SIZE,
                totalHeight = LOGIT_SIZE,
                x0 = validX0,
                y0 = validY0,
                x1 = validX1,
                y1 = validY1,
                isActive = { i -> hardSlot128[i] == footwearIdx || slotFields[footwearIdx][i] >= 0.42f },
                rgbAt = { i -> guideRgb128[i] },
            )
            if (shoeComps.isNotEmpty()) {
                val minKeep = max(4, (shoeComps[0].area * 0.08f).toInt())
                for (cIdx in shoeComps.indices) {
                    val comp = shoeComps[cIdx]
                    if (cIdx >= 2 || comp.area < minKeep) {
                        for (cell in comp.cells) {
                            slotFields[footwearIdx][cell] = 0f
                            if (hardSlot128[cell] == footwearIdx) hardSlot128[cell] = -1
                        }
                    }
                }
            }
        }
    }

    private fun pruneCutoutOutlierComponents(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        slotHint: GarmentSlot,
    ) {
        if (width <= 0 || height <= 0) return
        val comps = extractConnectedComponents(
            stride = width,
            totalHeight = height,
            x0 = 0,
            y0 = 0,
            x1 = width - 1,
            y1 = height - 1,
            isActive = { idx -> ((argbPixels[idx] ushr 24) and 0xFF) > 24 },
            rgbAt = { idx -> argbPixels[idx] },
        )
        if (comps.size <= 1) return

        val main = comps[0]
        val mainLab = main.toLab()
        val speckMinPx = max(20, (main.area * 0.015f).toInt())

        for (i in 1 until comps.size) {
            val comp = comps[i]
            val shouldDrop = when {
                comp.area < speckMinPx -> true
                slotHint == GarmentSlot.FOOTWEAR -> i >= 2 || comp.area < (main.area * 0.14f).toInt()
                slotHint == GarmentSlot.ONE_PIECE -> {
                    val deltaESq = comp.toLab().squaredDistanceTo(mainLab)
                    val sameDressColor = comp.area >= (main.area * 0.20f) && deltaESq <= POST_JBU_COLOR_OUTLIER_DELTA_E_SQ
                    !sameDressColor && (verticalOverlapFraction(main, comp) < 0.25f || deltaESq > POST_JBU_COLOR_OUTLIER_DELTA_E_SQ)
                }
                else -> {
                    val overlapFrac = verticalOverlapFraction(main, comp)
                    val deltaESq = comp.toLab().squaredDistanceTo(mainLab)
                    val minAreaRatio = if (slotHint == GarmentSlot.LAYER) 0.12f else 0.25f
                    val minOverlap = if (slotHint == GarmentSlot.LAYER) 0.22f else 0.35f
                    val maxColorDistSq = if (slotHint == GarmentSlot.LAYER) 780.0 else POST_JBU_COLOR_OUTLIER_DELTA_E_SQ
                    val keepOverlapThresh = if (slotHint == GarmentSlot.LAYER) 0.18f else 0.25f
                    // Keep open-front jackets/lapels (vertical overlap + matching CIELAB) even when split by bag straps or inner layers
                    val sameGarmentPanel = comp.area >= (main.area * minAreaRatio) &&
                        overlapFrac >= minOverlap &&
                        deltaESq <= maxColorDistSq
                    val floatingPendant = comp.area < (main.area * 0.042f).toInt() && !sameGarmentPanel
                    floatingPendant || (!sameGarmentPanel && (overlapFrac < keepOverlapThresh || deltaESq > maxColorDistSq))
                }
            }
            if (shouldDrop) {
                for (pos in comp.cells) {
                    argbPixels[pos] = Color.TRANSPARENT
                }
            }
        }
    }

    /**
     * Edge-preserving Single-Garment & Store-Scanner refinement:
     * preserves crisp high-resolution `ML Kit` / `Lumen` garment edges while removing `Face`, `Hair`,
     * `Hat`, `Sunglasses`, `Arms`, and `Legs`. On flat-lay / close-up single garments (like shoes on a floor)
     * with no visible human anatomy (`totalExcl < 10`), preserves all contiguous clothing labels instead of
     * slicing the garment in half when SegFormer confuses top vs skirt labels.
     */
    fun applySingleGarmentFilter(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        labelMap128: IntArray,
        letterbox: LetterboxSpec = LetterboxSpec.FULL_FRAME,
    ): Boolean {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        if (labelMap128.size < spatial || width <= 0 || height <= 0) return false

        var upperCount = 0
        var dressCount = 0
        var lowerCount = 0
        var shoesCount = 0
        var exclCount = 0
        for (i in 0 until spatial) {
            val c = labelMap128[i]
            when (c) {
                LABEL_UPPER_CLOTHES, LABEL_LAYER, LABEL_SCARF -> upperCount++
                LABEL_DRESS -> dressCount++
                LABEL_SKIRT, LABEL_PANTS -> lowerCount++
                LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE -> shoesCount++
            }
            if (isExcludedHeadOrSkinLabel(c)) exclCount++
        }
        val totalPrimary = upperCount + dressCount + lowerCount + shoesCount
        val allowField = FloatArray(spatial)
        val exclField = FloatArray(spatial)
        val hasClothingMask = totalPrimary >= MIN_MASK_PIXELS_128

        val dominantGroup = if (hasClothingMask && exclCount >= 10) {
            when {
                dressCount >= totalPrimary * 0.42f -> LABEL_DRESS
                upperCount >= totalPrimary * 0.48f -> LABEL_UPPER_CLOTHES
                lowerCount >= totalPrimary * 0.48f -> LABEL_PANTS
                shoesCount >= totalPrimary * 0.48f -> LABEL_LEFT_SHOE
                else -> -1
            }
        } else {
            -1
        }

        for (i in 0 until spatial) {
            val c = labelMap128[i]
            if (isExcludedHeadOrSkinLabel(c)) {
                exclField[i] = 1f
            }
            if (hasClothingMask) {
                val allowed = when (dominantGroup) {
                    LABEL_DRESS -> c == LABEL_DRESS || c == LABEL_BELT || c == LABEL_SCARF
                    LABEL_UPPER_CLOTHES -> c == LABEL_UPPER_CLOTHES || c == LABEL_LAYER || c == LABEL_BELT || c == LABEL_SCARF
                    LABEL_PANTS -> c == LABEL_PANTS || c == LABEL_SKIRT || c == LABEL_BELT
                    LABEL_LEFT_SHOE -> c == LABEL_LEFT_SHOE || c == LABEL_RIGHT_SHOE
                    else -> isClothingLabel(c)
                }
                if (allowed) allowField[i] = 1f
            } else {
                allowField[i] = if (isExcludedHeadOrSkinLabel(c)) 0f else 1f
            }
        }

        val dilatedAllow = if (hasClothingMask) {
            val step1 = dilateAllow128(allowField, exclField)
            dilateAllow128(step1, exclField)
        } else {
            allowField
        }
        val smoothAllow = gaussianSmooth128(dilatedAllow)
        val smoothExcl = gaussianSmooth128(exclField)
        val guideRgb128 = buildGuideRgb128FromArgb(pixelsArgb, width, height, letterbox)

        val grid = LogitGridTransform.from(letterbox)
        val validX0 = grid.validX0
        val validY0 = grid.validY0
        val validX1 = grid.validX1
        val validY1 = grid.validY1
        val contentScaleX = grid.contentScaleX
        val contentScaleY = grid.contentScaleY
        val contentOffX128 = grid.contentOffX128
        val contentOffY128 = grid.contentOffY128

        val fgKeepWeights = FloatArray(width * height)
        for (y in 0 until height) {
            val gy = (contentOffY128 + ((y.toFloat() + 0.5f) / height.toFloat()) * contentScaleY - 0.5f)
                .coerceIn(validY0.toFloat(), validY1.toFloat())
            val cy128 = gy.roundToIntCompat().coerceIn(validY0, validY1)
            val rowOffset = y * width
            for (x in 0 until width) {
                val argb = pixelsArgb[rowOffset + x]
                val origA = (argb ushr 24) and 0xFF
                if (origA <= 16) continue

                val sr = (argb ushr 16) and 0xFF
                val sg = (argb ushr 8) and 0xFF
                val sb = argb and 0xFF
                val gx = (contentOffX128 + ((x.toFloat() + 0.5f) / width.toFloat()) * contentScaleX - 0.5f)
                    .coerceIn(validX0.toFloat(), validX1.toFloat())
                val cx128 = gx.roundToIntCompat().coerceIn(validX0, validX1)

                var wSum = 0f
                var wAllow = 0f
                var wExcl = 0f
                for (ny in max(validY0, cy128 - 1)..min(validY1, cy128 + 1)) {
                    val dy = ny - gy
                    val nRow = ny * LOGIT_SIZE
                    for (nx in max(validX0, cx128 - 1)..min(validX1, cx128 + 1)) {
                        val dx = nx - gx
                        val spatialW = 1f / (1f + (dx * dx + dy * dy) * SPATIAL_SIGMA_INV)
                        val nIdx = nRow + nx
                        val gRgb = guideRgb128[nIdx]
                        val ga = (gRgb ushr 24) and 0xFF
                        val rangeW = if (ga > 16) {
                            val dr = sr - ((gRgb ushr 16) and 0xFF)
                            val dg = sg - ((gRgb ushr 8) and 0xFF)
                            val db = sb - (gRgb and 0xFF)
                            1f / (1f + (dr * dr + dg * dg + db * db).toFloat() * JBU_COLOR_INV)
                        } else {
                            0.25f
                        }
                        val w = spatialW * rangeW
                        wSum += w
                        wAllow += w * smoothAllow[nIdx]
                        wExcl += w * smoothExcl[nIdx]
                    }
                }
                val invW = if (wSum > 1e-6f) 1f / wSum else 1f
                val gAllow = wAllow * invW
                val gExcl = wExcl * invW
                val keepFactor = (gAllow * (1f - gExcl * 1.15f)).coerceIn(0f, 1f)
                fgKeepWeights[rowOffset + x] = (origA / 255f) * smoothstep(0.24f, 0.70f, keepFactor)
            }
        }

        val smoothed = smoothEdgesAlphaBuffer(fgKeepWeights, width, height)
        for (i in pixelsArgb.indices) {
            val orig = pixelsArgb[i]
            val origA = (orig ushr 24) and 0xFF
            if (origA <= 16) continue
            val newA = (smoothstep(0.12f, 0.85f, smoothed[i]) * 255f).toInt().coerceIn(0, 255)
            pixelsArgb[i] = if (newA <= 16) {
                Color.TRANSPARENT
            } else {
                (min(origA, newA) shl 24) or (orig and 0x00FFFFFF)
            }
        }
        return hasClothingMask
    }

    private fun estimateSlotMedianLab128(
        probField: FloatArray,
        guideRgb128: IntArray,
        minProb: Float,
        minCount: Int,
    ): CielabColorExtractor.LabColor? {
        val ls = ArrayList<Double>(256)
        val as_ = ArrayList<Double>(256)
        val bs = ArrayList<Double>(256)
        for (i in probField.indices) {
            if (probField[i] >= minProb) {
                val rgb = guideRgb128[i]
                val lab = CielabColorExtractor.rgbToLab(
                    ((rgb ushr 16) and 0xFF).toDouble(),
                    ((rgb ushr 8) and 0xFF).toDouble(),
                    (rgb and 0xFF).toDouble(),
                )
                ls.add(lab.l)
                as_.add(lab.a)
                bs.add(lab.b)
            }
        }
        if (ls.size < minCount) return null
        ls.sort()
        as_.sort()
        bs.sort()
        val mid = ls.size / 2
        return CielabColorExtractor.LabColor(ls[mid], as_[mid], bs[mid])
    }

    private fun refineCutoutSemanticColors(
        argbPixels: IntArray,
        srcPixels: IntArray,
        srcW: Int,
        cropLeft: Int,
        cropTop: Int,
        cropW: Int,
        cropH: Int,
        slotHint: GarmentSlot,
        jbuSlot: FloatArray,
        jbuOther: FloatArray,
        jbuBag: FloatArray,
        layerProtoLab: CielabColorExtractor.LabColor?,
        topProtoLab: CielabColorExtractor.LabColor?,
    ) {
        if (cropW <= 4 || cropH <= 4 || slotHint == GarmentSlot.ACCESSORY) return
        val total = cropW * cropH
        val labL = DoubleArray(total)
        val labA = DoubleArray(total)
        val labB = DoubleArray(total)
        val coreIndices = IntArray(total)
        var coreCount = 0

        for (i in 0 until total) {
            val a = (argbPixels[i] ushr 24) and 0xFF
            if (a <= 24) continue
            val lab = CielabColorExtractor.rgbToLab(
                ((argbPixels[i] ushr 16) and 0xFF).toDouble(),
                ((argbPixels[i] ushr 8) and 0xFF).toDouble(),
                (argbPixels[i] and 0xFF).toDouble(),
            )
            labL[i] = lab.l
            labA[i] = lab.a
            labB[i] = lab.b
            if (a >= 165 && jbuSlot[i] >= 0.64f && jbuBag[i] < 0.16f && jbuOther[i] < 0.18f) {
                coreIndices[coreCount++] = i
            }
        }
        if (coreCount < 48) return

        val coreLs = DoubleArray(coreCount) { labL[coreIndices[it]] }
        val coreAs = DoubleArray(coreCount) { labA[coreIndices[it]] }
        val coreBs = DoubleArray(coreCount) { labB[coreIndices[it]] }
        coreLs.sort(); coreAs.sort(); coreBs.sort()
        val gLab = CielabColorExtractor.LabColor(coreLs[coreCount / 2], coreAs[coreCount / 2], coreBs[coreCount / 2])

        val coreDeSq = DoubleArray(coreCount)
        val coreAbSq = DoubleArray(coreCount)
        var minCoreX = cropW; var maxCoreX = -1
        var minCoreY = cropH; var maxCoreY = -1
        for (k in 0 until coreCount) {
            val idx = coreIndices[k]
            val dl = labL[idx] - gLab.l
            val da = labA[idx] - gLab.a
            val db = labB[idx] - gLab.b
            coreDeSq[k] = dl * dl + da * da + db * db
            coreAbSq[k] = da * da + db * db
            val cx = idx % cropW
            val cy = idx / cropW
            if (cx < minCoreX) minCoreX = cx
            if (cx > maxCoreX) maxCoreX = cx
            if (cy < minCoreY) minCoreY = cy
            if (cy > maxCoreY) maxCoreY = cy
        }
        coreDeSq.sort(); coreAbSq.sort()
        val coreSpread = kotlin.math.sqrt(coreDeSq[((coreCount - 1) * 85) / 100])
        val coreAbSpread = kotlin.math.sqrt(coreAbSq[((coreCount - 1) * 85) / 100])
        val colorLimit = max(22.0, coreSpread * 2.0)
        val colorLimitSq = colorLimit * colorLimit

        val bagDilateR = max(2, min(cropW, cropH) / 210)
        val bagStrict = BooleanArray(total)
        for (y in 0 until cropH) {
            val rowOff = y * cropW
            for (x in 0 until cropW) {
                val i = rowOff + x
                val b = jbuBag[i]
                if (b >= 0.24f) bagStrict[i] = true
                if (b >= 0.40f) {
                    val y0 = max(0, y - bagDilateR); val y1 = min(cropH - 1, y + bagDilateR)
                    val x0 = max(0, x - bagDilateR); val x1 = min(cropW - 1, x + bagDilateR)
                    for (ny in y0..y1) {
                        val nRow = ny * cropW
                        for (nx in x0..x1) bagStrict[nRow + nx] = true
                    }
                }
            }
        }

        val checkLayerVsTop = slotHint == GarmentSlot.LAYER &&
            topProtoLab != null &&
            gLab.squaredDistanceTo(topProtoLab) >= 400.0
        val checkLayerChroma = slotHint == GarmentSlot.LAYER &&
            topProtoLab != null &&
            chromaSq(gLab.a, gLab.b, topProtoLab.a, topProtoLab.b) >= 144.0
        val chromaLimit = max(6.5, coreAbSpread * 1.2)
        val checkTopVsLayer = slotHint == GarmentSlot.TOP &&
            layerProtoLab != null &&
            gLab.squaredDistanceTo(layerProtoLab) >= 400.0
        val strapLimitSq = max(28.0, coreSpread * 2.35).let { it * it }
        val innerBibLimitSq = max(30.0, coreSpread * 2.6).let { it * it }

        for (i in 0 until total) {
            val a = (argbPixels[i] ushr 24) and 0xFF
            if (a <= 24) continue
            val dl = labL[i] - gLab.l
            val da = labA[i] - gLab.a
            val db = labB[i] - gLab.b
            val dGarmSq = dl * dl + da * da + db * db
            val dAbGarmSq = da * da + db * db

            var erase = bagStrict[i] || (jbuBag[i] > 0.04f && dGarmSq > colorLimitSq)
            if (!erase) {
                when (slotHint) {
                    GarmentSlot.LAYER -> {
                        if (checkLayerVsTop) {
                            val dtSq = distSq(labL[i], labA[i], labB[i], topProtoLab)
                            if (dtSq * 3.24 < dGarmSq && dtSq <= 576.0 && dGarmSq >= 324.0) erase = true
                        }
                        if (!erase && checkLayerChroma) {
                            val dtAbSq = chromaSq(labA[i], labB[i], topProtoLab.a, topProtoLab.b)
                            if (dtAbSq * 3.24 < dAbGarmSq && dtAbSq <= chromaLimit * chromaLimit && dAbGarmSq >= 72.25) {
                                erase = true
                            }
                        }
                        if (!erase && coreSpread < 20.0 && dGarmSq > strapLimitSq && (dAbGarmSq >= 196.0 || dl > 18.0)) {
                            erase = true
                        }
                    }
                    GarmentSlot.TOP -> {
                        if (checkTopVsLayer) {
                            val dlSq = distSq(labL[i], labA[i], labB[i], layerProtoLab)
                            if (dlSq * 3.24 < dGarmSq && dlSq <= 484.0 && dGarmSq >= 324.0) erase = true
                        }
                        if (!erase && coreSpread < 14.0 && dGarmSq > innerBibLimitSq) {
                            erase = true
                        }
                    }
                    else -> Unit
                }
            }
            if (erase) argbPixels[i] = Color.TRANSPARENT
        }

        if (slotHint != GarmentSlot.FOOTWEAR) {
            fillSmallMatchingHoles(
                argbPixels = argbPixels,
                srcPixels = srcPixels,
                srcW = srcW,
                cropLeft = cropLeft,
                cropTop = cropTop,
                cropW = cropW,
                cropH = cropH,
                bagStrict = bagStrict,
                gLab = gLab,
                colorLimitSq = colorLimitSq,
            )
        }
        if (slotHint == GarmentSlot.LAYER && maxCoreX > minCoreX && maxCoreY > minCoreY) {
            stripOpenFrontCenterNeckJewelry(
                argbPixels = argbPixels,
                cropW = cropW,
                cropH = cropH,
                x0 = minCoreX,
                y0 = minCoreY,
                x1 = maxCoreX,
                y1 = maxCoreY,
            )
        }
    }

    private fun fillSmallMatchingHoles(
        argbPixels: IntArray,
        srcPixels: IntArray,
        srcW: Int,
        cropLeft: Int,
        cropTop: Int,
        cropW: Int,
        cropH: Int,
        bagStrict: BooleanArray,
        gLab: CielabColorExtractor.LabColor,
        colorLimitSq: Double,
    ) {
        val total = cropW * cropH
        val exterior = BooleanArray(total)
        val queue = IntArray(total)
        var qh = 0; var qt = 0
        fun enqueueIfOpen(idx: Int) {
            if (((argbPixels[idx] ushr 24) and 0xFF) <= 24 && !exterior[idx]) {
                exterior[idx] = true
                queue[qt++] = idx
            }
        }
        for (x in 0 until cropW) {
            enqueueIfOpen(x)
            enqueueIfOpen((cropH - 1) * cropW + x)
        }
        for (y in 1 until cropH - 1) {
            enqueueIfOpen(y * cropW)
            enqueueIfOpen(y * cropW + (cropW - 1))
        }
        while (qh < qt) {
            val cur = queue[qh++]
            val x = cur % cropW
            val y = cur / cropW
            if (x > 0) enqueueIfOpen(cur - 1)
            if (x + 1 < cropW) enqueueIfOpen(cur + 1)
            if (y > 0) enqueueIfOpen(cur - cropW)
            if (y + 1 < cropH) enqueueIfOpen(cur + cropW)
        }
        var fgCount = 0
        for (p in argbPixels) if (((p ushr 24) and 0xFF) > 24) fgCount++
        val maxHole = max(25, (fgCount * 0.006f).toInt())
        val visited = BooleanArray(total)
        val holeQueue = IntArray(total)
        for (start in 0 until total) {
            if (exterior[start] || visited[start] || ((argbPixels[start] ushr 24) and 0xFF) > 24 || bagStrict[start]) continue
            var hq = 0; var ht = 0
            visited[start] = true
            holeQueue[ht++] = start
            var touchesBag = false
            var sumDeSq = 0.0
            while (hq < ht) {
                val cur = holeQueue[hq++]
                if (bagStrict[cur]) touchesBag = true
                val sx = cropLeft + (cur % cropW)
                val sy = cropTop + (cur / cropW)
                val rgb = srcPixels[sy * srcW + sx]
                val lab = CielabColorExtractor.rgbToLab(
                    ((rgb ushr 16) and 0xFF).toDouble(),
                    ((rgb ushr 8) and 0xFF).toDouble(),
                    (rgb and 0xFF).toDouble(),
                )
                sumDeSq += distSq(lab.l, lab.a, lab.b, gLab)
                val x = cur % cropW; val y = cur / cropW
                if (x > 0) { val n = cur - 1; if (!exterior[n] && !visited[n] && ((argbPixels[n] ushr 24) and 0xFF) <= 24) { visited[n] = true; holeQueue[ht++] = n } }
                if (x + 1 < cropW) { val n = cur + 1; if (!exterior[n] && !visited[n] && ((argbPixels[n] ushr 24) and 0xFF) <= 24) { visited[n] = true; holeQueue[ht++] = n } }
                if (y > 0) { val n = cur - cropW; if (!exterior[n] && !visited[n] && ((argbPixels[n] ushr 24) and 0xFF) <= 24) { visited[n] = true; holeQueue[ht++] = n } }
                if (y + 1 < cropH) { val n = cur + cropW; if (!exterior[n] && !visited[n] && ((argbPixels[n] ushr 24) and 0xFF) <= 24) { visited[n] = true; holeQueue[ht++] = n } }
            }
            if (!touchesBag && ht <= maxHole && (sumDeSq / ht) <= minOf(400.0, colorLimitSq)) {
                for (k in 0 until ht) {
                    val idx = holeQueue[k]
                    val sx = cropLeft + (idx % cropW)
                    val sy = cropTop + (idx / cropW)
                    argbPixels[idx] = (0xFF shl 24) or (srcPixels[sy * srcW + sx] and 0x00FFFFFF)
                }
            }
        }
    }

    private fun stripOpenFrontCenterNeckJewelry(
        argbPixels: IntArray,
        cropW: Int,
        cropH: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ) {
        val gw = x1 - x0 + 1
        val gh = y1 - y0 + 1
        val midX0 = (x0 + (gw * 0.42f).toInt()).coerceIn(0, cropW - 1)
        val midX1 = (x0 + (gw * 0.58f).toInt()).coerceIn(midX0, cropW - 1)
        val midY0 = (y0 + (gh * 0.40f).toInt()).coerceIn(0, cropH - 1)
        val midY1 = (y0 + (gh * 0.78f).toInt()).coerceIn(midY0, cropH - 1)
        var midHits = 0
        var midTotal = 0
        for (y in midY0..midY1) {
            val row = y * cropW
            for (x in midX0..midX1) {
                midTotal++
                if (((argbPixels[row + x] ushr 24) and 0xFF) > 24) midHits++
            }
        }
        if (midTotal <= 0 || midHits.toFloat() / midTotal >= 0.20f) return

        val cutY = (y0 + max(8, (gh * 0.08f).toInt())).coerceIn(0, cropH - 1)
        val comps = extractConnectedComponents(
            stride = cropW,
            totalHeight = cropH,
            x0 = 0,
            y0 = cutY,
            x1 = cropW - 1,
            y1 = cropH - 1,
            isActive = { idx -> ((argbPixels[idx] ushr 24) and 0xFF) > 24 },
            rgbAt = { idx -> argbPixels[idx] },
        )
        if (comps.size <= 1) return
        val mainArea = comps[0].area
        val cxA = x0 + (gw * 0.36f).toInt()
        val cxB = x0 + (gw * 0.64f).toInt()
        val maxYCenter = y0 + (gh * 0.38f).toInt()
        for (i in 1 until comps.size) {
            val c = comps[i]
            if (c.area >= max(180, (mainArea * 0.05f).toInt()) || c.maxY > maxYCenter) continue
            var minX = cropW; var maxX = -1
            for (cell in c.cells) {
                val x = cell % cropW
                if (x < minX) minX = x
                if (x > maxX) maxX = x
            }
            if (minX >= cxA && maxX <= cxB) {
                for (cell in c.cells) argbPixels[cell] = Color.TRANSPARENT
            }
        }
    }

    private fun distSq(l: Double, a: Double, b: Double, ref: CielabColorExtractor.LabColor): Double {
        val dl = l - ref.l; val da = a - ref.a; val db = b - ref.b
        return dl * dl + da * da + db * db
    }

    private fun chromaSq(a1: Double, b1: Double, a2: Double, b2: Double): Double {
        val da = a1 - a2; val db = b1 - b2
        return da * da + db * db
    }

    internal fun buildGuideRgb128FromBitmap(
        sourceBitmap: Bitmap,
        letterbox: LetterboxSpec,
    ): IntArray {
        val scaled = if (sourceBitmap.width == LOGIT_SIZE && sourceBitmap.height == LOGIT_SIZE && letterbox.isFullFrame) {
            sourceBitmap
        } else {
            Bitmap.createBitmap(LOGIT_SIZE, LOGIT_SIZE, Bitmap.Config.ARGB_8888).also { dst ->
                val canvas = Canvas(dst)
                canvas.drawColor(LETTERBOX_FILL_COLOR)
                val dstRect = RectF(
                    letterbox.offsetX * 0.25f,
                    letterbox.offsetY * 0.25f,
                    (letterbox.offsetX + letterbox.contentW) * 0.25f,
                    (letterbox.offsetY + letterbox.contentH) * 0.25f,
                )
                canvas.drawBitmap(sourceBitmap, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
        return try {
            IntArray(LOGIT_SIZE * LOGIT_SIZE).also {
                scaled.getPixels(it, 0, LOGIT_SIZE, 0, 0, LOGIT_SIZE, LOGIT_SIZE)
            }
        } finally {
            if (scaled !== sourceBitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private fun buildGuideRgb128FromArgb(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        letterbox: LetterboxSpec,
    ): IntArray {
        val sumR = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val sumG = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val sumB = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val counts = IntArray(LOGIT_SIZE * LOGIT_SIZE)

        val contentOffX = letterbox.offsetX * 0.25f
        val contentOffY = letterbox.offsetY * 0.25f
        val contentScaleX = max(1f, letterbox.contentW * 0.25f)
        val contentScaleY = max(1f, letterbox.contentH * 0.25f)

        val stepX = max(1, width / (LOGIT_SIZE * 2))
        val stepY = max(1, height / (LOGIT_SIZE * 2))
        var y = 0
        while (y < height) {
            val gy = (contentOffY + ((y + 0.5f) / height.toFloat()) * contentScaleY)
                .toInt().coerceIn(0, LOGIT_SIZE - 1)
            val row = y * width
            var x = 0
            while (x < width) {
                val argb = pixelsArgb[row + x]
                if ((argb ushr 24) and 0xFF > 16) {
                    val gx = (contentOffX + ((x + 0.5f) / width.toFloat()) * contentScaleX)
                        .toInt().coerceIn(0, LOGIT_SIZE - 1)
                    val gIdx = gy * LOGIT_SIZE + gx
                    sumR[gIdx] += (argb ushr 16) and 0xFF
                    sumG[gIdx] += (argb ushr 8) and 0xFF
                    sumB[gIdx] += argb and 0xFF
                    counts[gIdx]++
                }
                x += stepX
            }
            y += stepY
        }

        val guide = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        for (i in guide.indices) {
            val c = counts[i]
            if (c > 0) {
                guide[i] = (0xFF shl 24) or ((sumR[i] / c) shl 16) or ((sumG[i] / c) shl 8) or (sumB[i] / c)
            }
        }
        return guide
    }

    private fun extractAlignedForegroundAlpha(foregroundMask: Bitmap?, srcW: Int, srcH: Int): FloatArray? {
        if (foregroundMask == null || foregroundMask.isRecycled) return null
        val aligned = if (foregroundMask.width == srcW && foregroundMask.height == srcH) {
            foregroundMask
        } else {
            Bitmap.createScaledBitmap(foregroundMask, srcW, srcH, true)
        }
        return try {
            val fgArgb = IntArray(srcW * srcH)
            aligned.getPixels(fgArgb, 0, srcW, 0, 0, srcW, srcH)
            FloatArray(srcW * srcH) { i -> ((fgArgb[i] ushr 24) and 0xFF) / 255f }
        } finally {
            if (aligned !== foregroundMask && !aligned.isRecycled) {
                aligned.recycle()
            }
        }
    }

    private fun morphCloseAndBridge128(
        field: FloatArray,
        excl: FloatArray,
        otherCloth: FloatArray,
        expandIntoForeground: Boolean,
    ): FloatArray {
        val dilated = FloatArray(field.size)
        for (y in 0 until LOGIT_SIZE) {
            val row = y * LOGIT_SIZE
            for (x in 0 until LOGIT_SIZE) {
                val idx = row + x
                var maxV = field[idx]
                for (ny in max(0, y - 1)..min(LOGIT_SIZE - 1, y + 1)) {
                    val nRow = ny * LOGIT_SIZE
                    for (nx in max(0, x - 1)..min(LOGIT_SIZE - 1, x + 1)) {
                        val v = field[nRow + nx]
                        if (v > maxV) maxV = v
                    }
                }
                val block = (excl[idx] + otherCloth[idx]).coerceIn(0f, 1f)
                dilated[idx] = max(field[idx], maxV * (1f - block))
            }
        }
        val closed = FloatArray(field.size)
        for (y in 0 until LOGIT_SIZE) {
            val row = y * LOGIT_SIZE
            for (x in 0 until LOGIT_SIZE) {
                val idx = row + x
                var minV = dilated[idx]
                for (ny in max(0, y - 1)..min(LOGIT_SIZE - 1, y + 1)) {
                    val nRow = ny * LOGIT_SIZE
                    for (nx in max(0, x - 1)..min(LOGIT_SIZE - 1, x + 1)) {
                        val v = dilated[nRow + nx]
                        if (v < minV) minV = v
                    }
                }
                closed[idx] = if (expandIntoForeground) {
                    val block = (excl[idx] + otherCloth[idx]).coerceIn(0f, 1f)
                    max(field[idx], max(minV, dilated[idx] * 0.72f * (1f - block)))
                } else {
                    max(field[idx], minV)
                }
            }
        }
        return closed
    }

    private fun dilateAllow128(allow: FloatArray, excl: FloatArray): FloatArray {
        val out = FloatArray(allow.size)
        for (y in 0 until LOGIT_SIZE) {
            val row = y * LOGIT_SIZE
            for (x in 0 until LOGIT_SIZE) {
                val idx = row + x
                if (excl[idx] >= 0.5f) {
                    out[idx] = allow[idx]
                    continue
                }
                var maxV = allow[idx]
                for (ny in max(0, y - 1)..min(LOGIT_SIZE - 1, y + 1)) {
                    val nRow = ny * LOGIT_SIZE
                    for (nx in max(0, x - 1)..min(LOGIT_SIZE - 1, x + 1)) {
                        val v = allow[nRow + nx]
                        if (v > maxV) maxV = v
                    }
                }
                out[idx] = maxV
            }
        }
        return out
    }

    private fun gaussianSmooth128(field: FloatArray): FloatArray {
        val horiz = FloatArray(field.size)
        for (y in 0 until LOGIT_SIZE) {
            val row = y * LOGIT_SIZE
            for (x in 0 until LOGIT_SIZE) {
                val left = field[row + max(0, x - 1)]
                val center = field[row + x]
                val right = field[row + min(LOGIT_SIZE - 1, x + 1)]
                horiz[row + x] = (left + center * 2f + right) * 0.25f
            }
        }
        val out = FloatArray(field.size)
        for (y in 0 until LOGIT_SIZE) {
            val top = max(0, y - 1) * LOGIT_SIZE
            val mid = y * LOGIT_SIZE
            val bot = min(LOGIT_SIZE - 1, y + 1) * LOGIT_SIZE
            for (x in 0 until LOGIT_SIZE) {
                out[mid + x] = (horiz[top + x] + horiz[mid + x] * 2f + horiz[bot + x]) * 0.25f
            }
        }
        return out
    }

    private fun smoothEdgesAlphaBuffer(alphas: FloatArray, w: Int, h: Int): FloatArray {
        if (w < 3 || h < 3) return alphas
        val horiz = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            horiz[row] = alphas[row]
            for (x in 1 until w - 1) {
                val c = alphas[row + x]
                val l = alphas[row + x - 1]
                val r = alphas[row + x + 1]
                horiz[row + x] = if (c in 0.01f..0.99f || kotlin.math.abs(l - c) > 0.05f || kotlin.math.abs(r - c) > 0.05f) {
                    (l + c * 2f + r) * 0.25f
                } else {
                    c
                }
            }
            horiz[row + w - 1] = alphas[row + w - 1]
        }
        val out = FloatArray(w * h)
        System.arraycopy(horiz, 0, out, 0, w)
        for (y in 1 until h - 1) {
            val top = (y - 1) * w
            val mid = y * w
            val bot = (y + 1) * w
            for (x in 0 until w) {
                val c = horiz[mid + x]
                val t = horiz[top + x]
                val b = horiz[bot + x]
                out[mid + x] = if (c in 0.01f..0.99f || kotlin.math.abs(t - c) > 0.05f || kotlin.math.abs(b - c) > 0.05f) {
                    (t + c * 2f + b) * 0.25f
                } else {
                    c
                }
            }
        }
        System.arraycopy(horiz, (h - 1) * w, out, (h - 1) * w, w)
        return out
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun Float.roundToIntCompat(): Int = floor(this + 0.5f).toInt()

    private fun containsLabel(targetLabels: IntArray, candidate: Int): Boolean {
        for (l in targetLabels) {
            if (l == candidate) return true
        }
        return false
    }
}
