package com.fitfolio.core.ml.edgeai

import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import java.util.Locale
import kotlin.math.max

/**
 * Zero-network deterministic parser converting natural-language occasion/trip prompts
 * into structured [WildcardContextResult] parameters. Used as a reliable fallback when
 * AICore/GenAI is unavailable and as the baseline validator for Edge-LLM JSON outputs.
 */
internal object LocalWildcardContextParser {

    private val DAYS_REGEX = Regex("""(\d{1,2})\s*-?\s*(?:day|days|night|nights)\b""")
    private val TEMP_C_REGEX = Regex("""(-?\d{1,2})\s*°?\s*c\b""")

    fun parse(request: WildcardContextRequest): WildcardContextResult {
        val text = request.prompt.trim().lowercase(Locale.ROOT)
        if (text.isBlank()) {
            return WildcardContextResult(
                lane = request.fallbackLane,
                targetTempC = request.defaultTempC,
                precipProb = request.defaultPrecipProb,
                requestedDays = request.defaultDays,
                laneCounts = mapOf(request.fallbackLane to max(1, request.defaultDays)),
                summary = request.fallbackLane.displayName,
                usedEdgeAi = false,
            )
        }

        val days = extractDays(text) ?: request.defaultDays
        val detectedLanes = extractLanes(text)
        val primaryLane = detectedLanes.firstOrNull() ?: request.fallbackLane

        val tempC = extractTemperatureC(text) ?: request.defaultTempC
        val precipProb = if (hasAny(text, "rain", "rainy", "monsoon", "storm", "drizzle", "wet", "shower", "umbrella")) {
            75.0
        } else {
            request.defaultPrecipProb
        }

        val (formalityMin, formalityMax) = when {
            hasAny(text, "interview", "formal", "wedding", "gala", "presentation") -> 3 to 5
            hasAny(text, "date", "dinner", "anniversary", "cocktail") -> 3 to 5
            hasAny(text, "gym", "workout", "run", "running", "trek", "hike", "sport") -> 1 to 2
            hasAny(text, "beach", "casual", "lounge", "errand") -> 1 to 3
            else -> null to null
        }

        val maxWarmth = when {
            tempC >= 27.0 || hasAny(text, "beach", "tropical", "summer", "hot", "humid") -> WarmthTier.LIGHT
            tempC >= 20.0 -> WarmthTier.MID
            else -> null
        }

        val fabrics = linkedSetOf<FabricClass>()
        if (hasAny(text, "cotton", "breathable", "summer", "beach", "humid")) {
            fabrics.add(FabricClass.COTTON_KNIT)
            fabrics.add(FabricClass.OXFORD_POPLIN)
        }
        if (hasAny(text, "denim", "jeans")) fabrics.add(FabricClass.DENIM)
        if (hasAny(text, "wool", "winter", "cold", "tailored")) fabrics.add(FabricClass.WOOL)
        if (hasAny(text, "gym", "athletic", "run", "workout")) fabrics.add(FabricClass.POLY_ATHLETIC)

        val laneCounts = allocateLaneCounts(days, detectedLanes.ifEmpty { listOf(primaryLane) })
        val summary = buildSummary(primaryLane, days, tempC, precipProb)

        return WildcardContextResult(
            lane = primaryLane,
            targetTempC = tempC,
            precipProb = precipProb,
            formalityMin = formalityMin,
            formalityMax = formalityMax,
            maxWarmth = maxWarmth,
            preferredFabrics = fabrics,
            requestedDays = days,
            laneCounts = laneCounts,
            summary = summary,
            usedEdgeAi = false,
        )
    }

    private fun extractDays(text: String): Int? {
        DAYS_REGEX.find(text)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()
            if (n != null && n in 1..30) return n
        }
        return when {
            hasAny(text, "weekend") -> 3
            hasAny(text, "week-long", "one week", "a week") -> 7
            else -> null
        }
    }

    private fun extractTemperatureC(text: String): Double? {
        TEMP_C_REGEX.find(text)?.let { match ->
            val temp = match.groupValues[1].toDoubleOrNull()
            if (temp != null && temp in -20.0..50.0) return temp
        }
        return when {
            hasAny(text, "freezing", "snow", "subzero", "blizzard") -> 2.0
            hasAny(text, "cold", "winter", "chilly", "frost") -> 9.0
            hasAny(text, "cool", "autumn", "fall", "breezy") -> 16.0
            hasAny(text, "mild", "spring", "pleasant") -> 21.0
            hasAny(text, "warm", "sunny") -> 26.0
            hasAny(text, "hot", "humid", "beach", "tropical", "summer", "heat") -> 32.0
            else -> null
        }
    }

    private fun extractLanes(text: String): List<OccasionLane> {
        val found = LinkedHashSet<OccasionLane>()
        if (hasAny(text, "date", "dinner", "romantic", "anniversary")) found.add(OccasionLane.DATE)
        if (hasAny(text, "outing", "party", "brunch", "concert", "friends", "hangout", "trip", "vacation", "weekend")) {
            found.add(OccasionLane.OUTING)
        }
        if (hasAny(text, "college", "campus", "class", "lecture", "university", "presentation", "interview", "office")) {
            found.add(OccasionLane.COLLEGE)
        }
        if (hasAny(text, "gym", "workout", "run", "running", "fitness", "training")) {
            found.add(OccasionLane.GYM)
        }
        if (hasAny(text, "regular", "casual", "everyday", "daily", "errand")) {
            found.add(OccasionLane.REGULAR)
        }
        return found.toList()
    }

    private fun allocateLaneCounts(days: Int, lanes: List<OccasionLane>): Map<OccasionLane, Int> {
        val total = max(1, days)
        if (lanes.size == 1) return mapOf(lanes.first() to total)
        val counts = LinkedHashMap<OccasionLane, Int>(lanes.size)
        val base = total / lanes.size
        var rem = total % lanes.size
        for (lane in lanes) {
            val extra = if (rem > 0) {
                rem--
                1
            } else {
                0
            }
            val n = base + extra
            if (n > 0) counts[lane] = n
        }
        return counts
    }

    private fun hasAny(text: String, vararg keywords: String): Boolean =
        keywords.any { kw -> text.contains(kw) }

    private fun buildSummary(
        lane: OccasionLane,
        days: Int,
        tempC: Double,
        precipProb: Double,
    ): String {
        val weatherTag = buildString {
            append("${tempC.toInt()}°C")
            if (precipProb >= 50.0) append(", rain-ready")
        }
        return if (days > 1) {
            "$days-day ${lane.displayName} ($weatherTag)"
        } else {
            "${lane.displayName} ($weatherTag)"
        }
    }
}
