package com.shaurya.shopfront.update

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.kiosk.ShopHoursStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface UpdateDeps {
    fun checker(): UpdateChecker
    fun store(): UpdateStore
    fun hours(): ShopHoursStore
    fun client(): OkHttpClient
}

/**
 * Fetch the feed, and when newer, download + verify + install. [KEY_FORCE] skips the night gate
 * (owner "Update", kiosk "Check for update"). Every failure leaves the running app untouched.
 */
class UpdateWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val d = EntryPointAccessors.fromApplication(ctx, UpdateDeps::class.java)
        val force = inputData.getBoolean(KEY_FORCE, false)
        val now = ZonedDateTime.now(IST)
        val hours = d.hours().hours.first()
        if (!force && !UpdateGate.nightlyDue(now, hours, d.store().lastNight())) return Result.success()
        val night = UpdateGate.nightKey(now, hours)

        val feed = when (val f = d.checker().fetch()) {
            Fetch.Retry -> return Result.retry()
            Fetch.Skip -> return Result.success()
            is Fetch.Feed -> f.feed
        }
        d.store().setChecked(System.currentTimeMillis(), feed)
        if (d.checker().decide(feed) == Decision.None || feed == null) {
            if (!force) d.store().setNight(night)
            return Result.success()
        }
        val outcome = withContext(Dispatchers.IO) {
            ApkDownloader(ApkDownloader.downloadClient(d.client()), ctx.cacheDir, SessionInstaller(ctx)).downloadAndInstall(feed)
        }
        return when (outcome) {
            DownloadOutcome.NetworkError -> Result.retry()
            // The same bad file would fail again, so don't retry; one attempt per night.
            DownloadOutcome.HashMismatch -> { if (!force) d.store().setNight(night); Result.failure() }
            DownloadOutcome.Installed -> { if (!force) d.store().setNight(night); Result.success() }
        }
    }

    companion object {
        const val KEY_FORCE = "force"
        private const val NIGHTLY = "update-nightly"
        private const val NOW = "update-now"

        /** Display mode: hourly wake-up; the gate inside lets it act once per night outside shop hours. */
        fun scheduleNightly(c: Context) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(NIGHTLY, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Check and install now (owner Update button, kiosk settings). */
        fun checkNow(c: Context) {
            val req = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setInputData(workDataOf(KEY_FORCE to true))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, req)
        }
    }
}
