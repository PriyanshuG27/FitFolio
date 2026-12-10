package com.fitfolio.core.database.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fitfolio.core.database.FitFolioDatabase
import com.fitfolio.core.database.FitFolioDatabaseManager
import com.fitfolio.core.database.backup.BackupRestoreManager
import com.fitfolio.core.database.repository.RoomWardrobeRepository
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideStoragePaths(@ApplicationContext context: Context): StoragePaths =
        StoragePaths.fromContext(context).apply { ensureDirectories() }

    @Provides
    @Singleton
    fun provideDatabaseManager(
        @ApplicationContext context: Context,
        storagePaths: StoragePaths,
    ): FitFolioDatabaseManager {
        val appContext = context.applicationContext
        return FitFolioDatabaseManager(
            storagePaths = storagePaths,
            databaseFactory = {
                Room.databaseBuilder(
                    appContext,
                    FitFolioDatabase::class.java,
                    storagePaths.databaseName,
                )
                    .addMigrations(
                        FitFolioDatabase.MIGRATION_1_2,
                        FitFolioDatabase.MIGRATION_2_3,
                        FitFolioDatabase.MIGRATION_3_4,
                        FitFolioDatabase.MIGRATION_4_5,
                        FitFolioDatabase.MIGRATION_5_6,
                    )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()
            },
            sqliteDriver = BundledSQLiteDriver(),
        )
    }

    @Provides
    @Singleton
    fun provideWardrobeRepository(
        databaseManager: FitFolioDatabaseManager,
    ): WardrobeRepository = RoomWardrobeRepository(databaseManager = databaseManager)

    @Provides
    @Singleton
    fun provideBackupRestoreManager(
        databaseManager: FitFolioDatabaseManager,
    ): BackupRestoreManager = BackupRestoreManager(databaseManager = databaseManager)
}
