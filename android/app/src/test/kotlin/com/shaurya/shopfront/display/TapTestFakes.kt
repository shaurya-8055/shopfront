package com.shaurya.shopfront.display

import com.shaurya.shopfront.data.db.TapBatchEntity
import com.shaurya.shopfront.data.db.TapCountEntity

class FakeTapStore : TapStore {
    val counts = mutableMapOf<Pair<String, String>, Int>()
    val saved = mutableListOf<TapBatchEntity>()
    override suspend fun addTap(productId: String, day: String, n: Int) {
        counts.merge(productId to day, n, Int::plus)
    }
    override suspend fun freezePast(today: String, nowMs: Long, newKey: () -> String) {
        val rows = counts.filterKeys { it.second < today }.map { (k, v) -> TapCountEntity(k.first, k.second, v) }.sortedBy { it.day + it.productId }
        for ((batch, chunk) in planTapBatches(rows, nowMs, newKey)) {
            saved += batch
            chunk.forEach { counts.remove(it.productId to it.day) }
        }
    }
    override suspend fun batches() = saved.toList()
    override suspend fun drop(batchKey: String) { saved.removeAll { it.batchKey == batchKey } }
}
