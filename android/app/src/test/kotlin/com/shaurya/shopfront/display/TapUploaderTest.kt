package com.shaurya.shopfront.display

import com.shaurya.shopfront.data.net.ApiError
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.TapsAcceptedDto
import com.shaurya.shopfront.data.net.TapsBody
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

class TapUploaderTest {
    private val now = Instant.parse("2026-12-11T06:00:00Z") // 11:30 IST on 2026-12-11
    private val store = FakeTapStore()
    private val sent = mutableListOf<Pair<String, TapsBody>>()
    private var replies = ArrayDeque<ApiResult<TapsAcceptedDto>>()
    private var keyN = 0
    private var authLost = 0

    private fun uploader() = TapUploader(
        store,
        { k, b -> sent += k to b; replies.removeFirstOrNull() ?: ApiResult.Ok(TapsAcceptedDto(b.counts.size)) },
        onAuthLost = { authLost++ }, now = { now }, newKey = { "k${++keyN}" },
    )

    private fun http(status: Int) = ApiResult.Http(status, ApiError("validation", "", JsonObject(emptyMap())))
    private suspend fun seed(days: Int, perDay: Int = 1) {
        for (d in 1..days) for (p in 1..perDay) store.addTap("p$p", "2026-12-%02d".format(d), 2)
    }

    @Test fun nothing_to_send_sends_nothing(): Unit = runBlocking {
        store.addTap("p", "2026-12-11", 5) // today only
        assertEquals(TapUploadResult.Done, uploader().run())
        assertTrue(sent.isEmpty()) // an empty batch would be a stored 422
    }

    @Test fun past_days_only_and_success_deletes_rows_and_key(): Unit = runBlocking {
        store.addTap("p", "2026-12-10", 3); store.addTap("p", "2026-12-11", 5)
        assertEquals(TapUploadResult.Done, uploader().run())
        assertEquals(1, sent.size)
        assertEquals(listOf("2026-12-10"), sent[0].second.counts.map { it.day })
        assertEquals(3, sent[0].second.counts[0].count)
        assertTrue(store.saved.isEmpty())
        assertEquals(mapOf("p" to "2026-12-11" to 5), store.counts) // today's row is untouched
    }

    @Test fun retryable_failures_keep_rows_and_same_key_byte_identical(): Unit = runBlocking {
        seed(1)
        for (fail in listOf(ApiResult.Network(IOException()), http(500), http(429), http(408), http(425))) {
            replies += fail
            assertEquals(TapUploadResult.Retry, uploader().run())
        }
        store.addTap("late", "2026-12-09", 1) // a row that appears after the batch was frozen must not join it
        assertEquals(TapUploadResult.Done, uploader().run())
        val first = sent.first()
        assertEquals(1, sent.take(6).map { it.first }.distinct().size)
        assertTrue(sent.take(6).all { it.second == first.second })
        assertEquals("k1", first.first)
        assertEquals("late", sent.last().second.counts.single().productId) // went out as its own batch, own key
        assertNotEquals("k1", sent.last().first)
        assertTrue(store.saved.isEmpty())
    }

    @Test fun a_422_is_terminal_and_the_next_run_uses_a_new_key(): Unit = runBlocking {
        seed(1)
        replies += http(422)
        assertEquals(TapUploadResult.Done, uploader().run())
        assertTrue(store.saved.isEmpty()) // dropped, not looping forever
        store.addTap("q", "2026-12-10", 1)
        assertEquals(TapUploadResult.Done, uploader().run())
        assertEquals(listOf("k1", "k2"), sent.map { it.first })
        assertEquals("q", sent[1].second.counts.single().productId)
    }

    @Test fun more_than_500_rows_go_out_500_per_batch_each_with_its_own_key(): Unit = runBlocking {
        seed(days = 2, perDay = 600) // 1200 rows on 2 past days
        assertEquals(TapUploadResult.Done, uploader().run())
        assertEquals(listOf(500, 500, 200), sent.map { it.second.counts.size })
        assertEquals(3, sent.map { it.first }.distinct().size)
    }

    @Test fun a_401_stops_and_flags_auth_lost_keeping_the_batch(): Unit = runBlocking {
        seed(1)
        replies += http(401)
        assertEquals(TapUploadResult.Unauthorized, uploader().run())
        assertEquals(1, authLost); assertEquals(1, store.saved.size)
    }
}
