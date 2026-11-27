package com.fitfolio.core.ml.di

import android.content.Context
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.MlKitForegroundSegmenter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MlModule {

    @Binds
    @Singleton
    abstract fun bindForegroundSegmenter(impl: MlKitForegroundSegmenter): ForegroundSegmenter

    companion object {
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
        ): GarmentIngestionProcessor = GarmentIngestionProcessor(
            context = context.applicationContext,
            storagePaths = storagePaths,
            foregroundSegmenter = foregroundSegmenter,
            cameraTempFileHelper = cameraTempFileHelper,
        )
    }
}
