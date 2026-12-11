package com.shaurya.shopfront.sync

import com.shaurya.shopfront.data.net.ApiError
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.CreateProductBody
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class OutboxPolicyTest {
    private fun http(status: Int, code: String? = null) =
        ApiResult.Http(status, code?.let { ApiError(it, "", JsonObject(emptyMap())) })

    private fun v(r: ApiResult<*>, op: OutboxOp? = null) = OutboxPolicy.classify(r, op)

    private val create = CreateProduct(CreateProductBody("p1", "c1", "x", 100))

    @Test fun successIsDone() = assertEquals(Verdict.Done, v(ApiResult.Ok(Unit)))
    @Test fun undecodableSuccessIsDone() = assertEquals(Verdict.Done, v(ApiResult.Decode(RuntimeException())))
    @Test fun networkRetries() = assertEquals(Verdict.Retry, v(ApiResult.Network(IOException())))
    @Test fun serverErrorRetries() { assertEquals(Verdict.Retry, v(http(500, "internal"))); assertEquals(Verdict.Retry, v(http(503))) }
    @Test fun rateLimitRetries() = assertEquals(Verdict.Retry, v(http(429, "rate_limited")))
    @Test fun unauthenticatedPauses() = assertEquals(Verdict.PauseAuth, v(http(401, "unauthenticated")))

    @Test fun pendingAndDisabledPause() {
        assertEquals(Verdict.PauseAuth, v(http(403, "pending_approval")))
        assertEquals(Verdict.PauseAuth, v(http(403, "disabled")))
    }

    @Test fun forbiddenIsAttention() = assertEquals(Verdict.Attention("forbidden"), v(http(403, "forbidden")))

    @Test fun refusalsGoToAttention() {
        assertEquals(Verdict.Attention("price_conflict"), v(http(409, "price_conflict")))
        assertEquals(Verdict.Attention("duplicate_barcode"), v(http(409, "duplicate_barcode")))
        assertEquals(Verdict.Attention("already_exists"), v(http(409, "already_exists")))
        assertEquals(Verdict.Attention("not_found"), v(http(404, "not_found")))
        assertEquals(Verdict.Attention("deleted"), v(http(410, "deleted")))
        assertEquals(Verdict.Attention("validation"), v(http(422, "validation")))
        assertEquals(Verdict.Attention("hash_mismatch"), v(http(422, "hash_mismatch")))
    }

    @Test fun tooLargeAndAnyOther4xxGoToAttention() {
        assertEquals(Verdict.Attention("too_large"), v(http(413, "too_large")))
        assertEquals(Verdict.Attention("http_400"), v(http(400)))
    }

    @Test fun goneDeleteIsDone() {
        assertEquals(Verdict.Done, v(http(410, "deleted"), DeleteProduct("p1")))
        assertEquals(Verdict.Done, v(http(410, "deleted"), DeletePhoto("ph", "p1")))
        assertEquals(Verdict.Attention("deleted"), v(http(410, "deleted"), PatchProduct("p1", JsonObject(emptyMap()))))
    }

    @Test fun alreadyExistsCreateIsDone() {
        assertEquals(Verdict.Done, v(http(409, "already_exists"), create))
        assertEquals(Verdict.Attention("already_exists"), v(http(409, "already_exists"), SetPrice("p1", 1, 2)))
    }
}
