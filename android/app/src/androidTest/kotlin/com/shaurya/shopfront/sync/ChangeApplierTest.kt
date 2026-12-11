package com.shaurya.shopfront.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.OutboxEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.CategoryDto
import com.shaurya.shopfront.data.net.ChangeRow
import com.shaurya.shopfront.data.net.ChangesPage
import com.shaurya.shopfront.data.net.PhotoDto
import com.shaurya.shopfront.data.net.ProductDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.UUID

/** Pages are a [ChangesPage], an [Http] error, or an IOException to throw. Every other Api method throws. */
private class Http(val status: Int, val code: String = "x")

private class FakeFeed : Api by unusedApi() {
    val pages = mutableMapOf<Long, Any>()
    var calls = 0

    override suspend fun changes(since: Long, limit: Int): Response<ChangesPage> {
        calls++
        return when (val r = pages.getValue(since)) {
            is ChangesPage -> Response.success(r)
            is Http -> Response.error(r.status, """{"error":{"code":"${r.code}","message":"m"}}""".toResponseBody())
            is IOException -> throw r
            else -> error("bad fixture")
        }
    }
}

private fun unusedApi(): Api = Proxy.newProxyInstance(Api::class.java.classLoader, arrayOf(Api::class.java)) { _, m, _ ->
    throw UnsupportedOperationException(m.name)
} as Api

class ChangeApplierTest {
    private lateinit var db: AppDatabase
    private lateinit var feed: FakeFeed
    private lateinit var sync: PullSync
    private lateinit var block: AuthBlock
    private lateinit var scope: CoroutineScope
    private var clock = 1_000L

