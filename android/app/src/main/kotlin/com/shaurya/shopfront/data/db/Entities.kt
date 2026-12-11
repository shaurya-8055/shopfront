package com.shaurya.shopfront.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

// Server row mirrors. No foreign keys: the feed orders rows by latest change, so a product can
// arrive before its category. Tombstones are stored (deleted = 1) and filtered in every query.

@Entity(tableName = "category")
data class CategoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "name_en") val nameEn: String,
    @ColumnInfo(name = "name_hi") val nameHi: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "display_style") val displayStyle: String,
    @ColumnInfo(name = "is_hidden") val isHidden: Boolean,
    val seq: Long,
    val deleted: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
    @ColumnInfo(name = "updated_by_name") val updatedByName: String?,
)

@Entity(
    tableName = "product",
    indices = [Index("category_id", "name_en"), Index("name_en"), Index("barcode")],
)
data class ProductEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "name_en", collate = ColumnInfo.NOCASE) val nameEn: String,
    @ColumnInfo(name = "name_hi") val nameHi: String?,
    @ColumnInfo(name = "search_aliases") val searchAliases: String?,
    @ColumnInfo(name = "price_paise") val pricePaise: Long,
    val unit: String,
    @ColumnInfo(name = "pack_size") val packSize: String?,
    @ColumnInfo(name = "mrp_paise") val mrpPaise: Long?,
    val barcode: String?,
    @ColumnInfo(name = "stock_qty") val stockQty: Int?,
    @ColumnInfo(name = "is_featured") val isFeatured: Boolean,
    @ColumnInfo(name = "is_hidden") val isHidden: Boolean,
    val seq: Long,
    val deleted: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
    @ColumnInfo(name = "updated_by_name") val updatedByName: String?,
)

@Entity(tableName = "photo", indices = [Index("product_id")])
data class PhotoEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "product_id") val productId: String,
    val position: Int,
    @ColumnInfo(name = "sha_thumb") val shaThumb: String,
    @ColumnInfo(name = "sha_medium") val shaMedium: String,
    @ColumnInfo(name = "sha_full") val shaFull: String,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "created_at") val createdAt: String,
    val seq: Long,
    val deleted: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
)

// NEVER VACUUM without then running INSERT INTO product_fts(product_fts) VALUES('rebuild'): rowids may change.
// External-content FTS: joins on the implicit rowid of `product` (its String PK doesn't change that).
@Fts4(contentEntity = ProductEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "product_fts")
data class ProductFts(
    @ColumnInfo(name = "name_en") val nameEn: String,
    @ColumnInfo(name = "name_hi") val nameHi: String?,
    @ColumnInfo(name = "search_aliases") val searchAliases: String?,
)

@Entity(tableName = "outbox", indices = [Index("op_id", unique = true)])
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "local_seq") val localSeq: Long = 0,
    @ColumnInfo(name = "op_id") val opId: String,
    val type: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "product_id") val productId: String?,
    val payload: String,
    val attempts: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Who queued it. Idempotency keys are per actor (rule 17): another actor's entries are never sent. */
    @ColumnInfo(name = "actor_id") val actorId: String? = null,
)

@Entity(tableName = "attention", indices = [Index("entity_id")])
data class AttentionEntity(
    @PrimaryKey @ColumnInfo(name = "op_id") val opId: String,
    val type: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "product_id") val productId: String?,
    val reason: String,
    val details: String,
    /** The original op JSON, so a retry or "set mine" can be rebuilt. */
    val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "actor_id") val actorId: String? = null,
)

@Entity(tableName = "tap_count", primaryKeys = ["product_id", "day"])
data class TapCountEntity(
    @ColumnInfo(name = "product_id") val productId: String,
    val day: String,
    val count: Int,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 0,
    val cursor: Long,
    @ColumnInfo(name = "last_success_at") val lastSuccessAt: Long?,
)

@Entity(tableName = "cutout_metric")
data class CutoutMetricEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val millis: Long,
    @ColumnInfo(name = "touched_up") val touchedUp: Boolean,
    val failed: Boolean,
    val at: Long,
)

/** One persisted tap upload batch (C1): rows and key survive until a 2xx. [payload] = JSON list of {product_id, day, count}. */
@Entity(tableName = "tap_batch")
data class TapBatchEntity(
    @PrimaryKey @ColumnInfo(name = "batch_key") val batchKey: String,
    val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Feed row skipped while an op was pending (C3); re-applied later. */
@Entity(tableName = "deferred_change", primaryKeys = ["kind", "entity_id"])
data class DeferredChangeEntity(
    val kind: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    val seq: Long,
    val json: String,
)

/** Local list of this phone's bulk price changes (C7). */
@Entity(tableName = "bulk_history")
data class BulkHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "bulk_id") val bulkId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "category_name") val categoryName: String,
    val summary: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

data class ProductWithCover(
    @Embedded val product: ProductEntity,
    @ColumnInfo(name = "cover_thumb") val coverThumb: String?,
    @ColumnInfo(name = "cover_medium") val coverMedium: String?,
)

data class ProductWithPhotos(val product: ProductEntity, val photos: List<PhotoEntity>)

data class PhotoShas(
    @ColumnInfo(name = "sha_thumb") val shaThumb: String,
    @ColumnInfo(name = "sha_medium") val shaMedium: String,
)
