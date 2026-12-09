package com.fitfolio.core.ml.mirror

import android.graphics.Bitmap
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.ml.color.StudioLightingNormalizer
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.VisionEmbeddingExtractor
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.MirrorSwapSuggestion
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline Live Mirror Outfit Check analyzer wiring:
 * `PoseFramingDetector` -> `OutfitPartSegmenter` (+ `ForegroundSegmenter`) + `StudioLightingNormalizer`
 * -> `Marqo` cosine (`>= 0.84f`) closet matching -> `OutfitScoringEngine` + `NeuralCompatibilityScorer`
 * top score & single highest-impact swap suggestion.
 */
@Singleton
class DefaultLiveMirrorOutfitAnalyzer @Inject constructor(
    private val poseFramingDetector: PoseFramingDetector,
    private val outfitPartSegmenter: OutfitPartSegmenter,
    private val foregroundSegmenter: ForegroundSegmenter,
    private val visionEmbeddingExtractor: VisionEmbeddingExtractor,
    private val neuralCompatibilityScorer: NeuralCompatibilityScorer,
) : LiveMirrorOutfitAnalyzer {

    override suspend fun analyzeMirrorPhoto(
        bitmap: Bitmap,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext LiveMirrorCheckResult(
                overallScore = 0.0,
                summary = "Invalid camera frame",
                warnings = listOf("Camera bitmap is empty or recycled."),
                isFullBodyFraming = false,
            )
        }

        val warnings = ArrayList<String>()
        val isFullBodyFraming: Boolean
        if (poseFramingDetector.isAvailable()) {
            val framing = poseFramingDetector.assessFraming(bitmap)
            isFullBodyFraming = framing.isFullBodyVisible
            if (!framing.isFullBodyVisible && framing.message.isNotBlank()) {
                warnings.add(framing.message)
            }
        } else {
            isFullBodyFraming = true
            warnings.add("Full-body pose check skipped: pose model unavailable")
        }

        val decodedClosetVectors = decodeClosetEmbeddings(closetEmbeddings)
        var foregroundMask: Bitmap? = null
        var segmentedParts: List<SegmentedOutfitPart>? = null
        val normalizedBitmaps = ArrayList<Bitmap>()

        try {
            foregroundMask = try {
                foregroundSegmenter.segmentForeground(bitmap)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }

            segmentedParts = try {
                outfitPartSegmenter.segmentOutfitPartsWithForeground(
                    sourceBitmap = bitmap,
                    foregroundMask = foregroundMask,
                    includeAccessories = true,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }

            if (segmentedParts.isNullOrEmpty()) {
                warnings.add("Outfit splitter model unavailable or no garments isolated.")
                return@withContext LiveMirrorCheckResult(
                    matchedPieces = emptyList(),
                    overallScore = 0.0,
                    summary = "Could not isolate individual garments in mirror frame",
                    swapSuggestion = null,
                    warnings = warnings,
                    isFullBodyFraming = isFullBodyFraming,
                )
            }

            for (part in segmentedParts) {
                val studioCutout = StudioLightingNormalizer.normalizeCutoutBitmap(part.cutoutBitmap)
                normalizedBitmaps.add(studioCutout)
            }

            val queryEmbeddings = try {
                visionEmbeddingExtractor.extractEmbeddings(normalizedBitmaps)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }

            val matchedPieces = ArrayList<MirrorMatchedPiece>(segmentedParts.size)
            val resolvedSlotGarment = LinkedHashMap<GarmentSlot, Garment>()
            val dynamicEmbeddingsById = LinkedHashMap<String, GarmentEmbedding>(scoringContext.embeddingsByGarmentId)
            for (ge in closetEmbeddings) {
                dynamicEmbeddingsById.putIfAbsent(ge.garmentId, ge)
            }

            for ((index, part) in segmentedParts.withIndex()) {
                val queryVec = queryEmbeddings?.getOrNull(index)
                val match = if (queryVec != null) {
                    findBestClosetMatch(
                        queryEmbedding = queryVec,
                        targetSlot = part.slotHint,
                        closetGarments = closetGarments,
                        closetEmbeddingsByGarmentId = decodedClosetVectors,
                        threshold = DEFAULT_MATCH_THRESHOLD,
                    )
                } else {
                    MirrorMatchedPiece(
                        slot = part.slotHint,
                        matchedGarmentId = null,
                        matchedTitle = null,
                        cosineSimilarity = 0f,
                        matchedCloset = false,
                    )
                }
                matchedPieces.add(match)

                if (!resolvedSlotGarment.containsKey(part.slotHint)) {
                    val matchedGarment = match.matchedGarmentId?.let { id ->
                        closetGarments.firstOrNull { it.id == id }
                    }
                    if (matchedGarment != null) {
                        resolvedSlotGarment[part.slotHint] = matchedGarment
                    } else {
                        val proxy = buildProxyGarment(
                            slot = part.slotHint,
                            studioCutout = normalizedBitmaps[index],
                            index = index,
                        )
                        resolvedSlotGarment[part.slotHint] = proxy
                        if (queryVec != null && queryVec.size == Float16Codec.EMBEDDING_DIMENSIONS) {
                            dynamicEmbeddingsById[proxy.id] = GarmentEmbedding(
                                garmentId = proxy.id,
                                vectorFp16 = Float16Codec.encode(queryVec),
                            )
                        }
                    }
                }
            }

            val updatedContext = scoringContext.copy(embeddingsByGarmentId = dynamicEmbeddingsById)
            return@withContext evaluateOutfitAndBestSwap(
                matchedPieces = matchedPieces,
                resolvedSlotGarment = resolvedSlotGarment,
                closetGarments = closetGarments,
                scoringContext = updatedContext,
                warnings = warnings,
                isFullBodyFraming = isFullBodyFraming,
                neuralScorer = neuralCompatibilityScorer,
            )
        } finally {
            for (bmp in normalizedBitmaps) {
                if (!bmp.isRecycled) bmp.recycle()
            }
            if (segmentedParts != null) {
                for (part in segmentedParts) {
                    if (!part.cutoutBitmap.isRecycled) part.cutoutBitmap.recycle()
                }
            }
            if (foregroundMask != null && foregroundMask !== bitmap && !foregroundMask.isRecycled) {
                foregroundMask.recycle()
            }
        }
    }

    private fun buildProxyGarment(
        slot: GarmentSlot,
        studioCutout: Bitmap,
        index: Int,
    ): Garment {
        val w = studioCutout.width
        val h = studioCutout.height
        val pixels = IntArray(w * h)
        studioCutout.getPixels(pixels, 0, w, 0, 0, w, h)
        val colorSummary = runCatching {
            CielabColorExtractor.extractColors(pixels, w, h)
        }.getOrNull()
        val fallbackPreset = CategoryDefaults.forSlot(slot).firstOrNull() ?: CategoryDefaults.all.first()
        val primary = colorSummary?.primaryColor ?: com.fitfolio.core.model.ColorBucket.BLACK
        val lightness = colorSummary?.lightnessTier ?: primary.defaultLightness
        return Garment(
            id = "mirror_proxy_${slot.name.lowercase(Locale.ROOT)}_$index",
            name = "Detected ${fallbackPreset.subCategory}",
            slot = slot,
            subCategory = fallbackPreset.subCategory,
            primaryColor = primary,
            secondaryColor = colorSummary?.secondaryColor,
            lightnessTier = lightness,
            formality = fallbackPreset.formality,
            fit = fallbackPreset.fit,
            pattern = com.fitfolio.core.model.GarmentPattern.SOLID,
            fabric = fallbackPreset.fabric,
            warmth = fallbackPreset.warmth,
            occasions = setOf(com.fitfolio.core.model.OccasionLane.REGULAR),
            isVersatileBridge = fallbackPreset.isVersatileBridge,
            rainSensitive = fallbackPreset.rainSensitive,
        )
    }

    companion object {
        const val DEFAULT_MATCH_THRESHOLD: Float = 0.84f
        internal const val MIN_SWAP_DELTA: Double = 0.5

        internal fun decodeClosetEmbeddings(
            closetEmbeddings: List<GarmentEmbedding>,
        ): Map<String, FloatArray> {
            val out = HashMap<String, FloatArray>(closetEmbeddings.size)
            for (ge in closetEmbeddings) {
                if (ge.vectorFp16.size != Float16Codec.EMBEDDING_DIMENSIONS * 2) continue
                val vec = runCatching { Float16Codec.decode(ge.vectorFp16) }.getOrNull() ?: continue
                if (vec.size == Float16Codec.EMBEDDING_DIMENSIONS && vec.all { it.isFinite() }) {
                    out[ge.garmentId] = Float16Codec.l2Normalize(vec)
                }
            }
            return out
        }

        /**
         * Pure-JVM closet cosine matcher returning [MirrorMatchedPiece]. Matches only owned,
         * non-draft closet garments in [targetSlot] meeting `cosineSimilarity >= threshold` (`0.84f`).
         */
        fun findBestClosetMatch(
            queryEmbedding: FloatArray,
            targetSlot: GarmentSlot,
            closetGarments: List<Garment>,
            closetEmbeddingsByGarmentId: Map<String, FloatArray>,
            threshold: Float = DEFAULT_MATCH_THRESHOLD,
        ): MirrorMatchedPiece {
            if (queryEmbedding.size != Float16Codec.EMBEDDING_DIMENSIONS ||
                !queryEmbedding.all { it.isFinite() }
            ) {
                return MirrorMatchedPiece(
                    slot = targetSlot,
                    matchedGarmentId = null,
                    matchedTitle = null,
                    cosineSimilarity = 0f,
                    matchedCloset = false,
                )
            }
            val qNorm = Float16Codec.l2Normalize(queryEmbedding)
            var qEnergy = 0f
            for (v in qNorm) qEnergy += v * v
            if (qEnergy <= 1e-6f) {
                return MirrorMatchedPiece(
                    slot = targetSlot,
                    matchedGarmentId = null,
                    matchedTitle = null,
                    cosineSimilarity = 0f,
                    matchedCloset = false,
                )
            }

            var bestGarment: Garment? = null
            var bestSim = -1f

            for (garment in closetGarments) {
                if (garment.isDraft || garment.slot != targetSlot) continue
                val gVec = closetEmbeddingsByGarmentId[garment.id] ?: continue
                if (gVec.size != qNorm.size) continue
                val gNorm = Float16Codec.l2Normalize(gVec)
                var dot = 0f
                for (i in qNorm.indices) {
                    dot += qNorm[i] * gNorm[i]
                }
                val clamped = dot.coerceIn(-1f, 1f)
                if (clamped > bestSim) {
                    bestSim = clamped
                    bestGarment = garment
                }
            }

            return if (bestGarment != null && bestSim >= threshold) {
                MirrorMatchedPiece(
                    slot = targetSlot,
                    matchedGarmentId = bestGarment.id,
                    matchedTitle = bestGarment.name,
                    cosineSimilarity = bestSim,
                    matchedCloset = true,
                )
            } else {
                MirrorMatchedPiece(
                    slot = targetSlot,
                    matchedGarmentId = null,
                    matchedTitle = null,
                    cosineSimilarity = if (bestSim < 0f) 0f else bestSim.coerceIn(0f, 1f),
                    matchedCloset = false,
                )
            }
        }

        internal fun evaluateOutfitAndBestSwap(
            matchedPieces: List<MirrorMatchedPiece>,
            resolvedSlotGarment: Map<GarmentSlot, Garment>,
            closetGarments: List<Garment>,
            scoringContext: ScoringContext,
            warnings: List<String>,
            isFullBodyFraming: Boolean,
            neuralScorer: NeuralCompatibilityScorer?,
        ): LiveMirrorCheckResult {
            val engine = OutfitScoringEngine(neuralScorer = neuralScorer)
            val onePiece = resolvedSlotGarment[GarmentSlot.ONE_PIECE]
            val top = resolvedSlotGarment[GarmentSlot.TOP]
            val bottom = resolvedSlotGarment[GarmentSlot.BOTTOM]
            val footwear = resolvedSlotGarment[GarmentSlot.FOOTWEAR]
            val layer = resolvedSlotGarment[GarmentSlot.LAYER]
            val accessory = resolvedSlotGarment[GarmentSlot.ACCESSORY]

            val candidate: OutfitCandidate? = when {
                onePiece != null && footwear != null -> engine.scoreOnePieceOutfit(
                    onePiece = onePiece,
                    footwear = footwear,
                    layer = layer,
                    accessory = accessory,
                    context = scoringContext,
                )
                top != null && bottom != null && footwear != null -> engine.scoreOutfit(
                    top = top,
                    bottom = bottom,
                    footwear = footwear,
                    layer = layer,
                    accessory = accessory,
                    context = scoringContext,
                )
                else -> null
            }

            if (candidate == null) {
                val extraWarnings = warnings + "Need either Top+Bottom+Footwear or One-Piece+Footwear to score outfit"
                return LiveMirrorCheckResult(
                    matchedPieces = matchedPieces,
                    overallScore = 0.0,
                    summary = "Partial outfit detected — capture full outfit to score",
                    swapSuggestion = null,
                    warnings = extraWarnings,
                    isFullBodyFraming = isFullBodyFraming,
                )
            }

            val baselineScore = candidate.score.coerceIn(0.0, 100.0)
            var bestSwap: MirrorSwapSuggestion? = null
            var bestDelta = MIN_SWAP_DELTA

            val swappableSlots = buildList {
                if (candidate.onePiece != null) add(GarmentSlot.ONE_PIECE)
                if (candidate.top != null) add(GarmentSlot.TOP)
                if (candidate.bottom != null) add(GarmentSlot.BOTTOM)
                add(GarmentSlot.FOOTWEAR)
                if (candidate.layer != null) add(GarmentSlot.LAYER)
                if (candidate.accessory != null) add(GarmentSlot.ACCESSORY)
            }

            val currentOwnedIds = resolvedSlotGarment.values.map { it.id }.toSet()
            for (slot in swappableSlots) {
                val swaps = engine.swapSlotCandidates(
                    outfit = candidate,
                    slotToSwap = slot,
                    closet = closetGarments,
                    context = scoringContext,
                    topK = 1,
                    excludeGarmentIds = currentOwnedIds,
                    neuralScorer = neuralScorer,
                )
                val topSwap = swaps.firstOrNull() ?: continue
                val swappedGarment = when (slot) {
                    GarmentSlot.TOP -> topSwap.top
                    GarmentSlot.BOTTOM -> topSwap.bottom
                    GarmentSlot.FOOTWEAR -> topSwap.footwear
                    GarmentSlot.LAYER -> topSwap.layer
                    GarmentSlot.ONE_PIECE -> topSwap.onePiece
                    GarmentSlot.ACCESSORY -> topSwap.accessory
                } ?: continue
                val delta = topSwap.score - baselineScore
                if (delta >= bestDelta) {
                    bestDelta = delta
                    val formattedDelta = ((delta * 10.0).toInt() / 10.0)
                    bestSwap = MirrorSwapSuggestion(
                        slotToSwap = slot,
                        suggestedGarmentId = swappedGarment.id,
                        suggestedTitle = swappedGarment.name,
                        scoreDelta = delta,
                        reason = "Swapping ${slot.name.lowercase(Locale.ROOT)} for ${swappedGarment.name} improves outfit harmony (+$formattedDelta pts)",
                    )
                }
            }

            val matchedCount = matchedPieces.count { it.matchedCloset }
            val summary = buildString {
                append("Outfit score: ${baselineScore.toInt()}/100")
                if (matchedCount > 0) {
                    append(" ($matchedCount closet match${if (matchedCount == 1) "" else "es"})")
                }
                if (bestSwap != null) {
                    append(" — swap ${bestSwap.slotToSwap.name.lowercase(Locale.ROOT)} with ${bestSwap.suggestedTitle}")
                }
            }

            return LiveMirrorCheckResult(
                matchedPieces = matchedPieces,
                overallScore = baselineScore,
                summary = summary,
                swapSuggestion = bestSwap,
                warnings = warnings,
                isFullBodyFraming = isFullBodyFraming,
            )
        }
    }
}
