package com.fitfolio.core.ml.ingestion

import android.graphics.Bitmap
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.GarmentOnlyMaskRefiner
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.CutoutVisualDescriptors
import com.fitfolio.core.ml.vision.GarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionBatchOutcome
import com.fitfolio.core.ml.vision.toAvailability
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Splits a full-body outfit photo into 1-4 individual garment cutouts:
 * 1. Runs `segformer_b0_clothes` INT8 ONNX (`[1, 3, 512, 512]` -> `[1, 18, 128, 128]`), closing SegFormer in `finally`.
 * 2. When [foregroundSegmenter] is available, intersects soft SegFormer probabilities with full-res
 *    `ML Kit` / `Lumen` foreground edges + Joint Bilateral Upsampling + smooth alpha feathering.
 * 3. Runs `Marqo-FashionSigLIP` once across the valid crops (single ORT session opened & closed in `finally`).
 */
class OutfitPhotoSplitter internal constructor(
    private val storagePaths: StoragePaths,
    private val outfitPartSegmenter: OutfitPartSegmenter,
    private val visionTagger: GarmentVisionTagger,
    private val idGenerator: () -> String,
    private val writeWebp: (Bitmap, File) -> Unit,
    private val garmentMaskRefiner: GarmentOnlyMaskRefiner = GarmentOnlyMaskRefiner.NoOp,
    private val foregroundSegmenter: ForegroundSegmenter? = null,
) {
    private data class PreparedPart(
        val garmentId: String,
        val cutoutName: String,
        val file: File,
        val cutoutBitmap: Bitmap,
        val part: SegmentedOutfitPart,
        val colorSummary: CielabColorExtractor.ExtractedColorSummary,
        val allowedSlots: Set<GarmentSlot>,
        val fallbackPreset: CategoryDefault,
    )

    suspend fun splitAndTagOutfit(
        uprightBitmap: Bitmap,
        includeAccessories: Boolean = false,
    ): List<IngestionResult> {
        val segmentedParts = extractSmoothOrFallbackParts(uprightBitmap, includeAccessories)
            ?: throw GarmentIngestionException(
                "Outfit Splitter model is not downloaded yet. Download the ML models first.",
            )
        return splitAndTagSegmentedParts(segmentedParts)
    }

    internal suspend fun splitAndTagSegmentedParts(
        segmentedParts: List<SegmentedOutfitPart>,
    ): List<IngestionResult> {
        if (segmentedParts.isEmpty()) {
            throw GarmentIngestionException(
                "Could not detect distinct clothing items in this outfit photo.",
            )
        }

        val createdFiles = ArrayList<File>(segmentedParts.size)
        val preparedParts = ArrayList<PreparedPart>(segmentedParts.size)
        val refinedBitmaps = ArrayList<Bitmap>(segmentedParts.size)

        return try {
            for (part in segmentedParts) {
                val refinedCutout = if (
                    part.slotHint == GarmentSlot.TOP ||
                    part.slotHint == GarmentSlot.LAYER ||
                    part.slotHint == GarmentSlot.ONE_PIECE
                ) {
                    garmentMaskRefiner.stripFacesFromCutout(part.cutoutBitmap)
                } else {
                    part.cutoutBitmap
                }
                if (refinedCutout !== part.cutoutBitmap) {
                    refinedBitmaps.add(refinedCutout)
                }

                val studioCutout = com.fitfolio.core.ml.color.StudioLightingNormalizer.normalizeCutoutBitmap(refinedCutout)
                if (studioCutout !== refinedCutout) {
                    refinedBitmaps.add(studioCutout)
                }

                val width = studioCutout.width
                val height = studioCutout.height
                val pixels = IntArray(width * height)
                studioCutout.getPixels(pixels, 0, width, 0, 0, width, height)

                val colorSummary = runCatching {
                    CielabColorExtractor.extractColors(pixels, width, height)
                }.getOrNull() ?: continue

                val garmentId = idGenerator()
                val safeName = CutoutPathValidator.validateRelativeCutoutName(
                    rawPath = "$garmentId.webp",
                    allowEmpty = false,
                )
                val targetFile = CutoutPathValidator.resolveCutoutFile(
                    cutoutsDir = storagePaths.cutoutsDir,
                    relativeName = safeName,
                )
                writeWebp(studioCutout, targetFile)
                createdFiles.add(targetFile)

                val allowedSlots = when (part.slotHint) {
                    GarmentSlot.TOP -> setOf(GarmentSlot.TOP, GarmentSlot.LAYER)
                    GarmentSlot.BOTTOM -> setOf(GarmentSlot.BOTTOM)
                    GarmentSlot.FOOTWEAR -> setOf(GarmentSlot.FOOTWEAR)
                    GarmentSlot.LAYER -> setOf(GarmentSlot.LAYER, GarmentSlot.TOP)
                    GarmentSlot.ONE_PIECE -> setOf(GarmentSlot.ONE_PIECE)
                    GarmentSlot.ACCESSORY -> setOf(GarmentSlot.ACCESSORY)
                }
                val fallbackPreset = CategoryDefaults.forSlot(part.slotHint).firstOrNull()
                    ?: CategoryDefaults.all.first()

                preparedParts.add(
                    PreparedPart(
                        garmentId = garmentId,
                        cutoutName = safeName,
                        file = targetFile,
                        cutoutBitmap = studioCutout,
                        part = part,
                        colorSummary = colorSummary,
                        allowedSlots = allowedSlots,
                        fallbackPreset = fallbackPreset,
                    ),
                )
            }

            if (preparedParts.isEmpty()) {
                throw GarmentIngestionException(
                    "Detected regions were too small or noisy to extract garment colors.",
                )
            }

            val bitmaps = preparedParts.map { it.cutoutBitmap }
            val slotConstraints = preparedParts.map { it.allowedSlots }
            val visualHints = preparedParts.map { item ->
                CutoutVisualDescriptors.extract(
                    cutoutBitmap = item.cutoutBitmap,
                    knownPrimaryColor = item.colorSummary.primaryColor,
                    knownSecondaryColor = item.colorSummary.secondaryColor,
                ) ?: VisualClassificationHints(
                    primaryColor = item.colorSummary.primaryColor,
                    secondaryColor = item.colorSummary.secondaryColor,
                )
            }
            val tagOutcome = visionTagger.tagCutoutsWithHints(bitmaps, slotConstraints, visualHints)
            val availability = tagOutcome.toAvailability()
            val predictions = (tagOutcome as? VisionBatchOutcome.Success)?.predictions

            preparedParts.mapIndexed { index, item ->
                val pred = predictions?.getOrNull(index)
                if (pred != null) {
                    val cls = pred.classification
                    IngestionResult(
                        garmentId = item.garmentId,
                        imageCutoutPath = item.cutoutName,
                        primaryColor = item.colorSummary.primaryColor,
                        secondaryColor = item.colorSummary.secondaryColor,
                        top3ColorCandidates = item.colorSummary.top3Candidates,
                        lightnessTier = item.colorSummary.lightnessTier,
                        suggestedPreset = cls.suggestedPreset,
                        embeddingFp16 = pred.embeddingFp16,
                        suggestedPattern = cls.predictedPattern,
                        suggestedFabric = cls.predictedFabric,
                        suggestedFit = cls.predictedFit,
                        suggestedSlot = cls.predictedSlot,
                        suggestedFormality = cls.formality,
                        suggestedWarmth = cls.warmth,
                        suggestedOccasions = cls.occasions,
                        suggestedVersatileBridge = cls.isVersatileBridge,
                        suggestedRainSensitive = cls.rainSensitive,
                        autoTagged = true,
                        subcategoryConfidence = cls.subcategoryConfidence,
                        subcategoryMargin = cls.subcategoryMargin,
                        modelStatus = availability,
                        detectedRegionHint = item.part.slotHint,
                    )
                } else {
                    val fb = item.fallbackPreset
                    IngestionResult(
                        garmentId = item.garmentId,
                        imageCutoutPath = item.cutoutName,
                        primaryColor = item.colorSummary.primaryColor,
                        secondaryColor = item.colorSummary.secondaryColor,
                        top3ColorCandidates = item.colorSummary.top3Candidates,
                        lightnessTier = item.colorSummary.lightnessTier,
                        suggestedPreset = fb,
                        suggestedFabric = fb.fabric,
                        suggestedFit = fb.fit,
                        suggestedSlot = fb.slot,
                        suggestedFormality = fb.formality,
                        suggestedWarmth = fb.warmth,
                        suggestedOccasions = fb.occasions,
                        suggestedVersatileBridge = fb.isVersatileBridge,
                        suggestedRainSensitive = fb.rainSensitive,
                        autoTagged = false,
                        modelStatus = availability,
                        detectedRegionHint = item.part.slotHint,
                    )
                }
            }
        } catch (t: Throwable) {
            for (file in createdFiles) {
                if (file.exists()) file.delete()
            }
            throw t
        } finally {
            for (bmp in refinedBitmaps) {
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
            for (part in segmentedParts) {
                if (!part.cutoutBitmap.isRecycled) {
                    part.cutoutBitmap.recycle()
                }
            }
        }
    }

    private suspend fun extractSmoothOrFallbackParts(
        uprightBitmap: Bitmap,
        includeAccessories: Boolean,
    ): List<SegmentedOutfitPart>? {
        val fgBitmap = try {
            foregroundSegmenter?.segmentForeground(uprightBitmap)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        return try {
            outfitPartSegmenter.segmentOutfitPartsWithForeground(
                sourceBitmap = uprightBitmap,
                foregroundMask = fgBitmap,
                includeAccessories = includeAccessories,
            )
        } finally {
            if (fgBitmap != null && fgBitmap !== uprightBitmap && !fgBitmap.isRecycled) {
                fgBitmap.recycle()
            }
        }
    }
}
