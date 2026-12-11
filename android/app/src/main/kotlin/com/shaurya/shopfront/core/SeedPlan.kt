package com.shaurya.shopfront.core

import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductEntity

/** Fake catalogue for the macrobenchmarks. Pure, so it is unit-tested; only the benchmark build type writes it to Room (BenchmarkSeed). */
class SeedPlan(val categories: List<CategoryEntity>, val products: List<ProductEntity>, val photos: List<PhotoEntity>)

const val SEED_CATEGORIES = 40

/** [count] products over 40 categories (even index TILES, odd PRICE_LIST), one photo each cycling through [shas]. Ids are real UUIDv7s. */
fun planSeed(count: Int, shas: List<String>, nowMs: Long = System.currentTimeMillis(), newId: () -> String = { Uuid7.next() }): SeedPlan {
    val stamp = java.time.Instant.ofEpochMilli(nowMs).toString()
    val categories = List(SEED_CATEGORIES) { i ->
        CategoryEntity(
            newId(), "Category %02d".format(i + 1), "श्रेणी %02d".format(i + 1), i,
            if (i % 2 == 0) "TILES" else "PRICE_LIST", false, 1, false, stamp, null, null,
        )
    }
    val products = List(count) { i ->
        ProductEntity(
            newId(), categories[i % SEED_CATEGORIES].id, "Sample item %04d".format(i + 1), "नमूना सामान %04d".format(i + 1),
            null, 1000L + (i % 90) * 50, "PIECE", null, null, null, null, i % 25 == 0, false, 1, false, stamp, null, null,
        )
    }
    val photos = products.mapIndexed { i, p ->
        val sha = shas[i % shas.size]
        PhotoEntity(newId(), p.id, 0, sha, sha, sha, 320, 320, stamp, 1, false, stamp, null)
    }
    return SeedPlan(categories, products, photos)
}
