package com.fitfolio.core.ui.components

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorGroup
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.ValueContrast
import com.fitfolio.core.model.WarmthTier

fun ColorBucket.displayName(): String = when (this) {
    ColorBucket.WHITE -> "White"
    ColorBucket.OFF_WHITE_CREAM -> "Off-White / Cream"
    ColorBucket.LIGHT_GRAY -> "Light Gray"
    ColorBucket.CHARCOAL -> "Charcoal"
    ColorBucket.BLACK -> "Black"
    ColorBucket.BEIGE_KHAKI -> "Beige / Khaki"
    ColorBucket.BROWN_TAN -> "Brown / Tan"
    ColorBucket.NAVY -> "Navy"
    ColorBucket.LIGHT_DENIM -> "Light Denim"
    ColorBucket.MID_DENIM -> "Mid Denim"
    ColorBucket.DARK_DENIM -> "Dark Denim"
    ColorBucket.OLIVE -> "Olive"
    ColorBucket.FOREST_GREEN -> "Forest Green"
    ColorBucket.MAROON_BURGUNDY -> "Maroon / Burgundy"
    ColorBucket.RUST_TERRACOTTA -> "Rust / Terracotta"
    ColorBucket.PASTEL_BLUE -> "Pastel Blue"
    ColorBucket.DUSTY_PINK_LAVENDER -> "Dusty Pink / Lavender"
    ColorBucket.BRIGHT_RED_ORANGE -> "Red / Orange"
    ColorBucket.BRIGHT_YELLOW_MUSTARD -> "Yellow / Mustard"
    ColorBucket.BRIGHT_BLUE_GREEN -> "Teal / Cobalt"
}

fun ColorGroup.displayName(): String = when (this) {
    ColorGroup.CORE_NEUTRAL -> "Core Neutrals"
    ColorGroup.DENIM_NEUTRAL -> "Denim Neutrals"
    ColorGroup.MUTED_ACCENT -> "Muted Earth & Everyday Accents"
    ColorGroup.STATEMENT_ACCENT -> "Statement Accents"
}

fun GarmentSlot.displayName(): String = when (this) {
    GarmentSlot.TOP -> "Top"
    GarmentSlot.BOTTOM -> "Bottom"
    GarmentSlot.LAYER -> "Layer"
    GarmentSlot.FOOTWEAR -> "Footwear"
    GarmentSlot.ONE_PIECE -> "One-Piece"
    GarmentSlot.ACCESSORY -> "Accessory"
}

fun GarmentFit.displayName(): String = when (this) {
    GarmentFit.SLIM -> "Slim"
    GarmentFit.REGULAR -> "Regular"
    GarmentFit.RELAXED_OVERSIZED -> "Relaxed / Oversized"
    GarmentFit.ATHLETIC -> "Athletic"
}

fun GarmentPattern.displayName(): String = when (this) {
    GarmentPattern.SOLID -> "Solid"
    GarmentPattern.SUBTLE -> "Subtle"
    GarmentPattern.BUSY -> "Graphic / Busy"
}

fun WarmthTier.displayName(): String = when (this) {
    WarmthTier.LIGHT -> "Light"
    WarmthTier.MID -> "Mid"
    WarmthTier.HEAVY -> "Heavy"
}

fun FabricClass.displayName(): String = when (this) {
    FabricClass.COTTON_KNIT -> "Cotton Knit"
    FabricClass.DENIM -> "Denim"
    FabricClass.CHINO_TWILL -> "Chino Twill"
    FabricClass.OXFORD_POPLIN -> "Oxford Poplin"
    FabricClass.FLEECE -> "Fleece"
    FabricClass.POLY_ATHLETIC -> "Athletic Poly"
    FabricClass.LEATHER_SUEDE -> "Leather / Suede"
    FabricClass.CANVAS -> "Canvas"
    FabricClass.WOOL -> "Wool"
    FabricClass.LEATHER_DRESS -> "Dress Leather"
}

fun SkinDepth.displayName(): String = when (this) {
    SkinDepth.LIGHT -> "Light"
    SkinDepth.MEDIUM -> "Medium"
    SkinDepth.DEEP -> "Deep"
}

fun Undertone.displayName(): String = when (this) {
    Undertone.WARM -> "Warm"
    Undertone.COOL -> "Cool"
    Undertone.NEUTRAL -> "Neutral"
}

fun ValueContrast.displayName(): String = when (this) {
    ValueContrast.LOW -> "Low Contrast"
    ValueContrast.MEDIUM -> "Medium Contrast"
    ValueContrast.HIGH -> "High Contrast"
}
