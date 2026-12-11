package com.shaurya.shopfront.update

import com.shaurya.shopfront.data.net.AppLatestDto
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class UpdateWorkerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val bytes = ByteArray(50_000) { (it % 251).toByte() }
    private val goodSha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeInstaller : Installer {
        val installed = mutableListOf<File>()
        override fun install(file: File) { installed += file }
    }

    private val installer = FakeInstaller()
    private lateinit var dir: File

    @Before fun setUp() { server.start(); dir = tmp.newFolder() }
    @After fun tearDown() { server.shutdown() }

    private fun feed(sha: String) = AppLatestDto(2, "0.2", server.url("/a.apk").toString(), sha, null, 1)
    private fun downloader() = ApkDownloader(OkHttpClient(), dir, installer)

    @Test fun wrongShaDeletesFileAndNeverInstalls() {
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        assertEquals(DownloadOutcome.HashMismatch, downloader().downloadAndInstall(feed("ab".repeat(32))))
        assertTrue(installer.installed.isEmpty())
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test fun rightShaInstallsOnceWithTheFile() {
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        assertEquals(DownloadOutcome.Installed, downloader().downloadAndInstall(feed(goodSha.uppercase())))
        assertEquals(1, installer.installed.size)
        val f = installer.installed.single()
        assertEquals("update.apk", f.name)
        assertTrue(f.readBytes().contentEquals(bytes))
        assertFalse(File(dir, "update.apk.part").exists())
    }

    @Test fun noBearerTokenIsSent() {
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        val authed = OkHttpClient.Builder().addInterceptor { c ->
            c.proceed(c.request().newBuilder().header("Authorization", "Bearer secret").build())
        }.build()
        ApkDownloader(ApkDownloader.downloadClient(authed), dir, installer).downloadAndInstall(feed(goodSha))
        assertEquals(null, server.takeRequest().getHeader("Authorization"))
    }

    @Test fun networkErrorMeansRetry() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertEquals(DownloadOutcome.NetworkError, downloader().downloadAndInstall(feed(goodSha)))
        assertTrue(installer.installed.isEmpty())
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test fun serverErrorMeansRetry() {
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(DownloadOutcome.NetworkError, downloader().downloadAndInstall(feed(goodSha)))
    }
}
