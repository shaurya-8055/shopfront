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

    @Query("SELECT * FROM attention WHERE op_id = :opId") abstract suspend fun attentionOne(opId: String): AttentionEntity?
    @Query("SELECT * FROM attention ORDER BY created_at") abstract suspend fun attentionList(): List<AttentionEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun foreignQueuedCount(actor: String): Int
    @Query("SELECT COUNT(*) FROM attention WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun foreignAttentionCount(actor: String): Int
    @Query("SELECT * FROM outbox WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun foreignQueued(actor: String): List<OutboxEntity>
    @Query("SELECT * FROM attention WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun foreignAttention(actor: String): List<AttentionEntity>
    @Query("DELETE FROM outbox WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun deleteForeignQueued(actor: String)
    @Query("DELETE FROM attention WHERE actor_id IS NULL OR actor_id != :actor") abstract suspend fun deleteForeignAttention(actor: String)

    /** Drops every queued op and attention row that names [id] (a discarded CreateProduct). */
    @Query("DELETE FROM outbox WHERE entity_id = :id OR product_id = :id") abstract suspend fun dropQueued(id: String)
    @Query("DELETE FROM attention WHERE entity_id = :id OR product_id = :id") abstract suspend fun dropAttention(id: String)

    /** How many places still name this photo file: queue, attention list, or a live photo row. 0 means safe to delete. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM outbox WHERE payload LIKE '%' || :sha || '%') + " +
            "(SELECT COUNT(*) FROM attention WHERE payload LIKE '%' || :sha || '%') + " +
            "(SELECT COUNT(*) FROM photo WHERE deleted = 0 AND (sha_thumb = :sha OR sha_medium = :sha OR sha_full = :sha))"
    )
    abstract suspend fun shaRefs(sha: String): Int
}
