package com.fitfolio.feature.scanner.di

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.fitfolio.core.ml.audio.SpeechCaptureClient
import com.fitfolio.core.ml.audio.SpeechCaptureEngineKind
import com.fitfolio.core.ml.audio.SpeechCaptureStatus
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.mirror.LiveMirrorOutfitAnalyzer
import com.fitfolio.core.ml.mirror.PoseFramingAssessment
import com.fitfolio.core.ml.mirror.PoseFramingDetector
import com.fitfolio.core.ml.ocr.CareTagOcrClient
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.feature.scanner.MirrorFramingAssessment
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ephemeral ingestion gateway abstracting Android Context / CameraTempFileHelper / ML pipelines
 * so [com.fitfolio.feature.scanner.StoreScannerViewModel] can be unit-tested on JVM/Robolectric.
 * Never persists scanned store cutouts into `filesDir/cutouts/`.
 */
interface StoreScannerGateway {
    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget
    fun deleteTempFile(file: File?)
    suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis
    suspend fun scanHangTag(sourceUri: Uri): CareTagInfo = CareTagInfo()
    suspend fun assessMirrorFraming(bitmap: Bitmap): MirrorFramingAssessment =
        MirrorFramingAssessment(isFullBodyVisible = false, confidence = 0f)
    suspend fun analyzeMirrorCheck(
        bitmap: Bitmap,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult = LiveMirrorCheckResult(isFullBodyFraming = false)
    suspend fun analyzeMirrorCheckFromUri(
        sourceUri: Uri,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult = LiveMirrorCheckResult(isFullBodyFraming = false)
}

/**
 * Decoupled speech capture gateway for [com.fitfolio.feature.scanner.StoreScannerViewModel]
 * so store note & mirror lane voice triggers stay unit-testable without concrete `core/ml/audio`.
 */
interface ScannerSpeechGateway {
    val activeEngine: AtelierSpeechEngineKind
    suspend fun isAvailable(): Boolean
    fun listen(): Flow<AtelierSpeechStatus>
    fun stop()
}

class HiltScannerSpeechGateway(
    private val speechCaptureClient: SpeechCaptureClient,
) : ScannerSpeechGateway {
    override val activeEngine: AtelierSpeechEngineKind
        get() = speechCaptureClient.activeEngine.toAtelierEngine()

    override suspend fun isAvailable(): Boolean = speechCaptureClient.isAvailable()

    override fun listen(): Flow<AtelierSpeechStatus> =
        speechCaptureClient.listen().map { it.toAtelierStatus() }

    override fun stop() {
        speechCaptureClient.stop()
    }
}

class HiltStoreScannerGateway(
    private val context: Context,
    private val processor: GarmentIngestionProcessor,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val careTagOcrClient: CareTagOcrClient,
    private val poseFramingDetector: PoseFramingDetector,
    private val liveMirrorOutfitAnalyzer: LiveMirrorOutfitAnalyzer,
) : StoreScannerGateway {

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        cameraTempFileHelper.createCaptureTarget(context)

    override fun deleteTempFile(file: File?) {
        cameraTempFileHelper.deleteTempFile(file)
    }

    override suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis =
        processor.analyzeEphemeralGarment(sourceUri)

    override suspend fun scanHangTag(sourceUri: Uri): CareTagInfo =
        withDecodedScannerBitmap(
            sourceUri = sourceUri,
            onDecodeFailure = { CareTagInfo() },
        ) { bitmap ->
            careTagOcrClient.recognizeAndParse(bitmap)
        }

    override suspend fun assessMirrorFraming(bitmap: Bitmap): MirrorFramingAssessment =
        withContext(Dispatchers.Default) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                return@withContext MirrorFramingAssessment(
                    isFullBodyVisible = false,
                    confidence = 0f,
                    message = "Invalid camera frame",
                )
            }
            poseFramingDetector.assessFraming(bitmap).toMirrorFramingAssessment()
        }