    @Before fun setUp() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        feed = FakeFeed()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        block = AuthBlock(PreferenceDataStoreFactory.create(scope = scope) {
            File(ctx.cacheDir, "t-${UUID.randomUUID()}.preferences_pb")
        })
        sync = PullSync(feed, ChangeApplier(db), db.miscDao(), block, { true }, { clock })
    }

    @After fun tearDown() { db.close(); scope.cancel() }

    private fun cat(id: String, seq: Long, deleted: Boolean = false) = CategoryDto(
        id, "Cat $id", null, 0, "TILES", false, seq, deleted, "t")

    private fun prod(id: String, seq: Long, name: String = "P $id", deleted: Boolean = false) = ProductDto(
        id, "c1", name, null, null, 1000, "PIECE", null, null, null, null, false, false, seq, deleted, "t")

    private fun photo(id: String, seq: Long) = PhotoDto(id, "p1", 0, "t$id", "m$id", "f$id", 1, 1, "t", seq, false, "t")

    private fun row(d: CategoryDto) = ChangeRow("category", d.seq, ApiJson.encodeToJsonElement(CategoryDto.serializer(), d))
    private fun row(d: ProductDto) = ChangeRow("product", d.seq, ApiJson.encodeToJsonElement(ProductDto.serializer(), d))
    private fun row(d: PhotoDto) = ChangeRow("photo", d.seq, ApiJson.encodeToJsonElement(PhotoDto.serializer(), d))
    private fun page(vararg r: ChangeRow, next: Long, more: Boolean = false) = ChangesPage(r.toList(), next, more)

    private val cursor get() = runBlocking { db.miscDao().syncState()?.cursor }
    private fun name(id: String) = runBlocking { db.catalogDao().product(id).first()?.product?.nameEn }

    private fun pendingOp(entityId: String) = runBlocking {
        db.outboxDao().insert(OutboxEntity(opId = "op-$entityId", type = "PatchProduct", entityId = entityId,
            productId = entityId, payload = "{}", attempts = 0, createdAt = 0))
    }

    @Test fun threePagesAllApplied(): Unit = runBlocking {
        feed.pages[0] = page(row(cat("c1", 1)), row(prod("p1", 2)), next = 2, more = true)
        feed.pages[2] = page(row(photo("ph1", 3)), row(prod("p2", 4)), next = 4, more = true)
        feed.pages[4] = page(row(prod("p3", 5)), row(prod("p4", 6)), next = 6)
        val counts = mutableListOf<Int>()
        val out = sync.pullAll { counts += it }
        assertEquals(PullOutcome.Ok(6), out)
        assertEquals(listOf(2, 2, 2), counts)
        assertEquals(6L, cursor)
        assertEquals(listOf("p1", "p2", "p3", "p4"), (1..4).map { "p$it" }.filter { name(it) != null })
        assertEquals(1, db.catalogDao().allPhotoShas().size)
        assertEquals(1_000L, db.miscDao().syncState()!!.lastSuccessAt)
    }

    @Test fun tombstoneRemovesProduct(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1)), next = 1)
        feed.pages[1] = page(row(prod("p1", 2, deleted = true)), next = 2)
        sync.pullAll(); assertNotNull(name("p1"))
        sync.pullAll(); assertNull(name("p1"))
    }

    @Test fun pendingOpKeepsLocalNameThenServerWinsAfterDrain(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1, "Old")), next = 1)
        sync.pullAll()
        pendingOp("p1")
        feed.pages[1] = page(row(prod("p1", 5, "Newer on server")), next = 5)
        assertEquals(PullOutcome.Ok(0), sync.pullAll())
        assertEquals("Old", name("p1"))                       // local edit stays
        assertEquals(5L, cursor)                              // but the cursor moved on
        assertEquals(1, db.miscDao().deferredFor(listOf("p1")).size)

        db.outboxDao().delete("op-p1")                        // outbox drained
        feed.pages[5] = page(next = 5)                        // nothing new in the feed
        assertEquals(PullOutcome.Ok(1), sync.pullAll())
        assertEquals("Newer on server", name("p1"))
        assertTrue(db.miscDao().deferredFor(listOf("p1")).isEmpty())
    }

    @Test fun olderDeferredRowNeverOverwritesNewerLocal(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1, "v1")), next = 1)
        sync.pullAll()
        pendingOp("p1")
        feed.pages[1] = page(row(prod("p1", 3, "v3")), next = 3)
        sync.pullAll()                                        // v3 deferred
        // a write response (task 6) stored a newer row meanwhile
        db.catalogDao().upsertProducts(listOf(com.shaurya.shopfront.data.db.ProductEntity(
            "p1", "c1", "v7 from write response", null, null, 1000, "PIECE", null, null, null, null,
            false, false, 7, false, "t", null, null)))
        db.outboxDao().delete("op-p1")
        feed.pages[3] = page(next = 3)
        sync.pullAll()
        assertEquals("v7 from write response", name("p1"))
        assertTrue(db.miscDao().deferredFor(listOf("p1")).isEmpty())
    }

    @Test fun failureOnPage2KeepsPage1AndItsCursor(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1)), next = 1, more = true)
        feed.pages[1] = Http(500)
        assertEquals(PullOutcome.Failed, sync.pullAll())
        assertNotNull(name("p1"))
        assertEquals(1L, cursor)
        assertNull(db.miscDao().syncState()!!.lastSuccessAt)
    }

    @Test fun unauthorizedOnPage2StopsAndBlocks(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1)), next = 1, more = true)
        feed.pages[1] = Http(401)
        assertEquals(PullOutcome.Unauthorized, sync.pullAll())
        assertNotNull(name("p1"))
        assertEquals(1L, cursor)
        assertTrue(block.isBlocked())
        val before = feed.calls
        assertEquals(PullOutcome.Unauthorized, sync.pullAll())
        assertEquals(before, feed.calls)                      // no call while blocked
        block.set(false)
        feed.pages[1] = page(row(prod("p2", 2)), next = 2)
        assertEquals(PullOutcome.Ok(1), sync.pullAll())
    }

    @Test fun pendingApproval403IsUnauthorizedAndBlocks(): Unit = runBlocking {
        feed.pages[0] = Http(403, "pending_approval")
        assertEquals(PullOutcome.Unauthorized, sync.pullAll())
        assertTrue(block.isBlocked())
    }

    @Test fun otherErrorsAreFailedAndDoNotBlock(): Unit = runBlocking {
        feed.pages[0] = Http(403, "x") // not an auth 403
        assertEquals(PullOutcome.Failed, sync.pullAll())
        feed.pages[0] = Http(429)
        assertEquals(PullOutcome.Failed, sync.pullAll())
        feed.pages[0] = Http(503)
        assertEquals(PullOutcome.Failed, sync.pullAll())
        assertTrue(!block.isBlocked())
    }

    @Test fun networkErrorIsFailed(): Unit = runBlocking {
        feed.pages[0] = IOException("offline")
        assertEquals(PullOutcome.Failed, sync.pullAll())
    }

    @Test fun applyingTheSamePageTwiceIsHarmless(): Unit = runBlocking {
        val applier = ChangeApplier(db)
        val p = page(row(cat("c1", 1)), row(prod("p1", 2)), row(photo("ph1", 3)), next = 3)
        assertEquals(3, applier.apply(p))
        assertEquals(0, applier.apply(p))   // replay: no change counted
        assertEquals(3L, cursor)
        assertEquals("P p1", name("p1"))
        assertEquals(1, db.catalogDao().allPhotoShas().size)
    }

    @Test fun deferredTombstoneRemovesProductAfterDrain(): Unit = runBlocking {
        feed.pages[0] = page(row(prod("p1", 1)), next = 1)
        sync.pullAll()
        pendingOp("p1")
        feed.pages[1] = page(row(prod("p1", 4, deleted = true)), next = 4)
        sync.pullAll()
        assertNotNull(name("p1"))                             // still shown while the op is pending
        db.outboxDao().delete("op-p1")
        feed.pages[4] = page(next = 4)
        sync.pullAll()
        assertNull(name("p1"))
    }

    @Test fun unknownKindAndMalformedRowsAreSkipped(): Unit = runBlocking {
        val widget = ChangeRow("widget", 1, JsonObject(mapOf("id" to JsonPrimitive("w"))))
        val broken = ChangeRow("product", 2, JsonObject(mapOf("id" to JsonPrimitive("bad"))))
        feed.pages[0] = page(widget, broken, row(prod("p1", 3)), next = 3)
        assertEquals(PullOutcome.Ok(1), sync.pullAll())
        assertNotNull(name("p1"))
        assertEquals(3L, cursor)
    }

    @Test fun noCredentialsMeansNoCall(): Unit = runBlocking {
        val s = PullSync(feed, ChangeApplier(db), db.miscDao(), block, { false })
        assertEquals(PullOutcome.Unauthorized, s.pullAll())
        assertEquals(0, feed.calls)
    }
}
