package com.shaurya.shopfront.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeedPlanTest {
    private val v7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val plan = planSeed(1000, listOf("s0", "s1", "s2"), nowMs = 1_000_000L)

    @Test fun counts(): Unit {
        assertEquals(40, plan.categories.size)
        assertEquals(1000, plan.products.size)
        assertEquals(1000, plan.photos.size)
    }

    @Test fun categoriesSplitTwentyTwenty(): Unit {
        assertEquals(20, plan.categories.count { it.displayStyle == "TILES" })
        assertEquals(20, plan.categories.count { it.displayStyle == "PRICE_LIST" })
    }

    @Test fun everyIdIsUuidV7AndUnique(): Unit {
        val ids = plan.categories.map { it.id } + plan.products.map { it.id } + plan.photos.map { it.id }
        assertTrue(ids.all { v7.matches(it) })
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun productsSpreadOverCategoriesAndPhotosPointAtThem(): Unit {
        val catIds = plan.categories.map { it.id }.toSet()
        assertTrue(plan.products.all { it.categoryId in catIds })
        assertEquals(25, plan.products.count { it.categoryId == plan.categories[0].id })
        val productIds = plan.products.map { it.id }.toSet()
        assertTrue(plan.photos.all { it.productId in productIds && it.shaThumb in setOf("s0", "s1", "s2") })
    }
}
