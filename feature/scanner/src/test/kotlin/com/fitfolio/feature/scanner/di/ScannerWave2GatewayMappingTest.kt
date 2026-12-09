package com.fitfolio.feature.scanner.di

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
import com.fitfolio.core.ml.mirror.LiveMirrorOutfitAnalyzer
import com.fitfolio.core.ml.mirror.PoseFramingAssessment
import com.fitfolio.core.ml.mirror.PoseFramingDetector
import com.fitfolio.core.ml.ocr.CareTagOcrClient
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.MirrorSwapSuggestion
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.feature.scanner.MirrorFramingAssessment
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
class ScannerWave2GatewayMappingTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var cameraTempFileHelper: CameraTempFileHelper
    private lateinit var processor: GarmentIngestionProcessor

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "scanner_gateway_test.db").apply {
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
    fun `store scanner gateway delegates hang tag OCR and mirror check from URI with temp cleanup`() = runTest {
        val expectedHangTag = CareTagInfo(
            rawText = "Massimo Dutti\n$89.00\n100% Suede",
            fibers = listOf(CareTagFiber("Suede", 100)),
            inferredFabric = FabricClass.LEATHER_SUEDE,
            inferredRainSensitive = true,
            brandName = "Massimo Dutti",
            retailPriceAmount = 89.0,
            retailCurrencyCode = "USD",
        )
        val expectedMirrorResult = LiveMirrorCheckResult(
            matchedPieces = listOf(
                MirrorMatchedPiece(
                    slot = GarmentSlot.TOP,
                    matchedGarmentId = "g_top",
                    matchedTitle = "White Tee",
                    cosineSimilarity = 0.92f,
                    matchedCloset = true,
                ),
            ),
            overallScore = 87.5,
            summary = "Balanced neutral outfit",
            swapSuggestion = MirrorSwapSuggestion(
                slotToSwap = GarmentSlot.FOOTWEAR,
                suggestedGarmentId = "g_shoe",
                suggestedTitle = "White Sneaker",
                scoreDelta = 5.0,
                reason = "Lighter shoe balances the palette",
            ),
            isFullBodyFraming = true,
        )

        var ocrCalls = 0
        var mirrorCalls = 0
        val gateway = ScannerModule.provideStoreScannerGateway(
            context = context,
            processor = processor,
            cameraTempFileHelper = cameraTempFileHelper,
            careTagOcrClient = object : CareTagOcrClient {
                override suspend fun recognizeAndParse(bitmap: Bitmap): CareTagInfo {
                    ocrCalls++
                    assertFalse(bitmap.isRecycled)
                    return expectedHangTag
                }
            },
            poseFramingDetector = PoseFramingDetector.NoOp,
            liveMirrorOutfitAnalyzer = object : LiveMirrorOutfitAnalyzer {
                override suspend fun analyzeMirrorPhoto(
                    bitmap: Bitmap,
                    closetGarments: List<Garment>,
                    closetEmbeddings: List<GarmentEmbedding>,
                    scoringContext: ScoringContext,
                ): LiveMirrorCheckResult {
                    mirrorCalls++
                    assertFalse(bitmap.isRecycled)
                    return expectedMirrorResult
                }
            },
        )

        val tagFile = writeTempPng("hang_tag")
        assertEquals(expectedHangTag, gateway.scanHangTag(Uri.fromFile(tagFile)))
        assertEquals(1, ocrCalls)
        assertFalse(tagFile.exists())

        val mirrorFile = writeTempPng("mirror_photo")
        val mirrorResult = gateway.analyzeMirrorCheckFromUri(
            sourceUri = Uri.fromFile(mirrorFile),
            closetGarments = emptyList(),
            closetEmbeddings = emptyList(),
            scoringContext = ScoringContext(lane = OccasionLane.DATE, nowEpochMs = 1_000L),
        )
        assertEquals(1, mirrorCalls)
        assertEquals(expectedMirrorResult, mirrorResult)
        assertFalse(mirrorFile.exists())

        Robolectric.buildContentProvider(UnreadableScannerContentProvider::class.java)
            .create("com.fitfolio.feature.scanner.test.unreadable")
        val unreadableUri = Uri.parse("content://com.fitfolio.feature.scanner.test.unreadable/missing")
        val badMirrorResult = gateway.analyzeMirrorCheckFromUri(
            sourceUri = unreadableUri,
            closetGarments = emptyList(),
            closetEmbeddings = emptyList(),
            scoringContext = ScoringContext(lane = OccasionLane.DATE, nowEpochMs = 1_000L),
        )
        assertEquals(1, mirrorCalls)
        assertFalse(badMirrorResult.isFullBodyFraming)
        assertEquals("Unable to decode mirror photo.", badMirrorResult.summary)
    }

    @Test
    fun `store scanner gateway maps pose framing assessment and delegates mirror bitmap check without recycling caller bitmap`() = runTest {
        var framingCalls = 0
        var analyzerCalls = 0
        val expectedMirrorResult = LiveMirrorCheckResult(
            overallScore = 91.0,
            summary = "Sharp monochrome look",
            isFullBodyFraming = true,
        )
        val gateway = ScannerModule.provideStoreScannerGateway(
            context = context,
            processor = processor,
            cameraTempFileHelper = cameraTempFileHelper,
            careTagOcrClient = object : CareTagOcrClient {
                override suspend fun recognizeAndParse(bitmap: Bitmap): CareTagInfo = CareTagInfo()
            },
            poseFramingDetector = object : PoseFramingDetector {
                override fun isAvailable(): Boolean = true
                override suspend fun assessFraming(bitmap: Bitmap): PoseFramingAssessment {
                    framingCalls++
                    return PoseFramingAssessment(
                        isFullBodyVisible = true,
                        confidence = 0.94f,
                        stabilityProgress = 0.5f,
                        message = "Hold steady",
                    )
                }
            },
            liveMirrorOutfitAnalyzer = object : LiveMirrorOutfitAnalyzer {
                override suspend fun analyzeMirrorPhoto(
                    bitmap: Bitmap,
                    closetGarments: List<Garment>,
                    closetEmbeddings: List<GarmentEmbedding>,
                    scoringContext: ScoringContext,
                ): LiveMirrorCheckResult {
                    analyzerCalls++
                    assertFalse(bitmap.isRecycled)
                    return expectedMirrorResult
                }
            },
        )

        val liveBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            val framing = gateway.assessMirrorFraming(liveBitmap)
            assertEquals(1, framingCalls)
            assertEquals(
                MirrorFramingAssessment(
                    isFullBodyVisible = true,
                    confidence = 0.94f,
                    message = "Hold steady",
                ),
                framing,
            )
            assertFalse("assessMirrorFraming must not recycle caller bitmap", liveBitmap.isRecycled)

            val checkResult = gateway.analyzeMirrorCheck(
                bitmap = liveBitmap,
                closetGarments = emptyList(),
                closetEmbeddings = emptyList(),
                scoringContext = ScoringContext(lane = OccasionLane.REGULAR, nowEpochMs = 2_000L),
            )
            assertEquals(1, analyzerCalls)
            assertEquals(expectedMirrorResult, checkResult)
            assertFalse("analyzeMirrorCheck must not recycle caller bitmap", liveBitmap.isRecycled)
        } finally {
            if (!liveBitmap.isRecycled) liveBitmap.recycle()
        }

        // Direct mapping clamps non-finite / out-of-range confidence cleanly
        assertEquals(
            MirrorFramingAssessment(isFullBodyVisible = false, confidence = 0f, message = "NaN"),
            PoseFramingAssessment(isFullBodyVisible = false, confidence = Float.NaN, message = "NaN").toMirrorFramingAssessment(),
        )
        assertEquals(
            MirrorFramingAssessment(isFullBodyVisible = true, confidence = 1f, message = "Clamped"),
            PoseFramingAssessment(isFullBodyVisible = true, confidence = 1.4f, message = "Clamped").toMirrorFramingAssessment(),
        )

        // Recycled bitmap returns safe fallback without invoking ML backends
        assertFalse(gateway.assessMirrorFraming(liveBitmap).isFullBodyVisible)
        assertFalse(
            gateway.analyzeMirrorCheck(
                bitmap = liveBitmap,
                closetGarments = emptyList(),
                closetEmbeddings = emptyList(),
                scoringContext = ScoringContext(lane = OccasionLane.REGULAR, nowEpochMs = 2_000L),
            ).isFullBodyFraming,
        )
        assertEquals(1, framingCalls)
        assertEquals(1, analyzerCalls)
    }

    @Test
    fun `scanner speech gateway delegates availability, activeEngine, listen, and stop`() = runTest {
        var currentEngine = SpeechCaptureEngineKind.UNAVAILABLE
        var stopCalls = 0
        val fakeClient = object : SpeechCaptureClient {
            override val activeEngine: SpeechCaptureEngineKind
                get() = currentEngine

            override suspend fun isAvailable(): Boolean {
                currentEngine = SpeechCaptureEngineKind.MOONSHINE_TINY
                return true
            }

            override fun listen(): Flow<SpeechCaptureStatus> = flowOf(
                SpeechCaptureStatus(
                    engine = SpeechCaptureEngineKind.MOONSHINE_TINY,
                    isListening = false,
                    finalTranscript = "Date night outfit",
                ),
            )

            override fun stop() {
                stopCalls++
            }
        }

        val gateway = ScannerModule.provideScannerSpeechGateway(fakeClient)
        assertEquals(AtelierSpeechEngineKind.UNAVAILABLE, gateway.activeEngine)
        assertTrue(gateway.isAvailable())
        assertEquals(AtelierSpeechEngineKind.MOONSHINE_TINY, gateway.activeEngine)
        assertEquals(
            listOf(
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.MOONSHINE_TINY,
                    isListening = false,
                    finalTranscript = "Date night outfit",
                ),
            ),
            gateway.listen().toList(),
        )
        gateway.stop()
        assertEquals(1, stopCalls)
    }

    private fun writeTempPng(prefix: String): File {
        val file = File(storagePaths.cameraTempDir, "${prefix}_${System.nanoTime()}.png")
        val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFFFFFFFF.toInt())
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }
}

class UnreadableScannerContentProvider : ContentProvider() {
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
