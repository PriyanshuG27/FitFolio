package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.UserColorProfileEntity
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import kotlinx.coroutines.flow.Flow

@Dao
interface UserColorProfileDao {
    @Query("SELECT * FROM user_color_profile")
    fun observeAll(): Flow<List<UserColorProfileEntity>>

    @Query("SELECT * FROM user_color_profile")
    suspend fun getAll(): List<UserColorProfileEntity>

    @Query("SELECT * FROM user_color_profile WHERE color_bucket = :bucket LIMIT 1")
    suspend fun getByColor(bucket: ColorBucket): UserColorProfileEntity?

    @Query("SELECT * FROM user_color_profile WHERE source = :source")
    suspend fun getBySource(source: ColorProfileSource): List<UserColorProfileEntity>

    @Upsert
    suspend fun upsert(entity: UserColorProfileEntity)

    @Upsert
    suspend fun upsertAll(entities: List<UserColorProfileEntity>)

    @Query("DELETE FROM user_color_profile WHERE source = :source")
    suspend fun deleteBySource(source: ColorProfileSource)

    @Query("DELETE FROM user_color_profile WHERE color_bucket = :bucket")
    suspend fun deleteByBucket(bucket: ColorBucket)

    @Query("DELETE FROM user_color_profile")
    suspend fun deleteAll()
}
