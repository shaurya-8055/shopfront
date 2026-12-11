package com.shaurya.shopfront.data.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.Cipherer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Fixtures are copied from docs/server-api.md (decision S4). */
class ApiContractTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var api: Api
    private lateinit var creds: CredentialStore
    private lateinit var ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>

    private class FakeCipherer : Cipherer {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()
        override fun decrypt(data: ByteArray) = data.reversedArray()
    }

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        ds = PreferenceDataStoreFactory.create { tmp.newFile("c.preferences_pb") }
        creds = CredentialStore(
            ds,
            FakeCipherer(),
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(creds)).build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/api/v1/"))
            .client(client)
            .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
            .build().create(Api::class.java)
    }

    @After fun tearDown() { server.shutdown() }

    private fun reply(code: Int, body: String = "") =
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))

    private val user = UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE")

    @Test fun changesPageWithAllKindsAndTombstoneAndUnknownKind(): Unit = runBlocking {
        reply(200, """{"changes":[
          {"kind":"category","seq":1,"data":{"id":"c1","name_en":"Pens","name_hi":null,"sort_order":0,"display_style":"TILES","is_hidden":false,"seq":1,"deleted":false,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":"u1","updated_by_name":"Papa"}},
          {"kind":"product","seq":2,"data":{"id":"p1","category_id":"c1","name_en":"Gel pen","name_hi":"जेल पेन","search_aliases":null,"price_paise":1000,"unit":"PIECE","pack_size":null,"mrp_paise":null,"barcode":null,"stock_qty":null,"is_featured":false,"is_hidden":false,"seq":2,"deleted":false,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":"u1","updated_by_name":"Papa"}},
          {"kind":"photo","seq":3,"data":{"id":"ph1","product_id":"p1","position":0,"sha_thumb":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","sha_medium":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","sha_full":"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc","width":800,"height":800,"created_at":"2026-12-10T10:00:00.000000000Z","seq":3,"deleted":false,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":"u1"}},
          {"kind":"product","seq":4,"data":{"id":"p2","category_id":"c1","name_en":"Old","name_hi":null,"search_aliases":null,"price_paise":500,"unit":"KG","pack_size":null,"mrp_paise":null,"barcode":null,"stock_qty":null,"is_featured":false,"is_hidden":true,"seq":4,"deleted":true,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":null,"updated_by_name":null}},
          {"kind":"coupon","seq":5,"data":{"whatever":1}}],
          "next":5,"has_more":false}""")
        val page = (call { api.changes(0, 500) } as ApiResult.Ok).value
        assertEquals(5, page.next); assertEquals(false, page.hasMore)
        assertEquals(5, page.changes.size)
        val cat = page.changes[0].category()!!
        assertEquals("Pens", cat.nameEn); assertEquals(null, cat.nameHi)
        val prod = page.changes[1].product()!!
        assertEquals("जेल पेन", prod.nameHi); assertEquals(1000L, prod.pricePaise)
        assertEquals(800, page.changes[2].photo()!!.width)
        assertTrue(page.changes[3].product()!!.deleted)
        assertEquals("coupon", page.changes[4].kind)
        assertEquals(null, page.changes[4].product()) // unknown kind: skipped, not a crash
        assertEquals("/api/v1/changes?since=0&limit=500", server.takeRequest().path)
    }

    @Test fun writeSendsIdempotencyKeyAndBearer(): Unit = runBlocking {
        creds.saveSession("s_tok", user)
        reply(200, """{"id":"p1","category_id":"c1","name_en":"x","name_hi":null,"search_aliases":null,"price_paise":1100,"unit":"PIECE","pack_size":null,"mrp_paise":null,"barcode":null,"stock_qty":null,"is_featured":false,"is_hidden":false,"seq":9,"deleted":false,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":"u1","updated_by_name":"Papa"}""")
        val r = call { api.setPrice("p1", "key-123", SetPriceBody(1100, 1000)) }
        assertEquals(1100L, (r as ApiResult.Ok).value.pricePaise)
        val req = server.takeRequest()
        assertEquals("PUT", req.method); assertEquals("/api/v1/products/p1/price", req.path)
        assertEquals("key-123", req.getHeader("Idempotency-Key"))
        assertEquals("Bearer s_tok", req.getHeader("Authorization"))
        assertEquals("""{"price_paise":1100,"base_price_paise":1000}""", req.body.readUtf8())
    }

    @Test fun tapsBodyShapeKeyAndAccepted(): Unit = runBlocking {
        creds.saveDevice("dev1", "d_tok", "pbkdf2-sha256\$100000\$c2\$aGFzaA")
        reply(200, """{"accepted":1}""")
        val r = call { api.taps("k1", TapsBody(listOf(TapCount("0190f3a2-7c3b-7a11-8b6e-3f2a1c9d4e50", "2026-12-10", 3)))) }
        assertEquals(1, (r as ApiResult.Ok).value.accepted)
        val req = server.takeRequest()
        assertEquals("POST", req.method); assertEquals("/api/v1/taps", req.path)
        assertEquals("k1", req.getHeader("Idempotency-Key")); assertEquals("Bearer d_tok", req.getHeader("Authorization"))
        assertEquals("""{"counts":[{"product_id":"0190f3a2-7c3b-7a11-8b6e-3f2a1c9d4e50","day":"2026-12-10","count":3}]}""", req.body.readUtf8())
    }

    @Test fun deviceTokenUsedWhenNoSession(): Unit = runBlocking {
        creds.saveDevice("dev1", "d_tok", "pbkdf2-sha256\$100000\$c2\$aGFzaA")
        reply(200, """{"changes":[],"next":0,"has_more":false}""")
        call { api.changes(0, 10) }
        assertEquals("Bearer d_tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun patchCanSendNullToClearAField(): Unit = runBlocking {
        reply(200, """{"id":"p1","category_id":"c1","name_en":"x","name_hi":null,"search_aliases":null,"price_paise":1,"unit":"PIECE","pack_size":null,"mrp_paise":null,"barcode":null,"stock_qty":null,"is_featured":false,"is_hidden":false,"seq":9,"deleted":false,"updated_at":"2026-12-10T10:00:00.000000000Z","updated_by":null,"updated_by_name":null}""")
        call { api.patchProduct("p1", "k", patchOf("name_hi" to null, "name_en" to "Gel")) }
        assertEquals("""{"name_hi":null,"name_en":"Gel"}""", server.takeRequest().body.readUtf8())
    }

    @Test fun topLevelArrayDevices(): Unit = runBlocking {
        reply(200, """[{"id":"d1","kind":"DISPLAY","name":"Counter","paired_by":"u1","created_at":"2026-12-10T10:00:00.000000000Z","last_seen_at":null,"revoked_at":null}]""")
        val d = (call { api.devices() } as ApiResult.Ok).value
        assertEquals("Counter", d.single().name); assertEquals(null, d.single().lastSeenAt)
    }

    @Test fun priceConflictBecomesHttpWithExtras(): Unit = runBlocking {
        reply(409, """{"error":{"code":"price_conflict","message":"m","current_price_paise":5500,"changed_by":"Papa","changed_at":"2026-12-10T10:00:00Z"}}""")
        val r = call { api.setPrice("p1", "k", SetPriceBody(1, 2)) } as ApiResult.Http
        assertEquals(409, r.status); assertEquals("price_conflict", r.error!!.code)
    }

    @Test fun nonJsonErrorBodyIsHttpWithNullError(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        val r = call { api.me() } as ApiResult.Http
        assertEquals(502, r.status); assertEquals(null, r.error)
    }

    @Test fun serverDownIsNetwork(): Unit = runBlocking {
        server.shutdown()
        assertTrue(call { api.me() } is ApiResult.Network)
    }

    @Test fun mediaUploadIsRawBytesPut(): Unit = runBlocking {
        reply(201, """{"sha":"abc","size":4}""")
        val body = byteArrayOf(1, 2, 3, 4).toRequestBody("image/webp".toMediaType())
        val r = call { api.putMedia("abc", "k", body) } as ApiResult.Ok
        assertEquals(4L, r.value.size)
        val req = server.takeRequest()
        assertEquals("PUT", req.method); assertEquals("/api/v1/media/abc", req.path)
        assertEquals("image/webp", req.getHeader("Content-Type")); assertEquals("k", req.getHeader("Idempotency-Key"))
    }

    @Test fun deleteReturns204AsUnit(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(call { api.deleteProduct("p1", "k") } is ApiResult.Ok)
    }

    @Test fun firstRequestOfFreshStoreCarriesStoredSession(): Unit = runBlocking {
        creds.saveSession("s_persisted", user)
        val fresh = CredentialStore(ds, FakeCipherer(), CoroutineScope(SupervisorJob() + Dispatchers.IO))
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(fresh)).build()
        val api2 = Retrofit.Builder().baseUrl(server.url("/api/v1/")).client(client)
            .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType())).build().create(Api::class.java)
        reply(200, """{"id":"u1","email":"a@b.c","display_name":"Papa","role":"OWNER","status":"ACTIVE"}""")
        call { api2.me() } // immediately, before the store has necessarily loaded
        assertEquals("Bearer s_persisted", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun badSuccessBodyIsDecodeNotNetwork(): Unit = runBlocking {
        reply(200, """{"changes":"nope"}""")
        assertTrue(call { api.changes(0, 10) } is ApiResult.Decode)
    }

    @Test fun unknownKindWithNonObjectDataDoesNotFailPageAndBadKnownDataGivesNull(): Unit = runBlocking {
        reply(200, """{"changes":[{"kind":"coupon","seq":1,"data":"str"},{"kind":"product","seq":2,"data":{"id":1}}],"next":2,"has_more":false}""")
        val page = (call { api.changes(0, 10) } as ApiResult.Ok).value
        assertEquals(null, page.changes[0].product())
        assertEquals(null, page.changes[1].product())
    }

    // ---- admin routes (Task 10); shapes from docs/server-api.md "Bulk price" and "Tablet pairing and devices" ----

    @Test fun bulkPreviewSendsTheExactBodyAndKeyAndReadsTheLines(): Unit = runBlocking {
        reply(200, """[{"product_id":"p1","name":"Gel pen","old_paise":1000,"new_paise":1500}]""")
        val r = call { api.bulkPreview("k1", BulkPriceBody("c1", "ADD_RUPEES", 5, 500)) } as ApiResult.Ok
        assertEquals(1500L, r.value.single().newPaise)
        val req = server.takeRequest()
        assertEquals("/api/v1/bulk-price/preview", req.path)
        assertEquals("k1", req.getHeader("Idempotency-Key"))
        assertEquals("""{"category_id":"c1","mode":"ADD_RUPEES","amount":5,"round_to":500}""", req.body.readUtf8())
    }

    @Test fun bulkApplyReturns201WithBulkIdAndChanged(): Unit = runBlocking {
        reply(201, """{"bulk_id":"0193a1b2-0000-7000-8000-000000000001","changed":3}""")
        val r = call { api.bulkApply("k2", BulkPriceBody("c1", "ADD_PERCENT", 10, 100)) } as ApiResult.Ok
        assertEquals(3, r.value.changed)
        assertTrue(server.takeRequest().body.readUtf8().contains(""""amount":10"""))
    }

    @Test fun nothingToChangeIsA422ValidationOnAmount(): Unit = runBlocking {
        reply(422, """{"error":{"code":"validation","message":"no price would change","field":"amount"}}""")
        val r = call { api.bulkApply("k3", BulkPriceBody("c1", "ADD_RUPEES", 1, 100)) } as ApiResult.Http
        assertEquals(422, r.status); assertEquals("amount", r.error!!.extra["field"].toString().trim('"'))
    }

    @Test fun undoPreviewListsKeptItemsWithDisplayNames(): Unit = runBlocking {
        reply(200, """{"reverted":2,"kept":[{"product_id":"p2","name":"Ink","changed_by":"Papa"}]}""")
        val u = (call { api.bulkUndoPreview("b1") } as ApiResult.Ok).value
        assertEquals(2, u.reverted); assertEquals("Papa", u.kept.single().changedBy)
        val req = server.takeRequest()
        assertEquals("GET", req.method); assertEquals(null, req.getHeader("Idempotency-Key"))
    }

    @Test fun undoSendsAKeyAndAlreadyUndoneIs409(): Unit = runBlocking {
        reply(409, """{"error":{"code":"already_undone","message":"already undone"}}""")
        val r = call { api.bulkUndo("b1", "k4") } as ApiResult.Http
        assertEquals(409, r.status); assertEquals("already_undone", r.error!!.code)
        val req = server.takeRequest()
        assertEquals("POST", req.method); assertEquals("k4", req.getHeader("Idempotency-Key"))
    }

    @Test fun pairingCodeSendsNameAndPinAndReadsTheQrPayloadString(): Unit = runBlocking {
        reply(201, """{"code":"AbCdEfGhIjKlMnOpQrStUv","expires_at":"2026-12-10T10:10:00.000000000Z","qr_payload":"{\"v\":1,\"server\":\"https://shop.example\",\"code\":\"AbCdEfGhIjKlMnOpQrStUv\"}"}""")
        val r = call { api.createPairingCode("k5", PairingBody("Counter", "123456")) } as ApiResult.Ok
        assertEquals("2026-12-10T10:10:00.000000000Z", r.value.expiresAt)
        assertTrue(r.value.qrPayload.startsWith("""{"v":1"""))
        val req = server.takeRequest()
        assertEquals("k5", req.getHeader("Idempotency-Key"))
        assertEquals("""{"name":"Counter","pin":"123456"}""", req.body.readUtf8())
    }

    @Test fun revokeDevice204AndTopProducts(): Unit = runBlocking {
        reply(204)
        assertTrue(call { api.revokeDevice("d1", "k6") } is ApiResult.Ok)
        assertEquals("k6", server.takeRequest().getHeader("Idempotency-Key"))
        reply(200, """[{"product_id":"p1","name_en":"Gel pen","count":42}]""")
        val t = (call { api.topProducts(7) } as ApiResult.Ok).value
        assertEquals(42L, t.single().count)
        assertEquals("/api/v1/stats/top-products?days=7", server.takeRequest().path)
    }

    @Test fun patchUserSendsOnlyTheGivenField(): Unit = runBlocking {
        reply(200, """{"user":{"id":"u2","email":"x@y.z","display_name":"Mummy","role":"OWNER","status":"ACTIVE"}}""")
        val r = call { api.patchUser("u2", "k7", patchOf("status" to "ACTIVE")) } as ApiResult.Ok
        assertEquals("ACTIVE", r.value.user.status)
        val req = server.takeRequest()
        assertEquals("PATCH", req.method); assertEquals("""{"status":"ACTIVE"}""", req.body.readUtf8())
    }
}
