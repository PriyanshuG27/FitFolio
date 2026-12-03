package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.StoreWishlistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StoreWishlistDao {
    @Query("SELECT * FROM store_wishlist ORDER BY added_epoch_ms DESC")
    fun observeAll(): Flow<List<StoreWishlistEntity>>

    @Query("SELECT * FROM store_wishlist ORDER BY added_epoch_ms DESC")
    suspend fun getAll(): List<StoreWishlistEntity>

    @Query("SELECT * FROM store_wishlist WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StoreWishlistEntity?

    @Upsert
    suspend fun upsert(entity: StoreWishlistEntity)

    @Query("DELETE FROM store_wishlist WHERE id = :id")
    suspend fun deleteById(id: String)
}
