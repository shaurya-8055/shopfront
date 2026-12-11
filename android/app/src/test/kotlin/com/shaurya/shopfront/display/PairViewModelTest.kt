package com.shaurya.shopfront.display

import com.shaurya.shopfront.data.net.ApiError
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.RedeemDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PairViewModelTest {
    private val code = "abcdefghijklmnopqrstuv" // 22 chars
    private fun qr(c: String = code) = """{"v":1,"server":"https://x","code":"$c"}"""
    private val dto = RedeemDto("dev1", "d_tok", "Counter", "pbkdf2-sha256\$100000\$s\$h")

    private val sent = mutableListOf<String>()
    private val finished = mutableListOf<RedeemDto>()
    private var reply: ApiResult<RedeemDto> = ApiResult.Ok(dto)
    private fun vm() = PairViewModel({ sent += it; reply }, { finished += it })
    private fun http(status: Int) = ApiResult.Http(status, ApiError("x", "m", JsonObject(emptyMap())))

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun parsesOnlyPairingQrs(): Unit = runBlocking {
        assertEquals(code, parsePairQr(qr()))
        assertNull(parsePairQr("hello"))
        assertNull(parsePairQr("""{"v":2,"code":"$code"}"""))
        assertNull(parsePairQr(qr("short")))
    }

    @Test fun successStoresTheDevice(): Unit = runBlocking {
        val v = vm()
        v.onCode(qr())
        assertEquals(PairStage.Done, v.stage.value)
        assertEquals(listOf(dto), finished)
    }

    @Test fun lostReplyNeverResendsTheCode(): Unit = runBlocking {
        reply = ApiResult.Network(IOException("timeout"))
        val v = vm()
        v.onCode(qr())
        assertEquals(PairStage.Lost, v.stage.value)
        v.onCode(qr()) // the camera keeps seeing the same QR
        assertEquals(1, sent.size)
        assertEquals(PairStage.Lost, v.stage.value)
        assertEquals(emptyList<RedeemDto>(), finished)
    }

    @Test fun usedCodeIsRejectedAndAFreshOneWorks(): Unit = runBlocking {
        reply = http(404)
        val v = vm()
        v.onCode(qr())
        assertEquals(PairStage.Rejected, v.stage.value)
        reply = ApiResult.Ok(dto)
        v.onCode(qr("ZYXWVUTSRQPONMLKJIHGFE"))
        assertEquals(PairStage.Done, v.stage.value)
    }

    private var clock = 0L
    private fun timedVm() = PairViewModel({ sent += it; reply }, { finished += it }, { clock })

    @Test fun rateLimitedDoesNotRedeemAgainWithinAMinute(): Unit = runBlocking {
        reply = http(429)
        val v = timedVm()
        v.onCode(qr())
        assertEquals(PairStage.Busy, v.stage.value)
        repeat(50) { clock += 100; v.onCode(qr()) } // 5 s of camera frames
        assertEquals(1, sent.size)
        clock = 60_000
        reply = ApiResult.Ok(dto)
        v.onCode(qr()) // not spent by a 429, and the cool-down is over
        assertEquals(2, sent.size)
        assertEquals(PairStage.Done, v.stage.value)
    }

    @Test fun invalidReplyAlsoCoolsDownAndOtherCodesAreHeldToo(): Unit = runBlocking {
        reply = http(422)
        val v = timedVm()
        v.onCode(qr())
        assertEquals(PairStage.Invalid, v.stage.value)
        v.onCode(qr("ZYXWVUTSRQPONMLKJIHGFE"))
        assertEquals(1, sent.size)
    }

    @Test fun aNewVisitStartsScanningAndAcceptsAScan(): Unit = runBlocking {
        val first = vm()
        first.onCode(qr())
        assertEquals(PairStage.Done, first.stage.value)
        val second = vm() // "Pair again" builds a fresh view model per visit
        assertEquals(PairStage.Scanning, second.stage.value)
        second.onCode(qr("ZYXWVUTSRQPONMLKJIHGFE"))
        assertEquals(PairStage.Done, second.stage.value)
    }
}
