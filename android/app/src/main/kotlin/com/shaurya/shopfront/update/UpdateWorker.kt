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
import com.shaurya.shopfront.BuildConfig
import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.kiosk.KioskController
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
        if (!BuildConfig.BACKGROUND_SYNC) return Result.success() // benchmark builds never call the server
        val d = EntryPointAccessors.fromApplication(ctx, UpdateDeps::class.java)
        val run = UpdateRun(
            fetch = d.checker()::fetch,
            decide = d.checker()::decide,
            download = { feed ->
                withContext(Dispatchers.IO) {
                    ApkDownloader(ApkDownloader.downloadClient(d.client()), ctx.cacheDir, SessionInstaller(ctx)).downloadAndInstall(feed)
                }
            },
            onChecked = { d.store().setChecked(System.currentTimeMillis(), it) },
            markNight = d.store()::setNight,
        )
        return when (run.run(inputData.getBoolean(KEY_FORCE, false), ZonedDateTime.now(IST), d.hours().hours.first(), d.store().lastNight(), KioskController.isDeviceOwner(ctx))) {
            RunResult.Success -> Result.success()
            RunResult.Retry -> Result.retry()
            RunResult.Failure -> Result.failure()
        }
    }

    companion object {
        const val KEY_FORCE = "force"
        const val NOW = "update-now"
        private const val NIGHTLY = "update-nightly"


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
