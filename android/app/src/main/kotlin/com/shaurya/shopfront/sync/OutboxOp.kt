package com.shaurya.shopfront.sync

import com.shaurya.shopfront.data.db.OutboxEntity
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.CreateCategoryBody
import com.shaurya.shopfront.data.net.CreateProductBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One queued write, stored as JSON in `OutboxEntity.payload`. [entityId] is what `MiscDao`/`pendingEntityIds`
 * keys on; product ops set `productId = entityId`. [refs] are the ids whose attention entry blocks this op.
 * The @SerialName values are on-disk names: never rename them.
 */
@Serializable
sealed interface OutboxOp {
    val entityId: String
    val productId: String?
    val refs: Set<String> get() = setOfNotNull(entityId, productId)
}

@Serializable @SerialName("CreateCategory")
data class CreateCategory(val body: CreateCategoryBody) : OutboxOp {
    override val entityId get() = body.id
    override val productId: String? get() = null
}

@Serializable @SerialName("PatchCategory")
data class PatchCategory(val id: String, val patch: JsonObject) : OutboxOp {
    override val entityId get() = id
    override val productId: String? get() = null
}

@Serializable @SerialName("CreateProduct")
data class CreateProduct(val body: CreateProductBody) : OutboxOp {
    override val entityId get() = body.id
    override val productId: String get() = body.id
    override val refs get() = setOf(body.id, body.categoryId) // a refused category blocks its products
}

@Serializable @SerialName("PatchProduct")
data class PatchProduct(val id: String, val patch: JsonObject) : OutboxOp {
    override val entityId get() = id
    override val productId: String get() = id
}

@Serializable @SerialName("SetPrice")
data class SetPrice(override val productId: String, val newPaise: Long, val basePaise: Long) : OutboxOp {
    override val entityId get() = productId
}

@Serializable @SerialName("DeleteProduct")
data class DeleteProduct(val id: String) : OutboxOp {
    override val entityId get() = id
    override val productId: String get() = id
}

@Serializable @SerialName("UploadMedia")
data class UploadMedia(val sha: String, val localPath: String, override val productId: String) : OutboxOp {
    override val entityId get() = sha
}

@Serializable @SerialName("AddPhoto")
data class AddPhoto(
    val photoId: String,
    override val productId: String,
    val position: Int,
    val shaThumb: String,
    val shaMedium: String,
    val shaFull: String,
    val width: Int,
    val height: Int,
) : OutboxOp {
    override val entityId get() = photoId
}

@Serializable @SerialName("PatchPhoto")
data class PatchPhoto(val photoId: String, override val productId: String, val position: Int) : OutboxOp {
    override val entityId get() = photoId
}

@Serializable @SerialName("DeletePhoto")
data class DeletePhoto(val photoId: String, override val productId: String) : OutboxOp {
    override val entityId get() = photoId
}

fun OutboxOp.typeName(): String = this::class.simpleName!!

fun OutboxOp.encode(): String = ApiJson.encodeToString(OutboxOp.serializer(), this)

fun decodeOp(payload: String): OutboxOp? =
    runCatching { ApiJson.decodeFromString(OutboxOp.serializer(), payload) }.getOrNull()

fun OutboxOp.toEntry(opId: String, now: Long, actorId: String? = null) =
    OutboxEntity(0, opId, typeName(), entityId, productId, encode(), 0, now, actorId)

/** The ids an entry waits on: its op's [OutboxOp.refs], or just its columns when the payload is unreadable. */
fun OutboxEntity.refs(): Set<String> = decodeOp(payload)?.refs ?: setOfNotNull(entityId, productId)
