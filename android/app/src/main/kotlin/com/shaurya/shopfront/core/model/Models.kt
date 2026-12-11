package com.shaurya.shopfront.core.model

import java.time.Instant

enum class SaleUnit { PIECE, METRE, SHEET, PACK, DOZEN, KG }

enum class DisplayStyle { TILES, PRICE_LIST }

data class Category(
    val id: String,
    val nameEn: String,
    val nameHi: String?,
    val sortOrder: Int,
    val displayStyle: DisplayStyle,
    val isHidden: Boolean,
)

data class Product(
    val id: String,
    val categoryId: String,
    val nameEn: String,
    val nameHi: String?,
    val searchAliases: String?,
    val pricePaise: Long,
    val unit: SaleUnit,
    val packSize: String?,
    val mrpPaise: Long?,
    val barcode: String?,
    val stockQty: Int?,
    val isFeatured: Boolean,
    val isHidden: Boolean,
    val updatedAt: Instant,
    val updatedByName: String?,
)

data class Photo(
    val id: String,
    val productId: String,
    val position: Int,
    val shaThumb: String,
    val shaMedium: String,
    val shaFull: String,
    val width: Int,
    val height: Int,
)
