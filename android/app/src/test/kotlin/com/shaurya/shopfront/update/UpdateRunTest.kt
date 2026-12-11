package com.shaurya.shopfront.update

import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.data.net.AppLatestDto
import com.shaurya.shopfront.kiosk.ShopHours
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class UpdateRunTest {
    private val feed = AppLatestDto(2, "v", "http://x/a.apk", "00", null, 1)
    private val night = ZonedDateTime.of(2026, 12, 11, 23, 0, 0, 0, IST)
    private val day = ZonedDateTime.of(2026, 12, 11, 12, 0, 0, 0, IST)
    private var downloads = 0
    private var checked = 0
    private val marked = mutableListOf<LocalDate>()

    private fun run(
        f: Fetch, outcome: DownloadOutcome = DownloadOutcome.Installed, d: Decision = Decision.Optional,
        force: Boolean = false, now: ZonedDateTime = night, last: LocalDate? = null, deviceOwner: Boolean = true,
    ) = runBlocking {
        UpdateRun({ f }, { d }, { downloads++; outcome }, { checked++ }, { marked += it }).run(force, now, ShopHours(), last, deviceOwner)
    }

    @Test fun nightlyOnNonDeviceOwnerKioskDoesNothing() {
        assertEquals(RunResult.Success, run(Fetch.Feed(feed), deviceOwner = false))
        assertEquals(0, downloads); assertEquals(0, checked); assertEquals(0, marked.size)
    }
    @Test fun nightlyOnDeviceOwnerDownloads() { run(Fetch.Feed(feed)); assertEquals(1, downloads) }

    @Test fun networkFailureRetries() { assertEquals(RunResult.Retry, run(Fetch.Retry)); assertEquals(0, marked.size) }
    @Test fun skipOn429DoesNothingAndStaysUnmarked() {
        assertEquals(RunResult.Success, run(Fetch.Skip)); assertEquals(0, downloads); assertEquals(0, checked); assertEquals(0, marked.size)
    }
    @Test fun nothingNewMarksTheNight() {
        assertEquals(RunResult.Success, run(Fetch.Feed(feed), d = Decision.None))
        assertEquals(0, downloads); assertEquals(listOf(LocalDate.of(2026, 12, 11)), marked)
    }
    @Test fun nothingPublishedMarksTheNight() { run(Fetch.Feed(null)); assertEquals(1, marked.size) }
    @Test fun hashMismatchFailsAndMarks() {
        assertEquals(RunResult.Failure, run(Fetch.Feed(feed), DownloadOutcome.HashMismatch)); assertEquals(1, marked.size)
    }
    @Test fun storageErrorFails() = assertEquals(RunResult.Failure, run(Fetch.Feed(feed), DownloadOutcome.StorageError))
    @Test fun downloadNetworkErrorRetriesUnmarked() {
        assertEquals(RunResult.Retry, run(Fetch.Feed(feed), DownloadOutcome.NetworkError)); assertEquals(0, marked.size)
    }
    @Test fun installedSucceedsAndMarks() { assertEquals(RunResult.Success, run(Fetch.Feed(feed))); assertEquals(1, downloads); assertEquals(1, marked.size) }
    @Test fun gateBlocksDuringShopHours() { assertEquals(RunResult.Success, run(Fetch.Retry, now = day)); assertEquals(0, checked) }
    @Test fun gateBlocksSecondRunSameNight() {
        run(Fetch.Feed(feed), last = LocalDate.of(2026, 12, 11)); assertEquals(0, downloads)
    }
    @Test fun forceSkipsGateAndNeverMarks() {
        assertEquals(RunResult.Success, run(Fetch.Feed(feed), force = true, now = day)); assertEquals(1, downloads); assertEquals(0, marked.size)
    }
}
