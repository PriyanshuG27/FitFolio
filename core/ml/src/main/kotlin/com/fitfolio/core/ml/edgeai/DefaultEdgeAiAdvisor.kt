package com.fitfolio.core.ml.edgeai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.classifier.GarmentTagConstraints
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GarmentTagFallbackRequest
import com.fitfolio.core.model.GarmentTagFallbackSuggestion
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Capability-checked zero-cost Edge-AI advisor (`ML Kit GenAI / AICore`).
 * Strictly local (zero network calls), never hard-fails when AICore/GenAI is missing or disabled,
 * and falls back cleanly on wildcard context parsing while gating styling tips & low-confidence
 * tag disambiguation (`subcategoryConfidence < 0.65` calibrated or margin `< 0.18`) behind [EdgeAiCapability.AVAILABLE].
 */
@Singleton
class DefaultEdgeAiAdvisor private constructor(
    private val modelManager: ModelManager,
    private val capabilityProbe: EdgeAiCapabilityProbe,
    private val genAiClient: OnDeviceGenAiClient,
    private val storagePaths: StoragePaths?,
    @Suppress("UNUSED_PARAMETER") internalMarker: Boolean,
) : EdgeAiAdvisor {

    @Inject
    constructor(
        modelManager: ModelManager,
        capabilityProbe: EdgeAiCapabilityProbe,
        genAiClient: OnDeviceGenAiClient,
        storagePaths: StoragePaths,
    ) : this(
        modelManager = modelManager,
        capabilityProbe = capabilityProbe,
        genAiClient = genAiClient,
        storagePaths = storagePaths,
        internalMarker = true,
    )

    constructor(
        modelManager: ModelManager,
        capabilityProbe: EdgeAiCapabilityProbe,
        genAiClient: OnDeviceGenAiClient,
    ) : this(
        modelManager = modelManager,
        capabilityProbe = capabilityProbe,
        genAiClient = genAiClient,
        storagePaths = null,
        internalMarker = true,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun checkCapability(): EdgeAiCapability {
        if (!modelManager.isEdgeAiEnabled()) {
            return EdgeAiCapability.DISABLED_BY_USER
        }
        return try {
            capabilityProbe.probeCapability()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            EdgeAiCapability.UNAVAILABLE
        }
    }

    override suspend fun prepareModel(): EdgeAiCapability {
        if (!modelManager.isEdgeAiEnabled()) {
            return EdgeAiCapability.DISABLED_BY_USER
        }
        val current = checkCapability()
        if (current == EdgeAiCapability.AVAILABLE || current == EdgeAiCapability.UNAVAILABLE) {
            return current
        }
        try {
            genAiClient.prepareModel()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Fall through to re-probe
        }
        return checkCapability()
    }

    override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult {
        val deterministicFallback = LocalWildcardContextParser.parse(request)
        if (checkCapability() != EdgeAiCapability.AVAILABLE) {
            return deterministicFallback
        }
        val prompt = buildWildcardPrompt(request)
        val rawJson = try {
            genAiClient.generateStructuredJson(prompt)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return deterministicFallback

        return parseWildcardJson(rawJson, deterministicFallback) ?: deterministicFallback
    }

    override suspend fun generateStylingTip(
        outfit: OutfitCandidate,
        context: ScoringContext,
    ): StylingTipResult? {
        if (checkCapability() != EdgeAiCapability.AVAILABLE) {
            return null
        }
        val prompt = buildStylingTipPrompt(outfit, context)
        val rawLine = try {
            genAiClient.generateOneLineTip(prompt)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return null

        val trimmed = rawLine
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.trim('"', '\'', '“', '”')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val bounded = if (trimmed.length <= MAX_TIP_CHARS) {
            trimmed
        } else {
            val window = trimmed.take(MAX_TIP_CHARS)
            val sentenceEnd = maxOf(
                window.lastIndexOf('.'),
                window.lastIndexOf('!'),
                window.lastIndexOf('?'),
            )
            if (sentenceEnd >= MAX_TIP_CHARS / 2) {
                window.substring(0, sentenceEnd + 1)
            } else {
                val wordEnd = window.lastIndexOf(' ')
                if (wordEnd > 0) window.substring(0, wordEnd).trimEnd(',', ';', ':', '-') else window
            }
        }
        val sanitized = bounded
            .takeIf { it.isNotBlank() }
            ?: return null

        return StylingTipResult(
            tip = sanitized,
            usedEdgeAi = true,
        )
    }

    override suspend fun suggestLowConfidenceTags(
        request: GarmentTagFallbackRequest,
    ): GarmentTagFallbackSuggestion? {
        if (!isLowConfidence(request.confidence, request.confidenceMargin, request.isCalibratedConfidence)) {
            return null
        }
        if (checkCapability() != EdgeAiCapability.AVAILABLE) {
            return null
        }
        val prompt = buildTagFallbackPrompt(request)
        val cutoutBitmap = loadBoundedCutoutBitmap(request.imageCutoutPath)
        val rawJson = try {
            if (cutoutBitmap != null) {
                genAiClient.generateStructuredJsonWithImage(prompt, cutoutBitmap)
            } else {
                genAiClient.generateStructuredJson(prompt)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            if (cutoutBitmap != null && !cutoutBitmap.isRecycled) {
                cutoutBitmap.recycle()
            }
        } ?: return null

        return parseTagSuggestionJson(rawJson, fallbackSlot = request.detectedSlot)
    }

    private fun parseWildcardJson(
        rawJson: String,
        fallback: WildcardContextResult,
    ): WildcardContextResult? = runCatching {
        val dto = json.decodeFromString(WildcardJsonDto.serializer(), extractJsonObject(rawJson))
        val lane = dto.lane?.let { runCatching { OccasionLane.fromWireName(it) }.getOrNull() }
            ?: fallback.lane
        val tempC = dto.targetTempC?.takeIf { it.isFinite() && it in -30.0..55.0 }
            ?: fallback.targetTempC
        val precipProb = dto.precipProb?.takeIf { it.isFinite() && it in 0.0..100.0 }
            ?: fallback.precipProb
        val formalityMin = dto.formalityMin?.coerceIn(1, 5) ?: fallback.formalityMin
        val formalityMax = dto.formalityMax?.coerceIn(formalityMin ?: 1, 5) ?: fallback.formalityMax
        val maxWarmth = dto.maxWarmth?.let { runCatching { WarmthTier.valueOf(it.uppercase()) }.getOrNull() }
            ?: fallback.maxWarmth
        val fabrics = dto.preferredFabrics
            ?.mapNotNull { runCatching { FabricClass.valueOf(it.uppercase()) }.getOrNull() }
            ?.toSet()
            ?.ifEmpty { fallback.preferredFabrics }
            ?: fallback.preferredFabrics
        val days = dto.requestedDays?.coerceIn(1, 30) ?: fallback.requestedDays
        val laneCounts = dto.laneCounts
            ?.mapNotNull { (k, v) ->
                val l = runCatching { OccasionLane.fromWireName(k) }.getOrNull()
                if (l != null && v > 0) l to v.coerceAtMost(30) else null
            }
            ?.toMap()
            ?.ifEmpty { fallback.laneCounts }
            ?: fallback.laneCounts
        val summary = dto.summary?.trim()?.take(120)?.takeIf { it.isNotBlank() } ?: fallback.summary

        WildcardContextResult(
            lane = lane,
            targetTempC = tempC,
            precipProb = precipProb,
            formalityMin = formalityMin,
            formalityMax = formalityMax,
            maxWarmth = maxWarmth,
            preferredFabrics = fabrics,
            requestedDays = days,
            laneCounts = laneCounts,
            summary = summary,
            usedEdgeAi = true,
        )
    }.getOrNull()

    private suspend fun loadBoundedCutoutBitmap(imageCutoutPath: String?): Bitmap? {
        val paths = storagePaths ?: return null
        val rawPath = imageCutoutPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return withContext(Dispatchers.IO) {
            val cutoutFile = runCatching {
                CutoutPathValidator.resolveCutoutFile(paths.cutoutsDir, rawPath)
            }.getOrNull() ?: return@withContext null
            if (!cutoutFile.isFile || cutoutFile.length() <= 0L) return@withContext null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(cutoutFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sampleSize = 1
            while (
                (bounds.outWidth / sampleSize) > MAX_TAG_IMAGE_EDGE * 2 ||
                (bounds.outHeight / sampleSize) > MAX_TAG_IMAGE_EDGE * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }
            val decoded = BitmapFactory.decodeFile(cutoutFile.absolutePath, decodeOpts)
                ?: return@withContext null
            try {
                if (decoded.width <= 0 || decoded.height <= 0) return@withContext null
                val maxSide = max(decoded.width, decoded.height)
                val scale = if (maxSide > MAX_TAG_IMAGE_EDGE) {
                    MAX_TAG_IMAGE_EDGE.toFloat() / maxSide.toFloat()
                } else {
                    1f
                }
                val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                val composite = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(composite)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(decoded, null, Rect(0, 0, targetW, targetH), null)
                composite
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } finally {
                if (!decoded.isRecycled) {
                    decoded.recycle()
                }
            }
        }
    }

    private fun parseTagSuggestionJson(
        rawJson: String,
        fallbackSlot: GarmentSlot? = null,
    ): GarmentTagFallbackSuggestion? = runCatching {
        val dto = json.decodeFromString(TagFallbackJsonDto.serializer(), extractJsonObject(rawJson))
        val preset = dto.subCategory?.trim()?.let { CategoryDefaults.findBySubCategory(it) }
        val parsedSlot = dto.slot?.trim()?.let {
            runCatching { GarmentSlot.valueOf(it.uppercase()) }.getOrNull()
        }
        val meaningfulSlot = preset?.slot ?: parsedSlot
        val slot = meaningfulSlot ?: fallbackSlot
        val resolvedSubCategory = preset?.subCategory ?: dto.subCategory?.trim()?.takeIf { it.isNotBlank() }

        val legalFabrics = GarmentTagConstraints.legalFabricsFor(slot)
        val parsedFabric = dto.fabric?.trim()?.let {
            runCatching { FabricClass.valueOf(it.uppercase()) }.getOrNull()
        }
        val fabric = parsedFabric?.takeIf { it in legalFabrics }
            ?: preset?.fabric?.takeIf { it in legalFabrics }

        val legalFits = GarmentTagConstraints.legalFitsFor(slot, resolvedSubCategory)
        val parsedFit = dto.fit?.trim()?.let {
            runCatching { GarmentFit.valueOf(it.uppercase()) }.getOrNull()
        }
        val fit = parsedFit?.takeIf { it in legalFits }
            ?: preset?.fit?.takeIf { it in legalFits }

        val pattern = dto.pattern?.trim()?.let {
            runCatching { GarmentPattern.valueOf(it.uppercase()) }.getOrNull()
        }
        val warmth = dto.warmth?.trim()?.let {
            runCatching { WarmthTier.valueOf(it.uppercase()) }.getOrNull()
        } ?: preset?.warmth
        val formality = dto.formality?.coerceIn(1, 5) ?: preset?.formality
        val occasions = dto.occasions
            ?.mapNotNull { runCatching { OccasionLane.fromWireName(it) }.getOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: preset?.occasions
            ?: emptySet()
        val rationale = dto.rationale?.trim()?.take(140).orEmpty()

        if (preset == null && meaningfulSlot == null && fabric == null && fit == null) {
            return@runCatching null
        }

        GarmentTagFallbackSuggestion(
            subCategory = resolvedSubCategory,
            slot = slot,
            fabric = fabric,
            fit = fit,
            formality = formality,
            warmth = warmth,
            pattern = pattern,
            occasions = occasions,
            rationale = rationale,
            usedEdgeAi = true,
        )
    }.getOrNull()

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    private fun buildWildcardPrompt(request: WildcardContextRequest): String =
        "Convert outfit/trip query into JSON keys (lane,targetTempC,precipProb,formalityMin," +
            "formalityMax,maxWarmth,preferredFabrics,requestedDays,laneCounts,summary): " +
            request.prompt.take(300)

    internal fun buildStylingTipPrompt(outfit: OutfitCandidate, context: ScoringContext): String {
        val corePieces = if (outfit.onePiece != null) {
            listOfNotNull(outfit.onePiece, outfit.footwear)
        } else {
            listOfNotNull(outfit.top, outfit.bottom, outfit.footwear)
        }
        val piecesDescription = buildString {
            append(corePieces.joinToString(", ") { "${it.subCategory} (${it.primaryColor})" })
            outfit.layer?.let { append(", layer ${it.subCategory} (${it.primaryColor})") }
            outfit.accessory?.let { append(", accessory ${it.subCategory} (${it.primaryColor})") }
        }
        return "Give 1 concise <=15-word styling tip for ${context.lane.displayName} at " +
            "${context.weather.tempC.toInt()}C: $piecesDescription"
    }

    private fun buildTagFallbackPrompt(request: GarmentTagFallbackRequest): String {
        val candidateSubCats = CategoryDefaults.all
            .let { all ->
                request.detectedSlot?.let { slot -> all.filter { it.slot == slot } }.orEmpty().ifEmpty { all }
            }
            .joinToString(", ") { it.subCategory }
        val legalFabrics = GarmentTagConstraints.legalFabricsFor(request.detectedSlot)
            .joinToString(",") { it.name }
        val legalFits = GarmentTagConstraints.legalFitsFor(request.detectedSlot, request.candidateSubCategory)
            .joinToString(",") { it.name }
        val slots = GarmentSlot.entries.joinToString(",") { it.name }
        val patterns = GarmentPattern.entries.joinToString(",") { it.name }
        val warmths = WarmthTier.entries.joinToString(",") { it.name }
        val occasions = OccasionLane.entries.joinToString(",") { it.name }

        return "Classify this garment and return single-line JSON only with keys " +
            "(subCategory,slot,fabric,fit,formality,warmth,pattern,occasions,rationale). " +
            "Observed color=${request.primaryColor}, slot=${request.detectedSlot}, " +
            "candidate=${request.candidateSubCategory}, hint=${request.hintText.orEmpty().take(120)}. " +
            "Allowed subCategory=[$candidateSubCats]; slot=[$slots]; fabric=[$legalFabrics]; " +
            "fit=[$legalFits]; pattern=[$patterns]; warmth=[$warmths]; formality=1..5; occasions=[$occasions]."
    }

    @Serializable
    private data class WildcardJsonDto(
        val lane: String? = null,
        val targetTempC: Double? = null,
        val precipProb: Double? = null,
        val formalityMin: Int? = null,
        val formalityMax: Int? = null,
        val maxWarmth: String? = null,
        val preferredFabrics: List<String>? = null,
        val requestedDays: Int? = null,
        val laneCounts: Map<String, Int>? = null,
        val summary: String? = null,
    )

    @Serializable
    private data class TagFallbackJsonDto(
        val subCategory: String? = null,
        val slot: String? = null,
        val fabric: String? = null,
        val fit: String? = null,
        val formality: Int? = null,
        val warmth: String? = null,
        val pattern: String? = null,
        val occasions: List<String>? = null,
        val rationale: String? = null,
    )

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.08f
        const val CALIBRATED_LOW_CONFIDENCE_THRESHOLD = 0.65f
        const val LOW_MARGIN_THRESHOLD = 0.18f
        private const val MAX_TIP_CHARS = 210
        private const val MAX_TAG_IMAGE_EDGE = 512

        fun isLowConfidence(
            confidence: Float,
            margin: Float? = null,
            calibrated: Boolean = true,
        ): Boolean {
            val confThreshold = if (calibrated) CALIBRATED_LOW_CONFIDENCE_THRESHOLD else LOW_CONFIDENCE_THRESHOLD
            return confidence < confThreshold || (margin != null && margin < LOW_MARGIN_THRESHOLD)
        }
    }
}
