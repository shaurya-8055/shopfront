package com.shaurya.shopfront.update

import com.shaurya.shopfront.data.net.AppLatestDto
import com.shaurya.shopfront.kiosk.ShopHours
import java.time.LocalDate
import java.time.ZonedDateTime

enum class RunResult { Success, Retry, Failure }

/** The worker's branch logic, with its effects passed in so it can be tested without WorkManager. */
class UpdateRun(
    private val fetch: suspend () -> Fetch,
    private val decide: (AppLatestDto?) -> Decision,
    private val download: suspend (AppLatestDto) -> DownloadOutcome,
    private val onChecked: suspend (AppLatestDto?) -> Unit,
    private val markNight: suspend (LocalDate) -> Unit,
) {
    suspend fun run(force: Boolean, now: ZonedDateTime, hours: ShopHours, lastNight: LocalDate?, deviceOwner: Boolean): RunResult {
        // Display mode installs silently only as device owner; otherwise the nightly run does nothing.
        if (!force && !deviceOwner) return RunResult.Success
        if (!force && !UpdateGate.nightlyDue(now, hours, lastNight)) return RunResult.Success
        val night = UpdateGate.nightKey(now, hours)
        val feed = when (val f = fetch()) {
            Fetch.Retry -> return RunResult.Retry
            Fetch.Skip -> return RunResult.Success // 429 etc: wait for the next scheduled time
            is Fetch.Feed -> f.feed
        }
        onChecked(feed)
        suspend fun done(r: RunResult): RunResult { if (!force) markNight(night); return r }
        if (feed == null || decide(feed) == Decision.None) return done(RunResult.Success)
        return when (download(feed)) {
            DownloadOutcome.NetworkError -> RunResult.Retry
            // The same bad file or a full disk would fail again: one attempt per night.
            DownloadOutcome.HashMismatch, DownloadOutcome.StorageError -> done(RunResult.Failure)
            DownloadOutcome.Installed -> done(RunResult.Success)
        }
    }
}
