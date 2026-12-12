package com.shaurya.shopfront.data.db

import androidx.room.ColumnInfo

/** Price filters of the tablet, same rules as the website. Passed to the DAO as `name`. */
enum class ProductFilter { ALL, OFFER, U10, R10_50, O50 }

/** Sort orders of the tablet. Price sorts put Rs 0 (ask for price) last. */
enum class ProductSort { RECOMMENDED, PRICE_ASC, PRICE_DESC }

data class CategoryCount(@ColumnInfo(name = "category_id") val categoryId: String, val count: Int)
