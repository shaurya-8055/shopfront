package com.shaurya.shopfront.sync

import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.OutboxEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiError
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.data.net.patchOf
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import javax.inject.Inject

/** A dead session: block all background calls and drop the credentials. Not used for 403 `forbidden` (that is Attention). */
internal fun authLost(block: AuthBlock, creds: CredentialStore): suspend () -> Unit = { block.set(true); creds.clear() }

sealed interface RunResult {
    /** Everything that can go was sent (entries parked in attention may remain). */
    data object Drained : RunResult
    /** Network, 5xx, or 429 that outlasted the in-run waits. [rateLimited] must not grow WorkManager's backoff (C5). */
    data class Retry(val rateLimited: Boolean = false) : RunResult
    data object Paused : RunResult
}

/**
 * Sends queue entries in `localSeq` order, each under its own `opId` as Idempotency-Key. An entry whose ids have an
 * attention entry is skipped, so one refused product never holds up the others.
 */
class OutboxProcessor(
    private val store: OutboxStore,
    private val api: Api,
    private val canRun: suspend () -> Boolean,
    /** The signed-in user's id. Entries queued by anyone else (or by nobody known) are never sent (rule 17). */
    private val actor: suspend () -> String?,
    private val onAuthLost: suspend () -> Unit,
    private val pullNow: suspend () -> Unit,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Inject constructor(
        store: RoomOutboxStore, api: Api, creds: CredentialStore, pull: PullSync, block: AuthBlock, sync: SyncScheduler,
    ) : this(
        store, api,
        canRun = { pull.canPull() },
        actor = { creds.ready(); creds.state.value?.me?.id },
        onAuthLost = authLost(block, creds),
        pullNow = { sync.pullNow() },
    )

    suspend fun runOnce(): RunResult {
        if (!canRun()) return RunResult.Paused
        val me = actor() ?: return RunResult.Paused
        val blocked = store.attentionRefs().toMutableSet()
        var requests = 0
        var processed = 0
        for (e in store.pending()) {
            val op = decodeOp(e.payload)
            if (op == null) { // unreadable payload: park it so it cannot wedge the queue
                store.toAttention(e, attention(e, "bad_payload", "unreadable payload"))
                blocked += setOfNotNull(e.entityId, e.productId); processed++
                continue
            }
            if (e.actorId != me) { // another account's key: the server would apply it again
                blocked += setOfNotNull(e.entityId, e.productId); continue
            }
            if (op.refs.any { it in blocked } || e.entityId in blocked || e.productId in blocked) {
                blocked += setOfNotNull(e.entityId, e.productId) // so later ops that reference them wait too
                continue
            }
            var rateWaits = 0
            while (true) {
                if (requests >= PACE_AFTER) pause(PACE_MS) // C5: gentle on the shared IP bucket
                requests++
                val r = send(op, e.opId)
                when (val v = OutboxPolicy.classify(r, op)) {
                    Verdict.Done -> {
                        store.finish(e.opId, finishRow(op, r))
                        processed++
                        break
                    }
                    Verdict.Retry -> {
                        val limited = r is ApiResult.Http && r.status == 429
                        if (limited && ++rateWaits < MAX_RATE_TRIES) { pause(RATE_WAIT_MS); continue }
                        store.bumpAttempts(e.opId)
                        return RunResult.Retry(rateLimited = limited)
                    }
                    Verdict.PauseAuth -> { onAuthLost(); return RunResult.Paused }
                    is Verdict.Attention -> {
                        store.toAttention(e, attention(e, v.code, details(r)))
                        blocked += setOfNotNull(e.entityId, e.productId); processed++
                        break
                    }
                }
            }
        }
        if (processed > 0) pullNow()
        return RunResult.Drained
    }

    /** The row a successful write returned, or, for an `already_exists` create, a fresh GET of the product. */
    private suspend fun finishRow(op: OutboxOp, r: ApiResult<Any?>): Any? = when {
        r is ApiResult.Ok -> r.value
        op is CreateProduct && r is ApiResult.Http -> (call { api.product(op.body.id) } as? ApiResult.Ok)?.value
        else -> null
    }

    private fun attention(e: OutboxEntity, reason: String, details: String) =
        AttentionEntity(e.opId, e.type, e.entityId, e.productId, reason, details, e.payload, now(), e.actorId)

    /** The error's extras as JSON (price_conflict carries `current_price_paise`), else its message. */
    private fun details(r: ApiResult<*>): String {
        val err = (r as? ApiResult.Http)?.error ?: return ""
        return if (err.extra.isNotEmpty()) err.extra.toString() else err.message
    }

    private suspend fun send(op: OutboxOp, key: String): ApiResult<Any?> = when (op) {
        is CreateCategory -> call { api.createCategory(key, op.body) }
        is PatchCategory -> call { api.patchCategory(op.id, key, op.patch) }
        is CreateProduct -> call { api.createProduct(key, op.body) }
        is PatchProduct -> call { api.patchProduct(op.id, key, op.patch) }
        is SetPrice -> call { api.setPrice(op.productId, key, com.shaurya.shopfront.data.net.SetPriceBody(op.newPaise, op.basePaise)) }
        is DeleteProduct -> call { api.deleteProduct(op.id, key) }
        is UploadMedia -> File(op.localPath).let { f ->
            if (!f.isFile) ApiResult.Http(422, ApiError("file_missing", "Photo file is gone: ${f.name}", JsonObject(emptyMap())))
            else call { api.putMedia(op.sha, key, f.asRequestBody("image/webp".toMediaType())) }
        }
        is AddPhoto -> call {
            api.createPhoto(op.productId, key, com.shaurya.shopfront.data.net.CreatePhotoBody(
                op.photoId, op.position, op.shaThumb, op.shaMedium, op.shaFull, op.width, op.height))
        }
        is PatchPhoto -> call { api.patchPhoto(op.photoId, key, patchOf("position" to op.position)) }
        is DeletePhoto -> call { api.deletePhoto(op.photoId, key) }
    }

    companion object {
        const val PACE_AFTER = 25
        const val PACE_MS = 500L
        const val RATE_WAIT_MS = 20_000L
        const val MAX_RATE_TRIES = 3
    }
}
