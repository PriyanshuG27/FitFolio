package com.fitfolio.feature.morningfeed.agent

import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ClosetToolProposal
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import kotlinx.coroutines.CancellationException
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.round

/**
 * Request dispatched to [MorningFeedConstraintRepairProvider] implementations for
 * one-shot compound constraint outfit repair without silent database writes.
 */
data class ConstraintRepairRequest(
    val prompt: String,
    val baseOutfit: OutfitCandidate?,
    val closet: List<Garment>,
    val context: ScoringContext,
    val activeTasteRules: List<TasteRule> = emptyList(),
)

/**
 * Verified outfit repair proposal plus optional user-confirmable [TasteRule] suggestion.
 */
data class ConstraintRepairPlan(
    val proposal: ClosetToolProposal,
    val suggestedRule: TasteRule? = null,
    val parsedLane: OccasionLane = OccasionLane.REGULAR,
    val summary: String = proposal.summary,
    val usedExternalAgent: Boolean = false,
)

/**
 * Extensible repair bridge plugged via `@IntoSet` from `:app` (e.g., Wave 3 `AtelierAgent`),
 * while `:feature:morningfeed` falls back cleanly to deterministic offline solving when empty.
 */
interface MorningFeedConstraintRepairProvider {
    val priority: Int
        get() = 100

    suspend fun isAvailable(): Boolean = true

    suspend fun repairOutfit(request: ConstraintRepairRequest): ConstraintRepairPlan?
}

@Module
@InstallIn(SingletonComponent::class)
abstract class MorningFeedRepairModule {
    @Multibinds
    abstract fun bindConstraintRepairProviders(): Set<MorningFeedConstraintRepairProvider>
}

internal data class ParsedCompoundConstraints(
    val lane: OccasionLane,
    val effectiveWeather: WeatherContext,
    val formalityMin: Int?,
    val formalityMax: Int?,
    val preferLayer: Boolean,
    val requireNoLayer: Boolean,
    val maxLayerWarmth: WarmthTier?,
    val preferredFabrics: Set<FabricClass>,
    val exclusionPhrases: List<String>,
    val keepPhrases: List<String>,
)

/**
 * Deterministic token & rule matcher shared by constraint repair and feed/studio [TasteRule] filtering.
 */
internal object TasteRuleMatcher {

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val STOP_WORDS = setOf(
        "a", "an", "the", "my", "this", "that", "for", "on", "in", "at", "to", "of",
        "and", "or", "all", "any", "avoid", "exclude", "prefer", "keep", "no", "not",
        "without", "never", "wear", "with", "during", "only", "items", "item", "pieces",
    )
    private val LANE_WORDS = setOf("gym", "regular", "college", "outing", "outings", "friends", "date", "dates")

    fun filterExcludedGarments(
        garments: List<Garment>,
        rules: List<TasteRule>,
        lane: OccasionLane,
    ): List<Garment> {
        val exclusions = rules.filter {
            it.isActive && it.isExclusion && (it.scopeLane == null || it.scopeLane == lane)
        }
        if (exclusions.isEmpty()) return garments
        return garments.filterNot { garment ->
            exclusions.any { rule -> matchesRule(garment, rule) }
        }
    }

    fun matchesRule(garment: Garment, rule: TasteRule): Boolean {
        if (rule.targetGarmentId != null) {
            return garment.id == rule.targetGarmentId
        }
        if (rule.targetSlot != null && garment.slot != rule.targetSlot) {
            return false
        }
        val terms = extractRuleTerms(rule)
        if (terms.isEmpty()) return false
        return matchesNormalizedTokens(garment, terms)
    }

    fun matchesExclusionPhrase(garment: Garment, phrase: String): Boolean {
        val tokens = tokenizePhrase(phrase)
        if (tokens.isEmpty()) return false
        return matchesNormalizedTokens(garment, tokens)
    }

    fun resolveBestKeepMatch(
        closet: List<Garment>,
        phrase: String,
        excludedIds: Set<String>,
        nowEpochMs: Long,
    ): Garment? {
        val queryTokens = tokenizePhrase(phrase)
        if (queryTokens.isEmpty()) return null

        val scored = closet
            .asSequence()
            .filter { !it.isDraft && it.id !in excludedIds }
            .mapNotNull { garment ->
                val garmentTokens = searchableTokens(garment)
                val matchedCount = queryTokens.count { it in garmentTokens }
                val minRequired = if (queryTokens.size >= 2) {
                    ceil(queryTokens.size / 2.0).toInt()
                } else {
                    1
                }
                if (matchedCount < minRequired) return@mapNotNull null
                val exactSubstring = garment.name.lowercase(Locale.ROOT).contains(phrase.trim().lowercase(Locale.ROOT))
                val allMatch = matchedCount == queryTokens.size
                val cleanBonus = if (!garment.isOnCooldown(nowEpochMs)) 10 else 0
                val rank = (if (allMatch) 100 else 0) +
                    (if (exactSubstring) 50 else 0) +
                    (matchedCount * 20) +
                    cleanBonus
                garment to rank
            }
            .sortedWith(
                compareByDescending<Pair<Garment, Int>> { it.second }
                    .thenBy { it.first.name.lowercase(Locale.ROOT) }
                    .thenBy { it.first.id },
            )
            .toList()

        return scored.firstOrNull()?.first
    }

