package com.fitfolio.core.ml.ingestion

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.BitmapExifDecoder
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.color.StudioLightingNormalizer
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.vision.CutoutVisualDescriptors
import com.fitfolio.core.ml.segmentation.GarmentOnlyMaskRefiner
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.OutfitSegmentationDetails
import com.fitfolio.core.ml.segmentation.SegformerInferenceResult
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.GarmentVisionTagger
import com.fitfolio.core.ml.vision.NoOpGarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionBatchOutcome
import com.fitfolio.core.ml.vision.toAvailability
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private object NoOpOutfitPartSegmenter : OutfitPartSegmenter {
    override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>? = null
}

/**
 * Layer 1 + Layer 2 sequential ingestion pipeline enforcing:
 * - Single `Mutex` guard (never holds multiple vision sessions or high-res bitmaps in RAM).
 * - Bounds decode + downscaling to `<= 1024 px` max dimension before segmentation.
 * - Stream-based EXIF orientation baking followed by fresh pixel-only WebP compression
 *   so all EXIF GPS/device/timestamp tags are completely stripped.
 * - Deterministic `Bitmap.recycle()` + immediate `camera_temp/` cleanup in `finally`.
 * - Single-garment auto-tagging via `Marqo-FashionSigLIP` + `FashionPromptClassifier` (when downloaded),
 *   full-body outfit photo splitting via `segformer_b0_clothes`, and ephemeral Store Rack analysis.
 */
