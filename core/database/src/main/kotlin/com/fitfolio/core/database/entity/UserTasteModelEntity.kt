package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * Room 3 singleton representation of the `user_taste_model` table storing the
 * on-device 48-dimensional LinUCB contextual bandit state.
 */
@Entity(tableName = "user_taste_model")
data class UserTasteModelEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "theta_blob")
    val thetaBlob: ByteArray,
    @ColumnInfo(name = "cov_inv_blob")
    val covInvBlob: ByteArray,
    @ColumnInfo(name = "update_count", defaultValue = "0")
    val updateCount: Int = 0,
    @ColumnInfo(name = "updated_at")
    val updatedAtEpochMs: Long,
) {
    init {
        require(id == SINGLETON_ID) {
            "UserTasteModelEntity must use singleton id = $SINGLETON_ID, got $id"
        }
        require(updateCount >= 0) {
            "updateCount must be >= 0, got $updateCount"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UserTasteModelEntity) return false
        return id == other.id &&
            thetaBlob.contentEquals(other.thetaBlob) &&
            covInvBlob.contentEquals(other.covInvBlob) &&
            updateCount == other.updateCount &&
            updatedAtEpochMs == other.updatedAtEpochMs
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + thetaBlob.contentHashCode()
        result = 31 * result + covInvBlob.contentHashCode()
        result = 31 * result + updateCount
        result = 31 * result + updatedAtEpochMs.hashCode()
        return result
    }

    companion object {
        const val SINGLETON_ID = 1
    }
}
