package com.fitfolio.core.ml.ingestion

import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.model.GarmentSlot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Result of classifying an input photo before or right after segmentation.
 */
enum class DetectedPhotoKind {
    SINGLE_GARMENT,
    OUTFIT_PHOTO,
}

/**
 * Outcome of [PhotoKindClassifier.classify], identifying whether the source image should stay
 * intact as a single garment cutout or be split into multiple independent garment cutouts.
 */
data class PhotoClassificationDecision(
    val kind: DetectedPhotoKind,
    val coreSlotsDetected: Set<GarmentSlot>,
    val selectedOutfitParts: List<SegmentedOutfitPart>,
)

/**
 * Unified result returned by automatic single-vs-outfit ingestion.
 */
data class AutoIngestionOutcome(
    val detectedKind: DetectedPhotoKind,
    val items: List<IngestionResult>,
) {
    val isOutfitSplit: Boolean
        get() = detectedKind == DetectedPhotoKind.OUTFIT_PHOTO && items.size > 1
}

/**
 * Pure-Kotlin geometric and slot-coherence classifier that distinguishes single-garment photos
 * (flat-lay, hanger, rack shot, or portrait wearing one hero item) from multi-garment outfit
 * photos (2+ distinct core clothing zones with significant non-overlapping area).
 */
object PhotoKindClassifier {

    private const val MIN_CORE_AREA_FRACTION = 0.008f
    private const val MIN_SECONDARY_CORE_AREA_RATIO = 0.10f
    private const val MIN_OCCLUDED_TOP_AREA_RATIO = 0.045f
    private const val MIN_FOOTWEAR_AREA_RATIO = 0.045f
    private const val MIN_NON_FOOTWEAR_VS_SHOES_RATIO = 0.70f
    private const val MIN_LAYER_TOP_ONLY_AREA_RATIO = 0.28f
    private const val MAX_DUPLICATE_PART_IOU = 0.72f
    private const val MAX_FOOTWEAR_OVERLAP_IOU = 0.25f
    private const val MAX_LAYER_TOP_ONLY_IOU = 0.62f

    private val canonicalSlotOrder = mapOf(
        GarmentSlot.LAYER to 0,
        GarmentSlot.TOP to 1,
        GarmentSlot.ONE_PIECE to 2,
        GarmentSlot.BOTTOM to 3,
        GarmentSlot.FOOTWEAR to 4,
        GarmentSlot.ACCESSORY to 5,
    )

