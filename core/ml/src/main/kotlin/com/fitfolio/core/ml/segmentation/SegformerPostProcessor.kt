package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.graphics.Color
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.GarmentSlot
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin/Android post-processor for `segformer_b0_clothes` (`[1, 18, 128, 128]` logits)
 * and NCHW ImageNet preprocessing (`[1, 3, 512, 512]`).
 *
 * Verified ATR `id2label` indices:
 * - `4: Upper-clothes` -> [GarmentSlot.TOP] (refined to LAYER when FashionSigLIP predicts outer layer)
 * - `5: Skirt`, `6: Pants`, `7: Dress` -> [GarmentSlot.BOTTOM]
 * - `9: Left-shoe`, `10: Right-shoe` -> merged into [GarmentSlot.FOOTWEAR]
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

    const val MIN_MASK_PIXELS_128 = 96
    const val MIN_MASK_SPAN_128 = 4
    const val MIN_CUTOUT_FOREGROUND_PIXELS = 32
    private const val BBOX_PAD_FRACTION = 0.045f
    private const val BBOX_PAD_FRACTION_FG = 0.07f
    private const val FG_HARD_CUTOFF = 0.04f
    private const val SPATIAL_SIGMA_INV = 0.70f
    private const val JBU_COLOR_INV = 1f / 4200f

    fun isClothingLabel(label: Int): Boolean = when (label) {
        LABEL_UPPER_CLOTHES,
        LABEL_SKIRT,
        LABEL_PANTS,
        LABEL_DRESS,
        LABEL_BELT,
        LABEL_LEFT_SHOE,
        LABEL_RIGHT_SHOE,
        LABEL_SCARF -> true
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

    private data class SlotLabelSpec(
        val slotHint: GarmentSlot,
        val labelIndices: IntArray,
    )

    private val SLOT_SPECS = listOf(
        SlotLabelSpec(GarmentSlot.TOP, intArrayOf(LABEL_UPPER_CLOTHES, LABEL_SCARF)),
        SlotLabelSpec(GarmentSlot.BOTTOM, intArrayOf(LABEL_SKIRT, LABEL_PANTS, LABEL_DRESS)),
        SlotLabelSpec(GarmentSlot.FOOTWEAR, intArrayOf(LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE)),
    )

    fun toNormalizedNchw(sourceBitmap: Bitmap): FloatArray {
        val scaled = if (sourceBitmap.width == INPUT_SIZE && sourceBitmap.height == INPUT_SIZE) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, INPUT_SIZE, INPUT_SIZE, true)
        }
        return try {
            val plane = INPUT_SIZE * INPUT_SIZE
            val pixels = IntArray(plane)
            scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val nchw = FloatArray(CHANNELS * plane)
            val gOffset = plane
            val bOffset = plane * 2
            val inv255 = 1.0f / 255.0f

            for (i in 0 until plane) {
                val argb = pixels[i]
                val r = ((argb ushr 16) and 0xFF) * inv255
                val g = ((argb ushr 8) and 0xFF) * inv255
                val b = (argb and 0xFF) * inv255
                nchw[i] = (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
                nchw[gOffset + i] = (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
                nchw[bOffset + i] = (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
            }
            nchw
        } finally {
            if (scaled !== sourceBitmap) {
                scaled.recycle()
            }
        }
    }

    fun computeArgmaxLabels(logitsNchw: FloatArray): IntArray {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(logitsNchw.size >= NUM_LABELS * spatial) {
            "Expected ${NUM_LABELS * spatial} logits, got ${logitsNchw.size}"
        }
        val labels = IntArray(spatial)
        for (pos in 0 until spatial) {
            var bestClass = 0
            var bestScore = logitsNchw[pos]
            for (c in 1 until NUM_LABELS) {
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
    ): List<SegmentedOutfitPart> {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(labelMap128.size == spatial) {
            "Expected ${LOGIT_SIZE}x$LOGIT_SIZE label map, got ${labelMap128.size}"
        }
        val softmaxProbs = FloatArray(NUM_LABELS * spatial)
        for (i in 0 until spatial) {
            val c = labelMap128[i]
            if (c in 0 until NUM_LABELS) {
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
        )
    }

    /**
     * Extracts anti-aliased, edge-snapped garment parts using full soft SegFormer probabilities,
     * optional high-res [foregroundMask] (`ML Kit Subject Segmentation` / `Lumen Cutout`) outer
     * silhouettes, morphological hole closing, 3x3 color-guided Joint Bilateral Upsampling, and
     * smooth alpha feathering.
     */
    fun extractSmoothParts(
        sourceBitmap: Bitmap,
        logitsNchw: FloatArray,
        foregroundMask: Bitmap? = null,
        minMaskPixels: Int = MIN_MASK_PIXELS_128,
    ): List<SegmentedOutfitPart> {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        require(logitsNchw.size >= NUM_LABELS * spatial) {
            "Expected ${NUM_LABELS * spatial} logits, got ${logitsNchw.size}"
        }
        val softmaxProbs = FloatArray(NUM_LABELS * spatial)
        val argmax = IntArray(spatial)
        for (pos in 0 until spatial) {
            var maxLogit = logitsNchw[pos]
            var bestClass = 0
            for (c in 1 until NUM_LABELS) {
                val v = logitsNchw[c * spatial + pos]
                if (v > maxLogit) {
                    maxLogit = v
                    bestClass = c
                }
            }
            argmax[pos] = bestClass
            var expSum = 0f
            for (c in 0 until NUM_LABELS) {
                val e = kotlin.math.exp((logitsNchw[c * spatial + pos] - maxLogit).coerceIn(-30f, 0f))
                softmaxProbs[c * spatial + pos] = e
                expSum += e
            }
            val invSum = if (expSum > 1e-6f) 1f / expSum else 1f
            for (c in 0 until NUM_LABELS) {
                softmaxProbs[c * spatial + pos] *= invSum
            }
        }
        return extractPartsCore(
            sourceBitmap = sourceBitmap,
            softmaxProbs = softmaxProbs,
            hardLabels128 = argmax,
            foregroundMask = foregroundMask,
            minMaskPixels = minMaskPixels,
        )
    }

    private fun extractPartsCore(
        sourceBitmap: Bitmap,
        softmaxProbs: FloatArray,
        hardLabels128: IntArray,
        foregroundMask: Bitmap?,
        minMaskPixels: Int,
    ): List<SegmentedOutfitPart> {
        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW <= 0 || srcH <= 0) return emptyList()

        val spatial = LOGIT_SIZE * LOGIT_SIZE
        val srcPixels = IntArray(srcW * srcH)
        sourceBitmap.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val guideRgb128 = buildGuideRgb128FromBitmap(sourceBitmap)
        val fgPixels = extractAlignedForegroundAlpha(foregroundMask, srcW, srcH)
        val hasFg = fgPixels != null

        val rawExcl128 = FloatArray(spatial)
        val rawClothAll128 = FloatArray(spatial)
        for (i in 0 until spatial) {
            rawExcl128[i] = softmaxProbs[LABEL_HAT * spatial + i] +
                softmaxProbs[LABEL_HAIR * spatial + i] +
                softmaxProbs[LABEL_SUNGLASSES * spatial + i] +
                softmaxProbs[LABEL_FACE * spatial + i] +
                softmaxProbs[LABEL_LEFT_LEG * spatial + i] +
                softmaxProbs[LABEL_RIGHT_LEG * spatial + i] +
                softmaxProbs[LABEL_LEFT_ARM * spatial + i] +
                softmaxProbs[LABEL_RIGHT_ARM * spatial + i]
            rawClothAll128[i] = softmaxProbs[LABEL_UPPER_CLOTHES * spatial + i] +
                softmaxProbs[LABEL_SKIRT * spatial + i] +
                softmaxProbs[LABEL_PANTS * spatial + i] +
                softmaxProbs[LABEL_DRESS * spatial + i] +
                softmaxProbs[LABEL_LEFT_SHOE * spatial + i] +
                softmaxProbs[LABEL_RIGHT_SHOE * spatial + i] +
                softmaxProbs[LABEL_SCARF * spatial + i]
        }
        val smoothExcl128 = gaussianSmooth128(rawExcl128)

        val parts = ArrayList<SegmentedOutfitPart>(SLOT_SPECS.size)
        for (spec in SLOT_SPECS) {
            val rawSlot128 = FloatArray(spatial)
            val rawOther128 = FloatArray(spatial)
            var count = 0
            var minX = LOGIT_SIZE
            var minY = LOGIT_SIZE
            var maxX = -1
            var maxY = -1

            for (y in 0 until LOGIT_SIZE) {
                val rowBase = y * LOGIT_SIZE
                for (x in 0 until LOGIT_SIZE) {
                    val idx = rowBase + x
                    var slotSum = 0f
                    for (labelIdx in spec.labelIndices) {
                        slotSum += softmaxProbs[labelIdx * spatial + idx]
                    }
                    rawSlot128[idx] = slotSum
                    rawOther128[idx] = (rawClothAll128[idx] - slotSum).coerceAtLeast(0f)

                    if (containsLabel(spec.labelIndices, hardLabels128[idx]) || slotSum >= 0.45f) {
                        count++
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }

            if (count < minMaskPixels) continue
            if ((maxX - minX + 1) < MIN_MASK_SPAN_128 || (maxY - minY + 1) < MIN_MASK_SPAN_128) continue

            // Close small fabric holes & expand slightly into ML Kit foreground borders when available.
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

            val left = max(0, floor(((minX - padX) / LOGIT_SIZE.toFloat()) * srcW).toInt())
            val top = max(0, floor(((minY - padY) / LOGIT_SIZE.toFloat()) * srcH).toInt())
            val right = min(srcW, ceil(((maxX + 1 + padX) / LOGIT_SIZE.toFloat()) * srcW).toInt())
            val bottom = min(srcH, ceil(((maxY + 1 + padY) / LOGIT_SIZE.toFloat()) * srcH).toInt())
            val cropW = right - left
            val cropH = bottom - top
            if (cropW <= 2 || cropH <= 2) continue

            // 1. 3x3 Color-guided Joint Bilateral Upsampling + Foreground Mask edge snapping
            val rawAlphas = FloatArray(cropW * cropH)
            for (cy in 0 until cropH) {
                val sy = top + cy
                val gy = ((sy.toFloat() + 0.5f) / srcH.toFloat()) * LOGIT_SIZE.toFloat() - 0.5f
                val cy128 = gy.roundToIntCompat().coerceIn(0, LOGIT_SIZE - 1)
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

                    val gx = ((sx.toFloat() + 0.5f) / srcW.toFloat()) * LOGIT_SIZE.toFloat() - 0.5f
                    val cx128 = gx.roundToIntCompat().coerceIn(0, LOGIT_SIZE - 1)

                    var wSum = 0f
                    var wSlot = 0f
                    var wExcl = 0f
                    var wOther = 0f

                    val nyStart = max(0, cy128 - 1)
                    val nyEnd = min(LOGIT_SIZE - 1, cy128 + 1)
                    val nxStart = max(0, cx128 - 1)
                    val nxEnd = min(LOGIT_SIZE - 1, cx128 + 1)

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
                        }
                    }

                    val invW = if (wSum > 1e-6f) 1f / wSum else 1f
                    val gSlot = wSlot * invW
                    val gExcl = wExcl * invW
                    val gOther = wOther * invW

                    rawAlphas[dstRow + cx] = if (hasFg) {
                        val totalSubject = gSlot + gExcl * 1.15f + gOther * 1.10f
                        val semanticShare = if (totalSubject > 0.05f) {
                            (gSlot / totalSubject).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val semanticAlpha = smoothstep(0.32f, 0.68f, semanticShare)
                        val fgEdge = smoothstep(0.06f, 0.85f, fgA)
                        min(fgEdge, semanticAlpha)
                    } else {
                        val netCloth = (gSlot - gExcl * 0.90f - gOther * 0.80f).coerceIn(0f, 1f)
                        smoothstep(0.28f, 0.72f, netCloth)
                    }
                }
            }

            // 2. Smooth 3x3 separable feather pass so boundary pixels anti-alias cleanly
            val feathered = smoothEdgesAlphaBuffer(rawAlphas, cropW, cropH)

            // 3. Build tight cropped ARGB cutout removing trailing transparent margins & noise
            var tightMinX = cropW
            var tightMinY = cropH
            var tightMaxX = -1
            var tightMaxY = -1
            var foregroundCount = 0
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

    /**
     * Edge-preserving Single-Garment & Store-Scanner refinement:
     * preserves crisp high-resolution `ML Kit` / `Lumen` garment edges by dilating clothing zones
     * while removing `Face`, `Hair`, `Hat`, `Sunglasses`, `Arms`, and `Legs` via 3x3 Joint Bilateral
     * Upsampling + feathered alpha transitions (never slicing jagged 128x128 blocks).
     */
    fun applySingleGarmentFilter(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        labelMap128: IntArray,
    ): Boolean {
        val spatial = LOGIT_SIZE * LOGIT_SIZE
        if (labelMap128.size < spatial || width <= 0 || height <= 0) return false

        var upperCount = 0
        var dressCount = 0
        var lowerCount = 0
        var shoesCount = 0
        for (i in 0 until spatial) {
            when (labelMap128[i]) {
                LABEL_UPPER_CLOTHES, LABEL_SCARF -> upperCount++
                LABEL_DRESS -> dressCount++
                LABEL_SKIRT, LABEL_PANTS -> lowerCount++
                LABEL_LEFT_SHOE, LABEL_RIGHT_SHOE -> shoesCount++
            }
        }
        val totalPrimary = upperCount + dressCount + lowerCount + shoesCount
        val allowField = FloatArray(spatial)
        val exclField = FloatArray(spatial)
        val hasClothingMask = totalPrimary >= MIN_MASK_PIXELS_128

        val dominantGroup = if (hasClothingMask) {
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
                    LABEL_UPPER_CLOTHES -> c == LABEL_UPPER_CLOTHES || c == LABEL_BELT || c == LABEL_SCARF
                    LABEL_PANTS -> c == LABEL_PANTS || c == LABEL_SKIRT || c == LABEL_BELT
                    LABEL_LEFT_SHOE -> c == LABEL_LEFT_SHOE || c == LABEL_RIGHT_SHOE
                    else -> isClothingLabel(c)
                }
                if (allowed) allowField[i] = 1f
            } else {
                allowField[i] = if (isExcludedHeadOrSkinLabel(c)) 0f else 1f
            }
        }

        // Dilate allowed garment zone softly by 2 grid cells (respecting strong excluded pixels)
        // so high-res ML Kit garment sleeves & hems are never clipped by low-res 128x128 undershoot.
        val dilatedAllow = if (hasClothingMask) {
            val step1 = dilateAllow128(allowField, exclField)
            dilateAllow128(step1, exclField)
        } else {
            allowField
        }
        val smoothAllow = gaussianSmooth128(dilatedAllow)
        val smoothExcl = gaussianSmooth128(exclField)
        val guideRgb128 = buildGuideRgb128FromArgb(pixelsArgb, width, height)

        val fgKeepWeights = FloatArray(width * height)
        for (y in 0 until height) {
            val gy = ((y.toFloat() + 0.5f) / height.toFloat()) * LOGIT_SIZE.toFloat() - 0.5f
            val cy128 = gy.roundToIntCompat().coerceIn(0, LOGIT_SIZE - 1)
            val rowOffset = y * width
            for (x in 0 until width) {
                val argb = pixelsArgb[rowOffset + x]
                val origA = (argb ushr 24) and 0xFF
                if (origA <= 16) continue

                val sr = (argb ushr 16) and 0xFF
                val sg = (argb ushr 8) and 0xFF
                val sb = argb and 0xFF
                val gx = ((x.toFloat() + 0.5f) / width.toFloat()) * LOGIT_SIZE.toFloat() - 0.5f
                val cx128 = gx.roundToIntCompat().coerceIn(0, LOGIT_SIZE - 1)

                var wSum = 0f
                var wAllow = 0f
                var wExcl = 0f
                for (ny in max(0, cy128 - 1)..min(LOGIT_SIZE - 1, cy128 + 1)) {
                    val dy = ny - gy
                    val nRow = ny * LOGIT_SIZE
                    for (nx in max(0, cx128 - 1)..min(LOGIT_SIZE - 1, cx128 + 1)) {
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

    private fun buildGuideRgb128FromBitmap(sourceBitmap: Bitmap): IntArray {
        val scaled = if (sourceBitmap.width == LOGIT_SIZE && sourceBitmap.height == LOGIT_SIZE) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, LOGIT_SIZE, LOGIT_SIZE, true)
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

    private fun buildGuideRgb128FromArgb(pixelsArgb: IntArray, width: Int, height: Int): IntArray {
        val sumR = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val sumG = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val sumB = IntArray(LOGIT_SIZE * LOGIT_SIZE)
        val counts = IntArray(LOGIT_SIZE * LOGIT_SIZE)

        val stepX = max(1, width / (LOGIT_SIZE * 2))
        val stepY = max(1, height / (LOGIT_SIZE * 2))
        var y = 0
        while (y < height) {
            val gy = ((y + 0.5f) / height.toFloat() * LOGIT_SIZE).toInt().coerceIn(0, LOGIT_SIZE - 1)
            val row = y * width
            var x = 0
            while (x < width) {
                val argb = pixelsArgb[row + x]
                if ((argb ushr 24) and 0xFF > 16) {
                    val gx = ((x + 0.5f) / width.toFloat() * LOGIT_SIZE).toInt().coerceIn(0, LOGIT_SIZE - 1)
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