    fun inferSlotForPhrase(phrase: String): GarmentSlot? {
        val tokens = tokenizePhrase(phrase).toSet()
        return when {
            tokens.any { it in FOOTWEAR_KEYWORDS } -> GarmentSlot.FOOTWEAR
            tokens.any { it in LAYER_KEYWORDS } -> GarmentSlot.LAYER
            tokens.any { it in BOTTOM_KEYWORDS } -> GarmentSlot.BOTTOM
            tokens.any { it in TOP_KEYWORDS } -> GarmentSlot.TOP
            tokens.any { it in ONE_PIECE_KEYWORDS } -> GarmentSlot.ONE_PIECE
            tokens.any { it in ACCESSORY_KEYWORDS } -> GarmentSlot.ACCESSORY
            else -> null
        }
    }

    fun tokenizePhrase(raw: String): List<String> = raw
        .lowercase(Locale.ROOT)
        .replace(NON_ALNUM_REGEX, " ")
        .trim()
        .split(WHITESPACE_REGEX)
        .asSequence()
        .map { normalizeFashionToken(it) }
        .filter { it.length >= 2 && it !in STOP_WORDS }
        .distinct()
        .toList()

    private fun extractRuleTerms(rule: TasteRule): List<String> {
        val fromKey = rule.ruleKey
            .replace("exclude_", "")
            .replace("prefer_", "")
            .replace('_', ' ')
            .let(::tokenizePhrase)
            .filterNot { it in LANE_WORDS }
        if (fromKey.isNotEmpty()) return fromKey
        return tokenizePhrase(rule.description).filterNot { it in LANE_WORDS }
    }

    private fun matchesNormalizedTokens(garment: Garment, queryTokens: List<String>): Boolean {
        val garmentTokens = searchableTokens(garment)
        return queryTokens.all { it in garmentTokens }
    }

    private fun searchableTokens(garment: Garment): Set<String> {
        val out = LinkedHashSet<String>()
        fun addText(raw: String) {
            raw.lowercase(Locale.ROOT)
                .replace(NON_ALNUM_REGEX, " ")
                .trim()
                .split(WHITESPACE_REGEX)
                .filter { it.isNotBlank() }
                .forEach { out.add(normalizeFashionToken(it)) }
        }
        addText(garment.name)
        addText(garment.subCategory)
        out.addAll(slotAliases(garment.slot))
        out.addAll(colorAliases(garment.primaryColor))
        garment.secondaryColor?.let { out.addAll(colorAliases(it)) }
        out.addAll(fabricAliases(garment.fabric))
        if (garment.rainSensitive) {
            out.add("suede")
        }
        return out
    }

    internal fun normalizeFashionToken(token: String): String {
        val t = token.trim().lowercase(Locale.ROOT)
        if (t.length <= 3) return t
        return when {
            t == "shorts" || t == "pants" || t == "jeans" || t == "trousers" || t == "chinos" -> t.dropLast(1)
            t.endsWith("ies") && t.length > 4 -> t.dropLast(3) + "y"
            t.endsWith("ches") || t.endsWith("shes") || t.endsWith("sses") || t.endsWith("xes") -> t.dropLast(2)
            t.endsWith("s") && !t.endsWith("ss") -> t.dropLast(1)
            else -> t
        }
    }

    private fun slotAliases(slot: GarmentSlot): List<String> = when (slot) {
        GarmentSlot.TOP -> listOf("top", "shirt", "tee")
        GarmentSlot.BOTTOM -> listOf("bottom", "pant", "trouser")
        GarmentSlot.LAYER -> listOf("layer", "outerwear", "overshirt", "jacket")
        GarmentSlot.FOOTWEAR -> listOf("footwear", "shoe")
        GarmentSlot.ONE_PIECE -> listOf("onepiece", "dress", "jumpsuit")
        GarmentSlot.ACCESSORY -> listOf("accessory")
    }

