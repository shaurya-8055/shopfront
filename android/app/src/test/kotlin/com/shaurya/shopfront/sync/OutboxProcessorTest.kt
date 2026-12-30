package com.shaurya.shopfront.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.photoOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.OutboxEntity
import com.shaurya.shopfront.data.net.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response
import java.io.IOException

private class FakeStore : OutboxStore {
    val queue = mutableListOf<OutboxEntity>()
    val attn = mutableListOf<AttentionEntity>()
    val finished = mutableListOf<Pair<String, Any?>>()
    private var seq = 0L
    override suspend fun pending() = queue.sortedBy { it.localSeq }
    override suspend fun attentionRefs() = attn.flatMap { listOfNotNull(it.entityId, it.productId) }.toSet()
    override suspend fun attention(opId: String) = attn.find { it.opId == opId }
    override suspend fun toAttention(entry: OutboxEntity, row: AttentionEntity) { attn += row; queue.removeAll { it.opId == entry.opId } }
    override suspend fun finish(opId: String, row: Any?) { queue.removeAll { it.opId == opId }; finished += opId to row }
    override suspend fun bumpAttempts(opId: String) { queue.replaceAll { if (it.opId == opId) it.copy(attempts = it.attempts + 1) else it } }
    override suspend fun insert(entry: OutboxEntity): Long { val s = ++seq; queue += entry.copy(localSeq = s); return s }
    override suspend fun delete(opId: String) { queue.removeAll { it.opId == opId } }
    override suspend fun deleteAttention(opId: String) { attn.removeAll { it.opId == opId } }
}

/** One recorded request. [id] is the path id (or sha) the call targeted. */
private data class Sent(val method: String, val id: String, val key: String)

private open class FakeApi(val respond: (Sent) -> Response<*>) : Api {
    val sent = mutableListOf<Sent>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> go(method: String, id: String, key: String = ""): Response<T> {
        val s = Sent(method, id, key)
        sent += s
        return respond(s) as Response<T>
    }

    override suspend fun healthz() = error("unused")
    override suspend fun signInGoogle(body: GoogleSignInBody) = error("unused")
    override suspend fun logout() = error("unused")
    override suspend fun me() = error("unused")
    override suspend fun users() = error("unused")
    override suspend fun patchUser(id: String, key: String, body: JsonObject) = error("unused")
    override suspend fun createCategory(key: String, body: CreateCategoryBody) = go<CategoryDto>("createCategory", body.id, key)
    override suspend fun patchCategory(id: String, key: String, body: JsonObject) = go<CategoryDto>("patchCategory", id, key)
    override suspend fun createProduct(key: String, body: CreateProductBody) = go<ProductDto>("createProduct", body.id, key)
    override suspend fun product(id: String) = go<ProductDto>("product", id)
    override suspend fun patchProduct(id: String, key: String, body: JsonObject) = go<ProductDto>("patchProduct", id, key)
    override suspend fun deleteProduct(id: String, key: String) = go<Unit>("deleteProduct", id, key)
    override suspend fun setPrice(id: String, key: String, body: SetPriceBody) = go<ProductDto>("setPrice", id, key)
    override suspend fun priceHistory(id: String) = error("unused")
    override suspend fun putMedia(sha: String, key: String, body: RequestBody) = go<MediaPutDto>("putMedia", sha, key)
    override suspend fun createPhoto(productId: String, key: String, body: CreatePhotoBody) = go<PhotoDto>("createPhoto", body.id, key)
    override suspend fun patchPhoto(id: String, key: String, body: JsonObject) = go<PhotoDto>("patchPhoto", id, key)
    override suspend fun deletePhoto(id: String, key: String) = go<Unit>("deletePhoto", id, key)
    override suspend fun changes(since: Long, limit: Int) = error("unused")
    override suspend fun bulkPreview(key: String, body: BulkPriceBody) = error("unused")
    override suspend fun bulkApply(key: String, body: BulkPriceBody) = error("unused")
    override suspend fun bulkUndo(id: String, key: String) = error("unused")
    override suspend fun bulkUndoPreview(id: String) = error("unused")
    override suspend fun createPairingCode(key: String, body: PairingBody) = error("unused")
    override suspend fun redeem(body: RedeemBody) = error("unused")
    override suspend fun devices() = error("unused")
    override suspend fun revokeDevice(id: String, key: String) = error("unused")
    override suspend fun taps(key: String, body: TapsBody) = error("unused")
    override suspend fun topProducts(days: Int) = error("unused")
    override suspend fun appLatest() = error("unused")
    override suspend fun banners() = error("unused")
    override suspend fun createBanner(key: String, body: com.shaurya.shopfront.data.net.CreateBannerBody) = error("unused")
    override suspend fun patchBanner(id: String, key: String, body: JsonObject) = error("unused")
    override suspend fun deleteBanner(id: String, key: String) = error("unused")
}

class OutboxProcessorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun product(id: String) = ProductDto(id, "c", "n", null, null, 100, "PIECE", null, null, null, null, false, false, 5, false, "t")
    private fun err(status: Int, code: String, extra: Map<String, String> = emptyMap()): Response<Any> {
        val x = extra.entries.joinToString("") { ""","${it.key}":"${it.value}"""" }
        return Response.error(status, """{"error":{"code":"$code","message":"m"$x}}""".toResponseBody("application/json".toMediaType()))
    }
    private fun ok(method: String, id: String): Response<*> = when (method) {
        "deleteProduct", "deletePhoto" -> Response.success(204, Unit)
        "putMedia" -> Response.success(MediaPutDto(id, 1))
        else -> Response.success(product(id))
    }

    private class Env(val store: FakeStore, val api: FakeApi) {
        var canRun = true
        var me: String? = "A"
        var authLost = 0
        var pulls = 0
        val pauses = mutableListOf<Long>()
        val processor = OutboxProcessor(store, api, { canRun }, { me }, { authLost++ }, { pulls++ }, { pauses += it }, { 1L })
        fun run() = runBlocking { processor.runOnce() }
    }

    private fun env(respond: (Sent) -> Response<*>) = Env(FakeStore(), FakeApi(respond))

    private fun Env.add(op: OutboxOp, opId: String, actor: String? = "A") { runBlocking { store.insert(op.toEntry(opId, 0, actor)) } }
    private fun patch(id: String) = PatchProduct(id, JsonObject(mapOf("name_en" to JsonPrimitive("x"))))

    @Test fun thirtyOpsAcrossThreeProductsDrainInOrderEachWithItsOwnKey() {
        val e = env { ok(it.method, it.id) }
        val ids = listOf("A", "B", "C")
        repeat(30) { e.add(patch(ids[it % 3]), "op$it") }
        assertEquals(RunResult.Drained, e.run())
        assertEquals((0 until 30).map { "op$it" }, e.api.sent.map { it.key })
        assertEquals(30, e.api.sent.map { it.key }.toSet().size)
        assertTrue(e.store.queue.isEmpty())
        assertEquals(1, e.pulls)
        // the 26th request onward is paced (C5)
        assertEquals(5, e.pauses.size)
    }

    @Test fun duplicateBarcodeParksThatProductOnlyAndLaterOpsWait() {
        val e = env { if (it.key == "op4") err(409, "duplicate_barcode") else ok(it.method, it.id) }
        val ids = listOf("A", "B", "C")
        repeat(9) { e.add(patch(ids[it % 3]), "op$it") } // op4 is product B's
        assertEquals(RunResult.Drained, e.run())
        assertEquals(listOf("op4"), e.store.attn.map { it.opId })
        assertEquals("duplicate_barcode", e.store.attn.single().reason)
        assertEquals(listOf("op7"), e.store.queue.map { it.opId }) // B's later op waits, nothing else is left
        assertFalse("op7" in e.api.sent.map { it.key })
        assertEquals(7, e.store.finished.size) // A and C all went, plus B's op1 ahead of the refusal
    }

    @Test fun networkFailureStopsThenResumesWithTheSameKey() {
        var fail = true
        val e = env { if (it.key == "op12" && fail) throw IOException("down") else ok(it.method, it.id) }
        repeat(20) { e.add(patch("P"), "op$it") }
        assertEquals(RunResult.Retry(false), e.run())
        assertEquals(8, e.store.queue.size)
        assertEquals("op12", e.store.queue.first().opId)
        assertEquals(1, e.store.queue.first().attempts)
        fail = false
        assertEquals(RunResult.Drained, e.run())
        assertEquals(listOf("op12", "op12"), e.api.sent.map { it.key }.filter { it == "op12" })
        assertTrue(e.store.queue.isEmpty())
    }

    @Test fun unauthorizedPausesLeavesEntriesAndClearsSession() {
        val e = env { err(401, "unauthenticated") }
        repeat(3) { e.add(patch("P"), "op$it") }
        assertEquals(RunResult.Paused, e.run())
        assertEquals(1, e.authLost)
        assertEquals(3, e.store.queue.size)
        assertEquals(1, e.api.sent.size) // stops all calls after a 401 (C12)
        assertEquals(0, e.pulls)
    }

    @Test fun notSignedInDoesNothing() {
        val e = env { ok(it.method, it.id) }
        e.add(patch("P"), "op0"); e.canRun = false
        assertEquals(RunResult.Paused, e.run())
        assertTrue(e.api.sent.isEmpty())
    }

    @Test fun uploadsPrecedeTheirAddPhoto() {
        val f = tmp.newFile("sha1.webp")
        val e = env { ok(it.method, it.id) }
        listOf("s1", "s2", "s3").forEachIndexed { i, s -> e.add(UploadMedia(s, f.path, "P"), "u$i") }
        e.add(AddPhoto("ph", "P", 0, "s1", "s2", "s3", 1600, 1600), "add")
        e.run()
        assertEquals(listOf("putMedia", "putMedia", "putMedia", "createPhoto"), e.api.sent.map { it.method })
    }

    @Test fun missingPhotoFileGoesToAttentionAndBlocksItsAddPhoto() {
        val e = env { ok(it.method, it.id) }
        e.add(UploadMedia("s1", "/nope/s1.webp", "P"), "u0")
        e.add(AddPhoto("ph", "P", 0, "s1", "s1", "s1", 1, 1), "add")
        e.run()
        assertEquals("file_missing", e.store.attn.single().reason)
        assertTrue(e.api.sent.isEmpty())
    }

    @Test fun refusedCategoryBlocksItsPatchesAndProducts() {
        val e = env { if (it.method == "createCategory") err(422, "validation") else ok(it.method, it.id) }
        e.add(CreateCategory(CreateCategoryBody("C", "x", "TILES")), "cat")
        e.add(PatchCategory("C", JsonObject(emptyMap())), "catPatch")
        e.add(CreateProduct(CreateProductBody("P", "C", "x", 100)), "prod")
        e.add(patch("P"), "patchP") // after the blocked create of P: must not jump ahead of it
        e.add(patch("Q"), "other")
        e.run()
        assertEquals(listOf("createCategory", "patchProduct"), e.api.sent.map { it.method })
        assertEquals(listOf("catPatch", "prod", "patchP"), e.store.queue.map { it.opId })
    }

    @Test fun priceConflictKeepsItsExtrasForSetMine() {
        val e = env { err(409, "price_conflict", mapOf("current_price_paise" to "6000")) }
        e.add(SetPrice("P", 5000, 4000), "sp")
        e.run()
        assertTrue(e.store.attn.single().details.contains("6000"))
    }

    @Test fun retriedAttentionOpGetsANewKeyAndKeepsItsPlaceAheadOfWaitingOps() {
        val e = env { if (it.key == "create") err(409, "duplicate_barcode") else ok(it.method, it.id) }
        e.add(CreateProduct(CreateProductBody("P", "C", "x", 100, barcode = "1234")), "create")
        e.add(SetPrice("P", 200, 100), "price")
        e.run()
        assertEquals(listOf("price"), e.store.queue.map { it.opId })
        val edited = CreateProduct(CreateProductBody("P", "C", "x", 100, barcode = "5678"))
        assertTrue(runBlocking { e.store.reissue("create", edited, "create2", 5, "A") })
        assertTrue(e.store.attn.isEmpty())
        assertEquals(listOf("create2", "price"), e.store.queue.map { it.opId }) // new key, still first
        e.api.sent.clear()
        e.run()
        assertEquals(listOf("create2", "price"), e.api.sent.map { it.key })
        assertFalse("create" in e.api.sent.map { it.key })
    }

    @Test fun goneDeleteCountsAsDone() {
        val e = env { err(410, "deleted") }
        e.add(DeleteProduct("P"), "del")
        e.run()
        assertTrue(e.store.attn.isEmpty() && e.store.queue.isEmpty())
    }

    @Test fun alreadyExistsCreateIsDoneAndTheProductIsRefetched() {
        val e = env { if (it.method == "createProduct") err(409, "already_exists") else ok(it.method, it.id) }
        e.add(CreateProduct(CreateProductBody("P", "C", "x", 100)), "create")
        e.run()
        assertEquals(listOf("createProduct", "product"), e.api.sent.map { it.method })
        assertTrue(e.store.attn.isEmpty())
        assertEquals("P", (e.store.finished.single().second as ProductDto).id)
    }

    @Test fun rateLimitWaitsInsideTheRunThenContinuesWithTheSameKey() {
        var n = 0
        val e = env { if (n++ == 0) err(429, "rate_limited") else ok(it.method, it.id) }
        e.add(patch("P"), "op0")
        assertEquals(RunResult.Drained, e.run())
        assertEquals(listOf(OutboxProcessor.RATE_WAIT_MS), e.pauses)
        assertEquals(listOf("op0", "op0"), e.api.sent.map { it.key })
    }

    @Test fun persistentRateLimitReturnsRateLimitedRetry() {
        val e = env { err(429, "rate_limited") }
        e.add(patch("P"), "op0")
        assertEquals(RunResult.Retry(rateLimited = true), e.run())
        assertEquals(OutboxProcessor.MAX_RATE_TRIES, e.api.sent.size)
        assertEquals(1, e.store.queue.size)
    }

    @Test fun opsRoundTripThroughJsonIncludingPatchNulls() {
        val op = PatchProduct("P", JsonObject(mapOf("barcode" to kotlinx.serialization.json.JsonNull)))
        val back = decodeOp(op.encode())
        assertEquals(op, back)
        assertEquals("P", back!!.entityId); assertEquals("P", back.productId)
    }

    @Test fun reissuedCategoryStillRunsBeforeItsProductsAndTheirPatches() {
        val e = env { if (it.key == "cat") err(422, "validation") else ok(it.method, it.id) }
        e.add(CreateCategory(CreateCategoryBody("C", "x", "TILES")), "cat")
        e.add(CreateProduct(CreateProductBody("P", "C", "x", 100)), "prod")
        e.add(patch("P"), "patchP")
        e.add(patch("Q"), "other")
        e.run()
        assertEquals(listOf("prod", "patchP"), e.store.queue.map { it.opId })
        assertTrue(runBlocking { e.store.reissue("cat", CreateCategory(CreateCategoryBody("C", "fixed", "TILES")), "cat2", 2, "A") })
        assertEquals(listOf("cat2", "prod", "patchP"), e.store.queue.map { it.opId })
        e.api.sent.clear()
        e.run()
        assertEquals(listOf("cat2", "prod", "patchP"), e.api.sent.map { it.key })
    }

    @Test fun entriesOfAnotherActorAreNeverSentUntilThatActorIsBack() {
        val e = env { ok(it.method, it.id) }
        e.add(patch("P"), "a1", "A")
        e.add(patch("P"), "b1", "B")
        e.add(patch("Q"), "q", "B")
        e.add(patch("R"), "legacy", null)
        e.me = "B"
        assertEquals(RunResult.Drained, e.run())
        // A's a1 is held, and B's own b1 waits behind it (same product); q goes.
        assertEquals(listOf("q"), e.api.sent.map { it.key })
        assertEquals(listOf("a1", "b1", "legacy"), e.store.queue.map { it.opId })
        e.me = "A"
        e.api.sent.clear()
        e.run()
        assertEquals(listOf("a1"), e.api.sent.map { it.key }) // A is current again; B's and the unknown-actor entries stay
        assertEquals(listOf("b1", "legacy"), e.store.queue.map { it.opId })
    }

    @Test fun lostSessionSetsTheRealAuthBlockAndClearsRealCredentials() = runBlocking {
        val block = AuthBlock(PreferenceDataStoreFactory.create { tmp.newFile("b.preferences_pb") })
        val creds = CredentialStore(
            PreferenceDataStoreFactory.create { tmp.newFile("c.preferences_pb") }, IdentityCipher,
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        creds.saveSession("s_x", UserDto("A", "a@b.c", "Papa", "OWNER", "ACTIVE"))
        assertFalse(block.isBlocked())
        authLost(block, creds)()
        assertTrue(block.isBlocked())
        assertNull(creds.currentToken())
        assertNull(creds.state.value!!.me)
    }

    @Test fun photoOpsPutThreeUploadsBeforeEachAddPhoto() {
        fun shot(n: Int) = ProcessedShot(
            mapOf(320 to File("/p/t$n.webp"), 800 to File("/p/m$n.webp"), 1600 to File("/p/f$n.webp")),
            mapOf(320 to "t$n", 800 to "m$n", 1600 to "f$n"), 1600, 1600, false, 0,
        )
        var n = 0
        val ops = photoOps("P", listOf(1, 2), listOf(shot(1), shot(2))) { "ph${++n}" }
        assertEquals(listOf("UploadMedia", "UploadMedia", "UploadMedia", "AddPhoto", "UploadMedia", "UploadMedia", "UploadMedia", "AddPhoto"), ops.map { it.typeName() })
        val add2 = ops.last() as AddPhoto
        assertEquals(listOf(2, "t2", "m2", "f2"), listOf(add2.position, add2.shaThumb, add2.shaMedium, add2.shaFull))
        assertEquals(listOf("t1", "m1", "f1"), ops.take(3).map { (it as UploadMedia).sha })
        assertTrue(ops.all { it.productId == "P" })
    }
}

private object IdentityCipher : com.shaurya.shopfront.data.Cipherer {
    override fun encrypt(plain: ByteArray) = plain
    override fun decrypt(data: ByteArray) = data
}
