package com.fitfolio.core.database.converter

import androidx.room3.ColumnTypeConverter
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.WarmthTier

/**
 * Room 3 column converters storing domain enums as stable uppercase strings matching Doc 05 DDL.
 */
class FitFolioTypeConverters {
    @ColumnTypeConverter
    fun fromGarmentSlot(value: GarmentSlot): String = value.name

    @ColumnTypeConverter
    fun toGarmentSlot(value: String): GarmentSlot = GarmentSlot.valueOf(value)

    @ColumnTypeConverter
    fun fromColorBucket(value: ColorBucket): String = value.name

    @ColumnTypeConverter
    fun toColorBucket(value: String): ColorBucket = ColorBucket.valueOf(value)

    @ColumnTypeConverter
    fun fromLightnessTier(value: LightnessTier): String = value.name

    @ColumnTypeConverter
    fun toLightnessTier(value: String): LightnessTier = LightnessTier.valueOf(value)

    @ColumnTypeConverter
    fun fromGarmentFit(value: GarmentFit): String = value.name

    @ColumnTypeConverter
    fun toGarmentFit(value: String): GarmentFit = GarmentFit.valueOf(value)

    @ColumnTypeConverter
    fun fromGarmentPattern(value: GarmentPattern): String = value.name

    @ColumnTypeConverter
    fun toGarmentPattern(value: String): GarmentPattern = GarmentPattern.valueOf(value)

    @ColumnTypeConverter
    fun fromFabricClass(value: FabricClass): String = value.name

    @ColumnTypeConverter
    fun toFabricClass(value: String): FabricClass = FabricClass.valueOf(value)

    @ColumnTypeConverter
    fun fromWarmthTier(value: WarmthTier): String = value.name

    @ColumnTypeConverter
    fun toWarmthTier(value: String): WarmthTier = WarmthTier.valueOf(value)

    @ColumnTypeConverter
    fun fromOccasionLane(value: OccasionLane): String = value.name

    @ColumnTypeConverter
    fun toOccasionLane(value: String): OccasionLane = OccasionLane.valueOf(value)

    @ColumnTypeConverter
    fun fromOutfitAction(value: OutfitAction): String = value.name

    @ColumnTypeConverter
    fun toOutfitAction(value: String): OutfitAction = OutfitAction.valueOf(value)

    @ColumnTypeConverter
    fun fromColorProfileSource(value: ColorProfileSource): String = value.name

    @ColumnTypeConverter
    fun toColorProfileSource(value: String): ColorProfileSource = ColorProfileSource.valueOf(value)

    @ColumnTypeConverter
    fun fromAgentBriefingType(value: AgentBriefingType): String = value.name

    @ColumnTypeConverter
    fun toAgentBriefingType(value: String): AgentBriefingType = AgentBriefingType.valueOf(value)

    @ColumnTypeConverter
    fun fromAgentBriefingStatus(value: AgentBriefingStatus): String = value.name

    @ColumnTypeConverter
    fun toAgentBriefingStatus(value: String): AgentBriefingStatus = AgentBriefingStatus.valueOf(value)
}
