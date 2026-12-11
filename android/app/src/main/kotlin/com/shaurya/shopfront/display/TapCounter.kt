package com.shaurya.shopfront.display

import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.db.TapBatchEntity
import com.shaurya.shopfront.data.db.TapCountEntity
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.TapCount
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** What tap counting and upload need from Room; a fake in tests. */
interface TapStore {
    suspend fun addTap(productId: String, day: String, n: Int)
    /** In ONE transaction: read the rows of days before [today] (`YYYY-MM-DD`), save them as batches, delete them. */
    suspend fun freezePast(today: String, nowMs: Long, newKey: () -> String)
    suspend fun batches(): List<TapBatchEntity>
    suspend fun drop(batchKey: String)
}

class RoomTapStore @Inject constructor(private val misc: MiscDao) : TapStore {
    override suspend fun addTap(productId: String, day: String, n: Int) = misc.addTap(productId, day, n)
    override suspend fun batches() = misc.allTapBatches()
    override suspend fun freezePast(today: String, nowMs: Long, newKey: () -> String) = misc.freezeTapBatches(today, nowMs, newKey)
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

/** At most this many rows per batch (the server allows 1000; ruled 500). */
const val TAP_BATCH = 500

/** Slices [rows] into batches of at most [TAP_BATCH], each with its own key and its exact rows as the payload. Never empty. */
fun planTapBatches(rows: List<TapCountEntity>, nowMs: Long, newKey: () -> String): List<Pair<TapBatchEntity, List<TapCountEntity>>> =
    rows.chunked(TAP_BATCH).map { chunk ->
        val payload = ApiJson.encodeToString(chunk.map { TapCount(it.productId, it.day, it.count) })
        TapBatchEntity(newKey(), payload, nowMs) to chunk
    }
