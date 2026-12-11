package com.shaurya.shopfront.update

import com.shaurya.shopfront.data.net.AppLatestDto
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

enum class DownloadOutcome { Installed, NetworkError, HashMismatch, StorageError }

/**
 * Downloads the feed's APK, verifies SHA-256 while streaming, and only then hands it to the installer.
 * Blocking: call from Dispatchers.IO. [client] must not add the bearer token.
 */
class ApkDownloader(private val client: OkHttpClient, private val dir: File, private val installer: Installer) {
    fun downloadAndInstall(latest: AppLatestDto): DownloadOutcome {
        val part = File(dir, "update.apk.part")
        val apk = File(dir, "update.apk")
        part.delete(); apk.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            client.newCall(Request.Builder().url(latest.url).build()).execute().use { r ->
                if (!r.isSuccessful) return DownloadOutcome.NetworkError
                val src = r.body.byteStream()
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (_: IOException) {
            part.delete()
            return DownloadOutcome.NetworkError
        }
        val got = digest.digest().joinToString("") { "%02x".format(it) }
        if (!got.equals(latest.sha256.trim(), ignoreCase = true)) {
            part.delete()
            return DownloadOutcome.HashMismatch
        }
        if (!part.renameTo(apk)) {
            part.delete()
            return DownloadOutcome.StorageError
        }
        // update.apk is not deleted here; the next run deletes it first (the session has copied it by then).
        installer.install(apk)
        return DownloadOutcome.Installed
    }

    companion object {
        /** A copy of the app client for big downloads: no AuthInterceptor (no token leaves the app), 10 min reads. */
        fun downloadClient(shared: OkHttpClient): OkHttpClient = shared.newBuilder().apply {
            interceptors().clear()
            readTimeout(10, TimeUnit.MINUTES)
        }.build()
    }
}
