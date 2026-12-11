package com.shaurya.shopfront.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pull: PullSync,
    private val block: AuthBlock,
) {
    private var scope: CoroutineScope? = null
    private var loop: Job? = null

    /** Pull now, then every 2 min while [scope] is active (the caller ties it to lifecycle STARTED). */
    @Synchronized fun startForegroundLoop(scope: CoroutineScope) {
        this.scope = scope
        launchLoop()
    }

    @Synchronized private fun launchLoop() {
        val s = scope ?: return
        if (loop?.isActive == true) return
        loop = s.launch {
            while (isActive) {
                // Not signed in, blocked, or just got a 401: stop. resume() restarts the loop.
                if (pull.pullAll() == PullOutcome.Unauthorized) break
                delay(LOOP_MS)
            }
        }
    }

    /** Sign-in or pairing succeeded: lift the auth block and pull again. */
    suspend fun resume() {
        block.set(false)
        launchLoop()
    }

    /** 15-min WorkManager safety net; KEEP so a restart doesn't reset the timer. */
    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<PullWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("pull", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /**
     * A direct suspend call, not `pull-now` work: the caller (the outbox drain, pull-to-refresh) wants the
     * outcome, and the drain already runs in a worker. PullSync's mutex keeps it from overlapping the loop.
     */
    suspend fun pullNow(): PullOutcome = pull.pullAll()

    private companion object { const val LOOP_MS = 2 * 60 * 1000L }
}
