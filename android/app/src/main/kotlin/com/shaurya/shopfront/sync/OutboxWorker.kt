package com.shaurya.shopfront.sync

import com.shaurya.shopfront.BuildConfig
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class OutboxWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val processor: OutboxProcessor,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (!BuildConfig.BACKGROUND_SYNC) Result.success() else when (val r = processor.runOnce()) {
        RunResult.Drained, RunResult.Paused -> Result.success() // Paused: sign-in re-enqueues (SyncScheduler.resume)
        is RunResult.Retry ->
            if (r.rateLimited) { enqueue(applicationContext, delaySeconds = 30); Result.success() } // fixed wait, no backoff growth
            else Result.retry() // exponential from 30 s
    }

    companion object {
        /**
         * APPEND_OR_REPLACE, not KEEP: an edit made while a run is in flight must get its own run after it
         * (a KEEP'd request would be dropped, and the running pass may already have read the queue).
         */
        fun enqueue(context: Context, delaySeconds: Long = 0, policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE) {
            val req = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("outbox", policy, req)
        }
    }
}
