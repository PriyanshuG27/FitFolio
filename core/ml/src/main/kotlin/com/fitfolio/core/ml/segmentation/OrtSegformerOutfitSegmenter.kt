package com.fitfolio.core.ml.segmentation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.util.Log
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ml.ort.OrtSessionFactory
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dual-engine SOTA outfit segmentation backend:
 * 1. Primary multi-garment splitter: `YOLOv8s-seg-fashionpedia` (`[1, 3, 640, 640]` -> instance masks
 *    that keep overlapping `LAYER` + `TOP` cleanly separated).
 * 2. Primary semantic parser & recall fallback: `sayeed99/segformer-b3-fashion` (`47` Fashionpedia
 *    labels `[1, 47, 128, 128]`), falling back cleanly to `segformer_b0_clothes` (`18` labels).
 *
 * Each ONNX Runtime session is opened and deterministically closed inside `finally` before any
 * next model runs so peak RAM stays minimal.
 */
@Singleton
class OrtSegformerOutfitSegmenter @Inject constructor(
    private val modelManager: ModelManager,
) : OutfitPartSegmenter {

    override suspend fun extractClothesInference(sourceBitmap: Bitmap): SegformerInferenceResult? =
        extractClothesInference(sourceBitmap, separateLayer = false)

    private suspend fun extractClothesInference(
        sourceBitmap: Bitmap,
        separateLayer: Boolean,
    ): SegformerInferenceResult? = withContext(Dispatchers.Default) {
        val b3File = modelManager.resolveVerifiedModelFile(
            kind = ModelKind.SEGFORMER_B3_FASHION,
            verifyChecksum = true,
        )
        if (b3File != null) {
            return@withContext runSegformerModel(
                sourceBitmap = sourceBitmap,
                modelFile = b3File,
                isB3 = true,
                separateLayer = separateLayer,
            )
        }
        val b0File = modelManager.resolveVerifiedModelFile(
            kind = ModelKind.SEGFORMER_B0_CLOTHES,
            verifyChecksum = true,
        )
        if (b0File != null) {
            return@withContext runSegformerModel(
                sourceBitmap = sourceBitmap,
                modelFile = b0File,
                isB3 = false,
                separateLayer = false,
            )
        }
        Log.w(TAG, "Neither SEGFORMER_B3_FASHION nor SEGFORMER_B0_CLOTHES present/verified on disk")
        null
    }

    private fun runSegformerModel(
        sourceBitmap: Bitmap,
        modelFile: File,
        isB3: Boolean,
        separateLayer: Boolean = false,
    ): SegformerInferenceResult {
        val (nchwInput, letterbox) = SegformerPostProcessor.toLetterboxedNchw(sourceBitmap)
        val inputShape = longArrayOf(
            1L,
            SegformerPostProcessor.CHANNELS.toLong(),
            SegformerPostProcessor.INPUT_SIZE.toLong(),
            SegformerPostProcessor.INPUT_SIZE.toLong(),
        )
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        val expectedRawLen = if (isB3) SegformerB3Mapper.B3_NUM_LABELS * spatial else SegformerPostProcessor.NUM_LABELS * spatial

        val rawLogits = OrtSessionFactory.withOrtSession(
            modelPath = modelFile.absolutePath,
            tag = TAG,
        ) { env, session ->
            var inputTensor: OnnxTensor? = null
            var result: OrtSession.Result? = null
            try {
                val inputName = if (INPUT_NAME in session.inputNames) {
                    INPUT_NAME
                } else {
                    session.inputNames.firstOrNull() ?: INPUT_NAME
                }
                inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwInput), inputShape)
                val requestedOutputs = if (OUTPUT_NAME in session.outputNames) {
                    setOf(OUTPUT_NAME)
                } else {
                    session.outputNames
                }
                result = session.run(mapOf(inputName to inputTensor), requestedOutputs)

                val outputTensor = findTensor(result, OUTPUT_NAME)
                    ?: error("Missing '$OUTPUT_NAME' tensor from SegFormer session")
                val buf = outputTensor.floatBuffer.duplicate()
                val actualLen = buf.remaining()
                require(actualLen == expectedRawLen || SegformerB3Mapper.isB3OutputLength(actualLen)) {
                    "Expected $expectedRawLen SegFormer logits, got $actualLen"
                }
                FloatArray(actualLen).also { buf.get(it) }
            } finally {
                runCatching { result?.close() }
                runCatching { inputTensor?.close() }
            }
        }
        val canonicalLogits = if (SegformerB3Mapper.isB3OutputLength(rawLogits.size)) {
            if (separateLayer) {
                val guideRgb128 = SegformerPostProcessor.buildGuideRgb128FromBitmap(sourceBitmap, letterbox)
                SegformerB3Mapper.project47LogitsToCanonical19WithLayer(rawLogits, guideRgb128)
            } else {
                SegformerB3Mapper.project47LogitsToCanonical18(rawLogits)
            }
        } else {
            rawLogits
        }
        return SegformerInferenceResult(logitsNchw = canonicalLogits, letterbox = letterbox)
    }

    private data class YoloExtractionResult(
        val parts: List<SegmentedOutfitPart>,
        val highConfBagMask128: FloatArray?,
    )

    private fun runYoloSegModel(
        sourceBitmap: Bitmap,
        modelFile: File,
        foregroundMask: Bitmap?,
        includeAccessories: Boolean = false,
    ): YoloExtractionResult {
        val (nchwInput, letterbox) = YoloSegPostProcessor.toLetterboxedRgbNchw(sourceBitmap)
        val inputShape = longArrayOf(
            1L,
            YoloSegPostProcessor.CHANNELS.toLong(),
            YoloSegPostProcessor.INPUT_SIZE.toLong(),
            YoloSegPostProcessor.INPUT_SIZE.toLong(),
        )
        val expectedOut0 = YoloSegPostProcessor.NUM_BOX_FEATURES * YoloSegPostProcessor.NUM_ANCHORS
        val expectedProtos = YoloSegPostProcessor.PROTO_CHANNELS *
            YoloSegPostProcessor.PROTO_SIZE *
            YoloSegPostProcessor.PROTO_SIZE

        val (output0, protos) = OrtSessionFactory.withOrtSession(
            modelPath = modelFile.absolutePath,
            tag = TAG,
        ) { env, session ->
            var inputTensor: OnnxTensor? = null
            var result: OrtSession.Result? = null
            try {
                val inputName = session.inputNames.firstOrNull() ?: YOLO_INPUT_NAME
                inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwInput), inputShape)
                result = session.run(mapOf(inputName to inputTensor), session.outputNames)

                var out0Arr: FloatArray? = null
                var protoArr: FloatArray? = null
                for (entry in result) {
                    val tensor = entry.value as? OnnxTensor ?: continue
                    val buf = tensor.floatBuffer?.duplicate() ?: continue
                    when (buf.remaining()) {
                        expectedOut0 -> out0Arr = FloatArray(expectedOut0).also { buf.get(it) }
                        expectedProtos -> protoArr = FloatArray(expectedProtos).also { buf.get(it) }
                    }
                }
                val finalOut0 = out0Arr ?: error("Missing [1,49,8400] output0 tensor from YOLOv8s-seg session")
                val finalProtos = protoArr ?: error("Missing [1,32,160,160] protos tensor from YOLOv8s-seg session")
                finalOut0 to finalProtos
            } finally {
                runCatching { result?.close() }
                runCatching { inputTensor?.close() }
            }
        }
        val parts = YoloSegPostProcessor.extractSegmentedParts(
            sourceBitmap = sourceBitmap,
            output0 = output0,
            protos = protos,
            foregroundMask = foregroundMask,
            letterbox = letterbox,
            includeAccessories = includeAccessories,
        )
        val bagMask128 = YoloSegPostProcessor.extractHighConfBagMask128(
            output0 = output0,
            protos = protos,
            yoloLetterbox = letterbox,
        )
        return YoloExtractionResult(parts = parts, highConfBagMask128 = bagMask128)
    }

    override suspend fun extractClothesLogits(sourceBitmap: Bitmap): FloatArray? =
        extractClothesInference(sourceBitmap)?.logitsNchw

    override suspend fun extractClothesLabelMap(sourceBitmap: Bitmap): IntArray? {
        val logits = extractClothesLogits(sourceBitmap) ?: return null
        return SegformerPostProcessor.computeArgmaxLabels(logits)
    }

    override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>? =
        segmentOutfitPartsWithForeground(sourceBitmap, foregroundMask = null, includeAccessories = false)

    override suspend fun segmentOutfitPartsWithForeground(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
    ): List<SegmentedOutfitPart>? =
        segmentOutfitPartsWithForeground(sourceBitmap, foregroundMask, includeAccessories = false)

    override suspend fun segmentOutfitPartsWithForeground(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
        includeAccessories: Boolean,
    ): List<SegmentedOutfitPart>? =
        segmentOutfitPartsDetailed(
            sourceBitmap = sourceBitmap,
            foregroundMask = foregroundMask,
            includeAccessories = includeAccessories,
        )?.parts

    override suspend fun segmentOutfitPartsDetailed(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
        includeAccessories: Boolean,
    ): OutfitSegmentationDetails? = withContext(Dispatchers.Default) {
        val yoloFile = modelManager.resolveVerifiedModelFile(
            kind = ModelKind.YOLO_FASHION_SEG,
            verifyChecksum = true,
        )
        val yoloResult = if (yoloFile != null) {
            runCatching { runYoloSegModel(sourceBitmap, yoloFile, foregroundMask, includeAccessories) }
                .onFailure { Log.w(TAG, "YOLOv8s-seg failed cleanly, falling back to SegFormer: ${it.message}") }
                .getOrNull()
        } else {
            null
        }
        val yoloParts = yoloResult?.parts

        // Return YOLO directly only for multi-garment outfits without open outerwear / asymmetric upper panels;
        // open jackets, coats, vests, and overshirts cascade into color-aware SegFormer-B3 so both sleeves
        // and lapels remain symmetrical without halving.
        if (yoloParts != null && yoloParts.size >= 2 && !yoloNeedsUpperOrLayerRepair(yoloParts)) {
            return@withContext OutfitSegmentationDetails(
                parts = sortByCanonicalSlotOrder(yoloParts),
                segformerInference = null,
            )
        }

        val inference = extractClothesInference(sourceBitmap, separateLayer = true)
        if (inference == null) {
            return@withContext yoloParts?.let {
                OutfitSegmentationDetails(parts = sortByCanonicalSlotOrder(it), segformerInference = null)
            }
        }
        val segformerParts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = sourceBitmap,
            logitsNchw = inference.logitsNchw,
            foregroundMask = foregroundMask,
            letterbox = inference.letterbox,
            includeAccessories = includeAccessories,
            extraBagExcl128 = yoloResult?.highConfBagMask128,
        )

        if (yoloParts.isNullOrEmpty()) {
            if (segformerParts.isEmpty()) {
                val labelMap = SegformerPostProcessor.computeArgmaxLabels(inference.logitsNchw)
                val counts = IntArray(SegformerPostProcessor.LAYER_NUM_LABELS)
                for (c in labelMap) {
                    if (c in counts.indices) counts[c]++
                }
                Log.w(
                    TAG,
                    "SegFormer produced 0 parts for ${sourceBitmap.width}x${sourceBitmap.height}; " +
                        "layer=${counts[SegformerPostProcessor.LABEL_LAYER]}, " +
                        "upper=${counts[SegformerPostProcessor.LABEL_UPPER_CLOTHES]}, " +
                        "skirt=${counts[SegformerPostProcessor.LABEL_SKIRT]}, " +
                        "pants=${counts[SegformerPostProcessor.LABEL_PANTS]}, " +
                        "dress=${counts[SegformerPostProcessor.LABEL_DRESS]}, " +
                        "shoes=${counts[SegformerPostProcessor.LABEL_LEFT_SHOE] + counts[SegformerPostProcessor.LABEL_RIGHT_SHOE]}",
                )
            }
            return@withContext OutfitSegmentationDetails(
                parts = sortByCanonicalSlotOrder(segformerParts),
                segformerInference = inference,
            )
        }

        val fused = fuseYoloAndSegformerParts(yoloParts = yoloParts, segformerParts = segformerParts)
        OutfitSegmentationDetails(
            parts = fused,
            segformerInference = inference,
        )
    }

    internal fun yoloNeedsUpperOrLayerRepair(yoloParts: List<SegmentedOutfitPart>): Boolean {
        if (yoloParts.any { it.slotHint == GarmentSlot.LAYER }) return true
        val top = yoloParts.firstOrNull { it.slotHint == GarmentSlot.TOP } ?: return false
        val bottom = yoloParts.firstOrNull { it.slotHint == GarmentSlot.BOTTOM } ?: return false
        val topW = kotlin.math.max(1, top.boundingBoxRight - top.boundingBoxLeft).toFloat()
        val bottomW = kotlin.math.max(1, bottom.boundingBoxRight - bottom.boundingBoxLeft).toFloat()
        val topCx = (top.boundingBoxLeft + top.boundingBoxRight) * 0.5f
        val bottomCx = (bottom.boundingBoxLeft + bottom.boundingBoxRight) * 0.5f
        return topW < bottomW * 0.72f && kotlin.math.abs(topCx - bottomCx) > bottomW * 0.14f
    }

    internal fun fuseYoloAndSegformerParts(
        yoloParts: List<SegmentedOutfitPart>,
        segformerParts: List<SegmentedOutfitPart>,
    ): List<SegmentedOutfitPart> {
        val needsRepair = yoloNeedsUpperOrLayerRepair(yoloParts)
        val segLayer = segformerParts.firstOrNull { it.slotHint == GarmentSlot.LAYER }
        val segTop = segformerParts.firstOrNull { it.slotHint == GarmentSlot.TOP }
        val yoloTop = yoloParts.firstOrNull { it.slotHint == GarmentSlot.TOP }
        val segHasImprovedTop = yoloTop != null &&
            segTop != null &&
            (segTop.boundingBoxRight - segTop.boundingBoxLeft) >
            (yoloTop.boundingBoxRight - yoloTop.boundingBoxLeft) * 1.15f
        val replaceUpperWithSegformer = needsRepair && (segLayer != null || segHasImprovedTop)

        val fused = ArrayList<SegmentedOutfitPart>(yoloParts.size + segformerParts.size)
        val coveredSlots = HashSet<GarmentSlot>()

        for (yoloPart in yoloParts) {
            val dropYoloUpper = when {
                !replaceUpperWithSegformer -> false
                yoloPart.slotHint == GarmentSlot.LAYER -> segLayer != null
                yoloPart.slotHint == GarmentSlot.TOP ->
                    segTop != null || (
                        segLayer != null && (
                            partBoxIoU(yoloPart, segLayer) >= 0.25f ||
                                boxContainmentFraction(yoloPart, segLayer) >= 0.55f
                            )
                        )
                else -> false
            }
            if (dropYoloUpper) {
                if (!yoloPart.cutoutBitmap.isRecycled) yoloPart.cutoutBitmap.recycle()
            } else {
                fused.add(yoloPart)
                coveredSlots.add(yoloPart.slotHint)
            }
        }

        for (candidate in segformerParts) {
            val isReplacedUpper = replaceUpperWithSegformer &&
                (candidate.slotHint == GarmentSlot.LAYER || candidate.slotHint == GarmentSlot.TOP)
            val overlapsExisting = fused.any { existing ->
                partBoxIoU(existing, candidate) >= 0.35f ||
                    boxContainmentFraction(inner = candidate, outer = existing) >= 0.55f
            }
            if (candidate.slotHint !in coveredSlots && (isReplacedUpper || !overlapsExisting)) {
                fused.add(candidate)
                coveredSlots.add(candidate.slotHint)
            } else if (!candidate.cutoutBitmap.isRecycled) {
                candidate.cutoutBitmap.recycle()
            }
        }
        return sortByCanonicalSlotOrder(fused)
    }

    private fun sortByCanonicalSlotOrder(parts: List<SegmentedOutfitPart>): List<SegmentedOutfitPart> =
        parts.sortedBy { part ->
            when (part.slotHint) {
                GarmentSlot.LAYER -> 0
                GarmentSlot.TOP -> 1
                GarmentSlot.ONE_PIECE -> 2
                GarmentSlot.BOTTOM -> 3
                GarmentSlot.FOOTWEAR -> 4
                GarmentSlot.ACCESSORY -> 5
            }
        }

    private fun partBoxIoU(a: SegmentedOutfitPart, b: SegmentedOutfitPart): Float {
        val interL = kotlin.math.max(a.boundingBoxLeft, b.boundingBoxLeft)
        val interT = kotlin.math.max(a.boundingBoxTop, b.boundingBoxTop)
        val interR = kotlin.math.min(a.boundingBoxRight, b.boundingBoxRight)
        val interB = kotlin.math.min(a.boundingBoxBottom, b.boundingBoxBottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
        val areaA = kotlin.math.max(1, (a.boundingBoxRight - a.boundingBoxLeft) * (a.boundingBoxBottom - a.boundingBoxTop)).toFloat()
        val areaB = kotlin.math.max(1, (b.boundingBoxRight - b.boundingBoxLeft) * (b.boundingBoxBottom - b.boundingBoxTop)).toFloat()
        val union = areaA + areaB - interArea
        return if (union > 0f) interArea / union else 0f
    }

    private fun boxContainmentFraction(inner: SegmentedOutfitPart, outer: SegmentedOutfitPart): Float {
        val interL = kotlin.math.max(inner.boundingBoxLeft, outer.boundingBoxLeft)
        val interT = kotlin.math.max(inner.boundingBoxTop, outer.boundingBoxTop)
        val interR = kotlin.math.min(inner.boundingBoxRight, outer.boundingBoxRight)
        val interB = kotlin.math.min(inner.boundingBoxBottom, outer.boundingBoxBottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
        val innerArea = kotlin.math.max(1, (inner.boundingBoxRight - inner.boundingBoxLeft) * (inner.boundingBoxBottom - inner.boundingBoxTop)).toFloat()
        return interArea / innerArea
    }

    private fun findTensor(result: OrtSession.Result, outputName: String): OnnxTensor? {
        for (entry in result) {
            if (entry.key == outputName) {
                return entry.value as? OnnxTensor
            }
        }
        return if (result.size() > 0) result.get(0) as? OnnxTensor else null
    }

    companion object {
        private const val TAG = "FitFolioSegformer"
        const val INPUT_NAME = "pixel_values"
        const val OUTPUT_NAME = "logits"
        const val YOLO_INPUT_NAME = "images"
    }
}
