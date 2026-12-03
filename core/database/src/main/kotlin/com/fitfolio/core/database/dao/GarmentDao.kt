package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.GarmentEmbeddingRow
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.GarmentRow
import kotlinx.coroutines.flow.Flow

private const val GARMENT_ROW_COLUMNS =
    "id, name, image_cutout_path, slot, subcategory, primary_color, secondary_color, " +
        "lightness_tier, is_neutral, is_denim, formality, is_versatile_bridge, fit, pattern, " +
        "fabric, warmth, rain_sensitive, lanes_bitmask, stock_count, wears_since_wash, " +
        "wear_limit, cooldown_until_epoch, is_available, total_wears, created_at, " +
        "mannequin_offset_x, mannequin_offset_y, mannequin_scale, mannequin_rotation_deg, is_draft"

@Dao
interface GarmentDao {
    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE is_draft = 0 ORDER BY created_at DESC")
    fun observeAllRows(): Flow<List<GarmentRow>>

    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE is_draft = 0 ORDER BY created_at DESC")
    suspend fun getAllRows(): List<GarmentRow>

    @Query(
        "SELECT $GARMENT_ROW_COLUMNS FROM garments " +
            "WHERE is_draft = 0 AND is_available = 1 AND cooldown_until_epoch <= :nowEpochMs " +
            "ORDER BY created_at DESC",
    )
    fun observeAvailableRows(nowEpochMs: Long): Flow<List<GarmentRow>>

    @Query(
        "SELECT $GARMENT_ROW_COLUMNS FROM garments " +
            "WHERE is_draft = 0 AND is_available = 1 AND cooldown_until_epoch <= :nowEpochMs " +
            "ORDER BY created_at DESC",
    )
    suspend fun getAvailableRows(nowEpochMs: Long): List<GarmentRow>

    @Query("SELECT COUNT(*) FROM garments WHERE is_draft = 0")
    fun observeActiveGarmentCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM garments WHERE is_draft = 0")
    suspend fun getActiveGarmentCount(): Int

    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE is_draft = 1 ORDER BY created_at DESC")
    fun observeDraftRows(): Flow<List<GarmentRow>>

    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE is_draft = 1 ORDER BY created_at DESC")
    suspend fun getDraftRows(): List<GarmentRow>

    @Query("UPDATE garments SET is_draft = 0 WHERE id IN (:ids)")
    suspend fun confirmDrafts(ids: List<String>)

    @Query("DELETE FROM garments WHERE id = :id AND is_draft = 1")
    suspend fun deleteDraftById(id: String)

    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE id IN (:ids)")
    suspend fun getRowsByIds(ids: List<String>): List<GarmentRow>

    @Query("SELECT * FROM garments WHERE id IN (:ids)")
    suspend fun getEntitiesByIds(ids: List<String>): List<GarmentEntity>

    @Query("SELECT $GARMENT_ROW_COLUMNS FROM garments WHERE id = :id LIMIT 1")
    suspend fun getRowById(id: String): GarmentRow?

    @Query("SELECT * FROM garments WHERE id = :id LIMIT 1")
    suspend fun getEntityById(id: String): GarmentEntity?

    @Query("SELECT embedding_fp16 FROM garments WHERE id = :id LIMIT 1")
    suspend fun getEmbedding(id: String): ByteArray?

    @Query("SELECT id, embedding_fp16 FROM garments WHERE embedding_fp16 IS NOT NULL AND is_draft = 0")
    suspend fun getAllEmbeddings(): List<GarmentEmbeddingRow>

    @Upsert
    suspend fun upsert(entity: GarmentEntity)

    @Upsert
    suspend fun upsertAll(entities: List<GarmentEntity>)

    @Query("UPDATE garments SET embedding_fp16 = :embeddingFp16 WHERE id = :id")
    suspend fun updateEmbedding(id: String, embeddingFp16: ByteArray?)

    @Query("UPDATE garments SET stock_count = :stockCount WHERE id = :id")
    suspend fun updateStockCount(id: String, stockCount: Int)

    @Query("UPDATE garments SET wears_since_wash = 0, cooldown_until_epoch = 0, is_available = 1 WHERE id = :id")
    suspend fun markCleanNow(id: String)

    @Query("UPDATE garments SET wears_since_wash = 0, cooldown_until_epoch = 0, is_available = 1 WHERE is_draft = 0")
    suspend fun markDidLaundry()

    @Query(
        "UPDATE garments SET wears_since_wash = 0, cooldown_until_epoch = 0 " +
            "WHERE cooldown_until_epoch > 0 AND cooldown_until_epoch <= :nowEpochMs",
    )
    suspend fun expireFinishedCooldowns(nowEpochMs: Long)

    @Query("DELETE FROM garments WHERE id = :id")
    suspend fun deleteById(id: String)
}
