package com.shaurya.shopfront.sync

import androidx.room.withTransaction
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.OutboxEntity
import com.shaurya.shopfront.data.net.CategoryDto
import com.shaurya.shopfront.data.net.PhotoDto
import com.shaurya.shopfront.data.net.ProductDto
import javax.inject.Inject

/** The narrow slice of Room the processor needs, so its logic runs in plain JVM tests. */
interface OutboxStore {
    suspend fun pending(): List<OutboxEntity>
    /** Entity ids and product ids that have an attention entry. */
    suspend fun attentionRefs(): Set<String>
    suspend fun attention(opId: String): AttentionEntity?
    /** One transaction: the attention row appears and the queue entry goes. */
    suspend fun toAttention(entry: OutboxEntity, row: AttentionEntity)
    /** One transaction: drop the entry and, when [row] is a server row and nothing else is pending for it, upsert it. */
    suspend fun finish(opId: String, row: Any?)
    suspend fun bumpAttempts(opId: String)
    suspend fun insert(entry: OutboxEntity): Long
    suspend fun delete(opId: String)
    suspend fun deleteAttention(opId: String)
}

/**
 * Re-queues an attention entry's [op] under a NEW opId (C2: the server replays the old stored answer for 30 days
 * even when the body differs), then moves the entries that were waiting behind it to after it, so a retried
 * CreateProduct still runs before its own price or photo ops. Their opIds are kept.
 */
suspend fun OutboxStore.reissue(oldOpId: String, op: OutboxOp, newOpId: String, now: Long, actorId: String?): Boolean {
    val a = attention(oldOpId) ?: return false
    deleteAttention(oldOpId)
    val seq = insert(op.toEntry(newOpId, now, actorId))
    // Transitive, in queue order: a moved entry's own ids make its dependants move too (category -> product -> patch).
    val waiting = setOfNotNull(a.entityId, a.productId).toMutableSet()
    val moved = ArrayList<OutboxEntity>()
    for (e in pending().filter { it.localSeq < seq }) {
        if (e.refs().any { it in waiting } || e.entityId in waiting || e.productId in waiting) {
            moved += e
            waiting += setOfNotNull(e.entityId, e.productId)
        }
    }
    moved.forEach { delete(it.opId); insert(it.copy(localSeq = 0)) }
    return true
}

class RoomOutboxStore @Inject constructor(private val db: AppDatabase) : OutboxStore {
    private val outbox = db.outboxDao()
    private val catalog = db.catalogDao()

    override suspend fun pending() = outbox.pending()
    override suspend fun attentionRefs() = outbox.attentionEntityIds() + outbox.attentionProductIds()
    override suspend fun attention(opId: String) = outbox.attentionOne(opId)
    override suspend fun bumpAttempts(opId: String) = outbox.bumpAttempts(opId)
    override suspend fun insert(entry: OutboxEntity) = outbox.insert(entry)
    override suspend fun delete(opId: String) = outbox.delete(opId)
    override suspend fun deleteAttention(opId: String) = outbox.deleteAttention(opId)

    override suspend fun toAttention(entry: OutboxEntity, row: AttentionEntity) = db.withTransaction {
        outbox.insertAttention(row)
        outbox.delete(entry.opId)
    }

    override suspend fun finish(opId: String, row: Any?) = db.withTransaction {
        outbox.delete(opId)
        val pending = outbox.pendingEntityIds()
        when (row) {
            // A later queued edit of the same row is already in Room; the server row would undo it until it drains.
            is ProductDto -> if (row.id !in pending && (catalog.productSeq(row.id) ?: Long.MIN_VALUE) <= row.seq)
                catalog.upsertProducts(listOf(row.toEntity()))
            is CategoryDto -> if (row.id !in pending && (catalog.categorySeq(row.id) ?: Long.MIN_VALUE) <= row.seq)
                catalog.upsertCategories(listOf(row.toEntity()))
            is PhotoDto -> if (row.id !in pending && (catalog.photoSeq(row.id) ?: Long.MIN_VALUE) <= row.seq)
                catalog.upsertPhotos(listOf(row.toEntity()))
        }
    }
}