class GarmentIngestionProcessor(
    private val context: Context,
    private val storagePaths: StoragePaths,
    private val foregroundSegmenter: ForegroundSegmenter,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val visionTagger: GarmentVisionTagger = NoOpGarmentVisionTagger,
    private val outfitPartSegmenter: OutfitPartSegmenter = NoOpOutfitPartSegmenter,
    private val garmentMaskRefiner: GarmentOnlyMaskRefiner = GarmentOnlyMaskRefiner(
        outfitPartSegmenter = outfitPartSegmenter,
        faceLandmarkDetector = null,
    ),
    private val beforePipelineAcquire: () -> Unit = {},
) {
    private val pipelineMutex = Mutex()
    private val defaultPreset: CategoryDefault =
        CategoryDefaults.findBySubCategory(DEFAULT_SUBCATEGORY) ?: CategoryDefaults.all.first()

    private val outfitPhotoSplitter = OutfitPhotoSplitter(
        storagePaths = storagePaths,
        outfitPartSegmenter = outfitPartSegmenter,
        visionTagger = visionTagger,
        idGenerator = ::generateSafeGarmentId,
        writeWebp = ::writeStrippedWebp,
        garmentMaskRefiner = garmentMaskRefiner,
        foregroundSegmenter = foregroundSegmenter,
    )

    suspend fun processImage(
        sourceUri: Uri,
        garmentId: String = generateSafeGarmentId(),
    ): IngestionResult {
        beforePipelineAcquire()
        return pipelineMutex.withLock {
            withContext(Dispatchers.IO) {
                storagePaths.ensureDirectories()
                var uprightBitmap: Bitmap? = null
                var rawForeground: Bitmap? = null
                try {
                    uprightBitmap = decodeScaledUprightBitmap(sourceUri)
                    rawForeground = foregroundSegmenter.segmentForeground(uprightBitmap)
                        ?: throw GarmentIngestionException("Unable to isolate garment subject from image")
                    val workingUpright = uprightBitmap
                    val workingForeground = rawForeground
                    uprightBitmap = null
                    rawForeground = null
                    persistAndTagSingleFromForeground(
                        uprightBitmap = workingUpright,
                        rawForeground = workingForeground,
                        garmentId = garmentId,
                        precomputedClothesInference = null,
                    )
                } finally {
                    if (rawForeground != null && rawForeground !== uprightBitmap && !rawForeground.isRecycled) {
                        rawForeground.recycle()
                    }
                    if (uprightBitmap != null && !uprightBitmap.isRecycled) {
                        uprightBitmap.recycle()
                    }
                    cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                    cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
                }
            }
        }
    }

    /**
     * Auto-classifying ingestion entry point: inspects a photo in one pass under [pipelineMutex]
     * using [OutfitPartSegmenter] + [PhotoKindClassifier] to decide whether it depicts a single
     * isolated garment or a multi-piece outfit.
     *
     * - If 2+ distinct qualifying garments are found, routes directly through
     *   [OutfitPhotoSplitter.splitAndTagSegmentedParts] without running segmentation twice.
     * - Otherwise (including when splitter models are absent or detect only 1 core piece), recycles
     *   part crops and isolates + auto-tags a single clean garment cutout reusing any computed
     *   SegFormer inference.
     */
    suspend fun processAuto(
        sourceUri: Uri,
        includeAccessories: Boolean = false,
    ): AutoIngestionOutcome {
        beforePipelineAcquire()
        return pipelineMutex.withLock {
            withContext(Dispatchers.IO) {
                storagePaths.ensureDirectories()
                var uprightBitmap: Bitmap? = null
                var fgBitmap: Bitmap? = null
                var details: OutfitSegmentationDetails? = null
                try {
                    uprightBitmap = decodeScaledUprightBitmap(sourceUri)
                    fgBitmap = try {
                        foregroundSegmenter.segmentForeground(uprightBitmap)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                    details = try {
                        outfitPartSegmenter.segmentOutfitPartsDetailed(
                            sourceBitmap = uprightBitmap,
                            foregroundMask = fgBitmap,
                            includeAccessories = includeAccessories,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }

                    val decision = PhotoKindClassifier.classify(
                        parts = details?.parts,
                        imageWidth = uprightBitmap.width,
                        imageHeight = uprightBitmap.height,
                    )

                    if (decision.kind == DetectedPhotoKind.OUTFIT_PHOTO) {
                        val selectedSet = decision.selectedOutfitParts.toHashSet()
                        details?.parts?.forEach { part ->
                            if (part !in selectedSet && !part.cutoutBitmap.isRecycled) {
                                part.cutoutBitmap.recycle()
                            }
                        }
                        val splitResults = try {
                            outfitPhotoSplitter.splitAndTagSegmentedParts(decision.selectedOutfitParts)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (ge: GarmentIngestionException) {
                            if (fgBitmap != null) {
                                null
                            } else {
                                throw ge
                            }
                        }
                        if (!splitResults.isNullOrEmpty()) {
                            details = null
                            val resolvedKind = if (splitResults.size > 1) {
                                DetectedPhotoKind.OUTFIT_PHOTO
                            } else {
                                DetectedPhotoKind.SINGLE_GARMENT
                            }
                            return@withContext AutoIngestionOutcome(
                                detectedKind = resolvedKind,
                                items = splitResults,
                            )
                        }
                    }

                    recycleSegmentParts(details?.parts)
                    val precomputedInference = details?.segformerInference
                    details = null
                    val rawForeground = fgBitmap
                        ?: throw GarmentIngestionException("Unable to isolate garment subject from image")
                    val workingUpright = uprightBitmap
                    uprightBitmap = null
                    fgBitmap = null

                    val single = persistAndTagSingleFromForeground(
                        uprightBitmap = workingUpright,
                        rawForeground = rawForeground,
                        garmentId = generateSafeGarmentId(),
                        precomputedClothesInference = precomputedInference,
                    )
                    AutoIngestionOutcome(
                        detectedKind = DetectedPhotoKind.SINGLE_GARMENT,
                        items = listOf(single),
                    )
                } finally {
                    recycleSegmentParts(details?.parts)
                    if (fgBitmap != null && fgBitmap !== uprightBitmap && !fgBitmap.isRecycled) {
                        fgBitmap.recycle()
                    }
                    if (uprightBitmap != null && !uprightBitmap.isRecycled) {
                        uprightBitmap.recycle()
                    }
                    cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                    cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
                }
            }
        }
    }

    private suspend fun persistAndTagSingleFromForeground(
        uprightBitmap: Bitmap,
        rawForeground: Bitmap,
        garmentId: String,
        precomputedClothesInference: SegformerInferenceResult?,
    ): IngestionResult {
        var destinationFile: File? = null
        var upright: Bitmap? = uprightBitmap
        var foreground: Bitmap? = rawForeground
        var segmentedBitmap: Bitmap? = null
        return try {
            val safeCutoutName = CutoutPathValidator.validateRelativeCutoutName(
                rawPath = "$garmentId.webp",
                allowEmpty = false,
            )
            val targetFile = CutoutPathValidator.resolveCutoutFile(
                cutoutsDir = storagePaths.cutoutsDir,
                relativeName = safeCutoutName,
            )
            destinationFile = targetFile

            val refined = garmentMaskRefiner.refineCutout(
                uprightBitmap = uprightBitmap,
                foregroundBitmap = rawForeground,
                precomputedClothesInference = precomputedClothesInference,
            ) ?: throw GarmentIngestionException(
                "No distinct garment remained after removing background and face",
            )
            segmentedBitmap = refined

            if (rawForeground !== refined && rawForeground !== uprightBitmap && !rawForeground.isRecycled) {
                rawForeground.recycle()
            }
            foreground = null
            if (refined !== uprightBitmap && !uprightBitmap.isRecycled) {
                uprightBitmap.recycle()
            }
            upright = null

            val studioBitmap = normalizeCutoutAndRecycleOld(refined)
            segmentedBitmap = studioBitmap

            val width = studioBitmap.width
            val height = studioBitmap.height
            val pixels = IntArray(width * height)
            studioBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val colorSummary = CielabColorExtractor.extractColors(pixels, width, height)

            writeStrippedWebp(studioBitmap, targetFile)

            val visualHints = CutoutVisualDescriptors.extract(
                cutoutBitmap = studioBitmap,
                knownPrimaryColor = colorSummary.primaryColor,
                knownSecondaryColor = colorSummary.secondaryColor,
            ) ?: VisualClassificationHints(
                primaryColor = colorSummary.primaryColor,
                secondaryColor = colorSummary.secondaryColor,
            )
            val tagOutcome = visionTagger.tagCutout(studioBitmap, visualHints = visualHints)
            val availability = tagOutcome.toAvailability()
            val prediction = (tagOutcome as? VisionBatchOutcome.Success)?.predictions?.firstOrNull()

            if (prediction != null) {
                val cls = prediction.classification
                IngestionResult(
                    garmentId = garmentId,
                    imageCutoutPath = safeCutoutName,
                    primaryColor = colorSummary.primaryColor,
                    secondaryColor = colorSummary.secondaryColor,
                    top3ColorCandidates = colorSummary.top3Candidates,
                    lightnessTier = colorSummary.lightnessTier,
                    suggestedPreset = cls.suggestedPreset,
                    embeddingFp16 = prediction.embeddingFp16,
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
                )
            } else {
                IngestionResult(
                    garmentId = garmentId,
                    imageCutoutPath = safeCutoutName,
                    primaryColor = colorSummary.primaryColor,
                    secondaryColor = colorSummary.secondaryColor,
                    top3ColorCandidates = colorSummary.top3Candidates,
                    lightnessTier = colorSummary.lightnessTier,
                    suggestedPreset = defaultPreset,
                    autoTagged = false,
                    modelStatus = availability,
                )
            }
        } catch (ce: CancellationException) {
            destinationFile?.delete()
            throw ce
        } catch (e: GarmentIngestionException) {
            destinationFile?.delete()
            throw e
        } catch (e: SecurityException) {
            destinationFile?.delete()
            throw e
        } catch (e: IllegalArgumentException) {
            destinationFile?.delete()
            throw e
        } catch (e: Throwable) {
            destinationFile?.delete()
            throw GarmentIngestionException("Garment ingestion failed", e)
        } finally {
            if (segmentedBitmap != null && segmentedBitmap !== upright && segmentedBitmap !== foreground && !segmentedBitmap.isRecycled) {
                segmentedBitmap.recycle()
            }
            if (foreground != null && foreground !== upright && !foreground.isRecycled) {
                foreground.recycle()
            }
            if (upright != null && !upright.isRecycled) {
                upright.recycle()
            }
        }
    }

    private fun recycleSegmentParts(parts: List<SegmentedOutfitPart>?) {
        parts?.forEach { part ->
            if (!part.cutoutBitmap.isRecycled) {
                part.cutoutBitmap.recycle()
            }
        }
    }

    /**
     * Full-Body Outfit Photo Mode: runs `segformer_b0_clothes` / `YOLOv8s-seg` under [pipelineMutex],
     * closes the segmenter session in `finally`, crops each clean clothing region (`TOP`/`LAYER`,
     * `ONE_PIECE`, `BOTTOM`, `FOOTWEAR`, and optional `ACCESSORY`) to its own EXIF-stripped WebP
     * cutout, and extracts CIELAB colors + `Marqo-FashionSigLIP` embeddings in one sequential ORT pass.
     */
    suspend fun processOutfitPhoto(
        sourceUri: Uri,
        includeAccessories: Boolean = false,
    ): List<IngestionResult> {
        beforePipelineAcquire()
        return pipelineMutex.withLock {
            withContext(Dispatchers.IO) {
            storagePaths.ensureDirectories()
            var uprightBitmap: Bitmap? = null
            try {
                uprightBitmap = decodeScaledUprightBitmap(sourceUri)
                val working = uprightBitmap
                uprightBitmap = null
                try {
                    outfitPhotoSplitter.splitAndTagOutfit(
                        uprightBitmap = working,
                        includeAccessories = includeAccessories,
                    )
                } finally {
                    if (!working.isRecycled) {
                        working.recycle()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: GarmentIngestionException) {
                android.util.Log.w("FitFolioIngestion", "Outfit photo split failed: ${e.message}", e)
                throw e
            } catch (e: SecurityException) {
                android.util.Log.e("FitFolioIngestion", "Outfit photo permission error", e)
                throw e
            } catch (e: IllegalArgumentException) {
                android.util.Log.e("FitFolioIngestion", "Outfit photo argument error", e)
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("FitFolioIngestion", "Outfit photo splitting crashed", e)
                throw GarmentIngestionException("Outfit photo splitting failed: ${e.message ?: e::class.java.simpleName}", e)
            } finally {
                if (uprightBitmap != null && !uprightBitmap.isRecycled) {
                    uprightBitmap.recycle()
                }
                cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
            }
        }
        }
    }

    /**
     * Ephemeral Store Rack Scanner analysis ("Should I Buy This?"):
     * segments subject, extracts CIELAB colors + `Marqo-FashionSigLIP` embedding + attributes,
     * and encodes an in-memory WebP preview without ever writing to `filesDir/cutouts/`.
     */
    suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis {
        beforePipelineAcquire()
        return pipelineMutex.withLock {
            withContext(Dispatchers.IO) {
            var uprightBitmap: Bitmap? = null
            var segmentedBitmap: Bitmap? = null
            try {
                uprightBitmap = decodeScaledUprightBitmap(sourceUri)
                segmentedBitmap = isolateGarmentCutout(uprightBitmap)

                if (segmentedBitmap !== uprightBitmap) {
                    uprightBitmap.recycle()
                    uprightBitmap = null
                }

                val studioBitmap = normalizeCutoutAndRecycleOld(segmentedBitmap)
                if (studioBitmap !== segmentedBitmap) {
                    if (segmentedBitmap === uprightBitmap) {
                        uprightBitmap = null
                    }
                    segmentedBitmap = studioBitmap
                }

                val width = segmentedBitmap.width
                val height = segmentedBitmap.height
                val pixels = IntArray(width * height)
                segmentedBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

                val colorSummary = CielabColorExtractor.extractColors(pixels, width, height)
                val previewWebpBytes = compressStrippedWebpBytes(segmentedBitmap)
                val visualHints = CutoutVisualDescriptors.extract(
                    cutoutBitmap = segmentedBitmap,
                    knownPrimaryColor = colorSummary.primaryColor,
                    knownSecondaryColor = colorSummary.secondaryColor,
                ) ?: VisualClassificationHints(
                    primaryColor = colorSummary.primaryColor,
                    secondaryColor = colorSummary.secondaryColor,
                )
                val tagOutcome = visionTagger.tagCutout(segmentedBitmap, visualHints = visualHints)
                val availability = tagOutcome.toAvailability()
                val prediction = (tagOutcome as? VisionBatchOutcome.Success)?.predictions?.firstOrNull()

                if (prediction != null) {
                    val cls = prediction.classification
                    EphemeralGarmentAnalysis(
                        primaryColor = colorSummary.primaryColor,
                        secondaryColor = colorSummary.secondaryColor,
                        top3ColorCandidates = colorSummary.top3Candidates,
                        lightnessTier = colorSummary.lightnessTier,
                        suggestedPreset = cls.suggestedPreset,
                        embeddingFp16 = prediction.embeddingFp16,
                        normalizedEmbedding = prediction.normalizedEmbedding,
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
                        previewCutoutWebpBytes = previewWebpBytes,
                    )
                } else {
                    EphemeralGarmentAnalysis(
                        primaryColor = colorSummary.primaryColor,
                        secondaryColor = colorSummary.secondaryColor,
                        top3ColorCandidates = colorSummary.top3Candidates,
                        lightnessTier = colorSummary.lightnessTier,
                        suggestedPreset = defaultPreset,
                        autoTagged = false,
                        modelStatus = availability,
                        previewCutoutWebpBytes = previewWebpBytes,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: GarmentIngestionException) {
                throw e
            } catch (e: SecurityException) {
                throw e
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: Throwable) {
                throw GarmentIngestionException("Ephemeral garment scan failed", e)
            } finally {
                if (segmentedBitmap != null && segmentedBitmap !== uprightBitmap && !segmentedBitmap.isRecycled) {
                    segmentedBitmap.recycle()
                }
                if (uprightBitmap != null && !uprightBitmap.isRecycled) {
                    uprightBitmap.recycle()
                }
                cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
                cameraTempFileHelper.cleanupStaleTempFiles(nowEpochMs = clockMs())
            }
        }
        }
    }

    private suspend fun isolateGarmentCutout(uprightBitmap: Bitmap): Bitmap {
        val rawSegmented = foregroundSegmenter.segmentForeground(uprightBitmap)
            ?: throw GarmentIngestionException("Unable to isolate garment subject from image")
        var refined: Bitmap? = null
        return try {
            refined = garmentMaskRefiner.refineCutout(
                uprightBitmap = uprightBitmap,
                foregroundBitmap = rawSegmented,
            ) ?: throw GarmentIngestionException(
                "No distinct garment remained after removing background and face",
            )
            refined
        } finally {
            if (refined !== rawSegmented && rawSegmented !== uprightBitmap && !rawSegmented.isRecycled) {
                rawSegmented.recycle()
            }
        }
    }

    suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>> =
        processBatch(sourceUris) { _, _, _, _ -> }

    /**
     * Sequentially processes [sourceUris] under [pipelineMutex], isolating per-URI failures
     * (while propagating coroutine [CancellationException]), recycling all bitmaps between items,
     * and emitting progress after each URI via [onProgress].
     */
    suspend fun processBatch(
        sourceUris: List<Uri>,
        onProgress: suspend (completedCount: Int, totalCount: Int, sourceUri: Uri, outcome: Result<IngestionResult>) -> Unit,
    ): List<Result<IngestionResult>> =
        runSequentialBatch(sourceUris, onProgress) { uri -> processImage(uri) }

    suspend fun processBatchAuto(
        sourceUris: List<Uri>,
        includeAccessories: Boolean = false,
    ): List<Result<AutoIngestionOutcome>> =
        processBatchAuto(sourceUris, includeAccessories) { _, _, _, _ -> }

    /**
     * Sequentially processes [sourceUris] under [pipelineMutex], classifying each photo in one pass
     * as either a single garment or a multi-piece outfit split, isolating per-URI failures while
     * propagating [CancellationException], recycling all bitmaps, and reporting per-photo progress.
     */
    suspend fun processBatchAuto(
        sourceUris: List<Uri>,
        includeAccessories: Boolean = false,
        onProgress: suspend (completedCount: Int, totalCount: Int, sourceUri: Uri, outcome: Result<AutoIngestionOutcome>) -> Unit,
    ): List<Result<AutoIngestionOutcome>> =
        runSequentialBatch(sourceUris, onProgress) { uri ->
            processAuto(uri, includeAccessories = includeAccessories)
        }

    private suspend inline fun <T> runSequentialBatch(
        sourceUris: List<Uri>,
        crossinline onProgress: suspend (completedCount: Int, totalCount: Int, sourceUri: Uri, outcome: Result<T>) -> Unit,
        crossinline processOne: suspend (Uri) -> T,
    ): List<Result<T>> {
        if (sourceUris.isEmpty()) return emptyList()
        val totalCount = sourceUris.size
        val results = ArrayList<Result<T>>(totalCount)
        for ((index, uri) in sourceUris.withIndex()) {
            val outcome = try {
                Result.success(processOne(uri))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
            results.add(outcome)
            onProgress(index + 1, totalCount, uri, outcome)
        }
        return results
    }

    /**
     * Deletes an unsaved cutout file when the user cancels out of the ingestion confirmation sheet.
     */
    suspend fun discardCutout(imageCutoutPath: String) {
        if (imageCutoutPath.isBlank()) return
        withContext(Dispatchers.IO) {
            val file = runCatching {
                CutoutPathValidator.resolveCutoutFile(storagePaths.cutoutsDir, imageCutoutPath)
            }.getOrNull()
            if (file != null && file.exists()) {
                file.delete()
            }
        }
    }

    private fun normalizeCutoutAndRecycleOld(cutout: Bitmap): Bitmap {
        val normalized = StudioLightingNormalizer.normalizeCutoutBitmap(cutout, inPlaceIfMutable = true)
        if (normalized !== cutout && !cutout.isRecycled) {
            cutout.recycle()
        }
        return normalized
    }

    private fun decodeScaledUprightBitmap(sourceUri: Uri): Bitmap =
        BitmapExifDecoder.decodeScaledUprightBitmap(
            context = context,
            sourceUri = sourceUri,
            maxDimensionPx = MAX_DIMENSION_PX,
            onError = { msg -> GarmentIngestionException(msg) },
        )

    private fun writeStrippedWebp(bitmap: Bitmap, destinationFile: File) {
        val format = webpFormat()
        FileOutputStream(destinationFile).use { out ->
            val ok = bitmap.compress(format, WEBP_QUALITY, out)
            if (!ok) {
                throw GarmentIngestionException("Failed to compress cutout to WebP")
            }
            out.fd.sync()
        }
    }

    private fun compressStrippedWebpBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        val ok = bitmap.compress(webpFormat(), WEBP_QUALITY, out)
        if (!ok) {
            throw GarmentIngestionException("Failed to compress ephemeral cutout to WebP")
        }
        return out.toByteArray()
    }

    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    companion object {
        const val MAX_DIMENSION_PX = 1024
        const val WEBP_QUALITY = 88
        private const val DEFAULT_SUBCATEGORY = "Solid Crewneck Tee"

        fun generateSafeGarmentId(): String =
            "g_${UUID.randomUUID().toString().replace("-", "")}"
    }
}
