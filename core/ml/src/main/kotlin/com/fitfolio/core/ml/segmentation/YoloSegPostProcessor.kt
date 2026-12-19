package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.fitfolio.core.model.GarmentSlot
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin pre- and post-processor for `YOLOv8s-seg-fashionpedia` (`[1, 3, 640, 640]` RGB `[0,1]`
 * -> `output0 [1, 49, 8400]` + `protos [1, 32, 160, 160]`).
 *
 * Uses per-slot NMS so an outer `LAYER` (jacket/cardigan/coat) never suppresses an underlying `TOP`
 * shirt, merges left+right `FOOTWEAR` boxes into one pair cutout, and fuses `160x160` soft instance
 * probabilities with high-resolution `Lumen Cutout` foreground alpha when present.
 */
object YoloSegPostProcessor {
    const val INPUT_SIZE = 640
    const val PROTO_SIZE = 160
    const val PROTO_CHANNELS = 32
    const val CHANNELS = 3
    const val NUM_CLASSES = 13
    const val NUM_BOX_FEATURES = 4 + NUM_CLASSES + PROTO_CHANNELS // 49
    const val NUM_ANCHORS = 8400

    private const val DEFAULT_CONF_THRESHOLD = 0.30f
    private const val DEFAULT_NMS_IOU_THRESHOLD = 0.45f
    private const val SAME_SLOT_MERGE_IOU_THRESHOLD = 0.60f
    private const val MIN_BOX_SPAN_640 = 14f
    private const val MASK_PROB_CUTOFF = 0.45f
    private const val FG_HARD_CUTOFF = 0.05f
    private const val BBOX_PAD_FRACTION = 0.05f
    private const val MIN_PART_AREA_FRACTION = 0.008f
    private const val LETTERBOX_FILL = 114

    data class LetterboxTransform(
        val srcW: Int,
        val srcH: Int,
        val offsetX: Float,
        val offsetY: Float,
        val contentW: Float,
        val contentH: Float,
    ) {
        companion object {
            val FULL_FRAME = LetterboxTransform(
                srcW = INPUT_SIZE,
                srcH = INPUT_SIZE,
                offsetX = 0f,
                offsetY = 0f,
                contentW = INPUT_SIZE.toFloat(),
                contentH = INPUT_SIZE.toFloat(),
            )
        }
    }

    data class YoloDetection(
        val classId: Int,
        val slot: GarmentSlot,
        val confidence: Float,
        val left640: Float,
        val top640: Float,
        val right640: Float,
        val bottom640: Float,
        val maskCoeffs: FloatArray,
    ) {
        val area640: Float get() = max(0f, right640 - left640) * max(0f, bottom640 - top640)
    }

    fun slotForClass(
        classId: Int,
        includeAccessories: Boolean = false,
    ): GarmentSlot? = when (classId) {
        0, 1, 2 -> GarmentSlot.TOP       // shirt/blouse, top/t-shirt/sweatshirt, sweater
        3, 4, 5 -> GarmentSlot.LAYER     // cardigan, jacket, coat
        6, 7, 8 -> GarmentSlot.BOTTOM    // pants, shorts, skirt
        9, 10 -> GarmentSlot.ONE_PIECE   // dress, jumpsuit
        11 -> GarmentSlot.FOOTWEAR       // shoe
        12 -> if (includeAccessories) GarmentSlot.ACCESSORY else null // bag/wallet optional accessory
        else -> null
    }