    override suspend fun analyzeMirrorCheck(
        bitmap: Bitmap,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext LiveMirrorCheckResult(
                isFullBodyFraming = false,
                summary = "Invalid camera frame.",
            )
        }
        liveMirrorOutfitAnalyzer.analyzeMirrorPhoto(
            bitmap = bitmap,
            closetGarments = closetGarments,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
        )
    }

    override suspend fun analyzeMirrorCheckFromUri(
        sourceUri: Uri,
        closetGarments: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): LiveMirrorCheckResult =
        withDecodedScannerBitmap(
            sourceUri = sourceUri,
            onDecodeFailure = {
                LiveMirrorCheckResult(
                    isFullBodyFraming = false,
                    summary = "Unable to decode mirror photo.",
                )
            },
        ) { bitmap ->
            analyzeMirrorCheck(
                bitmap = bitmap,
                closetGarments = closetGarments,
                closetEmbeddings = closetEmbeddings,
                scoringContext = scoringContext,
            )
        }

    private suspend fun <T> withDecodedScannerBitmap(
        sourceUri: Uri,
        onDecodeFailure: () -> T,
        block: suspend (Bitmap) -> T,
    ): T = withContext(Dispatchers.IO) {
        var bitmap: Bitmap? = null
        try {
            bitmap = decodeScaledScannerBitmap(context, sourceUri, maxDimensionPx = 1024)
            val decoded = bitmap
            if (decoded == null || decoded.isRecycled) {
                onDecodeFailure()
            } else {
                block(decoded)
            }
        } finally {
            if (bitmap != null && !bitmap.isRecycled) {
                bitmap.recycle()
            }
            cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
        }
    }
}

private fun decodeScaledScannerBitmap(
    context: Context,
    sourceUri: Uri,
    maxDimensionPx: Int,
): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, sourceUri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val maxDim = max(info.size.width, info.size.height)
            if (maxDim > maxDimensionPx && maxDim > 0) {
                val scale = maxDimensionPx.toFloat() / maxDim.toFloat()
                decoder.setTargetSize(
                    max(1, (info.size.width * scale).roundToInt()),
                    max(1, (info.size.height * scale).roundToInt()),
                )
            }
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    var currentMax = max(bounds.outWidth, bounds.outHeight)
    while (currentMax / 2 >= maxDimensionPx) {
        sampleSize *= 2
        currentMax /= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return context.contentResolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, opts)
    }
}

internal fun SpeechCaptureEngineKind.toAtelierEngine(): AtelierSpeechEngineKind = when (this) {
    SpeechCaptureEngineKind.GENAI_AICORE -> AtelierSpeechEngineKind.GENAI_AICORE
    SpeechCaptureEngineKind.MOONSHINE_TINY -> AtelierSpeechEngineKind.MOONSHINE_TINY
    SpeechCaptureEngineKind.UNAVAILABLE -> AtelierSpeechEngineKind.UNAVAILABLE
}

internal fun SpeechCaptureStatus.toAtelierStatus(): AtelierSpeechStatus = AtelierSpeechStatus(
    engine = engine.toAtelierEngine(),
    isListening = isListening,
    partialTranscript = partialTranscript,
    finalTranscript = finalTranscript,
    errorMessage = errorMessage,
)

internal fun PoseFramingAssessment.toMirrorFramingAssessment(): MirrorFramingAssessment =
    MirrorFramingAssessment(
        isFullBodyVisible = isFullBodyVisible,
        confidence = if (confidence.isFinite()) confidence.coerceIn(0f, 1f) else 0f,
        message = message,
    )

@Module
@InstallIn(SingletonComponent::class)
object ScannerModule {

    @Provides
    @Singleton
    fun provideStoreScannerGateway(
        @ApplicationContext context: Context,
        processor: GarmentIngestionProcessor,
        cameraTempFileHelper: CameraTempFileHelper,
        careTagOcrClient: CareTagOcrClient,
        poseFramingDetector: PoseFramingDetector,
        liveMirrorOutfitAnalyzer: LiveMirrorOutfitAnalyzer,
    ): StoreScannerGateway = HiltStoreScannerGateway(
        context = context.applicationContext,
        processor = processor,
        cameraTempFileHelper = cameraTempFileHelper,
        careTagOcrClient = careTagOcrClient,
        poseFramingDetector = poseFramingDetector,
        liveMirrorOutfitAnalyzer = liveMirrorOutfitAnalyzer,
    )

    @Provides
    @Singleton
    fun provideScannerSpeechGateway(
        speechCaptureClient: SpeechCaptureClient,
    ): ScannerSpeechGateway = HiltScannerSpeechGateway(
        speechCaptureClient = speechCaptureClient,
    )
}
