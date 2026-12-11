package com.shaurya.shopfront.sync

import android.util.Log
import androidx.room.withTransaction
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.DeferredChangeEntity
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.SyncStateEntity
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.ChangeRow
import com.shaurya.shopfront.data.net.ChangesPage
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject

/**
 * Writes feed rows into Room. Rules:
 *  - unknown kinds and malformed rows are skipped (the cursor still moves);
 *  - a row whose entity has a pending outbox op is kept in `deferred_change`, not applied (C3);
 *  - a row older than the local one never overwrites it (a write response may be newer than the feed);
 *  - tombstones are stored as `deleted = true`.
 */
class ChangeApplier @Inject constructor(private val db: AppDatabase) {
    private val catalog = db.catalogDao()
    private val outbox = db.outboxDao()
    private val misc = db.miscDao()

    /** One transaction: rows, deferrals and the cursor commit together. Returns rows applied. */
    suspend fun apply(page: ChangesPage): Int = db.withTransaction {
        val n = write(page.changes, outbox.pendingEntityIds())
        val old = misc.syncState()
        misc.setSyncState(SyncStateEntity(0, page.next, old?.lastSuccessAt))
        n
    }

    /** Re-applies deferred rows whose entity no longer has a pending op, then drops them. Returns rows applied. */
    suspend fun applyDeferred(): Int = db.withTransaction {
        val pending = outbox.pendingEntityIds()
        val ready = misc.allDeferred().filter { it.entityId !in pending }
        val rows = ready.mapNotNull { d ->
            runCatching { ChangeRow(d.kind, d.seq, ApiJson.parseToJsonElement(d.json)) }.getOrNull()
        }
        val n = write(rows, emptySet())
        ready.forEach { misc.deleteDeferred(it.kind, it.entityId) }
        n
    }

    private suspend fun write(rows: List<ChangeRow>, pending: Set<String>): Int {
        val cats = ArrayList<CategoryEntity>()
        val prods = ArrayList<ProductEntity>()
        val photos = ArrayList<PhotoEntity>()
        var changed = 0
        for (row in rows) {
            val r = when (row.kind) {
                "category" -> row.category()?.let { d ->
                    take(row, d.id, d.seq, pending) { catalog.categorySeq(d.id) }.also { if (it >= 0) cats += d.toEntity() }
                } ?: malformed(row)
                "product" -> row.product()?.let { d ->
                    take(row, d.id, d.seq, pending) { catalog.productSeq(d.id) }.also { if (it >= 0) prods += d.toEntity() }
                } ?: malformed(row)
                "photo" -> row.photo()?.let { d ->
                    take(row, d.id, d.seq, pending) { catalog.photoSeq(d.id) }.also { if (it >= 0) photos += d.toEntity() }
                } ?: malformed(row)
                else -> -1 // unknown kind: ignore
            }
            if (r > 0) changed++
        }
        catalog.upsertCategories(cats)
        catalog.upsertProducts(prods)
        catalog.upsertPhotos(photos)
        return changed
    }

    private fun malformed(row: ChangeRow): Int {
        Log.w("ChangeApplier", "skipping malformed ${row.kind} row, seq=${row.seq}, id=${(row.data as? JsonObject)?.get("id")}")
        return -1
    }

    /**
     * -1: don't write (parked as deferred). 0: write, but it is a replay (same seq). 1: write, a real change
     * (no local row, or a strictly newer seq). A row older than the local one is not written (-1).
     */
    private suspend fun take(row: ChangeRow, id: String, seq: Long, pending: Set<String>, localSeq: suspend () -> Long?): Int {
        if (id in pending) {
            misc.upsertDeferred(DeferredChangeEntity(row.kind, id, row.seq, row.data.toString()))
            return -1
        }
        val local = localSeq()
        return when {
            local == null || local < seq -> 1
            local == seq -> 0
            else -> -1
        }
    }
}

internal fun com.shaurya.shopfront.data.net.CategoryDto.toEntity() = CategoryEntity(
    id, nameEn, nameHi, sortOrder, displayStyle, isHidden, seq, deleted, updatedAt, updatedBy, updatedByName,
)

internal fun com.shaurya.shopfront.data.net.ProductDto.toEntity() = ProductEntity(
    id, categoryId, nameEn, nameHi, searchAliases, pricePaise, unit, packSize, mrpPaise, barcode, stockQty,
    isFeatured, isHidden, seq, deleted, updatedAt, updatedBy, updatedByName,
)

internal fun com.shaurya.shopfront.data.net.PhotoDto.toEntity() = PhotoEntity(
    id, productId, position, shaThumb, shaMedium, shaFull, width, height, createdAt, seq, deleted, updatedAt, updatedBy,
)