    private fun colorAliases(color: ColorBucket): List<String> = when (color) {
        ColorBucket.WHITE -> listOf("white")
        ColorBucket.OFF_WHITE_CREAM -> listOf("cream", "offwhite", "off", "white", "ivory", "ecru")
        ColorBucket.LIGHT_GRAY -> listOf("gray", "grey", "light", "silver")
        ColorBucket.CHARCOAL -> listOf("charcoal", "gray", "grey", "dark")
        ColorBucket.BLACK -> listOf("black")
        ColorBucket.BEIGE_KHAKI -> listOf("beige", "khaki", "sand", "oat", "camel")
        ColorBucket.BROWN_TAN -> listOf("brown", "tan", "camel", "cognac")
        ColorBucket.NAVY -> listOf("navy", "blue", "indigo")
        ColorBucket.LIGHT_DENIM -> listOf("denim", "jean", "light", "blue")
        ColorBucket.MID_DENIM -> listOf("denim", "jean", "blue")
        ColorBucket.DARK_DENIM -> listOf("denim", "jean", "dark", "indigo")
        ColorBucket.OLIVE -> listOf("olive", "green", "sage")
        ColorBucket.FOREST_GREEN -> listOf("forest", "green", "emerald")
        ColorBucket.MAROON_BURGUNDY -> listOf("maroon", "burgundy", "wine")
        ColorBucket.RUST_TERRACOTTA -> listOf("rust", "terracotta", "orange")
        ColorBucket.PASTEL_BLUE -> listOf("pastel", "blue", "sky")
        ColorBucket.DUSTY_PINK_LAVENDER -> listOf("pink", "lavender", "mauve")
        ColorBucket.BRIGHT_RED_ORANGE -> listOf("red", "orange")
        ColorBucket.BRIGHT_YELLOW_MUSTARD -> listOf("yellow", "mustard", "gold")
        ColorBucket.BRIGHT_BLUE_GREEN -> listOf("teal", "turquoise", "cyan")
    }

    private fun fabricAliases(fabric: FabricClass): List<String> = when (fabric) {
        FabricClass.COTTON_KNIT -> listOf("cotton", "knit")
        FabricClass.DENIM -> listOf("denim", "jean")
        FabricClass.CHINO_TWILL -> listOf("chino", "twill")
        FabricClass.OXFORD_POPLIN -> listOf("oxford", "poplin")
        FabricClass.FLEECE -> listOf("fleece")
        FabricClass.POLY_ATHLETIC -> listOf("athletic", "poly", "sport")
        FabricClass.LEATHER_SUEDE -> listOf("suede", "leather")
        FabricClass.CANVAS -> listOf("canvas")
        FabricClass.WOOL -> listOf("wool")
        FabricClass.LEATHER_DRESS -> listOf("leather", "dress")
    }

    private val FOOTWEAR_KEYWORDS = setOf("sneaker", "shoe", "loafer", "boot", "heel", "sandal", "flat", "trainer", "footwear")
    private val LAYER_KEYWORDS = setOf("layer", "overshirt", "shacket", "jacket", "blazer", "coat", "cardigan", "outerwear")
    private val BOTTOM_KEYWORDS = setOf("pant", "trouser", "chino", "jean", "short", "skirt", "bottom")
    private val TOP_KEYWORDS = setOf("top", "shirt", "tee", "polo", "blouse", "sweater", "hoodie")
    private val ONE_PIECE_KEYWORDS = setOf("dress", "jumpsuit", "onepiece")
    private val ACCESSORY_KEYWORDS = setOf("watch", "belt", "bag", "hat", "scarf", "accessory")
}

/**
 * Pure deterministic parser translating 1-line messy-day compound requests
 * (e.g. `"Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt"`)
 * into structured constraints.
 */
internal object MorningFeedCompoundConstraintParser {

