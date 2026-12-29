package com.shaurya.shopfront.data.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Decode leniently; encode without nulls (optional create keys are omitted). */
val ApiJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

/**
 * PATCH body. A key with a null value is sent as JSON `null` (clears the field);
 * a key that is absent is left unchanged. Only send keys the server accepts.
 */
fun patchOf(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(
    fields.associate { (k, v) ->
        k to when (v) {
            null -> JsonNull
            is String -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            is JsonElement -> v
            else -> error("unsupported patch value for $k")
        }
    }
)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    @SerialName("display_name") val displayName: String,
    val role: String,
    val status: String,
)

@Serializable data class GoogleSignInBody(@SerialName("id_token") val idToken: String)
@Serializable data class SessionDto(@SerialName("session_token") val sessionToken: String, val user: UserDto)
@Serializable data class UsersDto(val users: List<UserDto>)
@Serializable data class UserEnvelope(val user: UserDto)

@Serializable
data class CategoryDto(
    val id: String,
    @SerialName("name_en") val nameEn: String,
    @SerialName("name_hi") val nameHi: String? = null,
    @SerialName("sort_order") val sortOrder: Int,
    @SerialName("display_style") val displayStyle: String,
    @SerialName("is_hidden") val isHidden: Boolean,
    val seq: Long,
    val deleted: Boolean,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("updated_by_name") val updatedByName: String? = null,
)

@Serializable
data class ProductDto(
    val id: String,
    @SerialName("category_id") val categoryId: String,
    @SerialName("name_en") val nameEn: String,
    @SerialName("name_hi") val nameHi: String? = null,
    @SerialName("search_aliases") val searchAliases: String? = null,
    @SerialName("price_paise") val pricePaise: Long,
    val unit: String,
    @SerialName("pack_size") val packSize: String? = null,
    @SerialName("mrp_paise") val mrpPaise: Long? = null,
    val barcode: String? = null,
    @SerialName("stock_qty") val stockQty: Int? = null,
    @SerialName("is_featured") val isFeatured: Boolean,
    @SerialName("is_hidden") val isHidden: Boolean,
    val seq: Long,
    val deleted: Boolean,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("updated_by_name") val updatedByName: String? = null,
)

@Serializable
data class PhotoDto(
    val id: String,
    @SerialName("product_id") val productId: String,
    val position: Int,
    @SerialName("sha_thumb") val shaThumb: String,
    @SerialName("sha_medium") val shaMedium: String,
    @SerialName("sha_full") val shaFull: String,
    val width: Int,
    val height: Int,
    @SerialName("created_at") val createdAt: String,
    val seq: Long,
    val deleted: Boolean,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("updated_by") val updatedBy: String? = null,
)

/** One `/changes` row. [data] is decoded by [kind]; an unknown kind yields null from the accessors. */
@Serializable
data class ChangeRow(val kind: String, val seq: Long, val data: JsonElement) {
    fun category(): CategoryDto? = decode("category", CategoryDto.serializer())
    fun product(): ProductDto? = decode("product", ProductDto.serializer())
    fun photo(): PhotoDto? = decode("photo", PhotoDto.serializer())

    /** Null for another kind or a malformed row; never throws. */
    private fun <T> decode(k: String, ser: kotlinx.serialization.KSerializer<T>): T? =
        if (kind != k) null else runCatching { ApiJson.decodeFromJsonElement(ser, data) }.getOrNull()
}

