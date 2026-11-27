package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.ItemPairEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemPairDao {
    @Query("SELECT * FROM item_pair_graph ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ItemPairEntity>>

    @Query("SELECT * FROM item_pair_graph")
    suspend fun getAll(): List<ItemPairEntity>

    @Query("SELECT * FROM item_pair_graph WHERE item_a_id = :itemAId AND item_b_id = :itemBId LIMIT 1")
    suspend fun getPair(itemAId: String, itemBId: String): ItemPairEntity?

    @Query("SELECT * FROM item_pair_graph WHERE item_a_id IN (:ids) AND item_b_id IN (:ids)")
    suspend fun getPairsForIds(ids: List<String>): List<ItemPairEntity>

    @Upsert
    suspend fun upsert(entity: ItemPairEntity)

    @Upsert
    suspend fun upsertAll(entities: List<ItemPairEntity>)

    @Query("DELETE FROM item_pair_graph WHERE item_a_id = :garmentId OR item_b_id = :garmentId")
    suspend fun deleteForGarment(garmentId: String)
}
