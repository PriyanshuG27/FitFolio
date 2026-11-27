package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity

/**
 * Room 3 representation of the `item_pair_graph` table (Doc 05 Section 3).
 * Enforces canonical lexicographical ordering `itemAId < itemBId`.
 */
@Entity(
    tableName = "item_pair_graph",
    primaryKeys = ["item_a_id", "item_b_id"],
)
data class ItemPairEntity(
    @ColumnInfo(name = "item_a_id")
    val itemAId: String,
    @ColumnInfo(name = "item_b_id")
    val itemBId: String,
    @ColumnInfo(name = "affinity_score", defaultValue = "0.0")
    val affinityScore: Double = 0.0,
    @ColumnInfo(name = "pair_wear_count", defaultValue = "0")
    val pairWearCount: Int = 0,
    @ColumnInfo(name = "vetoed", defaultValue = "0")
    val vetoed: Boolean = false,
    @ColumnInfo(name = "updated_at")
    val updatedAtEpochMs: Long,
) {
    init {
        require(itemAId.isNotBlank() && itemBId.isNotBlank()) {
            "Pair garment ids must not be blank"
        }
        require(itemAId < itemBId) {
            "ItemPairEntity requires canonical ordering itemAId < itemBId ($itemAId, $itemBId)"
        }
    }
}
