package com.shaurya.shopfront.display

import com.shaurya.shopfront.BuildConfig
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.network.HttpException
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.size.Size
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.core.photoModel
import com.shaurya.shopfront.core.photosDir
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.sync.AuthBlock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * After a sync with changes: fetch the thumb and medium of every photo into Coil's disk cache, so the
 * tablet shows images with no network. Display mode only; stops while the token is dead (C17).
 */
@HiltWorker
class PrefetchWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: CatalogDao,
    private val modes: ModeStore,
    private val block: AuthBlock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!BuildConfig.BACKGROUND_SYNC || modes.mode.first() != Mode.DISPLAY || block.isBlocked()) return Result.success()
        val loader = SingletonImageLoader.get(applicationContext)
        val local = photosDir(applicationContext)
        var failed = false
        for (sha in dao.allPhotoShas().flatMap { listOf(it.shaThumb, it.shaMedium) }.distinct()) {
            if (File(local, "$sha.webp").exists()) continue
            val req = ImageRequest.Builder(applicationContext)
                .data(photoModel(applicationContext, sha))
                .memoryCachePolicy(CachePolicy.DISABLED) // disk only
                .size(Size(1, 1)) // no full-size decode
                .build()
            val r = loader.execute(req)
            // A 404 means the photo is gone from the server: nothing to fetch, not a failure.
            if (r is ErrorResult && (r.throwable as? HttpException)?.response?.code != 404) failed = true
        }
        return if (failed && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
    }

    companion object {
        private const val MAX_ATTEMPTS = 5

        /** APPEND_OR_REPLACE: a newer sync may have added photos, so one more walk runs after the current one (cached photos are quick disk hits) without restarting it. */
        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<PrefetchWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("prefetch", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}
