package com.shaurya.shopfront.data.db

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CatalogDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: CatalogDao
    private lateinit var outbox: OutboxDao
    private lateinit var misc: MiscDao

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
        ).build()
        dao = db.catalogDao(); outbox = db.outboxDao(); misc = db.miscDao()
    }

    @After fun tearDown() = db.close()

    private fun cat(id: String = "c1", hidden: Boolean = false, deleted: Boolean = false) = CategoryEntity(
        id = id, nameEn = "Cat $id", nameHi = null, sortOrder = 0, displayStyle = "TILES",
        isHidden = hidden, seq = 1, deleted = deleted, updatedAt = "t", updatedBy = null, updatedByName = null,
    )

    private fun prod(
        id: String, en: String, hi: String? = null, aliases: String? = null, cat: String = "c1",
        hidden: Boolean = false, deleted: Boolean = false, featured: Boolean = false, barcode: String? = null, price: Long = 1000, mrp: Long? = null,
    ) = ProductEntity(
        id = id, categoryId = cat, nameEn = en, nameHi = hi, searchAliases = aliases, pricePaise = price,
        unit = "PIECE", packSize = null, mrpPaise = mrp, barcode = barcode, stockQty = null,
        isFeatured = featured, isHidden = hidden, seq = 1, deleted = deleted, updatedAt = "t",
        updatedBy = null, updatedByName = null,
    )

    private fun photo(id: String, pid: String, pos: Int = 0, deleted: Boolean = false, created: String = "t") = PhotoEntity(
        id = id, productId = pid, position = pos, shaThumb = "t$id", shaMedium = "m$id", shaFull = "f$id",
        width = 1, height = 1, createdAt = created, seq = 1, deleted = deleted, updatedAt = "t", updatedBy = null,
    )

    private suspend fun ids(cat: String? = null, f: ProductFilter = ProductFilter.ALL, s: ProductSort = ProductSort.RECOMMENDED) =
        (dao.displayProducts(cat, f.name, s.name, false).load(PagingSource.LoadParams.Refresh(null, 100, false))
            as PagingSource.LoadResult.Page).data.map { it.product.id }

    private suspend fun seed(rows: List<Pair<String, Pair<Long, Long?>>>) {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(rows.map { (id, pm) -> prod(id, id, price = pm.first, mrp = pm.second) })
    }

    @Test fun filtersMatchTheWebsite(): Unit = runBlocking {
        // a Rs5, b Rs10, c Rs50 (MRP Rs60), d Rs50.01, e Rs0 (MRP Rs5), f Rs9.99 (MRP null)
        seed(listOf("a" to (500L to null), "b" to (1000L to null), "c" to (5000L to 6000L), "d" to (5001L to null), "e" to (0L to 500L), "f" to (999L to null)))
        assertEquals(listOf("c"), ids(f = ProductFilter.OFFER))
        assertEquals(setOf("a", "f"), ids(f = ProductFilter.U10).toSet())
        assertEquals(setOf("b", "c"), ids(f = ProductFilter.R10_50).toSet())
        assertEquals(listOf("d"), ids(f = ProductFilter.O50))
        assertEquals(6, ids().size)
    }

    @Test fun zeroPriceIsOutOfPriceFiltersAndSortsLast(): Unit = runBlocking {
        seed(listOf("a" to (500L to null), "e" to (0L to 500L), "d" to (5001L to null)))
        assertEquals(listOf("a", "d", "e"), ids(s = ProductSort.PRICE_ASC))
        assertEquals(listOf("d", "a", "e"), ids(s = ProductSort.PRICE_DESC))
        ProductFilter.entries.filter { it != ProductFilter.ALL }.forEach { assertFalse(it.name, "e" in ids(f = it)) }
    }

    @Test fun priceTiesFallBackToName(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("1", "Zeta", price = 1000), prod("2", "Alpha", price = 1000)))
        assertEquals(listOf("2", "1"), ids(s = ProductSort.PRICE_ASC))
        assertEquals(listOf("2", "1"), ids(s = ProductSort.PRICE_DESC))
    }

    @Test fun searchHonoursCategoryAndFilter(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat("c1"), cat("c2")))
        dao.upsertProducts(listOf(
            prod("1", "Blue pen", cat = "c1", price = 5000, mrp = 6000),
            prod("2", "Red pen", cat = "c1", price = 1000),
            prod("3", "Pen stand", cat = "c2", price = 5000, mrp = 6000),
        ))
        val rows = dao.displaySearch(FtsQuery.from("pen")!!, "c1", "OFFER", "RECOMMENDED", false).first()
        assertEquals(listOf("Blue pen"), rows.map { it.product.nameEn })
    }

    @Test fun countsSkipHiddenAndDeleted(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat("c1"), cat("c2", hidden = true)))
        dao.upsertProducts(listOf(
            prod("1", "A", price = 5000, mrp = 6000), prod("2", "B"),
            prod("3", "C", hidden = true), prod("4", "D", deleted = true),
            prod("5", "E", cat = "c2"),
        ))
        assertEquals(listOf("c1" to 2), dao.categoryCounts(false).first().map { it.categoryId to it.count })
        assertEquals(2, dao.displayCount(null, "ALL", false).first())
        assertEquals(1, dao.displayCount("c1", "OFFER", false).first())
    }

    private suspend fun names(q: String, hidden: Boolean = false) =
        dao.search(FtsQuery.from(q)!!, hidden).first().map { it.product.id }

    @Test fun hindiSearch(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Blue pen", hi = "नीला पेन"), prod("p2", "Notebook")))
        assertEquals(listOf("p1"), names("नीला"))
        assertEquals(listOf("p1"), names("पेन"))
    }

    @Test fun partialEnglishWord(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Gel pen"), prod("p2", "Notebook")))
        assertEquals(listOf("p1"), names("gel"))
    }

    @Test fun aliasFindsProduct(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Notebook", aliases = "copy kapi")))
        assertEquals(listOf("p1"), names("copy"))
    }

    @Test fun searchFollowsUpdatesAndSurvivesOddInput(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Gel pen")))
        dao.upsertProducts(listOf(prod("p1", "Marker")))
        assertTrue(names("gel").isEmpty())
        assertEquals(listOf("p1"), names("mark"))
        assertEquals(listOf("p1"), names("\"mark*\" ("))
    }

    @Test fun hiddenExcludedFromDisplayQueries(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat("c1"), cat("ch", hidden = true), cat("cd", deleted = true)))
        dao.upsertProducts(listOf(
            prod("shown", "Pen alpha"),
            prod("own", "Pen beta", hidden = true),
            prod("incat", "Pen gamma", cat = "ch"),
            prod("indel", "Pen delta", cat = "cd"),
            prod("nocat", "Pen eps", cat = "missing"),
        ))
        assertEquals(listOf("shown"), names("pen"))
        assertEquals(5, names("pen", hidden = true).size)
        assertEquals(listOf("c1"), dao.categories(false).first().map { it.id })
        assertEquals(setOf("c1", "ch"), dao.categories(true).first().map { it.id }.toSet())
    }

    @Test fun tombstoneRemovesFromEveryQuery(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Gel pen", featured = true, barcode = "12345")))
        dao.upsertPhotos(listOf(photo("ph1", "p1")))
        dao.upsertProducts(listOf(prod("p1", "Gel pen", featured = true, barcode = "12345", deleted = true)))
        assertTrue(names("gel", hidden = true).isEmpty())
        assertTrue(dao.featured().first().isEmpty())
        assertNull(dao.product("p1").first())
        assertNull(dao.byBarcode("12345", true))
        assertTrue(dao.allPhotoShas().isEmpty())
        assertEquals(0, (load(null, true) as PagingSource.LoadResult.Page).data.size)
        dao.upsertCategories(listOf(cat(deleted = true)))
        assertTrue(dao.categories(true).first().isEmpty())
    }

    @Test fun photosOfDeletedProductsAndDeletedPhotosAreLeftOut(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("live", "Live"), prod("dead", "Dead", deleted = true)))
        dao.upsertPhotos(listOf(
            photo("a", "live", 0), photo("b", "live", 1, deleted = true), photo("c", "dead", 0),
        ))
        assertEquals(listOf("ta"), dao.allPhotoShas().map { it.shaThumb })
        val withPhotos = dao.product("live").first()
        assertEquals(listOf("a"), withPhotos!!.photos.map { it.id })
        val cover = dao.search("live*", false).first().single()
        assertEquals("ta", cover.coverThumb)
    }

    @Test fun productWithoutCoverHasNullCover(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Pen")))
        assertNull(dao.search("pen*", false).first().single().coverThumb)
        assertNotNull(dao.product("p1").first())
    }

    @Test fun twoPositionZeroPhotosGiveOneRow(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Pen")))
        dao.upsertPhotos(listOf(photo("a", "p1", 0, created = "2"), photo("b", "p1", 0, created = "1")))
        val rows = dao.search("pen*", false).first()
        assertEquals(1, rows.size)
        assertEquals("tb", rows.single().coverThumb)
        assertEquals(1, (load(null, false) as PagingSource.LoadResult.Page).data.size)
    }

    @Test fun deletedPositionZeroFallsBackToNextPhoto(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Pen")))
        dao.upsertPhotos(listOf(photo("a", "p1", 0, deleted = true), photo("b", "p1", 1)))
        assertEquals("tb", dao.search("pen*", false).first().single().coverThumb)
    }

    @Test fun barcodeHonoursHiddenRule(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("p1", "Pen", barcode = "1111", hidden = true)))
        assertNull(dao.byBarcode("1111", false))
        assertEquals("p1", dao.byBarcode("1111", true)!!.id)
    }

    @Test fun nameOrderIsCaseInsensitive(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts(listOf(prod("1", "banana"), prod("2", "Apple"), prod("3", "cherry")))
        val page = load(null, false) as PagingSource.LoadResult.Page
        assertEquals(listOf("Apple", "banana", "cherry"), page.data.map { it.product.nameEn })
    }

    private suspend fun load(cat: String?, hidden: Boolean, size: Int = 2000) =
        dao.pagingProducts(cat, hidden).load(PagingSource.LoadParams.Refresh(null, size, false))

    @Test fun pagingReturns1000InNameOrder(): Unit = runBlocking {
        dao.upsertCategories(listOf(cat()))
        dao.upsertProducts((0 until 1000).shuffled().map { prod("p$it", "Item %04d".format(it)) })
        val all = mutableListOf<String>()
        var key: Int? = null
        var pages = 0
        do {
            val params = if (key == null) PagingSource.LoadParams.Refresh<Int>(null, 300, false)
            else PagingSource.LoadParams.Append(key, 300, false)
            val page = dao.pagingProducts(null, false).load(params) as PagingSource.LoadResult.Page
            all += page.data.map { it.product.nameEn }
            key = page.nextKey
            pages++
        } while (key != null)
        assertTrue(pages > 1)
        assertEquals(1000, all.size)
        assertEquals((0 until 1000).map { "Item %04d".format(it) }, all)
        val filtered = load("nope", false) as PagingSource.LoadResult.Page
        assertTrue(filtered.data.isEmpty())
    }

    @Test fun outboxOrderAndPendingIds(): Unit = runBlocking {
        fun op(id: String, entity: String, product: String?) = OutboxEntity(
            opId = id, type = "T", entityId = entity, productId = product, payload = "{}", attempts = 0, createdAt = 1,
        )
        outbox.insert(op("o1", "e1", null)); outbox.insert(op("o2", "ph1", "p1")); outbox.insert(op("o3", "e1", null))
        assertEquals(listOf("o1", "o2", "o3"), outbox.pending().map { it.opId })
        assertEquals(setOf("e1", "ph1", "p1"), outbox.pendingEntityIds())
        outbox.bumpAttempts("o1")
        assertEquals(1, outbox.pending().first().attempts)
        outbox.delete("o1")
        assertEquals(listOf("o2", "o3"), outbox.pending().map { it.opId })
    }

    @Test fun attention(): Unit = runBlocking {
        outbox.insertAttention(AttentionEntity("o1", "T", "e1", "p1", "bad", "{}", "{\"x\":1}", 1))
        outbox.insertAttention(AttentionEntity("o2", "T", "e2", null, "bad", "{}", "{}", 2))
        assertEquals(2, outbox.attention().first().size)
        assertEquals(setOf("p1"), outbox.attentionProductIds())
        assertEquals(setOf("e1", "e2"), outbox.attentionEntityIds())
        outbox.deleteAttention("o1")
        assertEquals(1, outbox.attention().first().size)
    }

    @Test fun deferredKeepsHigherSeq(): Unit = runBlocking {
        misc.upsertDeferred(DeferredChangeEntity("product", "p1", 5, "five"))
        misc.upsertDeferred(DeferredChangeEntity("product", "p1", 3, "three"))
        assertEquals("five", misc.deferredFor(listOf("p1")).single().json)
        misc.upsertDeferred(DeferredChangeEntity("product", "p1", 9, "nine"))
        assertEquals("nine", misc.deferredFor(listOf("p1")).single().json)
        misc.deleteDeferred("product", "p1")
        assertTrue(misc.deferredFor(listOf("p1")).isEmpty())
    }

    @Test fun tapBatchBulkHistoryAndSyncState(): Unit = runBlocking {
        misc.insertTapBatch(TapBatchEntity("k1", "[]", 1))
        assertEquals(listOf("k1"), misc.allTapBatches().map { it.batchKey })
        misc.deleteTapBatch("k1")
        assertTrue(misc.allTapBatches().isEmpty())

        misc.insertBulk(BulkHistoryEntity("b1", "c1", "Cat", "+5%", 100))
        misc.insertBulk(BulkHistoryEntity("b2", "c1", "Cat", "-5%", 10))
        assertEquals(listOf("b1"), misc.recentBulks(50).first().map { it.bulkId })
        misc.deleteBulk("b1")
        assertTrue(misc.recentBulks(0).first().none { it.bulkId == "b1" })

        assertNull(misc.syncState())
        misc.setSyncState(SyncStateEntity(0, 42, null))
        assertEquals(42L, misc.syncState()!!.cursor)

        misc.addTap("p1", "2026-12-10", 2); misc.addTap("p1", "2026-12-10", 3)
        assertEquals(5, misc.tapCounts().single().count)
        misc.insertCutout(CutoutMetricEntity(millis = 900, touchedUp = false, failed = false, at = 1))
        assertEquals(900L, misc.cutoutMetrics().single().millis)
    }
}
