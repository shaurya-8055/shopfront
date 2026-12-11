package com.shaurya.shopfront.display

import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.db.TapBatchEntity
import com.shaurya.shopfront.data.db.TapCountEntity
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** What tap counting and upload need from Room; a fake in tests. */
interface TapStore {
    suspend fun addTap(productId: String, day: String, n: Int)
    /** Count rows for days strictly before [today] (`YYYY-MM-DD`). Those days can no longer change. */
    suspend fun pastRows(today: String): List<TapCountEntity>
    suspend fun batches(): List<TapBatchEntity>
    /** Atomically: save [batch] and delete exactly [rows]. */
    suspend fun freeze(batch: TapBatchEntity, rows: List<TapCountEntity>)
    suspend fun drop(batchKey: String)
}

class RoomTapStore @Inject constructor(private val misc: MiscDao) : TapStore {
    override suspend fun addTap(productId: String, day: String, n: Int) = misc.addTap(productId, day, n)
    override suspend fun pastRows(today: String) = misc.tapCountsBefore(today)
    override suspend fun batches() = misc.allTapBatches()
    override suspend fun freeze(batch: TapBatchEntity, rows: List<TapCountEntity>) = misc.freezeTapBatch(batch, rows)
    override suspend fun drop(batchKey: String) = misc.deleteTapBatch(batchKey)
}

/** Counts a product tap against the IST day of [now]. */
@Singleton
class TapCounter(private val store: TapStore) {
    @Inject constructor(store: RoomTapStore) : this(store as TapStore)

    suspend fun record(productId: String, now: Instant) = store.addTap(productId, istDay(now), 1)
}

/** `YYYY-MM-DD` in the shop's time zone. */
fun istDay(now: Instant): String = now.atZone(IST).toLocalDate().toString()
