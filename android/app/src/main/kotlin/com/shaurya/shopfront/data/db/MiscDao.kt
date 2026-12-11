package com.shaurya.shopfront.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class MiscDao {
    // tap upload batches (C1)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertTapBatch(row: TapBatchEntity)
    @Query("SELECT * FROM tap_batch ORDER BY created_at") abstract suspend fun allTapBatches(): List<TapBatchEntity>
    @Query("DELETE FROM tap_batch WHERE batch_key = :batchKey") abstract suspend fun deleteTapBatch(batchKey: String)

    // deferred feed rows (C3): keep the higher seq only. No ON CONFLICT DO UPDATE: API 29 has SQLite 3.22.
    @Query("INSERT OR IGNORE INTO deferred_change (kind, entity_id, seq, json) VALUES (:kind, :entityId, :seq, :json)")
    protected abstract suspend fun insertDeferredIgnore(kind: String, entityId: String, seq: Long, json: String)

    @Query("UPDATE deferred_change SET seq = :seq, json = :json WHERE kind = :kind AND entity_id = :entityId AND seq < :seq")
    protected abstract suspend fun raiseDeferred(kind: String, entityId: String, seq: Long, json: String)

    @Transaction
    open suspend fun upsertDeferred(row: DeferredChangeEntity) {
        insertDeferredIgnore(row.kind, row.entityId, row.seq, row.json)
        raiseDeferred(row.kind, row.entityId, row.seq, row.json)
    }

    @Query("SELECT * FROM deferred_change WHERE entity_id IN (:entityIds)")
    abstract suspend fun deferredFor(entityIds: List<String>): List<DeferredChangeEntity>

    @Query("DELETE FROM deferred_change WHERE kind = :kind AND entity_id = :entityId")
    abstract suspend fun deleteDeferred(kind: String, entityId: String)

    @Query("SELECT * FROM deferred_change ORDER BY seq")
    abstract suspend fun allDeferred(): List<DeferredChangeEntity>

    // bulk history (C7)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertBulk(row: BulkHistoryEntity)
    @Query("SELECT * FROM bulk_history WHERE created_at >= :since ORDER BY created_at DESC")
    abstract fun recentBulks(since: Long): Flow<List<BulkHistoryEntity>>
    @Query("DELETE FROM bulk_history WHERE created_at < :before") abstract suspend fun purgeBulks(before: Long)
    @Query("DELETE FROM bulk_history WHERE bulk_id = :bulkId") abstract suspend fun deleteBulk(bulkId: String)

    // sync state
    @Query("SELECT * FROM sync_state WHERE id = 0") abstract suspend fun syncState(): SyncStateEntity?
    @Query("SELECT * FROM sync_state WHERE id = 0") abstract fun syncStateFlow(): Flow<SyncStateEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun setSyncState(row: SyncStateEntity)

    // never touches the cursor: that moves only inside the page transaction
    @Query("UPDATE sync_state SET last_success_at = :at WHERE id = 0")
    abstract suspend fun setLastSuccess(at: Long)

    // tap counts
    @Query("INSERT OR IGNORE INTO tap_count (product_id, day, count) VALUES (:productId, :day, 0)")
    protected abstract suspend fun insertTapZero(productId: String, day: String)

    @Query("UPDATE tap_count SET count = count + :n WHERE product_id = :productId AND day = :day")
    protected abstract suspend fun bumpTap(productId: String, day: String, n: Int)

    @Transaction
    open suspend fun addTap(productId: String, day: String, n: Int) {
        insertTapZero(productId, day)
        bumpTap(productId, day, n)
    }
    @Query("SELECT * FROM tap_count") abstract suspend fun tapCounts(): List<TapCountEntity>
    @Query("SELECT * FROM tap_count WHERE day < :today ORDER BY day, product_id")
    abstract suspend fun tapCountsBefore(today: String): List<TapCountEntity>
    @Query("DELETE FROM tap_count WHERE product_id = :productId AND day = :day")
    protected abstract suspend fun deleteTapCount(productId: String, day: String)

    /** Read, save as batches and delete in one transaction: a tap committing meanwhile is never lost (C1). */
    @Transaction
    open suspend fun freezeTapBatches(today: String, nowMs: Long, newKey: () -> String) {
        for ((batch, rows) in com.shaurya.shopfront.display.planTapBatches(tapCountsBefore(today), nowMs, newKey)) {
            insertTapBatch(batch)
            rows.forEach { deleteTapCount(it.productId, it.day) }
        }
    }

    // cutout metrics
    @Insert abstract suspend fun insertCutout(row: CutoutMetricEntity): Long
    @Query("UPDATE cutout_metric SET touched_up = 1 WHERE id = :id") abstract suspend fun markCutoutTouchedUp(id: Long)
    @Query("SELECT * FROM cutout_metric ORDER BY id") abstract suspend fun cutoutMetrics(): List<CutoutMetricEntity>
}