    fun classify(
        parts: List<SegmentedOutfitPart>?,
        imageWidth: Int,
        imageHeight: Int,
    ): PhotoClassificationDecision {
        if (parts.isNullOrEmpty()) {
            return PhotoClassificationDecision(
                kind = DetectedPhotoKind.SINGLE_GARMENT,
                coreSlotsDetected = emptySet(),
                selectedOutfitParts = emptyList(),
            )
        }

        val safeWidth = imageWidth.coerceAtLeast(1)
        val safeHeight = imageHeight.coerceAtLeast(1)
        val minAbsolutePixels = max(64, (safeWidth * safeHeight * MIN_CORE_AREA_FRACTION).roundToInt())

        val coreCandidates = parts
            .filter { it.slotHint != GarmentSlot.ACCESSORY && it.pixelCount >= minAbsolutePixels }
            .sortedByDescending { it.pixelCount }

        if (coreCandidates.size < 2) {
            return PhotoClassificationDecision(
                kind = DetectedPhotoKind.SINGLE_GARMENT,
                coreSlotsDetected = coreCandidates.map { it.slotHint }.toSet(),
                selectedOutfitParts = emptyList(),
            )
        }

        val largestPixels = coreCandidates.first().pixelCount
        val keptCore = ArrayList<SegmentedOutfitPart>(coreCandidates.size)
        keptCore.add(coreCandidates.first())

        for (candidate in coreCandidates.drop(1)) {
            if (keptCore.any { existing -> boxIoU(existing, candidate) >= MAX_DUPLICATE_PART_IOU }) {
                continue
            }
            val hasOuterLayer = keptCore.any { it.slotHint == GarmentSlot.LAYER }
            val minRatio = when {
                candidate.slotHint == GarmentSlot.FOOTWEAR -> MIN_FOOTWEAR_AREA_RATIO
                candidate.slotHint == GarmentSlot.TOP && hasOuterLayer -> MIN_OCCLUDED_TOP_AREA_RATIO
                else -> MIN_SECONDARY_CORE_AREA_RATIO
            }
            val minRequiredPixels = max(minAbsolutePixels, (largestPixels * minRatio).roundToInt())
            if (candidate.pixelCount < minRequiredPixels) continue

            if (candidate.slotHint == GarmentSlot.FOOTWEAR) {
                val upperParts = keptCore.filter {
                    it.slotHint == GarmentSlot.TOP ||
                        it.slotHint == GarmentSlot.LAYER ||
                        it.slotHint == GarmentSlot.ONE_PIECE
                }
                if (upperParts.isNotEmpty() && upperParts.all { candidate.boundingBoxTop <= it.boundingBoxTop }) {
                    continue
                }
            }
            keptCore.add(candidate)
        }

        // Guard against single-footwear product shots where background floor or shoe tongue/collar
        // gets mis-labeled as pants/top overlapping or smaller than the shoes themselves.
        val footwearPart = keptCore.firstOrNull { it.slotHint == GarmentSlot.FOOTWEAR }
        if (footwearPart != null) {
            val nonFootwearParts = keptCore.filter { it.slotHint != GarmentSlot.FOOTWEAR }
            val shoeCenterY = (footwearPart.boundingBoxTop + footwearPart.boundingBoxBottom) * 0.5f
            val validNonFootwear = nonFootwearParts.filter { other ->
                val otherCenterY = (other.boundingBoxTop + other.boundingBoxBottom) * 0.5f
                boxIoU(other, footwearPart) < MAX_FOOTWEAR_OVERLAP_IOU &&
                    otherCenterY < shoeCenterY
            }
            val totalNonFootwearPixels = validNonFootwear.sumOf { it.pixelCount }
            val validFootwearLook = validNonFootwear.isNotEmpty() &&
                (validNonFootwear.size >= 2 || totalNonFootwearPixels >= (footwearPart.pixelCount * MIN_NON_FOOTWEAR_VS_SHOES_RATIO).roundToInt())
            if (!validFootwearLook) {
                return PhotoClassificationDecision(
                    kind = DetectedPhotoKind.SINGLE_GARMENT,
                    coreSlotsDetected = setOf(GarmentSlot.FOOTWEAR),
                    selectedOutfitParts = emptyList(),
                )
            }
            if (validNonFootwear.size != nonFootwearParts.size) {
                keptCore.retainAll((validNonFootwear + footwearPart).toSet())
            }
        }

        val distinctSlots = keptCore.map { it.slotHint }.toSet()
        if (distinctSlots.size < 2) {
            return PhotoClassificationDecision(
                kind = DetectedPhotoKind.SINGLE_GARMENT,
                coreSlotsDetected = distinctSlots,
                selectedOutfitParts = emptyList(),
            )
        }

        // Guard against single outerwear flat-lays mis-predicting collar/lining as TOP, or single
        // dresses split vertically across bodice + skirt into ONE_PIECE + TOP/BOTTOM.
        if (distinctSlots == setOf(GarmentSlot.LAYER, GarmentSlot.TOP)) {
            val layerPart = keptCore.firstOrNull { it.slotHint == GarmentSlot.LAYER }
            val topPart = keptCore.firstOrNull { it.slotHint == GarmentSlot.TOP }
            val validLayeredLook = layerPart != null && topPart != null &&
                min(layerPart.pixelCount, topPart.pixelCount) >= (largestPixels * MIN_LAYER_TOP_ONLY_AREA_RATIO).roundToInt() &&
                boxIoU(layerPart, topPart) < MAX_LAYER_TOP_ONLY_IOU
            if (!validLayeredLook) {
                return PhotoClassificationDecision(
                    kind = DetectedPhotoKind.SINGLE_GARMENT,
                    coreSlotsDetected = distinctSlots,
                    selectedOutfitParts = emptyList(),
                )
            }
        } else if (distinctSlots == setOf(GarmentSlot.ONE_PIECE, GarmentSlot.TOP) ||
            distinctSlots == setOf(GarmentSlot.ONE_PIECE, GarmentSlot.BOTTOM)
        ) {
            return PhotoClassificationDecision(
                kind = DetectedPhotoKind.SINGLE_GARMENT,
                coreSlotsDetected = distinctSlots,
                selectedOutfitParts = emptyList(),
            )
        }

        val accessories = parts.filter { it.slotHint == GarmentSlot.ACCESSORY && it.pixelCount >= minAbsolutePixels }
        val selectedParts = (keptCore + accessories).sortedWith(
            compareBy<SegmentedOutfitPart> { canonicalSlotOrder[it.slotHint] ?: 9 }
                .thenBy { it.boundingBoxTop },
        )

        return PhotoClassificationDecision(
            kind = DetectedPhotoKind.OUTFIT_PHOTO,
            coreSlotsDetected = distinctSlots,
            selectedOutfitParts = selectedParts,
        )
    }

    private fun boxIoU(a: SegmentedOutfitPart, b: SegmentedOutfitPart): Float {
        val interL = max(a.boundingBoxLeft, b.boundingBoxLeft)
        val interT = max(a.boundingBoxTop, b.boundingBoxTop)
        val interR = min(a.boundingBoxRight, b.boundingBoxRight)
        val interB = min(a.boundingBoxBottom, b.boundingBoxBottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
        val areaA = max(1, (a.boundingBoxRight - a.boundingBoxLeft) * (a.boundingBoxBottom - a.boundingBoxTop)).toFloat()
        val areaB = max(1, (b.boundingBoxRight - b.boundingBoxLeft) * (b.boundingBoxBottom - b.boundingBoxTop)).toFloat()
        val union = areaA + areaB - interArea
        return if (union > 0f) interArea / union else 0f
    }
}
