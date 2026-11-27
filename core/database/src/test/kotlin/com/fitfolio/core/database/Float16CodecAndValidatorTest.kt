package com.fitfolio.core.database

import com.fitfolio.core.database.converter.FitFolioTypeConverters
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.mapper.toDomain
import com.fitfolio.core.database.mapper.toEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.WarmthTier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class Float16CodecAndValidatorTest {

    @Test
    fun `float16 codec round-trips 512-dim normalized embeddings as 1024 bytes with high precision`() {
        val raw = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            ((idx % 29) - 14) / 14.0f
        }
        val norm = sqrt(raw.sumOf { (it * it).toDouble() }).toFloat()
        val normalized = FloatArray(raw.size) { raw[it] / norm }

        val encoded = Float16Codec.encodeEmbedding(normalized)
        assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, encoded.size)

        val decoded = Float16Codec.decodeEmbedding(encoded)
        assertEquals(Float16Codec.EMBEDDING_DIMENSIONS, decoded.size)

        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in normalized.indices) {
            val diff = abs(normalized[i] - decoded[i])
            assertTrue(diff < 1e-3f, "Precision drift too large at index $i: $diff")
            dot += normalized[i] * decoded[i]
            normA += normalized[i] * normalized[i]
            normB += decoded[i] * decoded[i]
        }
        val cosine = dot / (sqrt(normA) * sqrt(normB))
        assertTrue(cosine > 0.9999, "Expected cosine > 0.9999, got $cosine")

        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.encodeEmbedding(FloatArray(511))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.decodeEmbedding(ByteArray(1022))
        }
    }

    @Test
    fun `cutout path validator accepts flat webp names and blocks traversal or bad extensions`(
        @TempDir tempDir: File,
    ) {
        assertEquals("", CutoutPathValidator.validateRelativeCutoutName("", allowEmpty = true))
        assertEquals("garment_01-abc.webp", CutoutPathValidator.validateRelativeCutoutName("garment_01-abc.webp"))

        val resolved = CutoutPathValidator.resolveCutoutFile(tempDir, "garment_01-abc.webp")
        assertEquals(File(tempDir.canonicalFile, "garment_01-abc.webp"), resolved)

        for (bad in listOf("", "../evil.webp", "sub/evil.webp", "sub\\evil.webp", "evil.png", "bad\u0000.webp", "..")) {
            assertThrows(IllegalArgumentException::class.java) {
                CutoutPathValidator.resolveCutoutFile(tempDir, bad)
            }
        }
    }

    @Test
    fun `entity mappers, type converters, and canonical pair entity enforce invariants`() {
        val garment = Garment(
            id = "g1",
            name = "Black Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.BLACK,
            secondaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
            imageCutoutPath = "g1.webp",
            stockCount = 4,
            wearsSinceWash = 2,
            wearLimit = 1,
            cooldownUntilEpochMs = 5_000L,
            isAvailable = true,
            totalWears = 6,
            createdAtEpochMs = 1_000L,
        )
        val entity = garment.toEntity()
        val atActiveCooldown = entity.toDomain(nowEpochMs = 4_999L)
        assertTrue(atActiveCooldown.inLaundry)
        assertEquals(garment.occasions, atActiveCooldown.occasions)
        assertEquals(garment.stockCount, atActiveCooldown.stockCount)

        val atExpiredCooldown = entity.toDomain(nowEpochMs = 5_000L)
        assertFalse(atExpiredCooldown.inLaundry)

        val pack = TripPack(
            id = "trip_1",
            title = "Weekend",
            days = 3,
            targetTempC = 19.5,
            garmentIds = listOf("g1", "g2"),
            createdAtEpochMs = 2_000L,
        )
        assertEquals(pack, pack.toEntity().toDomain())

        val converters = FitFolioTypeConverters()
        assertEquals(ColorBucket.MAROON_BURGUNDY, converters.toColorBucket(converters.fromColorBucket(ColorBucket.MAROON_BURGUNDY)))
        assertEquals(GarmentSlot.FOOTWEAR, converters.toGarmentSlot(converters.fromGarmentSlot(GarmentSlot.FOOTWEAR)))

        assertThrows(IllegalArgumentException::class.java) {
            ItemPairEntity(itemAId = "z_item", itemBId = "a_item", updatedAtEpochMs = 1L)
        }
    }
}
