package com.fitfolio.core.ml.edgeai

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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Capability-checked zero-cost Edge-AI advisor (`ML Kit GenAI / AICore`).
 * Strictly local (zero network calls), never hard-fails when AICore/GenAI is missing or disabled,
 * and falls back cleanly on wildcard context parsing while gating styling tips & low-confidence
 * tag disambiguation (`subcategoryConfidence < 0.08`) behind [EdgeAiCapability.AVAILABLE].
 */
@Singleton
class DefaultEdgeAiAdvisor @Inject constructor(
    private val modelManager: ModelManager,
    private val capabilityProbe: EdgeAiCapabilityProbe,
    private val genAiClient: OnDeviceGenAiClient,
) : EdgeAiAdvisor {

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

        val sanitized = rawLine
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(MAX_TIP_CHARS)
            ?.takeIf { it.isNotBlank() }
            ?: return null

        return StylingTipResult(
            tip = sanitized,
            usedEdgeAi = true,
        )
    }

    override suspend fun suggestLowConfidenceTags(
        request: GarmentTagFallbackRequest,
    ): GarmentTagFallbackSuggestion? {
        if (request.confidence >= LOW_CONFIDENCE_THRESHOLD) {
            return null
        }
        if (checkCapability() != EdgeAiCapability.AVAILABLE) {
            return null
        }
        val prompt = buildTagFallbackPrompt(request)
        val rawJson = try {
            genAiClient.generateStructuredJson(prompt)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return null

        return parseTagSuggestionJson(rawJson)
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

    private fun parseTagSuggestionJson(rawJson: String): GarmentTagFallbackSuggestion? = runCatching {
        val dto = json.decodeFromString(TagFallbackJsonDto.serializer(), extractJsonObject(rawJson))
        val preset = dto.subCategory?.let { CategoryDefaults.findBySubCategory(it) }
        val slot = dto.slot?.let { runCatching { GarmentSlot.valueOf(it.uppercase()) }.getOrNull() }
            ?: preset?.slot
        val fabric = dto.fabric?.let { runCatching { FabricClass.valueOf(it.uppercase()) }.getOrNull() }
            ?: preset?.fabric
        val fit = dto.fit?.let { runCatching { GarmentFit.valueOf(it.uppercase()) }.getOrNull() }
            ?: preset?.fit
        val pattern = dto.pattern?.let { runCatching { GarmentPattern.valueOf(it.uppercase()) }.getOrNull() }
        val warmth = dto.warmth?.let { runCatching { WarmthTier.valueOf(it.uppercase()) }.getOrNull() }
            ?: preset?.warmth
        val formality = dto.formality?.coerceIn(1, 5) ?: preset?.formality
        val occasions = dto.occasions
            ?.mapNotNull { runCatching { OccasionLane.fromWireName(it) }.getOrNull() }
            ?.toSet()
            ?: preset?.occasions
            ?: emptySet()
        val rationale = dto.rationale?.trim()?.take(140).orEmpty()

        if (preset == null && slot == null && fabric == null && fit == null) {
            return@runCatching null
        }

        GarmentTagFallbackSuggestion(
            subCategory = preset?.subCategory ?: dto.subCategory?.trim()?.takeIf { it.isNotBlank() },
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

    private fun buildStylingTipPrompt(outfit: OutfitCandidate, context: ScoringContext): String =
        "Give 1 concise <=15-word styling tip for ${context.lane.displayName} at " +
            "${context.weather.tempC.toInt()}C: ${outfit.top.subCategory} (${outfit.top.primaryColor}), " +
            "${outfit.bottom.subCategory} (${outfit.bottom.primaryColor}), " +
            "${outfit.footwear.subCategory} (${outfit.footwear.primaryColor})" +
            (outfit.layer?.let { ", layer ${it.subCategory}" }.orEmpty())

    private fun buildTagFallbackPrompt(request: GarmentTagFallbackRequest): String =
        "Disambiguate garment tags as JSON (subCategory,slot,fabric,fit,formality,warmth,pattern," +
            "occasions,rationale). Color=${request.primaryColor}, slot=${request.detectedSlot}, " +
            "candidate=${request.candidateSubCategory}, hint=${request.hintText.orEmpty().take(120)}"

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
        private const val MAX_TIP_CHARS = 140
    }
}
