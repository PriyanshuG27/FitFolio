package com.fitfolio.feature.scanner.di

import android.content.Context
import android.net.Uri
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

/**
 * Ephemeral ingestion gateway abstracting Android Context / CameraTempFileHelper / ML pipelines
 * so [com.fitfolio.feature.scanner.StoreScannerViewModel] can be unit-tested on JVM/Robolectric.
 * Never persists scanned store cutouts into `filesDir/cutouts/`.
 */
interface StoreScannerGateway {
    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget
    fun deleteTempFile(file: File?)
    suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis
}

class HiltStoreScannerGateway(
    private val context: Context,
    private val processor: GarmentIngestionProcessor,
    private val cameraTempFileHelper: CameraTempFileHelper,
) : StoreScannerGateway {

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        cameraTempFileHelper.createCaptureTarget(context)

    override fun deleteTempFile(file: File?) {
        cameraTempFileHelper.deleteTempFile(file)
    }

    override suspend fun analyzeEphemeralGarment(sourceUri: Uri): EphemeralGarmentAnalysis =
        processor.analyzeEphemeralGarment(sourceUri)
}

@Module
@InstallIn(SingletonComponent::class)
object ScannerModule {

    @Provides
    @Singleton
    fun provideStoreScannerGateway(
        @ApplicationContext context: Context,
        processor: GarmentIngestionProcessor,
        cameraTempFileHelper: CameraTempFileHelper,
    ): StoreScannerGateway = HiltStoreScannerGateway(
        context = context.applicationContext,
        processor = processor,
        cameraTempFileHelper = cameraTempFileHelper,
    )
}
