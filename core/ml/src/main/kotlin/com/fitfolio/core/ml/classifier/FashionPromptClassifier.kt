package com.fitfolio.core.ml.classifier

import android.content.Context
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

data class FashionClassification(
    val suggestedPreset: CategoryDefault,
    val predictedSubCategory: String,
    val predictedSlot: GarmentSlot,
    val predictedPattern: GarmentPattern,
    val predictedFabric: FabricClass,
    val predictedFit: GarmentFit,
    val formality: Int,
    val warmth: WarmthTier,
    val occasions: Set<OccasionLane>,
    val isVersatileBridge: Boolean,
    val rainSensitive: Boolean,
    val wearLimit: Int,
    val subcategoryConfidence: Float,
    val subcategoryMargin: Float,
)

/**
 * Loads `app/src/main/assets/fashion_prompts_fp16.bin` (`FFP2` header) and
 * `fashion_prompts_manifest.json` (~246 KB total), then classifies L2-normalized 768-dim
 * `Marqo-FashionSigLIP` image embeddings across all 4 axes (`subcategory`, `pattern`, `fabric`, `fit`).
 */
@Singleton
class FashionPromptClassifier internal constructor(
    private val openAsset: (String) -> InputStream,
) {
    @Inject
    constructor(
        @dagger.hilt.android.qualifiers.ApplicationContext context: Context,
    ) : this(
        openAsset = { name -> context.applicationContext.assets.open(name) },
    )

    private val lock = Any()

    @Volatile
    private var loadedBank: LoadedPromptBank? = null

    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun classify(
        embedding: FloatArray,
        allowedSlots: Set<GarmentSlot>? = null,
    ): FashionClassification {
        require(embedding.size == Float16Codec.EMBEDDING_DIMENSIONS) {
            "Expected ${Float16Codec.EMBEDDING_DIMENSIONS}-dim embedding, got ${embedding.size}"
        }
        val unit = Float16Codec.l2Normalize(embedding)
        val bank = ensureLoaded()

        val rowScores = FloatArray(bank.numPrompts)
        val dim = bank.dim
        val matrix = bank.matrixFloat32
        for (row in 0 until bank.numPrompts) {
            val base = row * dim
            var dot = 0f
            for (d in 0 until dim) {
                dot += unit[d] * matrix[base + d]
            }
            rowScores[row] = dot
        }

        val subcatCandidates = if (allowedSlots.isNullOrEmpty()) {
            bank.subcategoryLabels
        } else {
            bank.subcategoryLabels.filter { it.slot in allowedSlots }.ifEmpty { bank.subcategoryLabels }
        }
        val (topSubcat, secondScore) = bestLabelWithRunnerUp(subcatCandidates, rowScores)
        val topPatternKey = bestLabelKey(bank.patternLabels, rowScores)
        val topFabricKey = bestLabelKey(bank.fabricLabels, rowScores)
        val topFitKey = bestLabelKey(bank.fitLabels, rowScores)

        val predictedPattern = runCatching { GarmentPattern.valueOf(topPatternKey) }
            .getOrDefault(GarmentPattern.SOLID)
        val predictedFabric = runCatching { FabricClass.valueOf(topFabricKey) }
            .getOrNull()
        val predictedFit = runCatching { GarmentFit.valueOf(topFitKey) }
            .getOrNull()

        val resolvedPreset = resolveCategoryPreset(
            key = topSubcat.label.key,
            slot = topSubcat.label.slot ?: GarmentSlot.TOP,
            fallbackFabric = predictedFabric,
            fallbackFit = predictedFit,
        )

        val finalSlot = resolvedPreset.slot
        val finalFabric = predictedFabric ?: resolvedPreset.fabric
        val finalFit = predictedFit ?: resolvedPreset.fit
        val rainSensitive = resolvedPreset.rainSensitive ||
            (finalSlot == GarmentSlot.FOOTWEAR &&
                (finalFabric == FabricClass.LEATHER_SUEDE || finalFabric == FabricClass.CANVAS))

        return FashionClassification(
            suggestedPreset = resolvedPreset,
            predictedSubCategory = topSubcat.label.key,
            predictedSlot = finalSlot,
            predictedPattern = predictedPattern,
            predictedFabric = finalFabric,
            predictedFit = finalFit,
            formality = resolvedPreset.formality,
            warmth = resolvedPreset.warmth,
            occasions = resolvedPreset.occasions,
            isVersatileBridge = resolvedPreset.isVersatileBridge,
            rainSensitive = rainSensitive,
            wearLimit = resolvedPreset.wearLimit,
            subcategoryConfidence = topSubcat.score,
            subcategoryMargin = (topSubcat.score - secondScore).coerceAtLeast(0f),
        )
    }

    internal fun ensureLoaded(): LoadedPromptBank {
        loadedBank?.let { return it }
        synchronized(lock) {
            loadedBank?.let { return it }

            val manifestText = openAsset(MANIFEST_ASSET_NAME).use { it.readBytes().toString(Charsets.UTF_8) }
            val manifest = json.decodeFromString(PromptManifestDto.serializer(), manifestText)
            require(manifest.format == EXPECTED_MAGIC && manifest.version == EXPECTED_VERSION) {
                "Unsupported prompt manifest format=${manifest.format}, version=${manifest.version}"
            }
            require(manifest.dim == Float16Codec.EMBEDDING_DIMENSIONS) {
                "Expected ${Float16Codec.EMBEDDING_DIMENSIONS}-dim prompt manifest, got ${manifest.dim}"
            }

            val binBytes = openAsset(BIN_ASSET_NAME).use { it.readBytes() }
            require(binBytes.size >= HEADER_BYTES) {
                "Prompt binary smaller than $HEADER_BYTES-byte FFP2 header: ${binBytes.size}"
            }
            val headerBuf = ByteBuffer.wrap(binBytes, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { headerBuf.get(it) }.toString(Charsets.US_ASCII)
            val version = headerBuf.int
            val numPrompts = headerBuf.int
            val dim = headerBuf.int

            require(magic == EXPECTED_MAGIC) { "Invalid FFP2 magic: $magic" }
            require(version == EXPECTED_VERSION) { "Unsupported FFP2 version: $version" }
            require(numPrompts == manifest.numPrompts && numPrompts > 0) {
                "Prompt count mismatch: header=$numPrompts, manifest=${manifest.numPrompts}"
            }
            require(dim == Float16Codec.EMBEDDING_DIMENSIONS) {
                "Prompt dim mismatch: header=$dim, expected=${Float16Codec.EMBEDDING_DIMENSIONS}"
            }
            val expectedBytes = HEADER_BYTES + numPrompts * dim * 2
            require(binBytes.size == expectedBytes) {
                "Prompt binary size mismatch: expected=$expectedBytes, actual=${binBytes.size}"
            }

            val payload = binBytes.copyOfRange(HEADER_BYTES, binBytes.size)
            val matrixFloat32 = Float16Codec.decode(payload)

            val subcats = manifest.axes.subcategory.labels.map { dto ->
                val slot = dto.slot?.let { GarmentSlot.valueOf(it) }
                    ?: error("Missing slot on subcategory '${dto.key}'")
                PromptLabelGroup(
                    key = dto.key,
                    slot = slot,
                    rowIndices = dto.rowIndices.toIntArray().also { indices ->
                        validateIndices(indices, numPrompts, dto.key)
                    },
                )
            }
            val patterns = manifest.axes.pattern.labels.map { dto ->
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = dto.rowIndices.toIntArray().also { indices ->
                        validateIndices(indices, numPrompts, dto.key)
                    },
                )
            }
            val fabrics = manifest.axes.fabric.labels.map { dto ->
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = dto.rowIndices.toIntArray().also { indices ->
                        validateIndices(indices, numPrompts, dto.key)
                    },
                )
            }
            val fits = manifest.axes.fit.labels.map { dto ->
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = dto.rowIndices.toIntArray().also { indices ->
                        validateIndices(indices, numPrompts, dto.key)
                    },
                )
            }

            val bank = LoadedPromptBank(
                numPrompts = numPrompts,
                dim = dim,
                matrixFloat32 = matrixFloat32,
                subcategoryLabels = subcats,
                patternLabels = patterns,
                fabricLabels = fabrics,
                fitLabels = fits,
            )
            loadedBank = bank
            return bank
        }
    }

    private fun validateIndices(indices: IntArray, numPrompts: Int, label: String) {
        require(indices.isNotEmpty()) { "Prompt label '$label' has empty row_indices" }
        for (idx in indices) {
            require(idx in 0 until numPrompts) {
                "Prompt row_index $idx out of bounds 0..<$numPrompts for '$label'"
            }
        }
    }

    private fun bestLabelWithRunnerUp(
        labels: List<PromptLabelGroup>,
        rowScores: FloatArray,
    ): Pair<ScoredLabel, Float> {
        var best: ScoredLabel? = null
        var secondScore = Float.NEGATIVE_INFINITY
        for (label in labels) {
            val score = maxRowScore(label.rowIndices, rowScores)
            val currentBest = best
            if (currentBest == null || score > currentBest.score) {
                if (currentBest != null && currentBest.score > secondScore) {
                    secondScore = currentBest.score
                }
                best = ScoredLabel(label, score)
            } else if (score > secondScore) {
                secondScore = score
            }
        }
        val winner = best ?: error("Prompt axis has zero labels")
        val resolvedSecond = if (secondScore.isFinite()) secondScore else winner.score
        return winner to resolvedSecond
    }

    private fun bestLabelKey(labels: List<PromptLabelGroup>, rowScores: FloatArray): String =
        bestLabelWithRunnerUp(labels, rowScores).first.label.key

    private fun maxRowScore(indices: IntArray, rowScores: FloatArray): Float {
        var maxScore = Float.NEGATIVE_INFINITY
        for (idx in indices) {
            val s = rowScores[idx]
            if (s > maxScore) maxScore = s
        }
        return maxScore
    }

    private fun resolveCategoryPreset(
        key: String,
        slot: GarmentSlot,
        fallbackFabric: FabricClass?,
        fallbackFit: GarmentFit?,
    ): CategoryDefault {
        CategoryDefaults.findBySubCategory(key)?.let { return it }
        val slotFallback = CategoryDefaults.forSlot(slot).firstOrNull() ?: CategoryDefaults.all.first()
        return slotFallback.copy(
            fabric = fallbackFabric ?: slotFallback.fabric,
            fit = fallbackFit ?: slotFallback.fit,
        )
    }

    private data class ScoredLabel(
        val label: PromptLabelGroup,
        val score: Float,
    )

    internal data class PromptLabelGroup(
        val key: String,
        val slot: GarmentSlot?,
        val rowIndices: IntArray,
    )

    internal class LoadedPromptBank(
        val numPrompts: Int,
        val dim: Int,
        val matrixFloat32: FloatArray,
        val subcategoryLabels: List<PromptLabelGroup>,
        val patternLabels: List<PromptLabelGroup>,
        val fabricLabels: List<PromptLabelGroup>,
        val fitLabels: List<PromptLabelGroup>,
    )

    @Serializable
    private data class PromptManifestDto(
        val format: String,
        val version: Int,
        val dim: Int,
        @SerialName("num_prompts") val numPrompts: Int,
        val axes: PromptAxesDto,
    )

    @Serializable
    private data class PromptAxesDto(
        val subcategory: PromptAxisDto,
        val pattern: PromptAxisDto,
        val fabric: PromptAxisDto,
        val fit: PromptAxisDto,
    )

    @Serializable
    private data class PromptAxisDto(
        val labels: List<PromptLabelDto>,
    )

    @Serializable
    private data class PromptLabelDto(
        val key: String,
        @SerialName("row_indices") val rowIndices: List<Int>,
        val slot: String? = null,
    )

    companion object {
        const val BIN_ASSET_NAME = "fashion_prompts_fp16.bin"
        const val MANIFEST_ASSET_NAME = "fashion_prompts_manifest.json"
        const val EXPECTED_MAGIC = "FFP2"
        const val EXPECTED_VERSION = 1
        const val HEADER_BYTES = 16
    }
}