@Serializable
data class ChangesPage(
    val changes: List<ChangeRow>,
    val next: Long,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class BannerDto(
    val id: String,
    val sha: String,
    val title: String,
    @SerialName("link_kind") val linkKind: String,
    @SerialName("link_id") val linkId: String? = null,
    @SerialName("link_label") val linkLabel: String? = null,
    val position: Int,
    val active: Boolean,
)

@Serializable
data class CreateBannerBody(
    val sha: String,
    val title: String,
    @SerialName("link_kind") val linkKind: String,
    @SerialName("link_id") val linkId: String?,
)

// ---- request bodies (creates: absent optionals are omitted by explicitNulls = false) ----

@Serializable
data class CreateCategoryBody(
    val id: String,
    @SerialName("name_en") val nameEn: String,
    @SerialName("display_style") val displayStyle: String,
    @SerialName("name_hi") val nameHi: String? = null,
    @SerialName("sort_order") val sortOrder: Int? = null,
    @SerialName("is_hidden") val isHidden: Boolean? = null,
)

@Serializable
data class CreateProductBody(
    val id: String,
    @SerialName("category_id") val categoryId: String,
    @SerialName("name_en") val nameEn: String,
    @SerialName("price_paise") val pricePaise: Long,
    val unit: String? = null,
    @SerialName("name_hi") val nameHi: String? = null,
    @SerialName("search_aliases") val searchAliases: String? = null,
    @SerialName("pack_size") val packSize: String? = null,
    @SerialName("mrp_paise") val mrpPaise: Long? = null,
    val barcode: String? = null,
    @SerialName("stock_qty") val stockQty: Int? = null,
    @SerialName("is_featured") val isFeatured: Boolean? = null,
    @SerialName("is_hidden") val isHidden: Boolean? = null,
)

@Serializable
data class SetPriceBody(
    @SerialName("price_paise") val pricePaise: Long,
    @SerialName("base_price_paise") val basePricePaise: Long,
)

@Serializable
data class CreatePhotoBody(
    val id: String,
    val position: Int,
    @SerialName("sha_thumb") val shaThumb: String,
    @SerialName("sha_medium") val shaMedium: String,
    @SerialName("sha_full") val shaFull: String,
    val width: Int,
    val height: Int,
)

@Serializable
data class PriceChangeDto(
    val id: Long,
    @SerialName("product_id") val productId: String,
    @SerialName("old_paise") val oldPaise: Long? = null,
    @SerialName("new_paise") val newPaise: Long,
    @SerialName("changed_by") val changedBy: String,
    @SerialName("changed_by_name") val changedByName: String? = null,
    @SerialName("changed_at") val changedAt: String,
    @SerialName("bulk_id") val bulkId: String? = null,
)

@Serializable data class MediaPutDto(val sha: String, val size: Long)

@Serializable
data class BulkPriceBody(
    @SerialName("category_id") val categoryId: String,
    val mode: String, // ADD_RUPEES | ADD_PERCENT
    val amount: Long,
    @SerialName("round_to") val roundTo: Int,
)

@Serializable
data class BulkLineDto(
    @SerialName("product_id") val productId: String,
    val name: String,
    @SerialName("old_paise") val oldPaise: Long,
    @SerialName("new_paise") val newPaise: Long,
)

@Serializable data class BulkApplyDto(@SerialName("bulk_id") val bulkId: String, val changed: Int)

@Serializable
data class KeptDto(
    @SerialName("product_id") val productId: String,
    val name: String,
    @SerialName("changed_by") val changedBy: String,
)

@Serializable data class UndoDto(val reverted: Int, val kept: List<KeptDto> = emptyList())

@Serializable data class PairingBody(val name: String, val pin: String)

@Serializable
data class PairingCodeDto(
    val code: String,
    @SerialName("expires_at") val expiresAt: String,
    /** A string holding JSON: {"v":1,"server":..., "code":...}. */
    @SerialName("qr_payload") val qrPayload: String,
)

@Serializable data class RedeemBody(val code: String)

@Serializable
data class RedeemDto(
    @SerialName("device_id") val deviceId: String,
    @SerialName("device_token") val deviceToken: String,
    val name: String,
    @SerialName("pin_hash") val pinHash: String,
)

@Serializable
data class DeviceDto(
    val id: String,
    val kind: String,
    val name: String,
    @SerialName("paired_by") val pairedBy: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
)

@Serializable data class TapCount(@SerialName("product_id") val productId: String, val day: String, val count: Int)
@Serializable data class TapsBody(val counts: List<TapCount>)
@Serializable data class TapsAcceptedDto(val accepted: Int)

@Serializable
data class TopProductDto(
    @SerialName("product_id") val productId: String,
    @SerialName("name_en") val nameEn: String,
    val count: Long,
)

@Serializable
data class AppLatestDto(
    @SerialName("version_code") val versionCode: Int,
    @SerialName("version_name") val versionName: String,
    val url: String,
    val sha256: String,
    val notes: String? = null,
    @SerialName("min_supported_version_code") val minSupportedVersionCode: Int,
)

@Serializable data class HealthDto(val ok: Boolean, val db: Boolean = false)
