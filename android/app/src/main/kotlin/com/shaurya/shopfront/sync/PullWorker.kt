package com.shaurya.shopfront.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** 15-min safety net. Never retries: the next period is the retry, and a dead token must not be hammered (C17). */
@HiltWorker
class PullWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pull: PullSync,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (pull.canPull()) pull.pullAll() // pullAll sets the auth block on a 401
        return Result.success()
    }
}
