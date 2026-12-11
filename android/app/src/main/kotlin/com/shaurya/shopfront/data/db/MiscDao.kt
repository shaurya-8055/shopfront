package com.shaurya.shopfront.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
abstract class MiscDao {
    // tap upload batches (C1)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertTapBatch(row: TapBatchEntity)
    @Query("SELECT * FROM tap_batch ORDER BY created_at") abstract suspend fun allTapBatches(): List<TapBatchEntity>
    @Query("DELETE FROM tap_batch WHERE batch_key = :batchKey") abstract suspend fun deleteTapBatch(batchKey: String)

    // deferred feed rows (C3): keep the higher seq only
    @Query(
        "INSERT INTO deferred_change (kind, entity_id, seq, json) VALUES (:kind, :entityId, :seq, :json) " +
            "ON CONFLICT(kind, entity_id) DO UPDATE SET seq = excluded.seq, json = excluded.json " +
            "WHERE excluded.seq > deferred_change.seq",
    )
    protected abstract suspend fun upsertDeferred(kind: String, entityId: String, seq: Long, json: String)

    suspend fun upsertDeferred(row: DeferredChangeEntity) = upsertDeferred(row.kind, row.entityId, row.seq, row.json)

    @Query("SELECT * FROM deferred_change WHERE entity_id IN (:entityIds)")
    abstract suspend fun deferredFor(entityIds: List<String>): List<DeferredChangeEntity>

    @Query("DELETE FROM deferred_change WHERE kind = :kind AND entity_id = :entityId")
    abstract suspend fun deleteDeferred(kind: String, entityId: String)

    // bulk history (C7)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertBulk(row: BulkHistoryEntity)
    @Query("SELECT * FROM bulk_history WHERE created_at >= :since ORDER BY created_at DESC")
    abstract fun recentBulks(since: Long): Flow<List<BulkHistoryEntity>>
    @Query("DELETE FROM bulk_history WHERE bulk_id = :bulkId") abstract suspend fun deleteBulk(bulkId: String)

    // sync state
    @Query("SELECT * FROM sync_state WHERE id = 0") abstract suspend fun syncState(): SyncStateEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun setSyncState(row: SyncStateEntity)

    // tap counts
    @Query(
        "INSERT INTO tap_count (product_id, day, count) VALUES (:productId, :day, :n) " +
            "ON CONFLICT(product_id, day) DO UPDATE SET count = count + :n",
    )
    abstract suspend fun addTap(productId: String, day: String, n: Int)
    @Query("SELECT * FROM tap_count") abstract suspend fun tapCounts(): List<TapCountEntity>

    // cutout metrics
    @Insert abstract suspend fun insertCutout(row: CutoutMetricEntity)
    @Query("SELECT * FROM cutout_metric ORDER BY id") abstract suspend fun cutoutMetrics(): List<CutoutMetricEntity>
}
