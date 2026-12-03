package com.fitfolio.core.database

import com.fitfolio.core.database.converter.FitFolioTypeConverters
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.UserTasteModelEntity
import com.fitfolio.core.database.mapper.toDomain
import com.fitfolio.core.database.mapper.toEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class Float16CodecAndValidatorTest {

    @Test
    fun `float16 codec round-trips 768-dim normalized embeddings as 1536 bytes with high precision`() {
        assertEquals(768, Float16Codec.EMBEDDING_DIMENSIONS)
        assertEquals(1536, Float16Codec.EMBEDDING_BYTE_SIZE)

        val raw = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            ((idx % 29) - 14) / 14.0f
        }
        val normalized = Float16Codec.l2Normalize(raw)
        val normAfter = sqrt(normalized.sumOf { (it * it).toDouble() })
        assertEquals(1.0, normAfter, 1e-5)

        val encoded = Float16Codec.encodeEmbedding(normalized)
        assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, encoded.size)

        val decoded = Float16Codec.decodeEmbedding(encoded)
        assertEquals(Float16Codec.EMBEDDING_DIMENSIONS, decoded.size)

        for (i in normalized.indices) {
            val diff = abs(normalized[i] - decoded[i])
            assertTrue(diff < 1e-3f, "Precision drift too large at index $i: $diff")
        }
        val cosine = Float16Codec.cosineSimilarity(normalized, decoded)
        assertTrue(cosine > 0.9999f, "Expected cosine > 0.9999, got $cosine")

        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.encodeEmbedding(FloatArray(767))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.decodeEmbedding(ByteArray(1534))
        }
    }

    @Test
    fun `l2Normalize, cosineSimilarity, and generic encode-decode handle arbitrary sizes and edge cases`() {
        val arbitrary = floatArrayOf(3f, 4f, -5f, 0f)
        val genericBytes = Float16Codec.encode(arbitrary)
        assertEquals(8, genericBytes.size)
        val genericDecoded = Float16Codec.decode(genericBytes)
        assertEquals(4, genericDecoded.size)
        for (i in arbitrary.indices) {
            assertEquals(arbitrary[i], genericDecoded[i], 1e-3f)
        }

        val unit = Float16Codec.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, unit[0], 1e-5f)
        assertEquals(0.8f, unit[1], 1e-5f)

        val zeroNormalized = Float16Codec.l2Normalize(floatArrayOf(0f, 0f, 0f))
        assertTrue(zeroNormalized.all { it == 0f })

        assertEquals(1f, Float16Codec.cosineSimilarity(floatArrayOf(2f, 0f), floatArrayOf(5f, 0f)), 1e-5f)
        assertEquals(0f, Float16Codec.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-5f)
        assertEquals(-1f, Float16Codec.cosineSimilarity(floatArrayOf(1f, -2f), floatArrayOf(-3f, 6f)), 1e-5f)
        assertEquals(0f, Float16Codec.cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 2f)), 1e-5f)

        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.cosineSimilarity(floatArrayOf(1f, 2f), floatArrayOf(1f))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Float16Codec.decode(ByteArray(3))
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

        // Wishlist path validator supports both flat names and "wishlist/<name>.webp"
        assertEquals("", CutoutPathValidator.validateRelativeWishlistPath("", allowEmpty = true))
        assertEquals("wish_01.webp", CutoutPathValidator.validateRelativeWishlistPath("wish_01.webp"))
        assertEquals("wishlist/wish_01.webp", CutoutPathValidator.validateRelativeWishlistPath("wishlist/wish_01.webp"))
        assertEquals("wish_01.webp", CutoutPathValidator.extractWishlistFilename("wishlist/wish_01.webp"))
        assertEquals(File(tempDir.canonicalFile, "wish_01.webp"), CutoutPathValidator.resolveWishlistFile(tempDir, "wish_01.webp"))
        assertEquals(File(tempDir.canonicalFile, "wish_01.webp"), CutoutPathValidator.resolveWishlistFile(tempDir, "wishlist/wish_01.webp"))

        for (badWish in listOf(
            "",
            "../evil.webp",
            "wishlist/../../evil.webp",
            "wishlist/nested/evil.webp",
            "other/evil.webp",
            "/etc/evil.webp",
            "wishlist\\evil.webp",
            "wishlist/evil.png",
            "wishlist/bad\u0000.webp",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                CutoutPathValidator.resolveWishlistFile(tempDir, badWish)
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
        assertEquals(MannequinAnchorOffset.IDENTITY, atExpiredCooldown.mannequinOffset)

        val customOffset = MannequinAnchorOffset(offsetX = -0.25f, offsetY = 0.4f, scale = 1.25f, rotationDegrees = -12f)
        val nudgedEntity = garment.copy(mannequinOffset = customOffset).toEntity()
        assertEquals(customOffset, nudgedEntity.toDomain().mannequinOffset)
        assertEquals(nudgedEntity, nudgedEntity.copy())
        assertEquals(nudgedEntity.hashCode(), nudgedEntity.copy().hashCode())
        assertNotEquals(entity, nudgedEntity)
        assertNotEquals(nudgedEntity, nudgedEntity.copy(mannequinScale = 1.0f))
        assertNotEquals(nudgedEntity, nudgedEntity.copy(mannequinRotationDeg = 0f))

        assertThrows(IllegalArgumentException::class.java) {
            nudgedEntity.copy(mannequinOffsetX = -0.51f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            nudgedEntity.copy(mannequinOffsetY = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            nudgedEntity.copy(mannequinScale = 1.36f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            nudgedEntity.copy(mannequinRotationDeg = 45.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            nudgedEntity.copy(mannequinRotationDeg = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GarmentEntity(
                id = "g_bad",
                name = "Bad",
                imageCutoutPath = "",
                slot = GarmentSlot.TOP,
                subcategory = "Tee",
                primaryColor = ColorBucket.BLACK,
                lightnessTier = LightnessTier.DARK,
                isNeutral = true,
                isDenim = false,
                formality = 2,
                fit = GarmentFit.REGULAR,
                pattern = GarmentPattern.SOLID,
                fabric = FabricClass.COTTON_KNIT,
                warmth = WarmthTier.LIGHT,
                lanesBitmask = 1,
                createdAtEpochMs = 1L,
                mannequinScale = 0.74f,
            )
        }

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

        val logWithRating = OutfitLog(
            id = "log_r",
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            lane = OccasionLane.COLLEGE,
            action = OutfitAction.RATED,
            loggedAtEpochMs = 3_000L,
            ratingValue = OutfitRatingLevel.LOVE.reward,
        )
        assertEquals(logWithRating, logWithRating.toEntity().toDomain())

        val logWithoutRating = logWithRating.copy(id = "log_w", action = OutfitAction.WORE, ratingValue = null)
        assertNull(logWithoutRating.toEntity().toDomain().ratingValue)

        // v5 mappers: draft garment, one-piece outfit log, planned, favorite, wishlist, daily forecast
        val draftEntity = garment.copy(isDraft = true).toEntity()
        assertTrue(draftEntity.isDraft)
        assertTrue(draftEntity.toDomain().isDraft)

        val onePieceLog = OutfitLog(
            id = "log_op",
            onePieceId = "op1",
            footwearId = "s1",
            accessoryIds = listOf("acc1", "acc2"),
            lane = OccasionLane.DATE,
            action = OutfitAction.WORE,
            loggedAtEpochMs = 4_000L,
        )
        assertEquals(onePieceLog, onePieceLog.toEntity().toDomain())

        val planned = PlannedOutfit(
            dateIso = "2026-12-08",
            lane = OccasionLane.COLLEGE,
            onePieceId = "op1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            notes = "Lab demo",
            createdAtEpochMs = 5_000L,
        )
        assertEquals(planned, planned.toEntity().toDomain())

        val fav = FavoriteOutfit(
            id = "fav_m",
            title = "Weekend Fav",
            lane = OccasionLane.OUTING,
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            createdAtEpochMs = 6_000L,
        )
        assertEquals(fav, fav.toEntity().toDomain())

        val wish = StoreWishlistItem(
            id = "w_m",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            warmth = WarmthTier.LIGHT,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.DATE),
            cutoutPath = "wishlist/w_m.webp",
            embeddingFp16 = byteArrayOf(1, 2, 3, 4),
            priceNote = "$60",
            brandNote = "Zara",
            addedEpochMs = 7_000L,
            lastVersatilityPct = 70,
            lastNewOutfitsCount = 9,
        )
        assertEquals(wish, wish.toEntity().toDomain())

        val forecast = DailyWeatherForecast(
            dateIso = "2026-12-08",
            tempMinC = 11.5,
            tempMaxC = 20.5,
            precipProbPct = 40,
            weatherCode = 61,
            conditionSummary = "Rain",
            fetchedEpochMs = 8_000L,
        )
        assertEquals(forecast, forecast.toEntity().toDomain())
    }

    @Test
    fun `taste model float32 little-endian codec, entity equality, and mappers round-trip cleanly`() {
        assertEquals(192, TasteModelBlobCodec.THETA_BYTE_SIZE)
        assertEquals(9216, TasteModelBlobCodec.COV_INV_BYTE_SIZE)

        val initial = UserTasteModelState.initial()
        val weights = initial.weights.copyOf().apply {
            this[0] = 1.0f
            this[1] = -2.5f
            this[47] = 0.125f
        }
        val covInv = initial.covInv.copyOf().apply {
            this[0] = 0.75f
            this[48 * 47 + 47] = 0.5f
        }
        val state = UserTasteModelState(weights = weights, covInv = covInv, updateCount = 9)
        val entity = state.toEntity(updatedAtEpochMs = 12_345L)
        assertEquals(UserTasteModelEntity.SINGLETON_ID, entity.id)
        assertEquals(192, entity.thetaBlob.size)
        assertEquals(9216, entity.covInvBlob.size)
        assertEquals(9, entity.updateCount)
        assertEquals(12_345L, entity.updatedAtEpochMs)

        // Verify little-endian IEEE-754 float32 layout for 1.0f (0x3F800000) and -2.5f (0xC0200000)
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x80.toByte(), 0x3F),
            entity.thetaBlob.copyOfRange(0, 4),
        )
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x20, 0xC0.toByte()),
            entity.thetaBlob.copyOfRange(4, 8),
        )

        val roundTripped = entity.toDomain()
        assertEquals(state, roundTripped)

        val entityCopy = entity.copy(
            thetaBlob = entity.thetaBlob.copyOf(),
            covInvBlob = entity.covInvBlob.copyOf(),
        )
        assertEquals(entity, entityCopy)
        assertEquals(entity.hashCode(), entityCopy.hashCode())
        assertNotEquals(entity, entity.copy(updateCount = 10))

        assertThrows(IllegalArgumentException::class.java) {
            TasteModelBlobCodec.decodeWeights(ByteArray(191))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TasteModelBlobCodec.decodeCovInv(ByteArray(9212))
        }
        val nanTheta = entity.thetaBlob.copyOf().apply {
            this[0] = 0x00
            this[1] = 0x00
            this[2] = 0xC0.toByte()
            this[3] = 0x7F
        }
        assertThrows(IllegalArgumentException::class.java) {
            TasteModelBlobCodec.decodeWeights(nanTheta)
        }
    }
}
