package com.fitfolio.core.database.mapper

import com.fitfolio.core.database.entity.AgentBriefingEntity
import com.fitfolio.core.database.entity.DailyWeatherCacheEntity
import com.fitfolio.core.database.entity.FavoriteOutfitEntity
import com.fitfolio.core.database.entity.GarmentEmbeddingRow
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.GarmentRow
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.entity.PlannedOutfitEntity
import com.fitfolio.core.database.entity.StoreWishlistEntity
import com.fitfolio.core.database.entity.TasteRuleEntity
import com.fitfolio.core.database.entity.TripPackEntity
import com.fitfolio.core.database.entity.UserColorProfileEntity
import com.fitfolio.core.database.entity.UserTasteModelEntity
import com.fitfolio.core.database.entity.WeatherCacheEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val dbJson = Json { ignoreUnknownKeys = false }
private val strictMutationJson = Json {
    ignoreUnknownKeys = false
    explicitNulls = true
    encodeDefaults = true
}

@Serializable
internal data class AgentDiffMutationRecord(
    val actionLabel: String,
    val slot: GarmentSlot? = null,
    val previousGarmentId: String? = null,
    val previousLabel: String? = null,
    val nextGarmentId: String? = null,
    val nextLabel: String? = null,
    val scoreDelta: Double = 0.0,
    val reason: String = "",
) {
    fun toDomain(): AgentDiffMutation = AgentDiffMutation(
        actionLabel = actionLabel,
        slot = slot,
        previousGarmentId = previousGarmentId,
        previousLabel = previousLabel,
        nextGarmentId = nextGarmentId,
        nextLabel = nextLabel,
        scoreDelta = scoreDelta,
        reason = reason,
    )

    companion object {
        fun fromDomain(mutation: AgentDiffMutation): AgentDiffMutationRecord = AgentDiffMutationRecord(
            actionLabel = mutation.actionLabel,
            slot = mutation.slot,
            previousGarmentId = mutation.previousGarmentId,
            previousLabel = mutation.previousLabel,
            nextGarmentId = mutation.nextGarmentId,
            nextLabel = mutation.nextLabel,
            scoreDelta = mutation.scoreDelta,
            reason = mutation.reason,
        )
    }
}

fun GarmentRow.toDomain(nowEpochMs: Long = System.currentTimeMillis()): Garment {
    val validatedPath = CutoutPathValidator.validateRelativeCutoutName(imageCutoutPath, allowEmpty = true)
    return Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = subcategory,
        primaryColor = primaryColor,
        lightnessTier = lightnessTier,
        formality = formality,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        occasions = OccasionLane.fromBitmask(lanesBitmask),
        secondaryColor = secondaryColor,
        isVersatileBridge = isVersatileBridge,
        rainSensitive = rainSensitive,
        imageCutoutPath = validatedPath,
        stockCount = stockCount,
        wearsSinceWash = wearsSinceWash,
        wearLimit = wearLimit,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        isAvailable = isAvailable,
        inLaundry = !isAvailable || cooldownUntilEpochMs > nowEpochMs,
        totalWears = totalWears,
        createdAtEpochMs = createdAtEpochMs,
        mannequinOffset = MannequinAnchorOffset(
            offsetX = mannequinOffsetX,
            offsetY = mannequinOffsetY,
            scale = mannequinScale,
            rotationDegrees = mannequinRotationDeg,
        ),
        isDraft = isDraft,
    )
}

fun GarmentEntity.toDomain(nowEpochMs: Long = System.currentTimeMillis()): Garment {
    val validatedPath = CutoutPathValidator.validateRelativeCutoutName(imageCutoutPath, allowEmpty = true)
    return Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = subcategory,
        primaryColor = primaryColor,
        lightnessTier = lightnessTier,
        formality = formality,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        occasions = OccasionLane.fromBitmask(lanesBitmask),
        secondaryColor = secondaryColor,
        isVersatileBridge = isVersatileBridge,
        rainSensitive = rainSensitive,
        imageCutoutPath = validatedPath,
        stockCount = stockCount,
        wearsSinceWash = wearsSinceWash,
        wearLimit = wearLimit,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        isAvailable = isAvailable,
        inLaundry = !isAvailable || cooldownUntilEpochMs > nowEpochMs,
        totalWears = totalWears,
        createdAtEpochMs = createdAtEpochMs,
        mannequinOffset = MannequinAnchorOffset(
            offsetX = mannequinOffsetX,
            offsetY = mannequinOffsetY,
            scale = mannequinScale,
            rotationDegrees = mannequinRotationDeg,
        ),
        isDraft = isDraft,
    )
}

