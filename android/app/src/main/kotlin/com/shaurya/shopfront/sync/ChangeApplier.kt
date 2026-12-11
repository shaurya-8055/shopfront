package com.shaurya.shopfront.sync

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
        for (row in rows) {
            when (row.kind) {
                "category" -> row.category()?.let { d ->
                    if (take(row, d.id, d.seq, pending) { catalog.categorySeq(d.id) }) cats += d.toEntity()
                }
                "product" -> row.product()?.let { d ->
                    if (take(row, d.id, d.seq, pending) { catalog.productSeq(d.id) }) prods += d.toEntity()
                }
                "photo" -> row.photo()?.let { d ->
                    if (take(row, d.id, d.seq, pending) { catalog.photoSeq(d.id) }) photos += d.toEntity()
                }
            }
        }
        catalog.upsertCategories(cats)
        catalog.upsertProducts(prods)
        catalog.upsertPhotos(photos)
        return cats.size + prods.size + photos.size
    }

    /** True when the row should be written now. A pending entity is parked instead (higher seq wins). */
    private suspend fun take(row: ChangeRow, id: String, seq: Long, pending: Set<String>, localSeq: suspend () -> Long?): Boolean {
        if (id in pending) {
            misc.upsertDeferred(DeferredChangeEntity(row.kind, id, row.seq, row.data.toString()))
            return false
        }
        val local = localSeq()
        return local == null || local <= seq
    }
}

private fun com.shaurya.shopfront.data.net.CategoryDto.toEntity() = CategoryEntity(
    id, nameEn, nameHi, sortOrder, displayStyle, isHidden, seq, deleted, updatedAt, updatedBy, updatedByName,
)

private fun com.shaurya.shopfront.data.net.ProductDto.toEntity() = ProductEntity(
    id, categoryId, nameEn, nameHi, searchAliases, pricePaise, unit, packSize, mrpPaise, barcode, stockQty,
    isFeatured, isHidden, seq, deleted, updatedAt, updatedBy, updatedByName,
)

private fun com.shaurya.shopfront.data.net.PhotoDto.toEntity() = PhotoEntity(
    id, productId, position, shaThumb, shaMedium, shaFull, width, height, createdAt, seq, deleted, updatedAt, updatedBy,
)