    fun toLetterboxedRgbNchw(sourceBitmap: Bitmap): Pair<FloatArray, LetterboxTransform> {
        val srcW = sourceBitmap.width.coerceAtLeast(1)
        val srcH = sourceBitmap.height.coerceAtLeast(1)
        val scale = min(INPUT_SIZE.toFloat() / srcW, INPUT_SIZE.toFloat() / srcH)
        val contentW = (srcW * scale).coerceIn(1f, INPUT_SIZE.toFloat())
        val contentH = (srcH * scale).coerceIn(1f, INPUT_SIZE.toFloat())
        val offsetX = (INPUT_SIZE - contentW) * 0.5f
        val offsetY = (INPUT_SIZE - contentH) * 0.5f
        val letterbox = LetterboxTransform(
            srcW = srcW,
            srcH = srcH,
            offsetX = offsetX,
            offsetY = offsetY,
            contentW = contentW,
            contentH = contentH,
        )

        val canvasBmp = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.rgb(LETTERBOX_FILL, LETTERBOX_FILL, LETTERBOX_FILL))
            val dstRect = RectF(offsetX, offsetY, offsetX + contentW, offsetY + contentH)
            canvas.drawBitmap(sourceBitmap, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))

            val plane = INPUT_SIZE * INPUT_SIZE
            val pixels = IntArray(plane)
            canvasBmp.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val nchw = FloatArray(CHANNELS * plane)
            val inv255 = 1f / 255f
            for (i in 0 until plane) {
                val argb = pixels[i]
                nchw[i] = ((argb ushr 16) and 0xFF) * inv255
                nchw[plane + i] = ((argb ushr 8) and 0xFF) * inv255
                nchw[2 * plane + i] = (argb and 0xFF) * inv255
            }
            nchw to letterbox
        } finally {
            if (!canvasBmp.isRecycled) canvasBmp.recycle()
        }
    }

    fun decodeAndNmsDetections(
        output0: FloatArray,
        confThreshold: Float = DEFAULT_CONF_THRESHOLD,
        nmsIouThreshold: Float = DEFAULT_NMS_IOU_THRESHOLD,
        letterbox: LetterboxTransform = LetterboxTransform.FULL_FRAME,
        includeAccessories: Boolean = false,
    ): List<YoloDetection> {
        if (output0.size < NUM_BOX_FEATURES * NUM_ANCHORS) return emptyList()
        val validLeft = letterbox.offsetX.coerceIn(0f, INPUT_SIZE.toFloat())
        val validTop = letterbox.offsetY.coerceIn(0f, INPUT_SIZE.toFloat())
        val validRight = (letterbox.offsetX + letterbox.contentW).coerceIn(validLeft, INPUT_SIZE.toFloat())
        val validBottom = (letterbox.offsetY + letterbox.contentH).coerceIn(validTop, INPUT_SIZE.toFloat())
        val classLimit = if (includeAccessories) NUM_CLASSES else (NUM_CLASSES - 1)

        val candidates = ArrayList<YoloDetection>()
        for (a in 0 until NUM_ANCHORS) {
            var bestClass = -1
            var bestScore = confThreshold
            for (c in 0 until classLimit) {
                val s = output0[(4 + c) * NUM_ANCHORS + a]
                if (s >= bestScore) {
                    bestScore = s
                    bestClass = c
                }
            }
            if (bestClass < 0) continue
            val slot = slotForClass(bestClass, includeAccessories) ?: continue

            val cx = output0[a]
            val cy = output0[NUM_ANCHORS + a]
            val bw = output0[2 * NUM_ANCHORS + a]
            val bh = output0[3 * NUM_ANCHORS + a]
            val x1 = (cx - bw * 0.5f).coerceIn(validLeft, validRight)
            val y1 = (cy - bh * 0.5f).coerceIn(validTop, validBottom)
            val x2 = (cx + bw * 0.5f).coerceIn(validLeft, validRight)
            val y2 = (cy + bh * 0.5f).coerceIn(validTop, validBottom)
            if ((x2 - x1) < MIN_BOX_SPAN_640 || (y2 - y1) < MIN_BOX_SPAN_640) continue

            val coeffs = FloatArray(PROTO_CHANNELS)
            for (m in 0 until PROTO_CHANNELS) {
                coeffs[m] = output0[(4 + NUM_CLASSES + m) * NUM_ANCHORS + a]
            }
            candidates.add(
                YoloDetection(
                    classId = bestClass,
                    slot = slot,
                    confidence = bestScore,
                    left640 = x1,
                    top640 = y1,
                    right640 = x2,
                    bottom640 = y2,
                    maskCoeffs = coeffs,
                ),
            )
        }
        if (candidates.isEmpty()) return emptyList()

        // Per-slot NMS keeps overlapping LAYER + TOP (e.g., jacket worn over t-shirt) distinct!
        val kept = ArrayList<YoloDetection>()
        val bySlot = candidates.groupBy { it.slot }
        for ((_, group) in bySlot) {
            val sorted = group.sortedByDescending { it.confidence }
            val slotKept = ArrayList<YoloDetection>()
            for (cand in sorted) {
                val suppressed = slotKept.any { prev -> boxIou(prev, cand) > nmsIouThreshold }
                if (!suppressed) {
                    slotKept.add(cand)
                }
            }
            kept.addAll(slotKept)
        }
        return kept
    }

    fun extractSegmentedParts(
        sourceBitmap: Bitmap,
        output0: FloatArray,
        protos: FloatArray,
        foregroundMask: Bitmap? = null,
        letterbox: LetterboxTransform,
        confThreshold: Float = DEFAULT_CONF_THRESHOLD,
        includeAccessories: Boolean = false,
    ): List<SegmentedOutfitPart> {
        if (protos.size < PROTO_CHANNELS * PROTO_SIZE * PROTO_SIZE) return emptyList()
        val detections = decodeAndNmsDetections(
            output0 = output0,
            confThreshold = confThreshold,
            letterbox = letterbox,
            includeAccessories = includeAccessories,
        )
        if (detections.isEmpty()) return emptyList()

        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW <= 0 || srcH <= 0) return emptyList()
        val srcPixels = IntArray(srcW * srcH)
        sourceBitmap.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val fgAlpha = extractForegroundAlpha(foregroundMask, srcW, srcH)

        // Group footwear instances into one shoe-pair mask; keep primary high-confidence instances
        // for other slots (suppressing tiny fragments within the same slot).
        val iterSlots = buildList {
            add(GarmentSlot.LAYER)
            add(GarmentSlot.TOP)
            add(GarmentSlot.ONE_PIECE)
            add(GarmentSlot.BOTTOM)
            if (includeAccessories) {
                add(GarmentSlot.ACCESSORY)
            }
        }
        val slotGroups = buildList {
            val footwearDets = detections.filter { it.slot == GarmentSlot.FOOTWEAR }.take(2)
            if (footwearDets.isNotEmpty()) {
                add(GarmentSlot.FOOTWEAR to footwearDets)
            }
            for (slot in iterSlots) {
                val dets = detections.filter { it.slot == slot }
                    .sortedByDescending { it.confidence * kotlin.math.sqrt(max(1f, it.area640)) }
                if (dets.isEmpty()) continue
                val primary = dets.first()
                val keptList = mutableListOf(primary)
                // Allow a second distinct same-slot item only if spatial IoU is low & confident
                for (extra in dets.drop(1)) {
                    if (extra.confidence >= 0.45f &&
                        keptList.none { boxIou(it, extra) > SAME_SLOT_MERGE_IOU_THRESHOLD } &&
                        keptList.size < 2
                    ) {
                        keptList.add(extra)
                    }
                }
                for (item in keptList) {
                    add(slot to listOf(item))
                }
            }
        }

        val minPixels = max(64, (srcW * srcH * MIN_PART_AREA_FRACTION).roundToInt())
        val protoPlane = PROTO_SIZE * PROTO_SIZE
        val parts = ArrayList<SegmentedOutfitPart>(slotGroups.size)

        for ((slot, group) in slotGroups) {
            val mask160 = FloatArray(protoPlane)
            var unionL = INPUT_SIZE.toFloat()
            var unionT = INPUT_SIZE.toFloat()
            var unionR = 0f
            var unionB = 0f
            for (det in group) {
                unionL = min(unionL, det.left640)
                unionT = min(unionT, det.top640)
                unionR = max(unionR, det.right640)
                unionB = max(unionB, det.bottom640)
            }
            projectDetectionsToMask160(group = group, protos = protos, dstMask160 = mask160)

            // Convert 640 letterbox bounding box to source pixel bounds + safety pad
            val contentW = max(1f, letterbox.contentW)
            val contentH = max(1f, letterbox.contentH)
            val sx1 = (((unionL - letterbox.offsetX) / contentW) * srcW).toInt()
            val sy1 = (((unionT - letterbox.offsetY) / contentH) * srcH).toInt()
            val sx2 = (((unionR - letterbox.offsetX) / contentW) * srcW).toInt()
            val sy2 = (((unionB - letterbox.offsetY) / contentH) * srcH).toInt()
            val padX = max(4, ((sx2 - sx1) * BBOX_PAD_FRACTION).roundToInt())
            val padY = max(4, ((sy2 - sy1) * BBOX_PAD_FRACTION).roundToInt())
            val cropL = (sx1 - padX).coerceIn(0, srcW - 1)
            val cropT = (sy1 - padY).coerceIn(0, srcH - 1)
            val cropR = (sx2 + padX).coerceIn(cropL, srcW - 1)
            val cropB = (sy2 + padY).coerceIn(cropT, srcH - 1)
            val cropW = cropR - cropL + 1
            val cropH = cropB - cropT + 1
            if (cropW < 8 || cropH < 8) continue

            val outPixels = IntArray(cropW * cropH)
            var opaqueCount = 0
            var actualMinX = cropW
            var actualMinY = cropH
            var actualMaxX = -1
            var actualMaxY = -1

            val protoScaleX = (contentW * 0.25f) / srcW.toFloat()
            val protoScaleY = (contentH * 0.25f) / srcH.toFloat()
            val protoOffX = letterbox.offsetX * 0.25f
            val protoOffY = letterbox.offsetY * 0.25f

            for (cy in 0 until cropH) {
                val srcY = cropT + cy
                val py = (protoOffY + (srcY + 0.5f) * protoScaleY - 0.5f).coerceIn(0f, (PROTO_SIZE - 1).toFloat())
                val dstRow = cy * cropW
                val srcRow = srcY * srcW
                for (cx in 0 until cropW) {
                    val srcX = cropL + cx
                    val px = (protoOffX + (srcX + 0.5f) * protoScaleX - 0.5f).coerceIn(0f, (PROTO_SIZE - 1).toFloat())
                    val instProb = sampleBilinear160(mask160, px, py)
                    val fgProb = fgAlpha?.get(srcRow + srcX) ?: 1f

                    val combined = if (fgAlpha != null) {
                        if (fgProb < FG_HARD_CUTOFF) {
                            0f
                        } else {
                            // Favor YOLO instance boundary inside foreground region, sharpened by Lumen edge
                            (instProb * 0.55f + min(instProb, fgProb) * 0.45f)
                        }
                    } else {
                        instProb
                    }

                    val alpha = if (combined < MASK_PROB_CUTOFF) {
                        0
                    } else {
                        smoothAlpha(combined, MASK_PROB_CUTOFF - 0.10f, MASK_PROB_CUTOFF + 0.14f)
                    }
                    if (alpha > 16) {
                        val rgb = srcPixels[srcRow + srcX] and 0x00FFFFFF
                        outPixels[dstRow + cx] = (alpha shl 24) or rgb
                        if (alpha >= 64) {
                            opaqueCount++
                            if (cx < actualMinX) actualMinX = cx
                            if (cx > actualMaxX) actualMaxX = cx
                            if (cy < actualMinY) actualMinY = cy
                            if (cy > actualMaxY) actualMaxY = cy
                        }
                    }
                }
            }

            if (opaqueCount < minPixels || actualMaxX <= actualMinX || actualMaxY <= actualMinY) continue

            val tightL = (cropL + actualMinX).coerceIn(0, srcW - 1)
            val tightT = (cropT + actualMinY).coerceIn(0, srcH - 1)
            val tightR = (cropL + actualMaxX).coerceIn(tightL, srcW - 1)
            val tightB = (cropT + actualMaxY).coerceIn(tightT, srcH - 1)
            val tightW = tightR - tightL + 1
            val tightH = tightB - tightT + 1

            val croppedPixels = if (tightW == cropW && tightH == cropH) {
                outPixels
            } else {
                IntArray(tightW * tightH).also { dst ->
                    for (ry in 0 until tightH) {
                        System.arraycopy(outPixels, (actualMinY + ry) * cropW + actualMinX, dst, ry * tightW, tightW)
                    }
                }
            }

            val cutoutBmp = Bitmap.createBitmap(tightW, tightH, Bitmap.Config.ARGB_8888)
            cutoutBmp.setPixels(croppedPixels, 0, tightW, 0, 0, tightW, tightH)
            parts.add(
                SegmentedOutfitPart(
                    slotHint = slot,
                    cutoutBitmap = cutoutBmp,
                    boundingBoxLeft = tightL,
                    boundingBoxTop = tightT,
                    boundingBoxRight = tightR,
                    boundingBoxBottom = tightB,
                    pixelCount = opaqueCount,
                ),
            )
        }

        // Canonical top-to-bottom presentation order: LAYER -> TOP -> ONE_PIECE -> BOTTOM -> FOOTWEAR -> ACCESSORY
        val order = mapOf(
            GarmentSlot.LAYER to 0,
            GarmentSlot.TOP to 1,
            GarmentSlot.ONE_PIECE to 2,
            GarmentSlot.BOTTOM to 3,
            GarmentSlot.FOOTWEAR to 4,
            GarmentSlot.ACCESSORY to 5,
        )
        return parts.sortedWith(
            compareBy<SegmentedOutfitPart> { order[it.slotHint] ?: 9 }.thenBy { it.boundingBoxTop },
        )
    }

    private fun extractForegroundAlpha(foregroundMask: Bitmap?, srcW: Int, srcH: Int): FloatArray? {
        if (foregroundMask == null || foregroundMask.isRecycled || foregroundMask.width <= 0 || foregroundMask.height <= 0) {
            return null
        }
        val aligned = if (foregroundMask.width == srcW && foregroundMask.height == srcH) {
            foregroundMask
        } else {
            Bitmap.createScaledBitmap(foregroundMask, srcW, srcH, true)
        }
        return try {
            val px = IntArray(srcW * srcH)
            aligned.getPixels(px, 0, srcW, 0, 0, srcW, srcH)
            FloatArray(srcW * srcH) { i -> ((px[i] ushr 24) and 0xFF) / 255f }
        } finally {
            if (aligned !== foregroundMask && !aligned.isRecycled) aligned.recycle()
        }
    }

    private fun sampleBilinear160(grid: FloatArray, x: Float, y: Float): Float {
        val x0 = floor(x).toInt().coerceIn(0, PROTO_SIZE - 1)
        val y0 = floor(y).toInt().coerceIn(0, PROTO_SIZE - 1)
        val x1 = (x0 + 1).coerceAtMost(PROTO_SIZE - 1)
        val y1 = (y0 + 1).coerceAtMost(PROTO_SIZE - 1)
        val fx = x - x0
        val fy = y - y0
        val v00 = grid[y0 * PROTO_SIZE + x0]
        val v10 = grid[y0 * PROTO_SIZE + x1]
        val v01 = grid[y1 * PROTO_SIZE + x0]
        val v11 = grid[y1 * PROTO_SIZE + x1]
        val top = v00 + (v10 - v00) * fx
        val bot = v01 + (v11 - v01) * fx
        return top + (bot - top) * fy
    }

    private fun smoothAlpha(v: Float, edge0: Float, edge1: Float): Int {
        val t = ((v - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        return (smooth * 255f).roundToInt().coerceIn(0, 255)
    }

    /**
     * Projects high-confidence YOLO `bag` detections (class `12`, e.g. leather crossbody straps +
     * pouches matching jacket color) onto SegFormer's `128x128` grid so occluded sleeves and chest
     * pockets cleanly exclude overlapping bags/buckles without blotting low-confidence boxes.
     */
    fun extractHighConfBagMask128(
        output0: FloatArray,
        protos: FloatArray,
        yoloLetterbox: LetterboxTransform,
        segLetterbox: SegformerPostProcessor.LetterboxSpec = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        minConfidence: Float = 0.52f,
    ): FloatArray? {
        val protoPlane = PROTO_SIZE * PROTO_SIZE
        if (output0.size < NUM_BOX_FEATURES * NUM_ANCHORS || protos.size < PROTO_CHANNELS * protoPlane) {
            return null
        }
        val bagDets = decodeAndNmsDetections(
            output0 = output0,
            confThreshold = minConfidence,
            nmsIouThreshold = DEFAULT_NMS_IOU_THRESHOLD,
            letterbox = yoloLetterbox,
            includeAccessories = true,
        ).filter { it.classId == 12 && it.confidence <= 1.05f }
        if (bagDets.isEmpty()) return null

        val mask160 = FloatArray(protoPlane)
        projectDetectionsToMask160(group = bagDets, protos = protos, dstMask160 = mask160)

        val segSide = SegformerPostProcessor.LOGIT_SIZE
        val segOffX128 = segLetterbox.offsetX * 0.25f
        val segOffY128 = segLetterbox.offsetY * 0.25f
        val segSpanX128 = max(1f, segLetterbox.contentW * 0.25f)
        val segSpanY128 = max(1f, segLetterbox.contentH * 0.25f)
        val yoloOffX160 = yoloLetterbox.offsetX * 0.25f
        val yoloOffY160 = yoloLetterbox.offsetY * 0.25f
        val yoloSpanX160 = max(1f, yoloLetterbox.contentW * 0.25f)
        val yoloSpanY160 = max(1f, yoloLetterbox.contentH * 0.25f)

        val mask128 = FloatArray(segSide * segSide)
        var anyNonZero = false
        for (y in 0 until segSide) {
            val v = ((y + 0.5f - segOffY128) / segSpanY128)
            if (v !in 0f..1f) continue
            val py = (yoloOffY160 + v * yoloSpanY160 - 0.5f).coerceIn(0f, (PROTO_SIZE - 1).toFloat())
            val rowOff = y * segSide
            for (x in 0 until segSide) {
                val u = ((x + 0.5f - segOffX128) / segSpanX128)
                if (u !in 0f..1f) continue
                val px = (yoloOffX160 + u * yoloSpanX160 - 0.5f).coerceIn(0f, (PROTO_SIZE - 1).toFloat())
                val p = sampleBilinear160(mask160, px, py)
                if (p > 0.02f) {
                    mask128[rowOff + x] = p
                    anyNonZero = true
                }
            }
        }
        return if (anyNonZero) mask128 else null
    }

    private fun projectDetectionsToMask160(
        group: List<YoloDetection>,
        protos: FloatArray,
        dstMask160: FloatArray,
    ) {
        val protoPlane = PROTO_SIZE * PROTO_SIZE
        for (det in group) {
            val px1 = floor(det.left640 * 0.25f).toInt().coerceIn(0, PROTO_SIZE - 1)
            val py1 = floor(det.top640 * 0.25f).toInt().coerceIn(0, PROTO_SIZE - 1)
            val px2 = kotlin.math.ceil(det.right640 * 0.25f).toInt().coerceIn(px1, PROTO_SIZE - 1)
            val py2 = kotlin.math.ceil(det.bottom640 * 0.25f).toInt().coerceIn(py1, PROTO_SIZE - 1)
            val coeffs = det.maskCoeffs

            for (py in py1..py2) {
                val rowOff = py * PROTO_SIZE
                for (px in px1..px2) {
                    val pos = rowOff + px
                    var dot = 0f
                    for (c in 0 until PROTO_CHANNELS) {
                        dot += coeffs[c] * protos[c * protoPlane + pos]
                    }
                    val prob = 1f / (1f + exp((-dot).coerceIn(-16f, 16f)))
                    if (prob > dstMask160[pos]) {
                        dstMask160[pos] = prob
                    }
                }
            }
        }
    }

    private fun boxIou(a: YoloDetection, b: YoloDetection): Float {
        val xx1 = max(a.left640, b.left640)
        val yy1 = max(a.top640, b.top640)
        val xx2 = min(a.right640, b.right640)
        val yy2 = min(a.bottom640, b.bottom640)
        val inter = max(0f, xx2 - xx1) * max(0f, yy2 - yy1)
        val union = a.area640 + b.area640 - inter
        return if (union > 1e-6f) inter / union else 0f
    }
}
