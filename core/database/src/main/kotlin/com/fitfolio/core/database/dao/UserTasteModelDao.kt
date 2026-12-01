package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.UserTasteModelEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserTasteModelDao {
    @Query("SELECT * FROM user_taste_model WHERE id = ${UserTasteModelEntity.SINGLETON_ID} LIMIT 1")
    fun observeState(): Flow<UserTasteModelEntity?>

    @Query("SELECT * FROM user_taste_model WHERE id = ${UserTasteModelEntity.SINGLETON_ID} LIMIT 1")
    suspend fun getState(): UserTasteModelEntity?

    @Upsert
    suspend fun upsert(entity: UserTasteModelEntity)

    @Query("DELETE FROM user_taste_model")
    suspend fun deleteAll()
}
