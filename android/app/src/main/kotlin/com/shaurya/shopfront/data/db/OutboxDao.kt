package com.shaurya.shopfront.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
abstract class OutboxDao {
    @Insert abstract suspend fun insert(entry: OutboxEntity): Long

    @Query("SELECT * FROM outbox ORDER BY local_seq") abstract suspend fun pending(): List<OutboxEntity>
    @Query("DELETE FROM outbox WHERE op_id = :opId") abstract suspend fun delete(opId: String)
    @Query("UPDATE outbox SET attempts = attempts + 1 WHERE op_id = :opId") abstract suspend fun bumpAttempts(opId: String)

    @Query("SELECT entity_id FROM outbox UNION SELECT product_id FROM outbox WHERE product_id IS NOT NULL")
    protected abstract suspend fun pendingIds(): List<String>

    suspend fun pendingEntityIds(): Set<String> = pendingIds().toSet()

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) abstract suspend fun insertAttention(row: AttentionEntity)
    @Query("SELECT * FROM attention ORDER BY created_at") abstract fun attention(): Flow<List<AttentionEntity>>

    @Query("SELECT product_id FROM attention WHERE product_id IS NOT NULL")
    protected abstract suspend fun attentionIds(): List<String>

    @Query("SELECT entity_id FROM attention")
    protected abstract suspend fun attentionEntityIdList(): List<String>

    suspend fun attentionEntityIds(): Set<String> = attentionEntityIdList().toSet()

    suspend fun attentionProductIds(): Set<String> = attentionIds().toSet()

    @Query("DELETE FROM attention WHERE op_id = :opId") abstract suspend fun deleteAttention(opId: String)
}
