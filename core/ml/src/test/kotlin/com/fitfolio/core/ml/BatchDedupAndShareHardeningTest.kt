package com.fitfolio.core.ml

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.BatchGarmentObservation
import com.fitfolio.core.ml.ingestion.CrossPhotoBatchDeduplicator
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatchDedupAndShareHardeningTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TestShareContentProvider.clear()
        Robolectric.buildContentProvider(TestShareContentProvider::class.java)
            .create("com.fitfolio.test.share")
        File(StoragePaths.fromContext(context).cameraTempDir, "batch_staging").deleteRecursively()
    }

    @Test
    fun crossPhotoBatchDeduplicatorClustersSimilarSightingsAndFlagsNonDraftOwnedTwin() {
        val deduplicator = CrossPhotoBatchDeduplicator()
        val vA = unitVec2D(1.0f, 0.0f)
        val vNearA = unitVec2D(0.99f, 0.141f) // cos > 0.98
        val vFarSameSlot = unitVec2D(0.70f, sqrt(1f - 0.70f * 0.70f)) // cos = 0.70 <= 0.85

        val obs1 = BatchGarmentObservation(
            sourceUri = "content://share/photo_1.jpg",
            ingestion = sampleIngestion(
                id = "obs_1",
                slot = GarmentSlot.TOP,
                color = ColorBucket.WHITE,
                confidence = 0.78f,
                embedding = vA,
            ),
        )
        val obs2 = BatchGarmentObservation(
            sourceUri = "content://share/photo_2.jpg",
            ingestion = sampleIngestion(
                id = "obs_2",
                slot = GarmentSlot.TOP,
                color = ColorBucket.OFF_WHITE_CREAM, // Lighting-adjacent to WHITE
                confidence = 0.94f,
                embedding = vNearA,
            ),
        )
        val obsWrongSlot = BatchGarmentObservation(
            sourceUri = "content://share/photo_3.jpg",
            ingestion = sampleIngestion(
                id = "obs_3",
                slot = GarmentSlot.BOTTOM,
                color = ColorBucket.WHITE,
                confidence = 0.90f,
                embedding = vA,
            ),
        )
        val obsWrongColor = BatchGarmentObservation(
            sourceUri = "content://share/photo_4.jpg",
            ingestion = sampleIngestion(
                id = "obs_4",
                slot = GarmentSlot.TOP,
                color = ColorBucket.BLACK,
                confidence = 0.91f,
                embedding = vA,
            ),
        )
        val obsBelowSim = BatchGarmentObservation(
            sourceUri = "content://share/photo_5.jpg",
            ingestion = sampleIngestion(
                id = "obs_5",
                slot = GarmentSlot.TOP,
                color = ColorBucket.WHITE,
                confidence = 0.88f,
                embedding = vFarSameSlot,
            ),
        )

        val ownedTwin = Garment(
            id = "owned_cream_tee",
            name = "Owned Cream Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
            isDraft = false,
        )
        val draftOwned = Garment(
            id = "draft_tee_ignored",
            name = "Draft Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
            isDraft = true,
        )
        val ownedEmbeddings = listOf(
            GarmentEmbedding("owned_cream_tee", Float16Codec.encodeEmbedding(vA)),
            GarmentEmbedding("draft_tee_ignored", Float16Codec.encodeEmbedding(vA)),
        )

        val clusters = deduplicator.clusterObservations(
            observations = listOf(obs1, obs2, obsWrongSlot, obsWrongColor, obsBelowSim),
            ownedGarments = listOf(ownedTwin, draftOwned),
            ownedEmbeddings = ownedEmbeddings,
        )

        assertEquals(4, clusters.size)
        val mergedCluster = clusters.first { it.memberUris.size == 2 }
        assertEquals(
            setOf("content://share/photo_1.jpg", "content://share/photo_2.jpg"),
            mergedCluster.memberUris.toSet(),
        )
        // Picks higher-confidence representative (0.94f > 0.78f)
        assertEquals("content://share/photo_2.jpg", mergedCluster.representativeUri)
        assertTrue(mergedCluster.averageCosineSimilarity > 0.85f)
        assertEquals("owned_cream_tee", mergedCluster.matchedOwnedGarmentId)
        assertNotNull(mergedCluster.matchedOwnedCosine)
        assertTrue(mergedCluster.matchedOwnedCosine!! > 0.85f)

        // Draft owned garment never matches
        assertTrue(clusters.none { it.matchedOwnedGarmentId == "draft_tee_ignored" })
        // Different slot never matches owned TOP twin even with identical vector
        val bottomCluster = clusters.first { it.inferredSlot == GarmentSlot.BOTTOM }
        assertEquals(1, bottomCluster.memberUris.size)
        assertNull(bottomCluster.matchedOwnedGarmentId)
    }

    @Test
    fun crossPhotoBatchDeduplicatorPreventsTransitiveDriftChainingAndHandlesNullEmbeddings() {
        val deduplicator = CrossPhotoBatchDeduplicator()
        val theta = Math.acos(0.90)
        val u1 = unitVec2D(1.0f, 0.0f)
        val u2 = unitVec2D(cos(theta).toFloat(), sin(theta).toFloat())
        val u3 = unitVec2D(cos(2.0 * theta).toFloat(), sin(2.0 * theta).toFloat())

        val obs1 = BatchGarmentObservation(
            sourceUri = "content://share/chain_1.jpg",
            ingestion = sampleIngestion("c1", GarmentSlot.TOP, ColorBucket.NAVY, 0.85f, u1),
        )
        val obs2 = BatchGarmentObservation(
            sourceUri = "content://share/chain_2.jpg",
            ingestion = sampleIngestion("c2", GarmentSlot.TOP, ColorBucket.NAVY, 0.86f, u2),
        )
        val obs3 = BatchGarmentObservation(
            sourceUri = "content://share/chain_3.jpg",
            ingestion = sampleIngestion("c3", GarmentSlot.TOP, ColorBucket.NAVY, 0.87f, u3),
        )
        val obsNoEmb = BatchGarmentObservation(
            sourceUri = "content://share/no_emb.jpg",
            ingestion = sampleIngestion("c4", GarmentSlot.TOP, ColorBucket.NAVY, 0.80f, null),
        )

        val clusters = deduplicator.clusterObservations(listOf(obs1, obs2, obs3, obsNoEmb))
        assertEquals(3, clusters.size)
        val chainCluster = clusters.first { it.memberUris.size == 2 }
        assertEquals(
            setOf("content://share/chain_1.jpg", "content://share/chain_2.jpg"),
            chainCluster.memberUris.toSet(),
        )
        assertTrue(clusters.any { it.memberUris.size == 1 && it.representativeUri == "content://share/chain_3.jpg" })
        assertTrue(clusters.any { it.memberUris.size == 1 && it.representativeUri == "content://share/no_emb.jpg" })

        assertThrows(IllegalArgumentException::class.java) {
            deduplicator.clusterObservations(listOf(obs1), similarityThreshold = 1.5f)
        }
    }

    @Test
    fun validateAndStageSharedImageUriStagesValidJpegPngWebpAndHeicIntoBatchStaging() {
        val batchStagingDir = File(StoragePaths.fromContext(context).cameraTempDir, "batch_staging")

        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46)
        val jpegUri = registerTempFileUri("ok.jpg", "image/jpeg", jpegBytes)
        val stagedJpeg = CameraTempFileHelper.validateAndStageSharedImageUri(context, jpegUri)
        assertTrue(stagedJpeg.exists())
        assertTrue(stagedJpeg.name.endsWith(".jpg"))
        assertEquals("batch_staging", stagedJpeg.parentFile?.name)
        assertTrue(stagedJpeg.canonicalPath.startsWith(batchStagingDir.canonicalPath))
        assertArrayEquals(jpegBytes, stagedJpeg.readBytes())

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01, 0x02, 0x03)
        val pngUri = registerTempFileUri("ok.png", "image/png", pngBytes)
        val stagedPng = CameraTempFileHelper.validateAndStageSharedImageUri(context, pngUri)
        assertTrue(stagedPng.name.endsWith(".png"))
        assertArrayEquals(pngBytes, stagedPng.readBytes())

        val webpBytes = "RIFF\u0010\u0000\u0000\u0000WEBP\u0001\u0002".toByteArray(Charsets.ISO_8859_1)
        val webpUri = registerTempFileUri("ok.webp", "image/webp", webpBytes)
        val stagedWebp = CameraTempFileHelper.validateAndStageSharedImageUri(context, webpUri)
        assertTrue(stagedWebp.name.endsWith(".webp"))
        assertArrayEquals(webpBytes, stagedWebp.readBytes())

        val heicBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
        )
        val heicUri = registerTempFileUri("ok.heic", "image/heic", heicBytes)
        val stagedHeic = CameraTempFileHelper.validateAndStageSharedImageUri(context, heicUri)
        assertTrue(stagedHeic.name.endsWith(".heic"))
        assertArrayEquals(heicBytes, stagedHeic.readBytes())
    }

    @Test
    fun validateAndStageSharedImageUriRejectsUnsafeSchemesMimeSpoofingEmptyAndOversizedWithoutLeaks() {
        val batchStagingDir = File(StoragePaths.fromContext(context).cameraTempDir, "batch_staging")

        // 1. file:// traversal rejected
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(
                context,
                Uri.parse("file:///etc/passwd"),
            )
        }

        // 2. content:// with path traversal segments rejected
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(
                context,
                Uri.parse("content://com.fitfolio.test.share/folder/../secret.jpg"),
            )
        }

        // 3. content:// with missing authority rejected
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(
                context,
                Uri.parse("content:///no_authority.jpg"),
            )
        }

        // 4. SVG MIME blocked
        val svgUri = registerTempFileUri(
            "bad.svg",
            "image/svg+xml",
            "<svg xmlns='http://www.w3.org/2000/svg'></svg>".toByteArray(),
        )
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(context, svgUri)
        }

        // 5. Non-image MIME blocked
        val txtUri = registerTempFileUri("bad.txt", "text/plain", "hello".toByteArray())
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(context, txtUri)
        }

        // 6. Null MIME blocked
        val nullMimeUri = registerTempFileUri(
            "unknown.bin",
            null,
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()),
        )
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(context, nullMimeUri)
        }

        // 7. Spoofed MIME claiming image/jpeg with PDF header blocked
        val spoofedPdfUri = registerTempFileUri(
            "spoof.jpg",
            "image/jpeg",
            "%PDF-1.7 fake payload".toByteArray(),
        )
        assertThrows(SecurityException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(context, spoofedPdfUri)
        }

        // 8. Empty payload rejected
        val emptyUri = registerTempFileUri("empty.jpg", "image/jpeg", ByteArray(0))
        assertThrows(IllegalArgumentException::class.java) {
            CameraTempFileHelper.validateAndStageSharedImageUri(context, emptyUri)
        }

        // 9. Oversized (> 25 MiB) payload rejected via bounded sparse file streaming
        val hugeFile = File(context.cacheDir, "huge_shared.jpg")
        try {
            RandomAccessFile(hugeFile, "rw").use { raf ->
                raf.setLength(CameraTempFileHelper.MAX_SHARED_IMAGE_BYTES + 4096L)
                raf.seek(0L)
                raf.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
            }
            val hugeUri = Uri.parse("content://com.fitfolio.test.share/huge_shared.jpg")
            TestShareContentProvider.registerFile(
                uri = hugeUri,
                file = hugeFile,
                mime = "image/jpeg",
                reportedSize = hugeFile.length(),
            )
            assertThrows(IllegalArgumentException::class.java) {
                CameraTempFileHelper.validateAndStageSharedImageUri(context, hugeUri)
            }
        } finally {
            hugeFile.delete()
        }

        // Assert zero partial/staged files remain in batch_staging
        assertTrue(batchStagingDir.listFiles().orEmpty().isEmpty())
        assertFalse(batchStagingDir.listFiles().orEmpty().any { it.name.contains("huge") })
    }

    private fun registerTempFileUri(name: String, mime: String?, bytes: ByteArray): Uri {
        val file = File(context.cacheDir, name)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        val uri = Uri.parse("content://com.fitfolio.test.share/$name")
        TestShareContentProvider.registerFile(uri, file, mime, bytes.size.toLong())
        return uri
    }

    private fun unitVec2D(x: Float, y: Float): FloatArray {
        val raw = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS)
        raw[0] = x
        raw[1] = y
        return Float16Codec.l2Normalize(raw)
    }

    private fun sampleIngestion(
        id: String,
        slot: GarmentSlot,
        color: ColorBucket,
        confidence: Float,
        embedding: FloatArray?,
    ): IngestionResult {
        val preset = CategoryDefaults.forSlot(slot).first()
        return IngestionResult(
            garmentId = id,
            imageCutoutPath = "/tmp/$id.webp",
            primaryColor = color,
            secondaryColor = null,
            top3ColorCandidates = listOf(color),
            lightnessTier = color.defaultLightness,
            suggestedPreset = preset,
            suggestedSlot = slot,
            suggestedPattern = GarmentPattern.SOLID,
            suggestedFabric = preset.fabric,
            suggestedOccasions = preset.occasions,
            embeddingFp16 = embedding?.let(Float16Codec::encodeEmbedding),
            subcategoryConfidence = confidence,
        )
    }

    class TestShareContentProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String? = entries[uri.toString()]?.mime

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? {
            val entry = entries[uri.toString()] ?: return null
            val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            cursor.addRow(arrayOf(entry.file.name, entry.reportedSize))
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val entry = entries[uri.toString()] ?: throw FileNotFoundException(uri.toString())
            return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

        companion object {
            private data class Entry(
                val file: File,
                val mime: String?,
                val reportedSize: Long,
            )

            private val entries = mutableMapOf<String, Entry>()

            fun registerFile(uri: Uri, file: File, mime: String?, reportedSize: Long) {
                entries[uri.toString()] = Entry(file = file, mime = mime, reportedSize = reportedSize)
            }

            fun clear() {
                entries.values.forEach { it.file.delete() }
                entries.clear()
            }
        }
    }
}
