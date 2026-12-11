package com.shaurya.shopfront.sync

import com.shaurya.shopfront.data.net.ApiResult

sealed interface Verdict {
    data object Done : Verdict
    data object Retry : Verdict
    data object PauseAuth : Verdict
    data class Attention(val code: String) : Verdict
}

object OutboxPolicy {
    private val AUTH_403 = setOf("pending_approval", "disabled")

    /**
     * [op] adds the cases where the wanted state already holds (C4): 410 on a delete, `already_exists` on a create.
     * 429 is a Retry here; the processor paces it inside the run (C5).
     */
    fun classify(result: ApiResult<*>, op: OutboxOp? = null): Verdict = when (result) {
        is ApiResult.Ok -> Verdict.Done
        is ApiResult.Network -> Verdict.Retry
        // A 2xx whose body did not decode: the server applied it, and a retry would replay the same bytes.
        is ApiResult.Decode -> Verdict.Done
        is ApiResult.Http -> {
            val code = result.error?.code
            val s = result.status
            when {
                s == 401 -> Verdict.PauseAuth
                s == 403 && code in AUTH_403 -> Verdict.PauseAuth
                s == 429 || s >= 500 -> Verdict.Retry
                s == 410 && (op is DeleteProduct || op is DeletePhoto) -> Verdict.Done
                s == 409 && code == "already_exists" && (op is CreateCategory || op is CreateProduct || op is AddPhoto) -> Verdict.Done
                // 403 `forbidden` lands here on purpose (C4): it must never clear an owner's credentials.
                // Only PauseAuth does. (PullSync's forbidden handling sets the AuthBlock but does not clear them either.)
                else -> Verdict.Attention(code ?: "http_$s")
            }
        }
    }
}
