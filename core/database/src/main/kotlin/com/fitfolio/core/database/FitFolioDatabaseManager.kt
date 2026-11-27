package com.fitfolio.core.database

import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fitfolio.core.database.storage.StoragePaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Manages the active [FitFolioDatabase] instance so WAL checkpoints, atomic restore swaps,
 * and Flow re-subscription after restore execute safely without stale closed-DB handles.
 */
class FitFolioDatabaseManager(
    val storagePaths: StoragePaths,
    private val databaseFactory: () -> FitFolioDatabase,
    val sqliteDriver: SQLiteDriver = BundledSQLiteDriver(),
) {
    private val instanceLock = Any()
    private val lifecycleMutex = Mutex()

    @Volatile
    private var database: FitFolioDatabase? = null

    private val _generation = MutableStateFlow(0L)
    val generation: StateFlow<Long> = _generation.asStateFlow()

    fun currentDatabase(): FitFolioDatabase {
        database?.let { return it }
        return synchronized(instanceLock) {
            database ?: databaseFactory().also { database = it }
        }
    }

    /**
     * Flushes SQLite WAL frames into the main database file while holding the exclusive
     * database lifecycle lock and writer connection so [block] observes a consistent snapshot.
     * If `PRAGMA wal_checkpoint(TRUNCATE)` reports `busy != 0` or incomplete frames
     * (`checkpointed < log`), cleanly closes and reopens the database around [block] so all
     * WAL frames are flushed to disk before copying.
     */
    suspend fun <T> withCheckpointLock(block: suspend () -> T): T =
        lifecycleMutex.withLock {
            val db = currentDatabase()
            var needsCloseFallback = false
            val result = db.useWriterConnection { connection ->
                val checkpointComplete = connection.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { statement ->
                    if (!statement.step()) {
                        false
                    } else {
                        val busy = statement.getLong(0)
                        val logPages = statement.getLong(1)
                        val checkpointedPages = statement.getLong(2)
                        busy == 0L && checkpointedPages >= logPages
                    }
                }
                if (checkpointComplete) {
                    block()
                } else {
                    needsCloseFallback = true
                    null
                }
            }
            if (!needsCloseFallback) {
                @Suppress("UNCHECKED_CAST")
                return@withLock result as T
            }

            synchronized(instanceLock) {
                database?.close()
                database = null
            }
            try {
                block()
            } finally {
                synchronized(instanceLock) {
                    if (database == null) {
                        database = databaseFactory()
                    }
                }
                _generation.value = _generation.value + 1L
            }
        }

    /**
     * Closes the active [FitFolioDatabase], executes [block] (such as an atomic file swap),
     * reopens the database, and advances [generation] so reactive collectors re-bind cleanly.
     */
    suspend fun <T> withExclusiveDatabaseReset(block: suspend () -> T): T =
        lifecycleMutex.withLock {
            synchronized(instanceLock) {
                database?.close()
                database = null
            }
            try {
                block()
            } finally {
                synchronized(instanceLock) {
                    if (database == null) {
                        database = databaseFactory()
                    }
                }
                _generation.value = _generation.value + 1L
            }
        }

    fun close() {
        synchronized(instanceLock) {
            database?.close()
            database = null
        }
    }
}
