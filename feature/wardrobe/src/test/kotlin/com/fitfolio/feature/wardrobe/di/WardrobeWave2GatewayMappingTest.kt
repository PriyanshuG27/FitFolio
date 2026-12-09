package com.fitfolio.feature.wardrobe.di

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.audio.SpeechCaptureClient
import com.fitfolio.core.ml.audio.SpeechCaptureEngineKind
import com.fitfolio.core.ml.audio.SpeechCaptureStatus
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.ocr.CareTagOcrClient
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WardrobeWave2GatewayMappingTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var cameraTempFileHelper: CameraTempFileHelper
    private lateinit var processor: GarmentIngestionProcessor

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "wardrobe_gateway_test.db").apply {
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
        cameraTempFileHelper = CameraTempFileHelper(storagePaths)
        val noOpSegmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap = sourceBitmap
        }
        processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = noOpSegmenter,
            cameraTempFileHelper = cameraTempFileHelper,
        )
    }

    @After
    fun tearDown() {
        storagePaths.cameraTempDir.deleteRecursively()
    }

    @Test
    @Config(sdk = [27])
    fun `garment ingestion gateway delegates care tag OCR and safely handles unreadable images`() = runTest {
        val expectedCareTag = CareTagInfo(
            rawText = "COS\n60% Linen / 40% Cotton",
            fibers = listOf(CareTagFiber("Linen", 60), CareTagFiber("Cotton", 40)),
            inferredFabric = FabricClass.CHINO_TWILL,
            inferredRainSensitive = false,
            brandName = "COS",
        )
        var ocrCalls = 0
        val fakeOcrClient = object : CareTagOcrClient {
            override suspend fun recognizeAndParse(bitmap: Bitmap): CareTagInfo {
                ocrCalls++
                assertFalse(bitmap.isRecycled)
                assertTrue(bitmap.width > 0 && bitmap.height > 0)
                return expectedCareTag
            }
        }
        val gateway = WardrobeFeatureModule.provideGarmentIngestionGateway(
            context = context,
            processor = processor,
            cameraTempFileHelper = cameraTempFileHelper,
            careTagOcrClient = fakeOcrClient,
        )

        val validTagFile = File(storagePaths.cameraTempDir, "care_tag_${System.nanoTime()}.png")
        val sourceBitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFFFFFFFF.toInt())
        }
        FileOutputStream(validTagFile).use { out ->
            sourceBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        sourceBitmap.recycle()

        val parsed = gateway.scanCareTag(Uri.fromFile(validTagFile))
        assertEquals(1, ocrCalls)
        assertEquals(expectedCareTag, parsed)
        assertFalse("Owned camera_temp tag file should be deleted after OCR", validTagFile.exists())

        Robolectric.buildContentProvider(UnreadableWardrobeContentProvider::class.java)
            .create("com.fitfolio.feature.wardrobe.test.unreadable")
        val unreadableUri = Uri.parse("content://com.fitfolio.feature.wardrobe.test.unreadable/missing")
        val fallback = gateway.scanCareTag(unreadableUri)
        assertEquals(1, ocrCalls)
        assertEquals(CareTagInfo(), fallback)
    }

    @Test
    fun `wardrobe speech gateway delegates availability, activeEngine, listen, and stop`() = runTest {
        var currentEngine = SpeechCaptureEngineKind.UNAVAILABLE
        var stopCalls = 0
        val fakeClient = object : SpeechCaptureClient {
            override val activeEngine: SpeechCaptureEngineKind
                get() = currentEngine

            override suspend fun isAvailable(): Boolean {
                currentEngine = SpeechCaptureEngineKind.GENAI_AICORE
                return true
            }

            override fun listen(): Flow<SpeechCaptureStatus> = flowOf(
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.GENAI_AICORE,
                    isListening = true,
                    partialTranscript = "Cream",
                ),
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.MOONSHINE_TINY,
                    isListening = false,
                    finalTranscript = "Cream Linen Shirt",
                    errorMessage = null,
                ),
            )

            override fun stop() {
                stopCalls++
            }
        }

        val gateway = WardrobeFeatureModule.provideWardrobeSpeechGateway(fakeClient)
        assertEquals(AtelierSpeechEngineKind.UNAVAILABLE, gateway.activeEngine)
        assertTrue(gateway.isAvailable())
        assertEquals(AtelierSpeechEngineKind.GENAI_AICORE, gateway.activeEngine)

        val statuses = gateway.listen().toList()
        assertEquals(
            listOf(
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.GENAI_AICORE,
                    isListening = true,
                    partialTranscript = "Cream",
                ),
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.MOONSHINE_TINY,
                    isListening = false,
                    finalTranscript = "Cream Linen Shirt",
                    errorMessage = null,
                ),
            ),
            statuses,
        )

        gateway.stop()
        assertEquals(1, stopCalls)
        assertEquals(AtelierSpeechEngineKind.UNAVAILABLE, SpeechCaptureEngineKind.UNAVAILABLE.toAtelierEngine())
    }
}

class UnreadableWardrobeContentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true
    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? = null
}
