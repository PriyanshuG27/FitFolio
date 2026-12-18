package com.fitfolio.feature.wardrobe.di

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.fitfolio.core.database.backup.BackupExportResult
import com.fitfolio.core.database.backup.BackupRestoreManager
import com.fitfolio.core.database.backup.BackupRestoreResult
import com.fitfolio.core.ml.audio.SpeechCaptureClient
import com.fitfolio.core.ml.audio.SpeechCaptureEngineKind
import com.fitfolio.core.ml.audio.SpeechCaptureStatus
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.AutoIngestionOutcome
import com.fitfolio.core.ml.ingestion.DetectedPhotoKind
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.ml.ocr.CareTagOcrClient
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.HiltBatchIngestionGateway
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
 * Ingestion gateway abstracting Android Context/ML Kit plumbing so [AddGarmentViewModel]
 * can be unit-tested cleanly on the JVM while production binds to [GarmentIngestionProcessor].
 */
interface GarmentIngestionGateway {
    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget
    fun deleteTempFile(file: File?)
    suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>>
    suspend fun processAutoBatch(
        sourceUris: List<Uri>,
        includeAccessories: Boolean = false,
    ): List<Result<AutoIngestionOutcome>> =
        processBatch(sourceUris).map { result ->
            result.map { item ->
                AutoIngestionOutcome(
                    detectedKind = DetectedPhotoKind.SINGLE_GARMENT,
                    items = listOf(item),
                )
            }
        }
    suspend fun processOutfitPhoto(sourceUri: Uri): List<IngestionResult> = emptyList()
    suspend fun scanCareTag(sourceUri: Uri): CareTagInfo = CareTagInfo()
    suspend fun discardCutout(imageCutoutPath: String)
}

/**
 * Decoupled speech capture gateway for [AddGarmentViewModel] so wardrobe voice dictation stays
 * testable on JVM/Robolectric without depending directly on unmerged `core/ml/audio` classes.
 */
interface WardrobeSpeechGateway {
    val activeEngine: AtelierSpeechEngineKind
    suspend fun isAvailable(): Boolean
    fun listen(): Flow<AtelierSpeechStatus>
    fun stop()
}

class HiltWardrobeSpeechGateway(
    private val speechCaptureClient: SpeechCaptureClient,
) : WardrobeSpeechGateway {
    override val activeEngine: AtelierSpeechEngineKind
        get() = speechCaptureClient.activeEngine.toAtelierEngine()

    override suspend fun isAvailable(): Boolean = speechCaptureClient.isAvailable()

    override fun listen(): Flow<AtelierSpeechStatus> =
        speechCaptureClient.listen().map { it.toAtelierStatus() }

    override fun stop() {
        speechCaptureClient.stop()
    }
}

class HiltGarmentIngestionGateway(
    private val context: Context,
    private val processor: GarmentIngestionProcessor,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val careTagOcrClient: CareTagOcrClient,
) : GarmentIngestionGateway {

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        cameraTempFileHelper.createCaptureTarget(context)

    override fun deleteTempFile(file: File?) {
        cameraTempFileHelper.deleteTempFile(file)
    }

    override suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>> =
        processor.processBatch(sourceUris)

    override suspend fun processAutoBatch(
        sourceUris: List<Uri>,
        includeAccessories: Boolean,
    ): List<Result<AutoIngestionOutcome>> =
        processor.processBatchAuto(sourceUris, includeAccessories = includeAccessories)

    override suspend fun processOutfitPhoto(sourceUri: Uri): List<IngestionResult> =
        processor.processOutfitPhoto(sourceUri)

    override suspend fun scanCareTag(sourceUri: Uri): CareTagInfo = withContext(Dispatchers.IO) {
        var bitmap: Bitmap? = null
        try {
            bitmap = decodeScaledTagBitmap(context, sourceUri, maxDimensionPx = 1024)
            val decoded = bitmap
            if (decoded == null || decoded.isRecycled) {
                CareTagInfo()
            } else {
                careTagOcrClient.recognizeAndParse(decoded)
            }
        } finally {
            if (bitmap != null && !bitmap.isRecycled) {
                bitmap.recycle()
            }
            cameraTempFileHelper.deleteIfOwnedTempUri(context, sourceUri)
        }
    }

    override suspend fun discardCutout(imageCutoutPath: String) {
        processor.discardCutout(imageCutoutPath)
    }
}

private fun decodeScaledTagBitmap(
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

/**
 * SAF stream gateway abstracting `ContentResolver` URIs from [BackupRestoreViewModel]
 * for clean JVM unit testing while enforcing stream-only SAF access in production.
 */
interface BackupStreamGateway {
    suspend fun exportToUri(destinationUri: Uri, nowEpochMs: Long): BackupExportResult
    suspend fun restoreFromUri(sourceUri: Uri): BackupRestoreResult
}

class HiltBackupStreamGateway(
    private val context: Context,
    private val backupRestoreManager: BackupRestoreManager,
) : BackupStreamGateway {

    override suspend fun exportToUri(destinationUri: Uri, nowEpochMs: Long): BackupExportResult {
        val output = context.contentResolver.openOutputStream(destinationUri)
            ?: throw IllegalStateException("Unable to open backup destination stream")
        return output.use { stream ->
            backupRestoreManager.exportBackup(
                outputStream = stream,
                appVersion = APP_VERSION,
                nowEpochMs = nowEpochMs,
            )
        }
    }

    override suspend fun restoreFromUri(sourceUri: Uri): BackupRestoreResult {
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IllegalStateException("Unable to open backup source stream")
        return input.use { stream ->
            backupRestoreManager.restoreBackup(stream)
        }
    }

    private companion object {
        const val APP_VERSION = "1.0.0"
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

@Module
@InstallIn(SingletonComponent::class)
object WardrobeFeatureModule {

    @Provides
    @Singleton
    fun provideGarmentIngestionGateway(
        @ApplicationContext context: Context,
        processor: GarmentIngestionProcessor,
        cameraTempFileHelper: CameraTempFileHelper,
        careTagOcrClient: CareTagOcrClient,
    ): GarmentIngestionGateway = HiltGarmentIngestionGateway(
        context = context.applicationContext,
        processor = processor,
        cameraTempFileHelper = cameraTempFileHelper,
        careTagOcrClient = careTagOcrClient,
    )

    @Provides
    @Singleton
    fun provideWardrobeSpeechGateway(
        speechCaptureClient: SpeechCaptureClient,
    ): WardrobeSpeechGateway = HiltWardrobeSpeechGateway(
        speechCaptureClient = speechCaptureClient,
    )

    @Provides
    @Singleton
    fun provideBackupStreamGateway(
        @ApplicationContext context: Context,
        backupRestoreManager: BackupRestoreManager,
    ): BackupStreamGateway = HiltBackupStreamGateway(
        context = context.applicationContext,
        backupRestoreManager = backupRestoreManager,
    )

    @Provides
    @Singleton
    fun provideBatchIngestionGateway(
        @ApplicationContext context: Context,
        cameraTempFileHelper: CameraTempFileHelper,
    ): BatchIngestionGateway = HiltBatchIngestionGateway(
        context = context.applicationContext,
        cameraTempFileHelper = cameraTempFileHelper,
    )
}
