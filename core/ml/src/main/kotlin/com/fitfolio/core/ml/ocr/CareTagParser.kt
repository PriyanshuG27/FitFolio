package com.fitfolio.core.ml.ocr

import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.FabricClass
import java.util.Locale

/**
 * Pure-Kotlin deterministic parser extracting fiber percentages, inferred [FabricClass],
 * rain sensitivity, care warnings, brand line, and retail price/currency from raw OCR care-tag
 * and hang-tag text.
 */
object CareTagParser {

    private val FIBER_PERCENT_FIRST_REGEX = Regex(
        """(\d{1,3})\s*%\s*([A-Za-z][A-Za-z\s-]{1,28}?)(?=\s*(?:/|,|•|\||;|\d+\s*%|\r|\n|$))""",
    )
    private val FIBER_NAME_FIRST_REGEX = Regex(
        """([A-Za-z][A-Za-z\s-]{2,24}?)\s*[:\-]?\s*(\d{1,3})\s*%""",
    )

    private val PRICE_SYMBOL_PREFIX_REGEX = Regex(
        """(?:(US|CA|AU)?\s*([$\u20AC\u00A3\u20B9\u00A5])|(USD|EUR|GBP|INR|CAD|AUD|JPY|Rs\.?))\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )
    private val PRICE_CODE_SUFFIX_REGEX = Regex(
        """([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(USD|EUR|GBP|INR|CAD|AUD|JPY)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val KNOWN_WARNING_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""\bdry\s+clean\s+only\b""", RegexOption.IGNORE_CASE) to "Dry clean only",
        Regex("""\bspecialist\s+leather\s+clean\b""", RegexOption.IGNORE_CASE) to "Specialist leather clean",
        Regex("""\bdo\s+not\s+wash\b""", RegexOption.IGNORE_CASE) to "Do not wash",
        Regex("""\bhand\s+wash(?:\s+cold)?\b""", RegexOption.IGNORE_CASE) to "Hand wash cold",
        Regex("""\bdo\s+not\s+tumble\s+dry\b""", RegexOption.IGNORE_CASE) to "Do not tumble dry",
        Regex("""\bdo\s+not\s+bleach\b""", RegexOption.IGNORE_CASE) to "Do not bleach",
        Regex("""\bline\s+dry\b""", RegexOption.IGNORE_CASE) to "Line dry",
        Regex("""\bspot\s+clean\s+only\b""", RegexOption.IGNORE_CASE) to "Spot clean only",
    )

    private val NON_BRAND_KEYWORDS = setOf(
        "CARE", "FABRIC", "SHELL", "LINING", "TRIM", "MADE", "CHINA", "INDIA", "VIETNAM",
        "BANGLADESH", "PORTUGAL", "ITALY", "TURKEY", "SIZE", "SMALL", "MEDIUM", "LARGE",
        "MACHINE", "WASH", "COLD", "WARM", "DRY", "CLEAN", "ONLY", "BLEACH", "IRON", "TUMBLE",
        "DO", "NOT", "HAND", "WATER", "PROTECT", "STYLE", "SKU", "LOT", "COMPOSITION",
    )

    fun parse(rawText: String): CareTagInfo {
        if (rawText.isBlank()) return CareTagInfo()

        val fibers = extractFibers(rawText)
        val warnings = extractWarnings(rawText)
        val lowerFull = rawText.lowercase(Locale.ROOT)
        val inferredFabric = inferFabric(fibers, lowerFull)
        val inferredRainSensitive = inferRainSensitive(fibers, lowerFull, warnings)
        val (priceAmount, currencyCode) = extractPrice(rawText)
        val brandName = extractBrand(rawText)

        return CareTagInfo(
            rawText = rawText.trim(),
            fibers = fibers,
            inferredFabric = inferredFabric,
            inferredRainSensitive = inferredRainSensitive,
            brandName = brandName,
            retailPriceAmount = priceAmount,
            retailCurrencyCode = currencyCode,
            careWarnings = warnings,
        )
    }

    private fun extractFibers(rawText: String): List<CareTagFiber> {
        val found = ArrayList<CareTagFiber>()
        val seenMaterials = HashSet<String>()

        for (match in FIBER_PERCENT_FIRST_REGEX.findAll(rawText)) {
            val pct = match.groupValues[1].toIntOrNull() ?: continue
            if (pct !in 1..100) continue
            val cleanMat = normalizeMaterialName(match.groupValues[2])
            if (cleanMat.isNotBlank() && seenMaterials.add(cleanMat.lowercase(Locale.ROOT))) {
                found.add(CareTagFiber(material = cleanMat, percentage = pct))
            }
        }
        if (found.isEmpty()) {
            for (match in FIBER_NAME_FIRST_REGEX.findAll(rawText)) {
                val pct = match.groupValues[2].toIntOrNull() ?: continue
                if (pct !in 1..100) continue
                val cleanMat = normalizeMaterialName(match.groupValues[1])
                if (cleanMat.isNotBlank() && seenMaterials.add(cleanMat.lowercase(Locale.ROOT))) {
                    found.add(CareTagFiber(material = cleanMat, percentage = pct))
                }
            }
        }
        return found
    }

    private fun normalizeMaterialName(raw: String): String {
        val cleaned = raw
            .replace(Regex("""\b(?:only|content|shell|lining|body|trim)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isBlank()) return ""
        return cleaned.split(' ').joinToString(" ") { word ->
            word.lowercase(Locale.ROOT).replaceFirstChar { ch -> ch.titlecase(Locale.ROOT) }
        }
    }

    private fun extractWarnings(rawText: String): List<String> {
        val warnings = LinkedHashSet<String>()
        for ((regex, label) in KNOWN_WARNING_RULES) {
            if (regex.containsMatchIn(rawText)) {
                warnings.add(label)
            }
        }
        return warnings.toList()
    }

    private fun inferFabric(fibers: List<CareTagFiber>, lowerFull: String): FabricClass? {
        val sortedFibers = fibers.sortedByDescending { it.percentage }
        for (fiber in sortedFibers) {
            mapMaterialToFabric(fiber.material.lowercase(Locale.ROOT), lowerFull)?.let { return it }
        }
        return mapMaterialToFabric(lowerFull, lowerFull)
    }

    private fun mapMaterialToFabric(materialLower: String, fullLower: String): FabricClass? = when {
        materialLower.contains("suede") || materialLower.contains("nubuck") -> FabricClass.LEATHER_SUEDE
        materialLower.contains("leather") || materialLower.contains("calfskin") ||
            materialLower.contains("lambskin") -> FabricClass.LEATHER_DRESS
        materialLower.contains("wool") || materialLower.contains("cashmere") ||
            materialLower.contains("merino") || materialLower.contains("alpaca") ||
            materialLower.contains("mohair") || materialLower.contains("tweed") -> FabricClass.WOOL
        materialLower.contains("denim") -> FabricClass.DENIM
        materialLower.contains("fleece") || materialLower.contains("sherpa") -> FabricClass.FLEECE
        materialLower.contains("canvas") -> FabricClass.CANVAS
        materialLower.contains("linen") || materialLower.contains("ramie") ||
            materialLower.contains("twill") || materialLower.contains("chino") ||
            materialLower.contains("gabardine") -> FabricClass.CHINO_TWILL
        materialLower.contains("silk") || materialLower.contains("satin") ||
            materialLower.contains("poplin") || materialLower.contains("oxford") ||
            materialLower.contains("tencel") || materialLower.contains("lyocell") ||
            materialLower.contains("cupro") -> FabricClass.OXFORD_POPLIN
        materialLower.contains("polyester") || materialLower.contains("nylon") ||
            materialLower.contains("spandex") || materialLower.contains("elastane") ||
            materialLower.contains("polyamide") || materialLower.contains("acrylic") ||
            materialLower.contains("lycra") -> FabricClass.POLY_ATHLETIC
        materialLower.contains("cotton") || materialLower.contains("viscose") ||
            materialLower.contains("rayon") || materialLower.contains("modal") ||
            materialLower.contains("jersey") ->
            if (fullLower.contains("denim")) FabricClass.DENIM else FabricClass.COTTON_KNIT
        else -> null
    }

    private fun inferRainSensitive(
        fibers: List<CareTagFiber>,
        lowerFull: String,
        warnings: List<String>,
    ): Boolean? {
        val rainSensitiveKeywords = listOf(
            "suede", "nubuck", "silk", "cashmere", "leather", "velvet", "shearling",
        )
        val hasSensitiveMaterial = rainSensitiveKeywords.any { kw ->
            lowerFull.contains(kw) || fibers.any { it.material.lowercase(Locale.ROOT).contains(kw) }
        }
        val hasDryCleanOnly = warnings.any {
            it.equals("Dry clean only", ignoreCase = true) ||
                it.equals("Specialist leather clean", ignoreCase = true) ||
                it.equals("Do not wash", ignoreCase = true)
        } || Regex("""\bdry\s+clean\s+only\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerFull)

        if (hasSensitiveMaterial || hasDryCleanOnly) return true
        if (fibers.isNotEmpty() || lowerFull.contains("machine wash")) return false
        return null
    }

    private fun extractPrice(rawText: String): Pair<Double?, String?> {
        val prefixMatch = PRICE_SYMBOL_PREFIX_REGEX.find(rawText)
        if (prefixMatch != null) {
            val regionPrefix = prefixMatch.groupValues[1].uppercase(Locale.ROOT)
            val symbol = prefixMatch.groupValues[2]
            val code = prefixMatch.groupValues[3].uppercase(Locale.ROOT)
            val amountStr = prefixMatch.groupValues[4].replace(",", "")
            val amount = amountStr.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            val resolvedCode = when {
                code.startsWith("RS") -> "INR"
                code.isNotBlank() -> code
                symbol == "$" -> when (regionPrefix) {
                    "CA" -> "CAD"
                    "AU" -> "AUD"
                    else -> "USD"
                }
                symbol == "\u20AC" -> "EUR"
                symbol == "\u00A3" -> "GBP"
                symbol == "\u20B9" -> "INR"
                symbol == "\u00A5" -> "JPY"
                else -> null
            }
            if (amount != null) return amount to resolvedCode
        }

        val suffixMatch = PRICE_CODE_SUFFIX_REGEX.find(rawText)
        if (suffixMatch != null) {
            val amount = suffixMatch.groupValues[1].replace(",", "")
                .toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0.0 }
            val code = suffixMatch.groupValues[2].uppercase(Locale.ROOT)
            if (amount != null) return amount to code
        }

        return null to null
    }

    private fun extractBrand(rawText: String): String? {
        val explicitBrand = Regex("""(?:^|\n)\s*BRAND\s*[:\-]\s*([^\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(rawText)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
        if (!explicitBrand.isNullOrBlank()) return explicitBrand

        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        for (line in lines) {
            if (line.contains('%')) continue
            if (line.contains('$') || line.contains('\u20AC') || line.contains('\u00A3') || line.contains('\u20B9')) {
                val strippedPrice = line.replace(PRICE_SYMBOL_PREFIX_REGEX, "").replace(PRICE_CODE_SUFFIX_REGEX, "").trim()
                if (strippedPrice.length in 2..24 && isLikelyBrandToken(strippedPrice)) {
                    return strippedPrice
                }
                continue
            }
            if (Regex("""\bRN\s*\d+\b|\bCA\s*\d+\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)) continue
            if (line.length in 2..28 && isLikelyBrandToken(line)) {
                return line
            }
        }
        return null
    }

    private fun isLikelyBrandToken(candidate: String): Boolean {
        val words = candidate.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 3) return false
        if (!words.any { word -> word.any { it.isLetter() } }) return false
        val upperWords = words.map { it.uppercase(Locale.ROOT).trimEnd(':', '.', ',') }
        if (upperWords.all { it in NON_BRAND_KEYWORDS } || upperWords.any { it in NON_BRAND_KEYWORDS }) {
            return false
        }
        if (words.any { it.any(Char::isDigit) }) return false
        return candidate == candidate.uppercase(Locale.ROOT) ||
            words.all { it.firstOrNull()?.isUpperCase() == true }
    }
}
