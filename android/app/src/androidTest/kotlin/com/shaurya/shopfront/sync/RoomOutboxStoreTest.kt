package com.shaurya.shopfront.sync

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.CreateCategoryBody
import com.shaurya.shopfront.data.net.CreateProductBody
import com.shaurya.shopfront.data.net.ProductDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** Runs on a device or emulator (CI). Room-backed parts of the outbox: RoomOutboxStore and CatalogRepository's drops. */
class RoomOutboxStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var store: RoomOutboxStore
    private lateinit var repo: CatalogRepository
    private lateinit var api: Api
    private var actor: String? = "A"
    private var kicks = 0
    private val dir by lazy { InstrumentationRegistry.getInstrumentation().targetContext.cacheDir }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        store = RoomOutboxStore(db)
        // The drops under test never call the API; any call fails loudly.
        api = Proxy.newProxyInstance(Api::class.java.classLoader, arrayOf(Api::class.java)) { _, m, _ -> error("unexpected ${m.name}") } as Api
        repo = CatalogRepository(db, api, store, { actor }, { kicks++ })
    }

    @After fun tearDown() = db.close()

    private fun product(id: String, price: Long = 100) = ProductEntity(
        id, "c", "n$id", null, null, price, "PIECE", null, null, null, null, false, false, 1, false, "t", null, null,
    )

    private fun photo(id: String, productId: String, sha: String) =
        PhotoEntity(id, productId, 0, sha, sha, sha, 1, 1, "t", 1, false, "t", null)

    private fun attention(entry: com.shaurya.shopfront.data.db.OutboxEntity, reason: String = "duplicate_barcode") =
        AttentionEntity(entry.opId, entry.type, entry.entityId, entry.productId, reason, "", entry.payload, 0, entry.actorId)

    private fun create(id: String) = CreateProduct(CreateProductBody(id, "c", "x", 100, barcode = "1234"))

    @Test fun finishUpsertsTheServerRowOnlyWhenNothingElseIsPendingForIt(): Unit = runBlocking {
        db.catalogDao().upsertProducts(listOf(product("P", 100)))
        store.insert(PatchProduct("P", JsonObject(emptyMap())).toEntry("op1", 0, "A"))
        store.insert(PatchProduct("P", JsonObject(emptyMap())).toEntry("op2", 0, "A"))
        val server = ProductDto("P", "c", "n", null, null, 777, "PIECE", null, null, null, null, false, false, 9, false, "t")
        store.finish("op1", server) // op2 still pending: the local (newer) row stays
        assertEquals(100L, db.catalogDao().productById("P")!!.pricePaise)
        store.finish("op2", server)
        assertEquals(777L, db.catalogDao().productById("P")!!.pricePaise)
    }

    @Test fun actorColumnRoundTripsAndForeignEntriesAreCounted(): Unit = runBlocking {
        store.insert(create("P").toEntry("mine", 0, "A"))
        store.insert(create("Q").toEntry("theirs", 0, "B"))
        store.insert(create("R").toEntry("unknown", 0, null))
        assertEquals(listOf("A", "B", null), store.pending().map { it.actorId })
        assertEquals(2, repo.foreignActorCount())
        actor = "B"
        assertEquals(2, repo.foreignActorCount())
    }

    @Test fun reissueKeepsTheNewOpAheadOfTransitiveWaiters(): Unit = runBlocking {
        val cat = CreateCategory(CreateCategoryBody("C", "x", "TILES")).toEntry("cat", 0, "A")
        store.insert(cat)
        // The product must name category "C" (create() uses "c"), so it waits on the refused category.
        store.insert(CreateProduct(CreateProductBody("P", "C", "x", 100, barcode = "1234")).toEntry("prod", 0, "A"))
        store.insert(PatchProduct("P", JsonObject(emptyMap())).toEntry("patch", 0, "A"))
        store.insert(PatchProduct("Q", JsonObject(emptyMap())).toEntry("other", 0, "A"))
        store.toAttention(store.pending().first(), attention(cat, "validation"))
        assertTrue(store.reissue("cat", CreateCategory(CreateCategoryBody("C", "y", "TILES")), "cat2", 1, "A"))
        assertEquals(listOf("other", "cat2", "prod", "patch"), store.pending().map { it.opId })
        assertNull(store.attention("cat"))
    }

    @Test fun discardingARefusedCreateDeletesTheRowItsPhotosItsOpsAndUnreferencedFiles(): Unit = runBlocking {
        val file = File(dir, "shaX.webp").apply { writeText("x") }
        val kept = File(dir, "shaKeep.webp").apply { writeText("x") }
        db.catalogDao().upsertProducts(listOf(product("P")))
        db.catalogDao().upsertPhotos(listOf(photo("ph", "P", "shaX"), photo("other", "Q", "shaKeep")))
        val c = create("P").toEntry("create", 0, "A")
        store.insert(c)
        store.insert(UploadMedia("shaX", file.path, "P").toEntry("up", 0, "A"))
        store.insert(UploadMedia("shaKeep", kept.path, "P").toEntry("upKeep", 0, "A"))
        val parked = UploadMedia("shaParked", File(dir, "shaParked.webp").apply { writeText("x") }.path, "P").toEntry("upParked", 0, "A")
        db.outboxDao().insertAttention(attention(parked, "validation"))
        db.outboxDao().insertAttention(attention(c))
        assertTrue(repo.discardAttention("create"))
        assertNull(db.catalogDao().productById("P"))
        assertTrue(store.pending().isEmpty())
        assertTrue(db.outboxDao().attentionList().isEmpty())
        assertFalse(file.exists())
        assertFalse(File(dir, "shaParked.webp").exists()) // a file parked in attention is swept too
        assertTrue(kept.exists()) // still named by another product's live photo row
        kept.delete()
    }

    @Test fun discardingAFailedUploadDropsItsPhotoAndSiblingOps(): Unit = runBlocking {
        val f = File(dir, "s1.webp").apply { writeText("x") }
        db.catalogDao().upsertPhotos(listOf(photo("ph", "P", "s1")))
        val up = UploadMedia("s1", f.path, "P").toEntry("up", 0, "A")
        store.insert(up)
        store.insert(AddPhoto("ph", "P", 0, "s1", "s1", "s1", 1, 1).toEntry("add", 0, "A"))
        store.toAttention(store.pending().first(), attention(up, "validation"))
        assertTrue(repo.discardAttention("up"))
        assertTrue(store.pending().isEmpty())
        assertEquals(0, db.catalogDao().livePhotoCount("P"))
        assertFalse(f.exists())
    }

    @Test fun deletingASyncedPhotoTombstonesItQueuesOneDeleteAndSweepsItsFiles(): Unit = runBlocking {
        val f = File(dir, "shaD.webp").apply { writeText("x") }
        val shared = File(dir, "shaShared.webp").apply { writeText("x") }
        db.catalogDao().upsertPhotos(listOf(photo("ph", "P", "shaD").copy(shaFull = "shaShared"), photo("other", "Q", "shaShared")))
        val repo = CatalogRepository(db, api, store, { actor }, { kicks++ }, photosDir = dir)
        repo.deletePhoto("ph")
        assertEquals(listOf("DeletePhoto"), store.pending().map { it.type })
        assertEquals(0, db.catalogDao().livePhotoCount("P"))
        assertFalse(f.exists())
        assertTrue(shared.exists()) // another live row still names it
        shared.delete()
    }

    @Test fun deletingAPhotoWhoseAddIsStillQueuedCancelsItAndQueuesNothing(): Unit = runBlocking {
        val f = File(dir, "s2.webp").apply { writeText("x") }
        db.catalogDao().upsertPhotos(listOf(photo("ph", "P", "s2")))
        store.insert(UploadMedia("s2", f.path, "P").toEntry("up", 0, "A"))
        store.insert(AddPhoto("ph", "P", 0, "s2", "s2", "s2", 1, 1).toEntry("add", 0, "A"))
        repo.deletePhoto("ph")
        assertTrue(store.pending().isEmpty())
        assertEquals(0, db.catalogDao().livePhotoCount("P"))
        assertFalse(f.exists())
    }

    @Test fun discardForeignDropsOnlyOtherActorsCreatesAndKeepsMine(): Unit = runBlocking {
        db.catalogDao().upsertProducts(listOf(product("PB"), product("PA")))
        store.insert(create("PB").toEntry("b", 0, "B"))
        store.insert(create("PA").toEntry("a", 0, "A"))
        assertTrue(repo.discardForeign())
        assertEquals(listOf("a"), store.pending().map { it.opId })
        assertNull(db.catalogDao().productById("PB"))
        assertEquals("nPA", db.catalogDao().productById("PA")!!.nameEn)
    }
}
