package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

internal object TestFixtures {

    fun garment(
        id: String,
        name: String = id,
        slot: GarmentSlot,
        subCategory: String = when (slot) {
            GarmentSlot.TOP -> "Solid Crewneck Tee"
            GarmentSlot.BOTTOM -> "Straight Trousers"
            GarmentSlot.FOOTWEAR -> "Minimalist Sneaker"
            GarmentSlot.LAYER -> "Overshirt / Shacket"
            GarmentSlot.ONE_PIECE -> "Dress"
            GarmentSlot.ACCESSORY -> "Watch"
        },
        primaryColor: ColorBucket = ColorBucket.BLACK,
        secondaryColor: ColorBucket? = null,
        lightnessTier: LightnessTier = primaryColor.defaultLightness,
        formality: Int = 3,
        fit: GarmentFit = GarmentFit.REGULAR,
        pattern: GarmentPattern = GarmentPattern.SOLID,
        fabric: FabricClass = FabricClass.COTTON_KNIT,
        warmth: WarmthTier = WarmthTier.LIGHT,
        occasions: Set<OccasionLane> = setOf(
            OccasionLane.REGULAR,
            OccasionLane.COLLEGE,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        ),
        isVersatileBridge: Boolean = false,
        rainSensitive: Boolean = false,
        inLaundry: Boolean = false,
        isAvailable: Boolean = true,
        cooldownUntilEpochMs: Long = 0L,
        stockCount: Int = 1,
        wearsSinceWash: Int = 0,
        wearLimit: Int = 1,
        isDraft: Boolean = false,
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        lightnessTier = lightnessTier,
        formality = formality,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        occasions = occasions,
        isVersatileBridge = isVersatileBridge,
        rainSensitive = rainSensitive,
        inLaundry = inLaundry,
        isAvailable = isAvailable,
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        stockCount = stockCount,
        wearsSinceWash = wearsSinceWash,
        wearLimit = wearLimit,
        isDraft = isDraft,
    )

    fun loadPhase0Closet(fileName: String): List<Garment> {
        val file = findPhase0File(fileName)
        val elements = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonArray
        return elements.map { elem ->
            val obj = elem.jsonObject
            Garment(
                id = obj.getValue("id").jsonPrimitive.content,
                name = obj.getValue("name").jsonPrimitive.content,
                slot = GarmentSlot.valueOf(obj.getValue("slot").jsonPrimitive.content),
                subCategory = obj.getValue("subcategory").jsonPrimitive.content,
                primaryColor = ColorBucket.valueOf(obj.getValue("primary_color").jsonPrimitive.content),
                secondaryColor = obj["secondary_color"]?.jsonPrimitive?.content?.let(ColorBucket::valueOf),
                lightnessTier = LightnessTier.valueOf(obj.getValue("lightness_tier").jsonPrimitive.content),
                formality = obj.getValue("formality").jsonPrimitive.int,
                fit = GarmentFit.valueOf(obj.getValue("fit").jsonPrimitive.content),
                pattern = GarmentPattern.valueOf(obj.getValue("pattern").jsonPrimitive.content),
                fabric = FabricClass.valueOf(obj.getValue("fabric").jsonPrimitive.content),
                warmth = WarmthTier.valueOf(obj.getValue("warmth").jsonPrimitive.content),
                occasions = obj.getValue("lanes").jsonArray.mapTo(LinkedHashSet()) {
                    OccasionLane.fromWireName(it.jsonPrimitive.content)
                },
                isVersatileBridge = obj["is_versatile_bridge"]?.jsonPrimitive?.boolean ?: false,
                rainSensitive = obj["rain_sensitive"]?.jsonPrimitive?.boolean ?: false,
                inLaundry = obj["on_cooldown"]?.jsonPrimitive?.boolean ?: false,
            )
        }
    }

    private fun findPhase0File(fileName: String): File {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        while (dir != null) {
            val candidate = File(dir, "phase0_smoke_test/$fileName")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Could not locate phase0_smoke_test/$fileName from ${System.getProperty("user.dir")}")
    }
}
