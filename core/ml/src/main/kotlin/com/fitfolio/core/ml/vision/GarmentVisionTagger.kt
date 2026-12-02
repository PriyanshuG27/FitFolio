package com.fitfolio.core.ml.vision

import android.graphics.Bitmap
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.classifier.FashionClassification
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

data class VisionTagPrediction(
    val embeddingFp16: ByteArray,
    val normalizedEmbedding: FloatArray,
    val classification: FashionClassification,
)

sealed interface VisionBatchOutcome {
    data class Success(val predictions: List<VisionTagPrediction>) : VisionBatchOutcome
    data object ModelUnavailable : VisionBatchOutcome
    data object InferenceError : VisionBatchOutcome
}

interface GarmentVisionTagger {
    suspend fun tagCutouts(
        cutoutBitmaps: List<Bitmap>,
        allowedSlotsPerCutout: List<Set<GarmentSlot>?> = List(cutoutBitmaps.size) { null },
    ): VisionBatchOutcome

    suspend fun tagCutoutsWithHints(
        cutoutBitmaps: List<Bitmap>,
        allowedSlotsPerCutout: List<Set<GarmentSlot>?> = List(cutoutBitmaps.size) { null },
        visualHintsPerCutout: List<VisualClassificationHints?> = List(cutoutBitmaps.size) { null },
    ): VisionBatchOutcome = tagCutouts(cutoutBitmaps, allowedSlotsPerCutout)

    suspend fun tagCutout(
        cutoutBitmap: Bitmap,
        allowedSlots: Set<GarmentSlot>? = null,
        visualHints: VisualClassificationHints? = null,
    ): VisionBatchOutcome = if (visualHints != null) {
        tagCutoutsWithHints(listOf(cutoutBitmap), listOf(allowedSlots), listOf(visualHints))
    } else {
        tagCutouts(listOf(cutoutBitmap), listOf(allowedSlots))
    }
}

internal object NoOpGarmentVisionTagger : GarmentVisionTagger {
    override suspend fun tagCutouts(
        cutoutBitmaps: List<Bitmap>,
        allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
    ): VisionBatchOutcome = VisionBatchOutcome.ModelUnavailable
}

@Singleton
class DefaultGarmentVisionTagger @Inject constructor(
    private val embeddingExtractor: VisionEmbeddingExtractor,
    private val promptClassifier: FashionPromptClassifier,
) : GarmentVisionTagger {

    override suspend fun tagCutouts(
        cutoutBitmaps: List<Bitmap>,
        allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
    ): VisionBatchOutcome = tagCutoutsWithHints(
        cutoutBitmaps = cutoutBitmaps,
        allowedSlotsPerCutout = allowedSlotsPerCutout,
        visualHintsPerCutout = emptyList(),
    )

    override suspend fun tagCutoutsWithHints(
        cutoutBitmaps: List<Bitmap>,
        allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
        visualHintsPerCutout: List<VisualClassificationHints?>,
    ): VisionBatchOutcome {
        if (cutoutBitmaps.isEmpty()) return VisionBatchOutcome.Success(emptyList())
        return try {
            val embeddings = embeddingExtractor.extractEmbeddings(cutoutBitmaps)
                ?: return VisionBatchOutcome.ModelUnavailable
            if (embeddings.size != cutoutBitmaps.size) {
                return VisionBatchOutcome.InferenceError
            }
            val predictions = embeddings.mapIndexed { idx, rawVec ->
                val unit = Float16Codec.l2Normalize(rawVec)
                val fp16 = Float16Codec.encodeEmbedding(unit)
                val allowedSlots = allowedSlotsPerCutout.getOrNull(idx)
                val providedHints = visualHintsPerCutout.getOrNull(idx)
                val cutout = cutoutBitmaps.getOrNull(idx)
                val hints = when {
                    providedHints != null && providedHints.aspectRatio != null -> providedHints
                    cutout != null -> CutoutVisualDescriptors.extract(
                        cutoutBitmap = cutout,
                        knownPrimaryColor = providedHints?.primaryColor,
                        knownSecondaryColor = providedHints?.secondaryColor,
                    ) ?: providedHints
                    else -> providedHints
                }
                val classification = promptClassifier.classify(
                    embedding = unit,
                    allowedSlots = allowedSlots,
                    visualHints = hints,
                )
                VisionTagPrediction(
                    embeddingFp16 = fp16,
                    normalizedEmbedding = unit,
                    classification = classification,
                )
            }
            VisionBatchOutcome.Success(predictions)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            VisionBatchOutcome.InferenceError
        }
    }
}

internal fun VisionBatchOutcome.toAvailability(): MlModelAvailability = when (this) {
    is VisionBatchOutcome.Success -> MlModelAvailability.READY_AUTO_TAGGED
    VisionBatchOutcome.ModelUnavailable -> MlModelAvailability.FALLBACK_NO_MODEL
    VisionBatchOutcome.InferenceError -> MlModelAvailability.FALLBACK_INFERENCE_ERROR
}
