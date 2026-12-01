package com.fitfolio.feature.onboarding.di

import android.content.Context
import android.net.Uri
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.face.EphemeralFaceScanProcessor
import com.fitfolio.core.ml.face.FaceScanOutcome
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

/**
 * Ephemeral face-scan gateway abstracting CameraX temp file management and MediaPipe
 * RAM-only processing so ViewModel tests run cleanly on JVM/Robolectric.
 */
interface FaceScanGateway {
    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget
    fun deleteTempFile(file: File?)
    suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome
}

class HiltFaceScanGateway(
    private val context: Context,
    private val cameraTempFileHelper: CameraTempFileHelper,
    private val faceScanProcessor: EphemeralFaceScanProcessor,
) : FaceScanGateway {

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        cameraTempFileHelper.createCaptureTarget(context)

    override fun deleteTempFile(file: File?) {
        cameraTempFileHelper.deleteTempFile(file)
    }

    override suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome =
        faceScanProcessor.processSelfieUri(sourceUri)
}

@Module
@InstallIn(SingletonComponent::class)
object OnboardingFeatureModule {

    @Provides
    @Singleton
    fun provideFaceScanGateway(
        @ApplicationContext context: Context,
        cameraTempFileHelper: CameraTempFileHelper,
        faceScanProcessor: EphemeralFaceScanProcessor,
    ): FaceScanGateway = HiltFaceScanGateway(
        context = context.applicationContext,
        cameraTempFileHelper = cameraTempFileHelper,
        faceScanProcessor = faceScanProcessor,
    )
}
