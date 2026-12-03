package com.fitfolio.core.database.mapper

import com.fitfolio.core.database.entity.GarmentEmbeddingRow
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.GarmentRow
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.entity.TripPackEntity
import com.fitfolio.core.database.entity.UserColorProfileEntity
import com.fitfolio.core.database.entity.UserTasteModelEntity
import com.fitfolio.core.database.entity.WeatherCacheEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import kotlinx.serialization.json.Json

private val tripPackJson = Json { ignoreUnknownKeys = false }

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
        garmentIds = tripPackJson.decodeFromString<List<String>>(garmentIdsJson),
        createdAtEpochMs = createdAtEpochMs,
    )

fun TripPack.toEntity(): TripPackEntity =
    TripPackEntity(
        id = id,
        title = title,
        days = days,
        targetTempC = targetTempC,
        garmentIdsJson = tripPackJson.encodeToString(garmentIds),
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
