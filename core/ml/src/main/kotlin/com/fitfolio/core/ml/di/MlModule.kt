package com.fitfolio.core.ml.di

import android.content.Context
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.audio.HybridSpeechCaptureClient
import com.fitfolio.core.ml.audio.SpeechCaptureClient
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.edgeai.AndroidAiCoreCapabilityProbe
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.edgeai.EdgeAiCapabilityProbe
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.edgeai.OnDeviceGenAiClient
import com.fitfolio.core.ml.edgeai.ReflectiveMlKitGenAiClient
import com.fitfolio.core.ml.face.FaceLandmarkDetector
import com.fitfolio.core.ml.face.MediaPipeFaceLandmarkDetector
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.mirror.DefaultLiveMirrorOutfitAnalyzer
import com.fitfolio.core.ml.mirror.LiveMirrorOutfitAnalyzer
import com.fitfolio.core.ml.mirror.MediaPipePoseFramingDetector
import com.fitfolio.core.ml.mirror.PoseFramingDetector
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ml.neural.LiteRtVictorCompatibilityScorer
import com.fitfolio.core.ml.neural.LiteRtVictorHeadBackend
import com.fitfolio.core.ml.neural.VictorHeadBackend
import com.fitfolio.core.ml.ocr.CareTagOcrClient
import com.fitfolio.core.ml.ocr.MlKitCareTagOcrClient
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.GarmentOnlyMaskRefiner
import com.fitfolio.core.ml.segmentation.LiteRtLumenCutoutBackend
import com.fitfolio.core.ml.segmentation.LumenCutoutBackend
import com.fitfolio.core.ml.segmentation.LumenWithMlKitFallbackSegmenter
import com.fitfolio.core.ml.segmentation.OrtSegformerOutfitSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.vision.DefaultGarmentVisionTagger
import com.fitfolio.core.ml.vision.GarmentVisionTagger
import com.fitfolio.core.ml.vision.OrtFashionSigLipExtractor
import com.fitfolio.core.ml.vision.VisionEmbeddingExtractor
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.NeuralCompatibilityScorer
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ModelDownloaderOkHttp

@Module
@InstallIn(SingletonComponent::class)
abstract class MlModule {

    @Binds
    @Singleton
    abstract fun bindLumenCutoutBackend(impl: LiteRtLumenCutoutBackend): LumenCutoutBackend

    @Binds
    @Singleton
    abstract fun bindForegroundSegmenter(impl: LumenWithMlKitFallbackSegmenter): ForegroundSegmenter

    @Binds
    @Singleton
    abstract fun bindModelManager(impl: DefaultModelManager): ModelManager

    @Binds
    @Singleton
    abstract fun bindVisionEmbeddingExtractor(
        impl: OrtFashionSigLipExtractor,
    ): VisionEmbeddingExtractor

    @Binds
    @Singleton
    abstract fun bindOutfitPartSegmenter(
        impl: OrtSegformerOutfitSegmenter,
    ): OutfitPartSegmenter

    @Binds
    @Singleton
    abstract fun bindGarmentVisionTagger(
        impl: DefaultGarmentVisionTagger,
    ): GarmentVisionTagger

    @Binds
    @Singleton
    abstract fun bindFaceLandmarkDetector(
        impl: MediaPipeFaceLandmarkDetector,
    ): FaceLandmarkDetector

    @Binds
    @Singleton
    abstract fun bindVictorHeadBackend(
        impl: LiteRtVictorHeadBackend,
    ): VictorHeadBackend

    @Binds
    @Singleton
    abstract fun bindNeuralCompatibilityScorer(
        impl: LiteRtVictorCompatibilityScorer,
    ): NeuralCompatibilityScorer

    @Binds
    @Singleton
    abstract fun bindEdgeAiCapabilityProbe(
        impl: AndroidAiCoreCapabilityProbe,
    ): EdgeAiCapabilityProbe

    @Binds
    @Singleton
    abstract fun bindOnDeviceGenAiClient(
        impl: ReflectiveMlKitGenAiClient,
    ): OnDeviceGenAiClient

    @Binds
    @Singleton
    abstract fun bindEdgeAiAdvisor(
        impl: DefaultEdgeAiAdvisor,
    ): EdgeAiAdvisor

    @Binds
    @Singleton
    abstract fun bindCareTagOcrClient(
        impl: MlKitCareTagOcrClient,
    ): CareTagOcrClient

    @Binds
    @Singleton
    abstract fun bindSpeechCaptureClient(
        impl: HybridSpeechCaptureClient,
    ): SpeechCaptureClient

    @Binds
    @Singleton
    abstract fun bindPoseFramingDetector(
        impl: MediaPipePoseFramingDetector,
    ): PoseFramingDetector

    @Binds
    @Singleton
    abstract fun bindLiveMirrorOutfitAnalyzer(
        impl: DefaultLiveMirrorOutfitAnalyzer,
    ): LiveMirrorOutfitAnalyzer

    companion object {
        @Provides
        @Singleton
        @ModelDownloaderOkHttp
        fun provideModelDownloaderOkHttpClient(): OkHttpClient =
            ModelFileDownloader.defaultOkHttpClient()

        @Provides
        @Singleton
        fun provideCameraTempFileHelper(storagePaths: StoragePaths): CameraTempFileHelper =
            CameraTempFileHelper(storagePaths = storagePaths)

        @Provides
        @Singleton
        fun provideGarmentIngestionProcessor(
            @ApplicationContext context: Context,
            storagePaths: StoragePaths,
            foregroundSegmenter: ForegroundSegmenter,
            cameraTempFileHelper: CameraTempFileHelper,
            visionTagger: GarmentVisionTagger,
            outfitPartSegmenter: OutfitPartSegmenter,
            garmentMaskRefiner: GarmentOnlyMaskRefiner,
            genAiClient: LiteRtLmGenAiClient,
        ): GarmentIngestionProcessor = GarmentIngestionProcessor(
            context = context.applicationContext,
            storagePaths = storagePaths,
            foregroundSegmenter = foregroundSegmenter,
            cameraTempFileHelper = cameraTempFileHelper,
            visionTagger = visionTagger,
            outfitPartSegmenter = outfitPartSegmenter,
            garmentMaskRefiner = garmentMaskRefiner,
            beforePipelineAcquire = { genAiClient.closeEngine() },
        )
    }
}
