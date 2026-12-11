package com.shaurya.shopfront.camera

import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class EncodedImage(val size: Int, val bytes: ByteArray, val sha256: String)

object WebpEncoder {
    val SIZES = listOf(320, 800, 1600)
    const val MAX_BYTES = 2 * 1024 * 1024

    fun encodeAll(square: Bitmap): List<EncodedImage> = SIZES.map { size ->
        val scaled = if (square.width == size) square else Bitmap.createScaledBitmap(square, size, size, true)
        try {
            var q = 80
            var bytes = encode(scaled, q)
            while (bytes.size > MAX_BYTES && q > 30) { q -= 5; bytes = encode(scaled, q) }
            check(bytes.size <= MAX_BYTES) { "$size px image is ${bytes.size} bytes at quality $q, above 2 MiB" }
            EncodedImage(size, bytes, sha256Hex(bytes))
        } finally {
            if (scaled !== square) scaled.recycle()
        }
    }

    private fun encode(bmp: Bitmap, quality: Int): ByteArray {
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        return ByteArrayOutputStream().also { bmp.compress(fmt, quality, it) }.toByteArray()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
