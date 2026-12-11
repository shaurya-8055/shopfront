package com.shaurya.shopfront.display

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.RedeemBody
import com.shaurya.shopfront.data.net.RedeemDto
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.sync.SyncResumer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject

enum class PairStage { Scanning, Working, Invalid, Rejected, Lost, Busy, Done }

private const val COOL_MS = 60_000L
private val CODE = Regex("[A-Za-z0-9_-]{22}")

/** `{"v":1,"server":"…","code":"<22 base64url chars>"}` -> the code, or null if this is not a pairing QR. */
fun parsePairQr(raw: String): String? = runCatching {
    val o = Json.parseToJsonElement(raw).jsonObject
    o["code"]?.jsonPrimitive?.contentOrNull?.takeIf { o["v"]?.jsonPrimitive?.intOrNull == 1 && CODE.matches(it) }
}.getOrNull()

@HiltViewModel
class PairViewModel(
    private val redeem: suspend (String) -> ApiResult<RedeemDto>,
    /** Stores the device, lifts the auth block and switches to display mode, in that order. */
    private val finish: suspend (RedeemDto) -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) : ViewModel() {
    @Inject constructor(api: Api, creds: CredentialStore, modes: ModeStore, sync: SyncResumer) : this(
        { call { api.redeem(RedeemBody(it)) } },
        { r ->
            creds.saveDevice(r.deviceId, r.deviceToken, r.pinHash)
            sync.resume() // before the mode switch, so the first pull never sees an old auth block
            modes.set(Mode.DISPLAY)
        },
    )

    private val _stage = MutableStateFlow(PairStage.Scanning)
    val stage: StateFlow<PairStage> = _stage

    /** Codes already sent. redeem is not idempotent (C14): a sent code is never sent again, so a rescan of the same QR is ignored. */
    private val spent = HashSet<String>()

    /** After a 429 or 422 the camera would otherwise call redeem on every frame, and the shop IP is rate limited. */
    private var coolUntil = Long.MIN_VALUE

    fun onCode(raw: String) {
        if (_stage.value == PairStage.Working || _stage.value == PairStage.Done) return // also dedupes a code in flight
        if (now() < coolUntil) return
        val code = parsePairQr(raw) ?: run { _stage.value = PairStage.Invalid; return }
        if (code in spent) return
        _stage.value = PairStage.Working
        viewModelScope.launch {
            _stage.value = when (val r = redeem(code)) {
                is ApiResult.Ok -> {
                    spent += code
                    try { finish(r.value); PairStage.Done } catch (e: CancellationException) { throw e } catch (_: Exception) { PairStage.Lost }
                }
                is ApiResult.Http -> when (r.status) {
                    404 -> { spent += code; PairStage.Rejected }
                    429 -> { coolUntil = now() + COOL_MS; PairStage.Busy } // not spent: the same QR may be tried after the pause
                    422 -> { coolUntil = now() + COOL_MS; PairStage.Invalid }
                    else -> { spent += code; PairStage.Lost }
                }
                // Network error or timeout after sending, or an undecodable reply: the code may be used up already.
                else -> { spent += code; PairStage.Lost }
            }
        }
    }
}