    private val TEMP_C_REGEX = Regex("""(-?\d{1,2})\s*°?\s*c\b""", RegexOption.IGNORE_CASE)
    private val NEGATIVE_CLAUSE_REGEX = Regex(
        """\b(?:no|not|without|avoid|skip|exclude|never|don't\s+wear|do\s+not\s+wear)\s+([a-z0-9\s/-]{2,48}?)(?=$|[,;.]|\b(?:then|and|keep|wear|wearing|with|include|lock|for|at|in|on|under)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val KEEP_CLAUSE_REGEX = Regex(
        """\b(keep|wear|wearing|include|lock|must\s+wear|with)\s+([a-z0-9\s/-]{2,48}?)(?=$|[,;.]|\b(?:then|and|no|not|without|avoid|skip|exclude|never|for|at|in|on|under)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val CONJUNCTION_SPLIT_REGEX = Regex("""\s*(?:\bor\b|/)\s*""", RegexOption.IGNORE_CASE)

    fun parse(
        prompt: String,
        baseLane: OccasionLane,
        baseWeather: WeatherContext,
        wildcardHint: WildcardContextResult? = null,
    ): ParsedCompoundConstraints {
        val text = prompt.trim().lowercase(Locale.ROOT)
        val lane = detectLane(text) ?: wildcardHint?.lane ?: baseLane

        val isPitchOrFormal = hasAny(text, "pitch", "client", "interview", "presentation", "meeting", "conference", "board")
        val isDateEvening = hasAny(text, "date", "dinner", "anniversary", "cocktail", "evening")
        val isGym = lane == OccasionLane.GYM
        val formalityMin = when {
            isPitchOrFormal || isDateEvening -> 3
            isGym -> 1
            else -> wildcardHint?.formalityMin
        }
        val formalityMax = when {
            isGym -> 2
            else -> wildcardHint?.formalityMax
        }

        val hasHumidOrWarm = hasAny(text, "humid", "hot", "muggy", "warm", "summer", "heat", "sunny")
        val hasAcOrIndoorChill = hasAny(text, "ac", "air condition", "train", "subway", "office", "chilly", "breeze", "indoors")
        val hasCold = !hasHumidOrWarm && hasAny(text, "cold", "freezing", "snow", "frost", "winter")
        val hasRain = hasAny(text, "rain", "rainy", "wet", "storm", "drizzle", "shower", "umbrella")

        val explicitTemp = TEMP_C_REGEX.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?.takeIf { it in -20.0..50.0 }
        val resolvedTempC = when {
            explicitTemp != null -> explicitTemp
            hasHumidOrWarm && hasAcOrIndoorChill -> maxOf(baseWeather.tempC, 26.0)
            hasHumidOrWarm -> maxOf(baseWeather.tempC, 28.0)
            hasCold -> minOf(baseWeather.tempC, 11.0)
            else -> wildcardHint?.targetTempC ?: baseWeather.tempC
        }
        val resolvedPrecip = when {
            hasRain -> maxOf(baseWeather.precipProb, 75.0)
            else -> wildcardHint?.precipProb ?: baseWeather.precipProb
        }

        val exclusions = NEGATIVE_CLAUSE_REGEX.findAll(prompt)
            .flatMap { match ->
                match.groupValues[1]
                    .split(CONJUNCTION_SPLIT_REGEX)
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                    .asSequence()
            }
            .distinct()
            .toList()

        val requireNoLayer = exclusions.any { phrase ->
            val tokens = TasteRuleMatcher.tokenizePhrase(phrase)
            tokens.singleOrNull() in setOf("layer", "outerwear", "jacket")
        }

        val keeps = KEEP_CLAUSE_REGEX.findAll(prompt)
            .mapNotNull { match ->
                val verb = match.groupValues[1].lowercase(Locale.ROOT)
                val phrase = match.groupValues[2].trim()
                if (phrase.length < 2) return@mapNotNull null
                if (verb == "with") {
                    val hasSlotHint = TasteRuleMatcher.inferSlotForPhrase(phrase) != null
                    val tokenCount = TasteRuleMatcher.tokenizePhrase(phrase).size
                    if (!hasSlotHint && tokenCount < 2) return@mapNotNull null
                }
                phrase
            }
            .distinct()
            .toList()

        val preferLayer = !requireNoLayer && (hasAcOrIndoorChill || keeps.any {
            TasteRuleMatcher.inferSlotForPhrase(it) == GarmentSlot.LAYER
        })
        val maxLayerWarmth = when {
            hasHumidOrWarm && hasAcOrIndoorChill -> WarmthTier.MID
            hasHumidOrWarm -> WarmthTier.LIGHT
            resolvedTempC > 24.0 -> WarmthTier.MID
            else -> null
        }

        val preferredFabrics = LinkedHashSet<FabricClass>()
        wildcardHint?.preferredFabrics?.let { preferredFabrics.addAll(it) }
        if (hasHumidOrWarm) {
            preferredFabrics.add(FabricClass.COTTON_KNIT)
            preferredFabrics.add(FabricClass.OXFORD_POPLIN)
            preferredFabrics.add(FabricClass.CHINO_TWILL)
        }
        if (isPitchOrFormal) {
            preferredFabrics.add(FabricClass.OXFORD_POPLIN)
            preferredFabrics.add(FabricClass.WOOL)
            preferredFabrics.add(FabricClass.CHINO_TWILL)
            preferredFabrics.add(FabricClass.LEATHER_DRESS)
        }

        return ParsedCompoundConstraints(
            lane = lane,
            effectiveWeather = baseWeather.copy(
                tempC = resolvedTempC,
                apparentTempC = resolvedTempC,
                precipProb = resolvedPrecip,
                humidity = if (hasHumidOrWarm) maxOf(baseWeather.humidity, 75.0) else baseWeather.humidity,
            ),
            formalityMin = formalityMin,
            formalityMax = formalityMax,
            preferLayer = preferLayer,
            requireNoLayer = requireNoLayer,
            maxLayerWarmth = maxLayerWarmth,
            preferredFabrics = preferredFabrics,
            exclusionPhrases = exclusions,
            keepPhrases = keeps,
        )
    }

    private fun detectLane(text: String): OccasionLane? = when {
        hasAny(text, "gym", "workout", "run", "running", "fitness", "training") -> OccasionLane.GYM
        hasAny(text, "date", "dinner", "romantic", "anniversary", "cocktail") -> OccasionLane.DATE
        hasAny(text, "pitch", "client", "interview", "presentation", "meeting", "office", "work", "college", "campus", "class") -> OccasionLane.COLLEGE
        hasAny(text, "outing", "party", "brunch", "concert", "friends", "hangout", "weekend", "trip") -> OccasionLane.OUTING
        hasAny(text, "regular", "casual", "everyday", "daily", "errand") -> OccasionLane.REGULAR
        else -> null
    }

    private fun hasAny(text: String, vararg keywords: String): Boolean =
        keywords.any { kw -> text.contains(kw) }
}

/**
 * Coordinates extensible `:app` repair providers (`@IntoSet`) and offline deterministic repair,
 * strictly enforcing Stage 1 vetoes and zero silent database writes on every candidate.
 */
@Singleton
class MorningFeedConstraintRepairCoordinator internal constructor(
    private val providers: Set<MorningFeedConstraintRepairProvider>,
    private val edgeAiAdvisor: EdgeAiAdvisor?,
    private val scoringEngine: OutfitScoringEngine,
    @Suppress("unused") private val counterfactualEngine: AtelierCounterfactualEngine,
) {
    @Inject
    constructor(
        providers: Set<@JvmSuppressWildcards MorningFeedConstraintRepairProvider>,
        edgeAiAdvisor: EdgeAiAdvisor,
    ) : this(
        providers = providers,
        edgeAiAdvisor = edgeAiAdvisor,
        scoringEngine = OutfitScoringEngine.Default,
        counterfactualEngine = AtelierCounterfactualEngine.Default,
    )

    suspend fun repair(request: ConstraintRepairRequest): ConstraintRepairPlan? {
        val trimmedPrompt = request.prompt.trim()
        if (trimmedPrompt.isEmpty()) return null

        val advisor = edgeAiAdvisor
        val wildcardHint = if (advisor != null) {
            runCatching {
                if (advisor.checkCapability().isUsable) {
                    advisor.parseWildcardContext(
                        WildcardContextRequest(
                            prompt = trimmedPrompt,
                            fallbackLane = request.context.lane,
                            defaultTempC = request.context.weather.tempC,
                            defaultPrecipProb = request.context.weather.precipProb,
                        ),
                    )
                } else {
                    null
                }
            }.getOrNull()
        } else {
            null
        }

        val parsed = MorningFeedCompoundConstraintParser.parse(
            prompt = trimmedPrompt,
            baseLane = request.context.lane,
            baseWeather = request.context.weather,
            wildcardHint = wildcardHint,
        )

        val confirmedCloset = request.closet.filterNot { it.isDraft }
        if (confirmedCloset.isEmpty()) return null

        val excludedByRule = TasteRuleMatcher.filterExcludedGarments(
            garments = confirmedCloset,
            rules = request.activeTasteRules,
            lane = parsed.lane,
        ).mapTo(HashSet()) { it.id }

        val excludedIds = HashSet<String>()
        for (garment in confirmedCloset) {
            if (garment.id !in excludedByRule) {
                excludedIds.add(garment.id)
            } else if (parsed.exclusionPhrases.any { TasteRuleMatcher.matchesExclusionPhrase(garment, it) }) {
                excludedIds.add(garment.id)
            }
        }

        val keptGarments = parsed.keepPhrases.mapNotNull { phrase ->
            TasteRuleMatcher.resolveBestKeepMatch(
                closet = confirmedCloset,
                phrase = phrase,
                excludedIds = excludedIds,
                nowEpochMs = request.context.nowEpochMs,
            )
        }.distinctBy { it.slot }

        val verificationWeather = adjustWeatherForExplicitAcKeep(
            weather = parsed.effectiveWeather,
            keptGarments = keptGarments,
            prompt = trimmedPrompt,
        )
        val effectiveContext = request.context.copy(
            lane = parsed.lane,
            weather = verificationWeather,
        )

        val sortedProviders = providers.sortedByDescending { it.priority }
        for (provider in sortedProviders) {
            val available = try {
                provider.isAvailable()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
            }
            if (!available) continue

            val externalPlan = try {
                provider.repairOutfit(
                    request.copy(
                        prompt = trimmedPrompt,
                        context = effectiveContext,
                    ),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: continue

            val candidate = externalPlan.proposal.candidateOutfit ?: continue
            if (isVerifiedSafeProposal(
                    candidate = candidate,
                    confirmedCloset = confirmedCloset,
                    excludedIds = excludedIds,
                    keptGarments = keptGarments,
                    requireNoLayer = parsed.requireNoLayer,
                    verificationContext = effectiveContext,
                )
            ) {
                return externalPlan.copy(
                    parsedLane = parsed.lane,
                    usedExternalAgent = true,
                )
            }
        }

        return solveDeterministicOffline(
            request = request,
            parsed = parsed,
            confirmedCloset = confirmedCloset,
            excludedIds = excludedIds,
            keptGarments = keptGarments,
            effectiveContext = effectiveContext,
        )
    }

    private fun isVerifiedSafeProposal(
        candidate: OutfitCandidate,
        confirmedCloset: List<Garment>,
        excludedIds: Set<String>,
        keptGarments: List<Garment>,
        requireNoLayer: Boolean,
        verificationContext: ScoringContext,
    ): Boolean {
        val byId = confirmedCloset.associateBy { it.id }
        val pieces = candidate.garments()
        if (pieces.any { it.id !in byId || it.id in excludedIds }) return false
        if (requireNoLayer && candidate.layer != null) return false
        val presentIds = pieces.mapTo(HashSet()) { it.id }
        if (keptGarments.any { it.id !in presentIds }) return false
        return scoringEngine.checkVeto(candidate, verificationContext) == null
    }

    private fun solveDeterministicOffline(
        request: ConstraintRepairRequest,
        parsed: ParsedCompoundConstraints,
        confirmedCloset: List<Garment>,
        excludedIds: Set<String>,
        keptGarments: List<Garment>,
        effectiveContext: ScoringContext,
    ): ConstraintRepairPlan? {
        val eligibleCloset = confirmedCloset.filter { garment ->
            if (garment.id in excludedIds) return@filter false
            if (parsed.requireNoLayer && garment.slot == GarmentSlot.LAYER) return@filter false
            if (garment.slot == GarmentSlot.LAYER &&
                parsed.maxLayerWarmth != null &&
                garment.warmth.rank > parsed.maxLayerWarmth.rank &&
                keptGarments.none { it.id == garment.id }
            ) {
                return@filter false
            }
            true
        }

        val formalityFilteredCloset = if (parsed.formalityMin != null || parsed.formalityMax != null) {
            eligibleCloset.filter { garment ->
                if (keptGarments.any { it.id == garment.id }) return@filter true
                val minOk = parsed.formalityMin == null || garment.formality >= parsed.formalityMin ||
                    (garment.isVersatileBridge && garment.formality >= parsed.formalityMin - 1)
                val maxOk = parsed.formalityMax == null || garment.formality <= parsed.formalityMax
                minOk && maxOk
            }
        } else {
            eligibleCloset
        }

        val keptBySlot = keptGarments.associateBy { it.slot }
        val candidateClosets = if (formalityFilteredCloset != eligibleCloset) {
            listOf(formalityFilteredCloset, eligibleCloset)
        } else {
            listOf(eligibleCloset)
        }

        var solvedOutfit: OutfitCandidate? = null
        for (closetPool in candidateClosets) {
            solvedOutfit = findBestCompliantCandidate(
                baseOutfit = request.baseOutfit,
                closetPool = closetPool,
                excludedIds = excludedIds,
                keptGarments = keptGarments,
                keptBySlot = keptBySlot,
                parsed = parsed,
                effectiveContext = effectiveContext,
            )
            if (solvedOutfit != null) break
        }
        val repaired = solvedOutfit ?: return null

        val mutations = buildDiffMutations(
            original = request.baseOutfit,
            repaired = repaired,
            parsed = parsed,
        )
        val delta = request.baseOutfit?.let { round((repaired.score - it.score) * 10.0) / 10.0 }
        val summary = buildSummary(
            repaired = repaired,
            mutations = mutations,
            parsed = parsed,
            scoreDelta = delta,
        )
        val suggestedRule = buildSuggestedTasteRule(
            parsed = parsed,
            keptGarments = keptGarments,
            nowEpochMs = request.context.nowEpochMs,
        )

        val proposal = ClosetToolProposal(
            proposalId = "repair_${UUID.randomUUID()}",
            toolName = "repairOutfitWithConstraints",
            summary = summary,
            actionButtonLabel = "Apply in Studio",
            mutations = mutations,
            affectedGarmentIds = repaired.garments().map { it.id }.distinct(),
            candidateOutfit = repaired,
            scoreAfter = repaired.score,
            verifiedVetoFree = true,
            requiresConfirmation = true,
        )

        return ConstraintRepairPlan(
            proposal = proposal,
            suggestedRule = suggestedRule,
            parsedLane = parsed.lane,
            summary = summary,
            usedExternalAgent = false,
        )
    }

    private fun findBestCompliantCandidate(
        baseOutfit: OutfitCandidate?,
        closetPool: List<Garment>,
        excludedIds: Set<String>,
        keptGarments: List<Garment>,
        keptBySlot: Map<GarmentSlot, Garment>,
        parsed: ParsedCompoundConstraints,
        effectiveContext: ScoringContext,
    ): OutfitCandidate? {
        val poolIds = closetPool.mapTo(HashSet()) { it.id }
        val now = effectiveContext.nowEpochMs
        val candidateLockSets = buildList<List<Garment>> {
            if (baseOutfit != null) {
                val baseBySlot = linkedMapOf<GarmentSlot, Garment>()
                for (piece in baseOutfit.garments()) {
                    if (piece.id in excludedIds) continue
                    if (piece.id !in poolIds) continue
                    if (piece.isOnCooldown(now) || !piece.supportsLane(parsed.lane)) continue
                    if (parsed.requireNoLayer && piece.slot == GarmentSlot.LAYER) continue
                    if (piece.slot in keptBySlot) continue
                    if (piece.slot == GarmentSlot.ONE_PIECE && (GarmentSlot.TOP in keptBySlot || GarmentSlot.BOTTOM in keptBySlot)) continue
                    if ((piece.slot == GarmentSlot.TOP || piece.slot == GarmentSlot.BOTTOM) && GarmentSlot.ONE_PIECE in keptBySlot) continue
                    baseBySlot[piece.slot] = piece
                }

                val fullKeep = (keptGarments + baseBySlot.values).distinctBy { it.slot }
                if (fullKeep.isNotEmpty()) add(fullKeep)

                val coreSlots = listOfNotNull(
                    keptBySlot[GarmentSlot.ONE_PIECE] ?: baseBySlot[GarmentSlot.ONE_PIECE],
                    keptBySlot[GarmentSlot.TOP] ?: baseBySlot[GarmentSlot.TOP],
                    keptBySlot[GarmentSlot.BOTTOM] ?: baseBySlot[GarmentSlot.BOTTOM],
                    keptBySlot[GarmentSlot.LAYER],
                    keptBySlot[GarmentSlot.FOOTWEAR],
                    keptBySlot[GarmentSlot.ACCESSORY],
                ).distinctBy { it.slot }
                if (coreSlots.isNotEmpty()) add(coreSlots)

                val upperOnly = listOfNotNull(
                    keptBySlot[GarmentSlot.ONE_PIECE] ?: baseBySlot[GarmentSlot.ONE_PIECE],
                    keptBySlot[GarmentSlot.TOP] ?: baseBySlot[GarmentSlot.TOP],
                )
                val withUpper = (keptGarments + upperOnly).distinctBy { it.slot }
                if (withUpper.isNotEmpty()) add(withUpper)
            }
            if (keptGarments.isNotEmpty()) add(keptGarments)
        }

        for (locks in candidateLockSets) {
            val outfits = scoringEngine.solveLockedItem(
                closet = closetPool,
                request = LockItemRequest(
                    lockedGarments = locks,
                    context = effectiveContext,
                    topK = 24,
                    diverse = false,
                    excludeGarmentIds = excludedIds,
                ),
            ).outfits
            pickPreferredOutfit(outfits, parsed, effectiveContext)?.let { return it }
        }

        if (keptGarments.isEmpty()) {
            val outfits = scoringEngine.generateOutfits(
                garments = closetPool,
                context = effectiveContext,
                topK = 24,
                diverse = false,
            ).outfits
            pickPreferredOutfit(outfits, parsed, effectiveContext)?.let { return it }
        }

        return null
    }

    private fun pickPreferredOutfit(
        candidates: List<OutfitCandidate>,
        parsed: ParsedCompoundConstraints,
        verificationContext: ScoringContext,
    ): OutfitCandidate? {
        val valid = candidates.filter { scoringEngine.checkVeto(it, verificationContext) == null }
        if (valid.isEmpty()) return null

        val layerAdjusted = if (parsed.preferLayer && !parsed.requireNoLayer) {
            valid.filter { it.layer != null }.ifEmpty { valid }
        } else if (parsed.requireNoLayer) {
            valid.filter { it.layer == null }
        } else {
            valid
        }
        if (layerAdjusted.isEmpty()) return null

        if (parsed.preferredFabrics.isEmpty()) {
            return layerAdjusted.maxByOrNull { it.score }
        }
        return layerAdjusted.maxByOrNull { cand ->
            val fabricHits = cand.garments().count { it.fabric in parsed.preferredFabrics }
            cand.score + (fabricHits * 1.25)
        }
    }

    private fun adjustWeatherForExplicitAcKeep(
        weather: WeatherContext,
        keptGarments: List<Garment>,
        prompt: String,
    ): WeatherContext {
        val lower = prompt.lowercase(Locale.ROOT)
        val hasAc = lower.contains("ac") || lower.contains("train") || lower.contains("chilly")
        val keptHeavyLayer = keptGarments.any { it.slot == GarmentSlot.LAYER && it.warmth == WarmthTier.HEAVY }
        return if (hasAc && keptHeavyLayer && weather.tempC > 24.0) {
            weather.copy(tempC = 23.0, apparentTempC = 23.0)
        } else {
            weather
        }
    }

    private fun buildDiffMutations(
        original: OutfitCandidate?,
        repaired: OutfitCandidate,
        parsed: ParsedCompoundConstraints,
    ): List<AgentDiffMutation> {
        val delta = original?.let { round((repaired.score - it.score) * 10.0) / 10.0 } ?: 0.0
        val reasonText = buildReasonTag(parsed)
        if (original == null) {
            return repaired.garments().mapIndexed { index, piece ->
                AgentDiffMutation(
                    actionLabel = "Set ${slotLabel(piece.slot)}",
                    slot = piece.slot,
                    previousGarmentId = null,
                    previousLabel = null,
                    nextGarmentId = piece.id,
                    nextLabel = piece.name,
                    scoreDelta = if (index == 0) repaired.score else 0.0,
                    reason = if (index == 0) reasonText else "",
                )
            }
        }

        val mutations = ArrayList<AgentDiffMutation>(4)
        val slots = listOf(
            GarmentSlot.ONE_PIECE,
            GarmentSlot.TOP,
            GarmentSlot.BOTTOM,
            GarmentSlot.FOOTWEAR,
            GarmentSlot.LAYER,
            GarmentSlot.ACCESSORY,
        )
        for (slot in slots) {
            val oldPiece = original.slotGarment(slot)
            val newPiece = repaired.slotGarment(slot)
            if (oldPiece?.id == newPiece?.id) continue

            val actionLabel = when {
                oldPiece == null && newPiece != null -> "Add ${slotLabel(slot)}"
                oldPiece != null && newPiece == null -> "Remove ${slotLabel(slot)}"
                else -> "Swap ${slotLabel(slot)}"
            }
            mutations.add(
                AgentDiffMutation(
                    actionLabel = actionLabel,
                    slot = slot,
                    previousGarmentId = oldPiece?.id,
                    previousLabel = oldPiece?.name,
                    nextGarmentId = newPiece?.id,
                    nextLabel = newPiece?.name,
                    scoreDelta = if (mutations.isEmpty()) delta else 0.0,
                    reason = if (mutations.isEmpty()) reasonText else "",
                ),
            )
        }

        if (mutations.isEmpty()) {
            mutations.add(
                AgentDiffMutation(
                    actionLabel = "Keep Current Look",
                    slot = null,
                    previousGarmentId = null,
                    previousLabel = null,
                    nextGarmentId = null,
                    nextLabel = null,
                    scoreDelta = 0.0,
                    reason = "Current combination already matches all constraints.",
                ),
            )
        }
        return mutations
    }

    private fun buildReasonTag(parsed: ParsedCompoundConstraints): String {
        val tags = buildList {
            add(parsed.lane.displayName)
            if (parsed.effectiveWeather.precipProb > 50.0) add("rain-safe")
            if (parsed.preferLayer) add("AC layer")
            if (parsed.exclusionPhrases.isNotEmpty()) add("no ${parsed.exclusionPhrases.first()}")
        }
        return tags.joinToString(" · ")
    }

    private fun buildSummary(
        repaired: OutfitCandidate,
        mutations: List<AgentDiffMutation>,
        parsed: ParsedCompoundConstraints,
        scoreDelta: Double?,
    ): String {
        if (mutations.size == 1 && mutations.first().actionLabel == "Keep Current Look") {
            return "Current look matches ${parsed.lane.displayName} constraints."
        }
        val diffText = mutations.joinToString(" + ") { m ->
            when {
                m.previousLabel != null && m.nextLabel != null -> "${m.previousLabel} -> ${m.nextLabel}"
                m.nextLabel != null -> "Add ${m.nextLabel}"
                m.previousLabel != null -> "Remove ${m.previousLabel}"
                else -> m.actionLabel
            }
        }
        val deltaSuffix = scoreDelta?.let { d ->
            val sign = if (d >= 0.0) "+" else ""
            val formatted = if (d % 1.0 == 0.0) "${d.toInt()}" else "$d"
            " ($sign$formatted pt)"
        } ?: " (${repaired.score.toInt()} Match)"
        return "$diffText$deltaSuffix"
    }

    private fun buildSuggestedTasteRule(
        parsed: ParsedCompoundConstraints,
        keptGarments: List<Garment>,
        nowEpochMs: Long,
    ): TasteRule? {
        val exclusion = parsed.exclusionPhrases.firstOrNull()
        if (exclusion != null) {
            val tokens = TasteRuleMatcher.tokenizePhrase(exclusion)
            val normKey = tokens.joinToString("_").ifBlank { return null }
            val inferredSlot = TasteRuleMatcher.inferSlotForPhrase(exclusion)
            return TasteRule(
                id = "rule_exclude_${normKey}_${parsed.lane.name.lowercase(Locale.ROOT)}",
                ruleKey = "exclude_${normKey}_${parsed.lane.name.lowercase(Locale.ROOT)}",
                description = "Exclude $exclusion for ${parsed.lane.displayName}",
                scopeLane = parsed.lane,
                targetSlot = inferredSlot,
                targetGarmentId = null,
                isExclusion = true,
                weight = -1.5,
                isActive = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
        }
        val kept = keptGarments.firstOrNull() ?: return null
        return TasteRule(
            id = "rule_prefer_${kept.id}_${parsed.lane.name.lowercase(Locale.ROOT)}",
            ruleKey = "prefer_${kept.id}_${parsed.lane.name.lowercase(Locale.ROOT)}",
            description = "Prefer ${kept.name} for ${parsed.lane.displayName}",
            scopeLane = parsed.lane,
            targetSlot = kept.slot,
            targetGarmentId = kept.id,
            isExclusion = false,
            weight = 1.0,
            isActive = true,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    private fun slotLabel(slot: GarmentSlot): String = when (slot) {
        GarmentSlot.TOP -> "Top"
        GarmentSlot.BOTTOM -> "Bottom"
        GarmentSlot.LAYER -> "Layer"
        GarmentSlot.FOOTWEAR -> "Footwear"
        GarmentSlot.ONE_PIECE -> "One-Piece"
        GarmentSlot.ACCESSORY -> "Accessory"
    }
}
