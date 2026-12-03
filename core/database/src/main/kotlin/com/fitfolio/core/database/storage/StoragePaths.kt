package com.fitfolio.core.database.storage

import android.content.Context
import java.io.File

/**
 * App-private filesystem layout for FitFolio persistence, cutouts, and temporary staging.
 * Never touches shared external storage.
 */
data class StoragePaths(
    val filesDir: File,
    val databasesDir: File,
    val cacheDir: File,
    val noBackupFilesDir: File,
    val databaseName: String = DEFAULT_DATABASE_NAME,
) {
    val cutoutsDir: File
        get() = File(filesDir, CUTOUTS_DIR_NAME)

    val wishlistDir: File
        get() = File(filesDir, WISHLIST_DIR_NAME)

    val modelsDir: File
        get() = File(noBackupFilesDir, MODELS_DIR_NAME)

    val cameraTempDir: File
        get() = File(cacheDir, CAMERA_TEMP_DIR_NAME)

    val restoreStagingRoot: File
        get() = File(cacheDir, RESTORE_STAGING_DIR_NAME)

    val databaseFile: File
        get() = File(databasesDir, databaseName)

    fun ensureDirectories() {
        cutoutsDir.mkdirs()
        wishlistDir.mkdirs()
        modelsDir.mkdirs()
        databasesDir.mkdirs()
        cameraTempDir.mkdirs()
        restoreStagingRoot.mkdirs()
    }

    companion object {
        const val DEFAULT_DATABASE_NAME = "fitfolio.db"
        const val CUTOUTS_DIR_NAME = "cutouts"
        const val WISHLIST_DIR_NAME = "wishlist"
        const val MODELS_DIR_NAME = "models"
        const val CAMERA_TEMP_DIR_NAME = "camera_temp"
        const val RESTORE_STAGING_DIR_NAME = "restore_staging"

        fun cutoutsDir(context: Context): File =
            File(context.applicationContext.filesDir, CUTOUTS_DIR_NAME)

        fun wishlistDir(context: Context): File =
            File(context.applicationContext.filesDir, WISHLIST_DIR_NAME)

        fun fromContext(context: Context, databaseName: String = DEFAULT_DATABASE_NAME): StoragePaths {
            val appContext = context.applicationContext
            val dbFile = appContext.getDatabasePath(databaseName)
            val dbDir = dbFile.parentFile ?: File(appContext.dataDir, "databases")
            return StoragePaths(
                filesDir = appContext.filesDir,
                databasesDir = dbDir,
                cacheDir = appContext.cacheDir,
                noBackupFilesDir = appContext.noBackupFilesDir,
                databaseName = databaseName,
            )
        }
    }
}
