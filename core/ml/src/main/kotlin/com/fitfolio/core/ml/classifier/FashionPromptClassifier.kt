package com.fitfolio.core.ml.classifier

import android.content.Context
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class VisualClassificationHints(
    val aspectRatio: Float? = null,
    val interiorChromaStd: Float? = null,
    val highFreqLumDelta: Float? = null,
    val primaryColor: ColorBucket? = null,
    val secondaryColor: ColorBucket? = null,
)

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
 * Loads `app/src/main/assets/fashion_prompts_fp16.bin` (`FFP2` header),
 * `fashion_prompts_manifest.json`, and optional supervised `garment_tagger_mtl.tflite`
 * (`~950 KB` LiteRT head trained on Fashionpedia + Ashraq + prompt anchors), then classifies
 * L2-normalized 768-dim `Marqo-FashionSigLIP` embeddings + cutout visual hints across
 * `subcategory`, `pattern`, `fabric`, and `fit`.
 */
@Singleton
class FashionPromptClassifier internal constructor(
    private val openAsset: (String) -> InputStream,
    private val supervisedHead: GarmentTaggerHeadBackend? = null,
) {
    internal constructor(
        openAsset: (String) -> InputStream,
    ) : this(
        openAsset = openAsset,
        supervisedHead = null,
    )

    @Inject
    constructor(
        @dagger.hilt.android.qualifiers.ApplicationContext context: Context,
    ) : this(
        openAsset = { name -> context.applicationContext.assets.open(name) },
        supervisedHead = LiteRtGarmentTaggerBackend(context),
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
        visualHints: VisualClassificationHints? = null,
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

        val filteredSubcats = if (allowedSlots.isNullOrEmpty()) {
            bank.subcategoryLabels
        } else {
            bank.subcategoryLabels.filter { it.slot in allowedSlots }
        }

        val supervised = supervisedHead?.let { head ->
            val feats = FloatArray(LiteRtGarmentTaggerBackend.INPUT_FEATURE_DIM)
            System.arraycopy(unit, 0, feats, 0, Float16Codec.EMBEDDING_DIMENSIONS)
            feats[768] = ((visualHints?.aspectRatio ?: 1.0f).coerceIn(0.2f, 4.0f)) / 2.0f
            feats[769] = ((visualHints?.interiorChromaStd ?: 0.05f).coerceIn(0f, 0.25f)) * 4.0f
            feats[770] = ((visualHints?.highFreqLumDelta ?: 0.03f).coerceIn(0f, 0.25f)) * 8.0f
            head.infer(feats)
        }

        val isDenimColor = visualHints?.primaryColor in DENIM_COLOR_BUCKETS
        val hasDistinctSecondary = GarmentTagConstraints.hasHighContrastTwoTone(
            primary = visualHints?.primaryColor,
            secondary = visualHints?.secondaryColor,
        )
        val aspect = visualHints?.aspectRatio

        if (filteredSubcats.isEmpty()) {
            return classifyExpandedSlotPresets(
                unit = unit,
                rowScores = rowScores,
                bank = bank,
                allowedSlots = allowedSlots.orEmpty(),
                supervised = supervised,
                visualHints = visualHints,
                isDenimColor = isDenimColor,
                hasDistinctSecondary = hasDistinctSecondary,
            )
        }

        val subcatCandidates = filteredSubcats
        val subcatScoreMap = HashMap<PromptLabelGroup, Float>(subcatCandidates.size)

        for (group in subcatCandidates) {
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.subcategoryIndexByKey[group.key]
                if (idx != null && idx in supervised.subcatProbs.indices) {
                    score += SUPERVISED_LOG_PRIOR_WEIGHT * ln(max(supervised.subcatProbs[idx], 1e-4f))
                }
            }
            if (aspect != null && aspect < 0.65f && group.key == "Shorts") {
                score -= 0.015f
            }
            if (isDenimColor && (group.key == "Straight/Slim Jeans" || group.key == "Baggy Jeans" || group.key == "Denim Jacket")) {
                score += 0.014f
            }
            if (hasDistinctSecondary && group.key == "Two-Tone Sneaker") {
                score += 0.020f
            } else if (hasDistinctSecondary && group.key == "Minimalist Sneaker") {
                score -= 0.008f
            }
            subcatScoreMap[group] = score
        }

        val sortedSubcats = subcatScoreMap.entries.sortedByDescending { it.value }
        val topEntry = sortedSubcats.firstOrNull() ?: error("Prompt axis has zero labels")
        val topSubcat = topEntry.key
        val topRawScore = hybridLabelScore(topSubcat, unit, rowScores)

        // Marqo-FashionSigLIP calibrated softmax (`softmax(100.0 * cosine)`) gated by a cosine
        // relevance floor so off-domain/blank inputs remain low confidence.
        val maxVal = topEntry.value
        var expSum = 0.0
        val probs = DoubleArray(sortedSubcats.size)
        for (i in sortedSubcats.indices) {
            val e = exp(((sortedSubcats[i].value - maxVal) * SIGLIP_LOGIT_SCALE).toDouble().coerceIn(-40.0, 0.0))
            probs[i] = e
            expSum += e
        }
        val invExpSum = if (expSum > 1e-12) 1.0 / expSum else 1.0
        val topProb = (probs[0] * invExpSum).toFloat()
        val secondProb = if (probs.size > 1) (probs[1] * invExpSum).toFloat() else topProb
        val supervisedTopProb = supervised?.let { s ->
            val idx = bank.subcategoryIndexByKey[topSubcat.key]
            if (idx != null && idx in s.subcatProbs.indices) s.subcatProbs[idx] else null
        }
        val blendedTopProb = if (supervisedTopProb != null) {
            (0.55f * topProb + 0.45f * supervisedTopProb).coerceIn(0f, 1f)
        } else {
            topProb
        }
        val relevanceGate = smoothstep(0.020f, 0.075f, topRawScore)
        val calibratedConfidence = (blendedTopProb * relevanceGate).coerceIn(0f, 0.999f)
        val calibratedMargin = ((topProb - secondProb).coerceAtLeast(0f) * relevanceGate).coerceIn(0f, 1f)

        val resolvedPreset = resolveCategoryPreset(
            key = topSubcat.key,
            slot = topSubcat.slot ?: GarmentSlot.TOP,
            fallbackFabric = null,
            fallbackFit = null,
        )
        val finalSlot = resolvedPreset.slot
        val predictedPattern = scorePattern(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = topSubcat.key,
            finalSlot = finalSlot,
            hasDistinctSecondary = hasDistinctSecondary,
            visualHints = visualHints,
        )
        val finalFabric = scoreFabric(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = topSubcat.key,
            resolvedPreset = resolvedPreset,
            finalSlot = finalSlot,
            isDenimColor = isDenimColor,
        )
        val finalFit = scoreFit(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = topSubcat.key,
            resolvedPreset = resolvedPreset,
            finalSlot = finalSlot,
        )
        val rainSensitive = resolvedPreset.rainSensitive ||
            (finalSlot == GarmentSlot.FOOTWEAR &&
                (finalFabric == FabricClass.LEATHER_SUEDE || finalFabric == FabricClass.CANVAS))

        return FashionClassification(
            suggestedPreset = resolvedPreset,
            predictedSubCategory = topSubcat.key,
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
            subcategoryConfidence = calibratedConfidence,
            subcategoryMargin = calibratedMargin,
        )
    }

    private fun classifyExpandedSlotPresets(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        allowedSlots: Set<GarmentSlot>,
        supervised: SupervisedTaggerPredictions?,
        visualHints: VisualClassificationHints?,
        isDenimColor: Boolean,
        hasDistinctSecondary: Boolean,
    ): FashionClassification {
        val candidates = CategoryDefaults.all
            .filter { it.slot in allowedSlots }
            .ifEmpty { CategoryDefaults.all }
        val fabricBaseScores = computeAllFabricScores(unit, rowScores, bank, supervised, isDenimColor)
        val fitBaseScores = computeAllFitScores(unit, rowScores, bank, supervised)
        val topFabric = fabricBaseScores.maxByOrNull { it.value }?.key
        val aspect = visualHints?.aspectRatio

        val presetScoreMap = LinkedHashMap<CategoryDefault, Float>(candidates.size)
        for (preset in candidates) {
            var score = 0.65f * (fabricBaseScores[preset.fabric] ?: 0f) +
                0.35f * (fitBaseScores[preset.fit] ?: 0f)
            when (preset.slot) {
                GarmentSlot.ONE_PIECE -> {
                    if (aspect != null) {
                        when {
                            aspect < 0.60f && preset.subCategory in ONE_PIECE_TALL_SUBCATS -> score += 0.018f
                            aspect < 0.60f && preset.subCategory == "Romper" -> score -= 0.012f
                            aspect >= 0.72f && (preset.subCategory == "Co-ord Set" || preset.subCategory == "Romper") ->
                                score += 0.015f
                        }
                    }
                    if (isDenimColor && preset.subCategory == "Jumpsuit") {
                        score += 0.014f
                    }
                }
                GarmentSlot.ACCESSORY -> {
                    if (aspect != null) {
                        when {
                            (aspect > 1.85f || aspect < 0.40f) &&
                                (preset.subCategory == "Belt" || preset.subCategory == "Scarf" || preset.subCategory == "Sunglasses") ->
                                score += 0.018f
                            aspect in 0.65f..1.45f &&
                                (preset.subCategory == "Tote Bag" || preset.subCategory == "Cap / Hat" || preset.subCategory == "Watch") ->
                                score += 0.012f
                        }
                    }
                    when (topFabric) {
                        FabricClass.WOOL -> if (preset.subCategory == "Scarf") score += 0.016f
                        FabricClass.LEATHER_DRESS -> if (preset.subCategory == "Belt") score += 0.015f
                        FabricClass.LEATHER_SUEDE -> if (preset.subCategory == "Watch" || preset.subCategory == "Minimal Necklace") score += 0.012f
                        FabricClass.CANVAS -> if (preset.subCategory == "Tote Bag" || preset.subCategory == "Cap / Hat") score += 0.012f
                        else -> Unit
                    }
                }
                else -> Unit
            }
            presetScoreMap[preset] = score
        }

        val sorted = presetScoreMap.entries.sortedByDescending { it.value }
        val topEntry = sorted.first()
        val maxVal = topEntry.value
        var expSum = 0.0
        val probs = DoubleArray(sorted.size)
        for (i in sorted.indices) {
            val e = exp(((sorted[i].value - maxVal) * SIGLIP_LOGIT_SCALE).toDouble().coerceIn(-40.0, 0.0))
            probs[i] = e
            expSum += e
        }
        val invExpSum = if (expSum > 1e-12) 1.0 / expSum else 1.0
        val topProb = (probs[0] * invExpSum).toFloat()
        val secondProb = if (probs.size > 1) (probs[1] * invExpSum).toFloat() else topProb
        val maxPromptScore = rowScores.maxOrNull() ?: 0f
        val relevanceGate = smoothstep(0.020f, 0.075f, maxPromptScore)
        val calibratedConfidence = (topProb * relevanceGate).coerceIn(0f, 0.999f)
        val calibratedMargin = ((topProb - secondProb).coerceAtLeast(0f) * relevanceGate).coerceIn(0f, 1f)

        val resolvedPreset = topEntry.key
        val finalSlot = resolvedPreset.slot
        val predictedPattern = scorePattern(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = resolvedPreset.subCategory,
            finalSlot = finalSlot,
            hasDistinctSecondary = hasDistinctSecondary,
            visualHints = visualHints,
        )
        val finalFabric = scoreFabric(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = resolvedPreset.subCategory,
            resolvedPreset = resolvedPreset,
            finalSlot = finalSlot,
            isDenimColor = isDenimColor,
        )
        val finalFit = scoreFit(
            unit = unit,
            rowScores = rowScores,
            bank = bank,
            supervised = supervised,
            subCategoryKey = resolvedPreset.subCategory,
            resolvedPreset = resolvedPreset,
            finalSlot = finalSlot,
        )
        return FashionClassification(
            suggestedPreset = resolvedPreset,
            predictedSubCategory = resolvedPreset.subCategory,
            predictedSlot = finalSlot,
            predictedPattern = predictedPattern,
            predictedFabric = finalFabric,
            predictedFit = finalFit,
            formality = resolvedPreset.formality,
            warmth = resolvedPreset.warmth,
            occasions = resolvedPreset.occasions,
            isVersatileBridge = resolvedPreset.isVersatileBridge,
            rainSensitive = resolvedPreset.rainSensitive,
            wearLimit = resolvedPreset.wearLimit,
            subcategoryConfidence = calibratedConfidence,
            subcategoryMargin = calibratedMargin,
        )
    }

    private fun scorePattern(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        supervised: SupervisedTaggerPredictions?,
        subCategoryKey: String,
        finalSlot: GarmentSlot,
        hasDistinctSecondary: Boolean,
        visualHints: VisualClassificationHints?,
    ): GarmentPattern {
        val patternScores = HashMap<GarmentPattern, Float>(bank.patternLabels.size)
        for (group in bank.patternLabels) {
            val pat = runCatching { GarmentPattern.valueOf(group.key) }.getOrNull() ?: continue
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.patternIndexByKey[group.key]
                if (idx != null && idx in supervised.patternProbs.indices) {
                    score += SUPERVISED_ATTR_PRIOR_WEIGHT * ln(max(supervised.patternProbs[idx], 1e-4f))
                }
            }
            when (pat) {
                GarmentPattern.BUSY -> if (subCategoryKey == "Checked/Flannel Shirt") score += 0.018f
                GarmentPattern.SUBTLE -> {
                    if (subCategoryKey == "Striped Shirt" || subCategoryKey == "Two-Tone Sneaker") score += 0.015f
                    if (finalSlot == GarmentSlot.FOOTWEAR && hasDistinctSecondary) score += 0.012f
                }
                GarmentPattern.SOLID -> {
                    if (subCategoryKey == "Solid Crewneck Tee") score += 0.015f
                    val chromaStd = visualHints?.interiorChromaStd
                    val highFreq = visualHints?.highFreqLumDelta
                    if (chromaStd != null && highFreq != null && chromaStd < 0.025f && highFreq < 0.025f) {
                        score += 0.015f
                    }
                }
            }
            patternScores[pat] = score
        }
        return patternScores.maxByOrNull { it.value }?.key ?: GarmentPattern.SOLID
    }

    private fun computeAllFabricScores(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        supervised: SupervisedTaggerPredictions?,
        isDenimColor: Boolean,
    ): Map<FabricClass, Float> {
        val scores = HashMap<FabricClass, Float>(bank.fabricLabels.size)
        for (group in bank.fabricLabels) {
            val fab = runCatching { FabricClass.valueOf(group.key) }.getOrNull() ?: continue
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.fabricIndexByKey[group.key]
                if (idx != null && idx in supervised.fabricProbs.indices) {
                    score += SUPERVISED_ATTR_PRIOR_WEIGHT * ln(max(supervised.fabricProbs[idx], 1e-4f))
                }
            }
            if (fab == FabricClass.DENIM && isDenimColor) {
                score += 0.010f
            }
            scores[fab] = score
        }
        return scores
    }

    private fun scoreFabric(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        supervised: SupervisedTaggerPredictions?,
        subCategoryKey: String,
        resolvedPreset: CategoryDefault,
        finalSlot: GarmentSlot,
        isDenimColor: Boolean,
    ): FabricClass {
        val legalFabrics = GarmentTagConstraints.legalFabricsFor(finalSlot)
        val fabricScores = HashMap<FabricClass, Float>(bank.fabricLabels.size)
        for (group in bank.fabricLabels) {
            val fab = runCatching { FabricClass.valueOf(group.key) }.getOrNull() ?: continue
            if (fab !in legalFabrics) continue
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.fabricIndexByKey[group.key]
                if (idx != null && idx in supervised.fabricProbs.indices) {
                    score += SUPERVISED_ATTR_PRIOR_WEIGHT * ln(max(supervised.fabricProbs[idx], 1e-4f))
                }
            }
            if (fab == resolvedPreset.fabric) score += 0.016f
            if (fab == FabricClass.DENIM && isDenimColor && (subCategoryKey.contains("Jeans") || subCategoryKey == "Denim Jacket")) {
                score += 0.020f
            }
            fabricScores[fab] = score
        }
        return fabricScores.maxByOrNull { it.value }?.key ?: resolvedPreset.fabric
    }

    private fun computeAllFitScores(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        supervised: SupervisedTaggerPredictions?,
    ): Map<GarmentFit, Float> {
        val scores = HashMap<GarmentFit, Float>(bank.fitLabels.size)
        for (group in bank.fitLabels) {
            val fit = runCatching { GarmentFit.valueOf(group.key) }.getOrNull() ?: continue
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.fitIndexByKey[group.key]
                if (idx != null && idx in supervised.fitProbs.indices) {
                    score += SUPERVISED_ATTR_PRIOR_WEIGHT * ln(max(supervised.fitProbs[idx], 1e-4f))
                }
            }
            scores[fit] = score
        }
        return scores
    }

    private fun scoreFit(
        unit: FloatArray,
        rowScores: FloatArray,
        bank: LoadedPromptBank,
        supervised: SupervisedTaggerPredictions?,
        subCategoryKey: String,
        resolvedPreset: CategoryDefault,
        finalSlot: GarmentSlot,
    ): GarmentFit {
        val legalFits = GarmentTagConstraints.legalFitsFor(finalSlot, subCategoryKey)
        val fitScores = HashMap<GarmentFit, Float>(bank.fitLabels.size)
        for (group in bank.fitLabels) {
            val fit = runCatching { GarmentFit.valueOf(group.key) }.getOrNull() ?: continue
            if (fit !in legalFits) continue
            var score = hybridLabelScore(group, unit, rowScores)
            if (supervised != null) {
                val idx = bank.fitIndexByKey[group.key]
                if (idx != null && idx in supervised.fitProbs.indices) {
                    score += SUPERVISED_ATTR_PRIOR_WEIGHT * ln(max(supervised.fitProbs[idx], 1e-4f))
                }
            }
            when {
                subCategoryKey in RELAXED_SILHOUETTE_SUBCATS && fit == GarmentFit.RELAXED_OVERSIZED -> score += 0.014f
                subCategoryKey in ATHLETIC_SILHOUETTE_SUBCATS && fit == GarmentFit.ATHLETIC -> score += 0.018f
                finalSlot == GarmentSlot.FOOTWEAR &&
                    subCategoryKey != "Running/Sports Shoes" &&
                    subCategoryKey != "Loafers" &&
                    fit == GarmentFit.REGULAR -> score += 0.012f
                (finalSlot == GarmentSlot.ONE_PIECE || finalSlot == GarmentSlot.ACCESSORY) &&
                    fit == resolvedPreset.fit -> score += 0.012f
            }
            fitScores[fit] = score
        }
        return fitScores.maxByOrNull { it.value }?.key ?: resolvedPreset.fit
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
                val indices = dto.rowIndices.toIntArray().also { validateIndices(it, numPrompts, dto.key) }
                PromptLabelGroup(
                    key = dto.key,
                    slot = slot,
                    rowIndices = indices,
                    centroidUnit = computeNormalizedCentroid(matrixFloat32, indices, dim),
                )
            }
            val patterns = manifest.axes.pattern.labels.map { dto ->
                val indices = dto.rowIndices.toIntArray().also { validateIndices(it, numPrompts, dto.key) }
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = indices,
                    centroidUnit = computeNormalizedCentroid(matrixFloat32, indices, dim),
                )
            }
            val fabrics = manifest.axes.fabric.labels.map { dto ->
                val indices = dto.rowIndices.toIntArray().also { validateIndices(it, numPrompts, dto.key) }
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = indices,
                    centroidUnit = computeNormalizedCentroid(matrixFloat32, indices, dim),
                )
            }
            val fits = manifest.axes.fit.labels.map { dto ->
                val indices = dto.rowIndices.toIntArray().also { validateIndices(it, numPrompts, dto.key) }
                PromptLabelGroup(
                    key = dto.key,
                    slot = null,
                    rowIndices = indices,
                    centroidUnit = computeNormalizedCentroid(matrixFloat32, indices, dim),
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

    private fun computeNormalizedCentroid(
        matrixFloat32: FloatArray,
        indices: IntArray,
        dim: Int,
    ): FloatArray {
        val sum = FloatArray(dim)
        for (row in indices) {
            val base = row * dim
            for (d in 0 until dim) {
                sum[d] += matrixFloat32[base + d]
            }
        }
        var normSq = 0.0
        for (d in 0 until dim) {
            normSq += sum[d] * sum[d]
        }
        val norm = sqrt(normSq).toFloat()
        if (norm > 1e-6f) {
            val inv = 1f / norm
            for (d in 0 until dim) sum[d] *= inv
        }
        return sum
    }

    private fun hybridLabelScore(
        group: PromptLabelGroup,
        unitEmbedding: FloatArray,
        rowScores: FloatArray,
    ): Float {
        var centroidDot = 0f
        val c = group.centroidUnit
        for (d in unitEmbedding.indices) {
            centroidDot += unitEmbedding[d] * c[d]
        }
        val maxPrompt = maxRowScore(group.rowIndices, rowScores)
        return CENTROID_WEIGHT * centroidDot + (1f - CENTROID_WEIGHT) * maxPrompt
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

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

    internal data class PromptLabelGroup(
        val key: String,
        val slot: GarmentSlot?,
        val rowIndices: IntArray,
        val centroidUnit: FloatArray,
    )

    internal class LoadedPromptBank(
        val numPrompts: Int,
        val dim: Int,
        val matrixFloat32: FloatArray,
        val subcategoryLabels: List<PromptLabelGroup>,
        val patternLabels: List<PromptLabelGroup>,
        val fabricLabels: List<PromptLabelGroup>,
        val fitLabels: List<PromptLabelGroup>,
    ) {
        val subcategoryIndexByKey: Map<String, Int> =
            subcategoryLabels.mapIndexed { idx, group -> group.key to idx }.toMap()
        val patternIndexByKey: Map<String, Int> =
            patternLabels.mapIndexed { idx, group -> group.key to idx }.toMap()
        val fabricIndexByKey: Map<String, Int> =
            fabricLabels.mapIndexed { idx, group -> group.key to idx }.toMap()
        val fitIndexByKey: Map<String, Int> =
            fitLabels.mapIndexed { idx, group -> group.key to idx }.toMap()
    }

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
        private const val CENTROID_WEIGHT = 0.65f
        private const val SIGLIP_LOGIT_SCALE = 100.0f
        private const val SUPERVISED_LOG_PRIOR_WEIGHT = 0.022f
        private const val SUPERVISED_ATTR_PRIOR_WEIGHT = 0.018f

        private val DENIM_COLOR_BUCKETS = setOf(
            ColorBucket.DARK_DENIM,
            ColorBucket.MID_DENIM,
            ColorBucket.LIGHT_DENIM,
        )

        private val RELAXED_SILHOUETTE_SUBCATS = setOf(
            "Baggy Jeans",
            "Baggy Trousers",
            "Oversized/Boxy Tee",
            "Pullover Hoodie",
            "Zip Hoodie",
            "Overshirt/Shacket",
            "Bomber/Puffer",
            "Korean Pleated Pants",
            "Romper",
            "Co-ord Set",
            "Scarf",
            "Tote Bag",
        )

        private val ONE_PIECE_TALL_SUBCATS = setOf(
            "Dress",
            "Jumpsuit",
            "Kurta Set",
        )

        private val ATHLETIC_SILHOUETTE_SUBCATS = setOf(
            "Gym Tee / Tank",
            "Joggers/Track Pants",
            "Running/Sports Shoes",
        )
    }
}
