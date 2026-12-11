package com.shaurya.shopfront.data

import android.content.Context
import androidx.room.withTransaction
import com.shaurya.shopfront.camera.WebpEncoder
import com.shaurya.shopfront.core.Uuid7
import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.CreateProductBody
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.sync.AddPhoto
import com.shaurya.shopfront.sync.CreateProduct
import com.shaurya.shopfront.sync.DeleteProduct
import com.shaurya.shopfront.sync.OutboxOp
import com.shaurya.shopfront.sync.OutboxWorker
import com.shaurya.shopfront.sync.PatchProduct
import com.shaurya.shopfront.sync.RoomOutboxStore
import com.shaurya.shopfront.sync.SetPrice
import com.shaurya.shopfront.sync.UploadMedia
import com.shaurya.shopfront.sync.decodeOp
import com.shaurya.shopfront.sync.reissue
import com.shaurya.shopfront.sync.toEntry
import com.shaurya.shopfront.sync.toEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** The only write path for the UI: each call changes Room and queues its op in one transaction, then wakes the worker. */
@Singleton
class CatalogRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val api: Api,
    private val store: RoomOutboxStore,
) {
    private val catalog = db.catalogDao()
    private val outbox = db.outboxDao()

    private suspend fun <T> write(block: suspend () -> T): T =
        db.withTransaction { block() }.also { OutboxWorker.enqueue(context) }

    private suspend fun queue(op: OutboxOp) { outbox.insert(op.toEntry(Uuid7.next(), System.currentTimeMillis())) }

    private fun stamp() = Instant.now().toString()

    suspend fun createProduct(
        categoryId: String, nameEn: String, pricePaise: Long, unit: String? = null, nameHi: String? = null,
        searchAliases: String? = null, packSize: String? = null, mrpPaise: Long? = null, barcode: String? = null,
        stockQty: Int? = null, isFeatured: Boolean? = null, isHidden: Boolean? = null,
    ): String {
        val body = CreateProductBody(
            Uuid7.next(), categoryId, nameEn, pricePaise, unit, nameHi, searchAliases, packSize, mrpPaise,
            barcode, stockQty, isFeatured, isHidden,
        )
        write { catalog.upsertProducts(listOf(body.toLocal())); queue(CreateProduct(body)) }
        return body.id
    }

    /** [patch] uses server key names (`name_en`, `barcode`, ...); a null value clears the field. Never `price_paise`. */
    suspend fun patchProduct(id: String, patch: JsonObject) = write {
        val p = catalog.productById(id) ?: error("no product $id")
        catalog.upsertProducts(listOf(p.patched(patch)))
        queue(PatchProduct(id, patch))
    }

    suspend fun setPrice(id: String, newPaise: Long) = write {
        val p = catalog.productById(id) ?: error("no product $id")
        catalog.upsertProducts(listOf(p.copy(pricePaise = newPaise, updatedAt = stamp())))
        queue(SetPrice(id, newPaise, basePaise = p.pricePaise))
    }

    suspend fun deleteProduct(id: String) = write {
        val p = catalog.productById(id) ?: error("no product $id")
        catalog.upsertProducts(listOf(p.copy(deleted = true, updatedAt = stamp())))
        queue(DeleteProduct(id))
    }

    /** Per shot: 3 UploadMedia (thumb, medium, full) then 1 AddPhoto, so the queue order is the upload order. */
    suspend fun addPhotos(productId: String, shots: List<ProcessedShot>) = write {
        var position = catalog.livePhotoCount(productId)
        for (s in shots) {
            require(position <= 3) { "a product holds at most 4 photos" }
            val (thumb, medium, full) = WebpEncoder.SIZES
            WebpEncoder.SIZES.forEach { queue(UploadMedia(s.shas.getValue(it), s.files.getValue(it).absolutePath, productId)) }
            val add = AddPhoto(Uuid7.next(), productId, position, s.shas.getValue(thumb), s.shas.getValue(medium),
                s.shas.getValue(full), s.width, s.height)
            queue(add)
            val t = stamp()
            catalog.upsertPhotos(listOf(PhotoEntity(add.photoId, productId, position, add.shaThumb, add.shaMedium,
                add.shaFull, add.width, add.height, t, 0, false, t, null)))
            position++
        }
    }

    /** "Keep theirs" drops my edit and refetches; "set mine" re-queues SetPrice from the server's current price (C2). */
    suspend fun resolvePriceConflict(opId: String, keepTheirs: Boolean): Boolean {
        if (keepTheirs) return discardAttention(opId)
        val a = outbox.attentionOne(opId) ?: return false
        val mine = decodeOp(a.payload) as? SetPrice ?: return false
        val current = runCatching { ApiJson.parseToJsonElement(a.details).jsonObject["current_price_paise"]!!.jsonPrimitive.long }
            .getOrNull() ?: return false
        return retryAttention(opId, SetPrice(mine.productId, mine.newPaise, basePaise = current))
    }

    /** Gives up the refused op. False when nothing changed (unknown op, or the product refetch failed: try again online). */
    suspend fun discardAttention(opId: String): Boolean {
        val a = outbox.attentionOne(opId) ?: return false
        val op = decodeOp(a.payload)
        when {
            op is CreateProduct -> dropProduct(op.body.id)
            op is UploadMedia || op is AddPhoto -> dropPhoto(op)
            a.productId != null && op !is com.shaurya.shopfront.sync.PatchCategory -> {
                // Product ops: take the server's version back. 404 means it was never created there.
                when (val r = call { api.product(a.productId) }) {
                    is ApiResult.Ok -> db.withTransaction {
                        catalog.upsertProducts(listOf(r.value.toEntity())); outbox.deleteAttention(opId)
                    }
                    is ApiResult.Http -> if (r.status == 404) dropProduct(a.productId) else return false
                    else -> return false
                }
            }
            else -> outbox.deleteAttention(opId) // categories and photo patches have no GET; the feed catches up
        }
        OutboxWorker.enqueue(context) // entries that waited behind it can go now
        return true
    }

    /** Re-queues [editedOp] in place of the refused one, under a new opId. */
    suspend fun retryAttention(opId: String, editedOp: OutboxOp): Boolean {
        val a = outbox.attentionOne(opId) ?: return false
        require(editedOp.entityId == a.entityId) { "an edited op must keep its entity" }
        write {
            when (editedOp) {
                is CreateProduct -> catalog.upsertProducts(listOf(editedOp.body.toLocal()))
                is SetPrice -> catalog.productById(editedOp.productId)?.let {
                    catalog.upsertProducts(listOf(it.copy(pricePaise = editedOp.newPaise)))
                }
                else -> {}
            }
            store.reissue(opId, editedOp, Uuid7.next(), System.currentTimeMillis())
        }
        return true
    }

    /** A refused CreateProduct is not on the server: delete the local row, its photos and its queued ops. */
    private suspend fun dropProduct(id: String) {
        val files = db.withTransaction {
            val files = photoFiles(outbox.pending().filter { it.entityId == id || it.productId == id }.map { it.payload })
            catalog.deleteProducts(listOf(id))
            catalog.deletePhotosOf(id)
            outbox.dropQueued(id)
            outbox.dropAttention(id)
            files
        }
        sweep(files)
    }

    /** Drops one photo: its AddPhoto, its three uploads and its local row, wherever they sit (queue or attention). */
    private suspend fun dropPhoto(failed: OutboxOp) {
        val files = db.withTransaction {
            val all = outbox.pending().map { it.opId to it.payload } + outbox.attentionList().map { it.opId to it.payload }
            val ops = all.mapNotNull { (id, p) -> decodeOp(p)?.let { id to it } }
            val adds = ops.map { it.second }.filterIsInstance<AddPhoto>().filter { a ->
                (failed is AddPhoto && a.photoId == failed.photoId) ||
                    (failed is UploadMedia && failed.sha in setOf(a.shaThumb, a.shaMedium, a.shaFull))
            }
            val shas = adds.flatMap { listOf(it.shaThumb, it.shaMedium, it.shaFull) }.toSet() +
                setOfNotNull((failed as? UploadMedia)?.sha)
            val doomed = ops.filter { (_, o) -> o in adds || (o is UploadMedia && o.sha in shas) }
            doomed.forEach { (id, _) -> outbox.delete(id); outbox.deleteAttention(id) }
            catalog.deletePhotos(adds.map { it.photoId })
            doomed.mapNotNull { (it.second as? UploadMedia)?.localPath }
        }
        sweep(files)
    }

    private fun photoFiles(payloads: List<String>) =
        payloads.mapNotNull { (decodeOp(it) as? UploadMedia)?.localPath }

    /** Deletes a photo file only when no queue entry, attention entry or live photo row names its sha any more. */
    private suspend fun sweep(paths: List<String>) = withContext(Dispatchers.IO) {
        for (path in paths.distinct()) {
            val f = File(path)
            if (outbox.shaRefs(f.nameWithoutExtension) == 0) f.delete()
        }
    }

    private fun CreateProductBody.toLocal() = ProductEntity(
        id, categoryId, nameEn, nameHi, searchAliases, pricePaise, unit ?: "PIECE", packSize, mrpPaise, barcode,
        stockQty, isFeatured ?: false, isHidden ?: false, 0, false, stamp(), null, null,
    )
}

private fun JsonElement.str(): String? = if (this is JsonNull) null else jsonPrimitive.content

/** Applies a server-keyed PATCH body to the local row, the same way the server will. */
internal fun ProductEntity.patched(patch: JsonObject): ProductEntity {
    var r = this
    for ((k, v) in patch) r = when (k) {
        "category_id" -> r.copy(categoryId = v.str()!!)
        "name_en" -> r.copy(nameEn = v.str()!!)
        "name_hi" -> r.copy(nameHi = v.str())
        "search_aliases" -> r.copy(searchAliases = v.str())
        "unit" -> r.copy(unit = v.str()!!)
        "pack_size" -> r.copy(packSize = v.str())
        "mrp_paise" -> r.copy(mrpPaise = v.str()?.toLong())
        "barcode" -> r.copy(barcode = v.str())
        "stock_qty" -> r.copy(stockQty = v.str()?.toInt())
        "is_featured" -> r.copy(isFeatured = v.str()!!.toBoolean())
        "is_hidden" -> r.copy(isHidden = v.str()!!.toBoolean())
        else -> throw IllegalArgumentException("not patchable: $k") // price goes through setPrice
    }
    return r.copy(updatedAt = Instant.now().toString())
}
