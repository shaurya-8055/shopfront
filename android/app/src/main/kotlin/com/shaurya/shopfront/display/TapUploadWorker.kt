package com.shaurya.shopfront.display

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.core.Uuid7
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.db.TapBatchEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.TapCount
import com.shaurya.shopfront.data.net.TapsAcceptedDto
import com.shaurya.shopfront.data.net.TapsBody
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.sync.AuthBlock
import com.shaurya.shopfront.sync.authLost
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.concurrent.TimeUnit

enum class TapUploadResult { Done, Retry, Unauthorized }

/**
 * Uploads finished days (C1). Rows of past days are first frozen into a batch (rows + key, saved together, at most
 * [BATCH] rows, never empty); a batch is sent byte-identically under its own key until the server answers:
 *  - 2xx: delete the batch.
 *  - network, 5xx, 429: keep it, same key, try again next run.
 *  - 401: stop (auth lost). 403: stop, keep.
 *  - any other 4xx (the 422 the server stores and replays forever): terminal, drop the batch so later taps still upload.
 */
class TapUploader(
    private val store: TapStore,
    private val send: suspend (key: String, body: TapsBody) -> ApiResult<TapsAcceptedDto>,
    private val onAuthLost: suspend () -> Unit = {},
    private val now: () -> Instant = Instant::now,
    private val newKey: () -> String = { Uuid7.next() },
    private val log: (String) -> Unit = {},
) {
    suspend fun run(): TapUploadResult {
        val t = now()
        freeze(istDay(t), t.toEpochMilli())
        for (b in store.batches().sortedBy { it.createdAt }) {
            val body = TapsBody(ApiJson.decodeFromString<List<TapCount>>(b.payload))
            when (val r = send(b.batchKey, body)) {
                is ApiResult.Ok, is ApiResult.Decode -> store.drop(b.batchKey) // Decode: it was a 2xx; a retry replays the same bytes
                is ApiResult.Network -> return TapUploadResult.Retry
                is ApiResult.Http -> when {
                    r.status == 401 -> { onAuthLost(); return TapUploadResult.Unauthorized }
                    r.status == 403 -> return TapUploadResult.Unauthorized
                    r.status >= 500 || r.status == 429 -> return TapUploadResult.Retry
                    else -> { log("tap batch ${b.batchKey} refused ${r.status} ${r.error?.code}; dropped"); store.drop(b.batchKey) }
                }
            }
        }
        return TapUploadResult.Done
    }

    private suspend fun freeze(today: String, nowMs: Long) {
        for (chunk in store.pastRows(today).chunked(BATCH)) {
            val payload = ApiJson.encodeToString(chunk.map { TapCount(it.productId, it.day, it.count) })
            store.freeze(TapBatchEntity(newKey(), payload, nowMs), chunk)
        }
    }

    companion object { const val BATCH = 500 }
}

/** Daily, display mode only. */
@HiltWorker
class TapUploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val store: RoomTapStore,
    private val api: Api,
    private val modes: ModeStore,
    private val block: AuthBlock,
    private val creds: CredentialStore,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (modes.mode.first() != Mode.DISPLAY || block.isBlocked()) return Result.success()
        val uploader = TapUploader(
            store, { k, b -> call { api.taps(k, b) } }, authLost(block, creds), log = { Log.w("TapUpload", it) },
        )
        return if (uploader.run() == TapUploadResult.Retry) Result.retry() else Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<TapUploadWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("tap-upload", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