fun Garment.toEntity(embeddingFp16: ByteArray? = null): GarmentEntity {
    val validatedPath = CutoutPathValidator.validateRelativeCutoutName(imageCutoutPath, allowEmpty = true)
    return GarmentEntity(
        id = id,
        name = name,
        imageCutoutPath = validatedPath,
        slot = slot,
        subcategory = subCategory,
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        lightnessTier = lightnessTier,
        isNeutral = isNeutral,
        isDenim = isDenim,
        formality = formality,
        isVersatileBridge = isVersatileBridge,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        rainSensitive = rainSensitive,
        lanesBitmask = lanesBitmask,
        stockCount = stockCount,
        embeddingFp16 = embeddingFp16,
        wearsSinceWash = wearsSinceWash,
        wearLimit = wearLimit,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        isAvailable = isAvailable,
        totalWears = totalWears,
        createdAtEpochMs = createdAtEpochMs,
        mannequinOffsetX = mannequinOffset.offsetX,
        mannequinOffsetY = mannequinOffset.offsetY,
        mannequinScale = mannequinOffset.scale,
        mannequinRotationDeg = mannequinOffset.rotationDegrees,
        isDraft = isDraft,
    )
}

fun GarmentEmbeddingRow.toDomain(): GarmentEmbedding =
    GarmentEmbedding(garmentId = id, vectorFp16 = embeddingFp16)

