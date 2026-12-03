package com.fitfolio.feature.wardrobe.di

import android.content.Context
import android.net.Uri
import com.fitfolio.core.database.backup.BackupExportResult
import com.fitfolio.core.database.backup.BackupRestoreManager
import com.fitfolio.core.database.backup.BackupRestoreResult
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.HiltBatchIngestionGateway
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

/**
 * Ingestion gateway abstracting Android Context/ML Kit plumbing so [AddGarmentViewModel]
 * can be unit-tested cleanly on the JVM while production binds to [GarmentIngestionProcessor].
 */
interface GarmentIngestionGateway {
    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget
    fun deleteTempFile(file: File?)
    suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>>
    suspend fun processOutfitPhoto(sourceUri: Uri): List<IngestionResult> = emptyList()
    suspend fun discardCutout(imageCutoutPath: String)
}

class HiltGarmentIngestionGateway(
    private val context: Context,
    private val processor: GarmentIngestionProcessor,
    private val cameraTempFileHelper: CameraTempFileHelper,
) : GarmentIngestionGateway {

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        cameraTempFileHelper.createCaptureTarget(context)

    override fun deleteTempFile(file: File?) {
        cameraTempFileHelper.deleteTempFile(file)
    }

    override suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>> =
        processor.processBatch(sourceUris)

    override suspend fun processOutfitPhoto(sourceUri: Uri): List<IngestionResult> =
        processor.processOutfitPhoto(sourceUri)

    override suspend fun discardCutout(imageCutoutPath: String) {
        processor.discardCutout(imageCutoutPath)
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

@Module
@InstallIn(SingletonComponent::class)
object WardrobeFeatureModule {

    @Provides
    @Singleton
    fun provideGarmentIngestionGateway(
        @ApplicationContext context: Context,
        processor: GarmentIngestionProcessor,
        cameraTempFileHelper: CameraTempFileHelper,
    ): GarmentIngestionGateway = HiltGarmentIngestionGateway(
        context = context.applicationContext,
        processor = processor,
        cameraTempFileHelper = cameraTempFileHelper,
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