fun ItemPairEntity.toDomain(): PairEdge =
    PairEdge.of(
        id1 = itemAId,
        id2 = itemBId,
        affinityScore = affinityScore,
        pairWearCount = pairWearCount,
        vetoed = vetoed,
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun PairEdge.toEntity(): ItemPairEntity =
    ItemPairEntity(
        itemAId = itemAId,
        itemBId = itemBId,
        affinityScore = affinityScore,
        pairWearCount = pairWearCount,
        vetoed = vetoed,
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun OutfitLogEntity.toDomain(): OutfitLog =
    OutfitLog(
        id = id,
        topId = topId,
        bottomId = bottomId,
        footwearId = footwearId,
        layerId = layerId,
        onePieceId = onePieceId,
        accessoryIds = decodeStringListJson(accessoryIdsJson),
        lane = lane,
        tempC = tempC,
        action = action,
        swappedSlot = swappedSlot,
        ruleScore = ruleScore,
        neuralScore = neuralScore,
        personalScore = personalScore,
        loggedAtEpochMs = loggedAtEpochMs,
        ratingValue = ratingValue,
    )

fun OutfitLog.toEntity(): OutfitLogEntity =
    OutfitLogEntity(
        id = id,
        topId = topId,
        bottomId = bottomId,
        footwearId = footwearId,
        layerId = layerId,
        onePieceId = onePieceId,
        accessoryIdsJson = encodeStringListJson(accessoryIds),
        lane = lane,
        tempC = tempC,
        action = action,
        swappedSlot = swappedSlot,
        ruleScore = ruleScore,
        neuralScore = neuralScore,
        personalScore = personalScore,
        loggedAtEpochMs = loggedAtEpochMs,
        ratingValue = ratingValue,
    )

fun UserColorProfileEntity.toDomain(): UserColorProfile =
    UserColorProfile(
        colorBucket = colorBucket,
        faceModifier = faceModifier,
        source = source,
    )

fun UserColorProfile.toEntity(): UserColorProfileEntity =
    UserColorProfileEntity(
        colorBucket = colorBucket,
        faceModifier = faceModifier,
        source = source,
    )

fun WeatherCacheEntity.toDomain(): WeatherContext =
    WeatherContext(
        tempC = tempC,
        apparentTempC = apparentTempC,
        precipProb = precipProb,
        humidity = humidity,
        fetchedAtEpochMs = fetchedAtEpochMs,
    )

fun WeatherContext.toEntity(): WeatherCacheEntity =
    WeatherCacheEntity(
        id = WeatherCacheEntity.SINGLETON_ID,
        tempC = tempC,
        apparentTempC = apparentTempC,
        precipProb = precipProb,
        humidity = humidity,
        fetchedAtEpochMs = fetchedAtEpochMs,
    )

fun TripPackEntity.toDomain(): TripPack =
    TripPack(
        id = id,
        title = title,
        days = days,
        targetTempC = targetTempC,
        garmentIds = decodeStringListJson(garmentIdsJson),
        createdAtEpochMs = createdAtEpochMs,
    )

fun TripPack.toEntity(): TripPackEntity =
    TripPackEntity(
        id = id,
        title = title,
        days = days,
        targetTempC = targetTempC,
        garmentIdsJson = encodeStringListJson(garmentIds),
        createdAtEpochMs = createdAtEpochMs,
    )

fun UserTasteModelEntity.toDomain(): UserTasteModelState =
    UserTasteModelState(
        weights = TasteModelBlobCodec.decodeWeights(thetaBlob),
        covInv = TasteModelBlobCodec.decodeCovInv(covInvBlob),
        updateCount = updateCount,
    )

fun UserTasteModelState.toEntity(
    updatedAtEpochMs: Long = System.currentTimeMillis(),
): UserTasteModelEntity =
    UserTasteModelEntity(
        id = UserTasteModelEntity.SINGLETON_ID,
        thetaBlob = TasteModelBlobCodec.encodeWeights(weights),
        covInvBlob = TasteModelBlobCodec.encodeCovInv(covInv),
        updateCount = updateCount,
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun PlannedOutfitEntity.toDomain(): PlannedOutfit =
    PlannedOutfit(
        dateIso = dateIso,
        lane = lane,
        topId = topId,
        bottomId = bottomId,
        onePieceId = onePieceId,
        footwearId = footwearId,
        layerId = layerId,
        accessoryIds = decodeStringListJson(accessoryIdsJson),
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
    )

fun PlannedOutfit.toEntity(): PlannedOutfitEntity =
    PlannedOutfitEntity(
        dateIso = dateIso,
        lane = lane,
        topId = topId,
        bottomId = bottomId,
        onePieceId = onePieceId,
        footwearId = footwearId,
        layerId = layerId,
        accessoryIdsJson = encodeStringListJson(accessoryIds),
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
    )

fun FavoriteOutfitEntity.toDomain(): FavoriteOutfit =
    FavoriteOutfit(
        id = id,
        title = title,
        lane = lane,
        topId = topId,
        bottomId = bottomId,
        onePieceId = onePieceId,
        footwearId = footwearId,
        layerId = layerId,
        accessoryIds = decodeStringListJson(accessoryIdsJson),
        createdAtEpochMs = createdAtEpochMs,
    )

fun FavoriteOutfit.toEntity(): FavoriteOutfitEntity =
    FavoriteOutfitEntity(
        id = id,
        title = title,
        lane = lane,
        topId = topId,
        bottomId = bottomId,
        onePieceId = onePieceId,
        footwearId = footwearId,
        layerId = layerId,
        accessoryIdsJson = encodeStringListJson(accessoryIds),
        createdAtEpochMs = createdAtEpochMs,
    )

fun StoreWishlistEntity.toDomain(): StoreWishlistItem {
    val validatedPath = CutoutPathValidator.validateRelativeWishlistPath(cutoutPath, allowEmpty = true)
    val lanes = decodeStringListJson(occasionsJson)
        .mapTo(LinkedHashSet()) { OccasionLane.fromWireName(it) }
    return StoreWishlistItem(
        id = id,
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        lightnessTier = lightnessTier,
        formality = formalityLevel,
        warmth = warmthTier,
        fit = fit,
        fabric = fabric,
        occasions = lanes,
        cutoutPath = validatedPath,
        embeddingFp16 = embeddingFp16,
        priceNote = priceNote,
        brandNote = brandNote,
        addedEpochMs = addedEpochMs,
        lastVersatilityPct = lastVersatilityPct,
        lastNewOutfitsCount = lastNewOutfitsCount,
    )
}

fun StoreWishlistItem.toEntity(): StoreWishlistEntity {
    val validatedPath = CutoutPathValidator.validateRelativeWishlistPath(cutoutPath, allowEmpty = true)
    return StoreWishlistEntity(
        id = id,
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        lightnessTier = lightnessTier,
        formalityLevel = formality,
        warmthTier = warmth,
        fit = fit,
        fabric = fabric,
        occasionsJson = encodeStringListJson(occasions.map { it.name }),
        cutoutPath = validatedPath,
        embeddingFp16 = embeddingFp16,
        priceNote = priceNote,
        brandNote = brandNote,
        addedEpochMs = addedEpochMs,
        lastVersatilityPct = lastVersatilityPct,
        lastNewOutfitsCount = lastNewOutfitsCount,
    )
}

fun DailyWeatherCacheEntity.toDomain(): DailyWeatherForecast =
    DailyWeatherForecast(
        dateIso = dateIso,
        tempMinC = tempMinC,
        tempMaxC = tempMaxC,
        precipProbPct = precipProbPct,
        weatherCode = weatherCode,
        conditionSummary = conditionSummary,
        fetchedEpochMs = fetchedEpochMs,
    )

fun DailyWeatherForecast.toEntity(): DailyWeatherCacheEntity =
    DailyWeatherCacheEntity(
        dateIso = dateIso,
        tempMinC = tempMinC,
        tempMaxC = tempMaxC,
        precipProbPct = precipProbPct,
        weatherCode = weatherCode,
        conditionSummary = conditionSummary,
        fetchedEpochMs = fetchedEpochMs,
    )

fun TasteRuleEntity.toDomain(): TasteRule =
    TasteRule(
        id = id,
        ruleKey = ruleKey,
        description = description,
        scopeLane = scopeLane,
        targetSlot = targetSlot,
        targetGarmentId = targetGarmentId,
        isExclusion = isExclusion,
        weight = weight,
        isActive = isActive,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun TasteRule.toEntity(): TasteRuleEntity =
    TasteRuleEntity(
        id = id,
        ruleKey = ruleKey,
        description = description,
        scopeLane = scopeLane,
        targetSlot = targetSlot,
        targetGarmentId = targetGarmentId,
        isExclusion = isExclusion,
        weight = weight,
        isActive = isActive,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

fun AgentBriefingEntity.toDomain(): AgentBriefing =
    AgentBriefing(
        id = id,
        type = type,
        status = status,
        title = title,
        summary = summary,
        actionLabel = actionLabel,
        targetDateIso = targetDateIso,
        targetGarmentIds = decodeStringListJson(targetGarmentIdsJson),
        diffMutations = decodeDiffMutationsJson(diffMutationsJson),
        scoreImpact = scoreImpact,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        expiresAtEpochMs = expiresAtEpochMs,
    )

fun AgentBriefing.toEntity(): AgentBriefingEntity =
    AgentBriefingEntity(
        id = id,
        type = type,
        status = status,
        title = title,
        summary = summary,
        actionLabel = actionLabel,
        targetDateIso = targetDateIso,
        targetGarmentIdsJson = encodeStringListJson(targetGarmentIds),
        diffMutationsJson = encodeDiffMutationsJson(diffMutations),
        scoreImpact = scoreImpact,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        expiresAtEpochMs = expiresAtEpochMs,
    )

internal fun decodeDiffMutationsJson(raw: String): List<AgentDiffMutation> =
    if (raw.isBlank()) {
        emptyList()
    } else {
        strictMutationJson.decodeFromString<List<AgentDiffMutationRecord>>(raw).map { it.toDomain() }
    }

internal fun encodeDiffMutationsJson(mutations: List<AgentDiffMutation>): String =
    strictMutationJson.encodeToString(mutations.map { AgentDiffMutationRecord.fromDomain(it) })

internal fun decodeStringListJson(raw: String): List<String> =
    if (raw.isBlank()) emptyList() else dbJson.decodeFromString<List<String>>(raw)

internal fun encodeStringListJson(items: List<String>): String =
    dbJson.encodeToString(items)
