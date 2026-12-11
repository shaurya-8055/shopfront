package com.shaurya.shopfront.kiosk

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Checks a PIN against `pbkdf2-sha256$<iterations>$<salt b64>$<hash b64>` (same format as the server). */
object PinHash {
    private const val MAX_ITERATIONS = 1_000_000 // a corrupt value must not hang the UI

    fun verify(pin: String, encoded: String): Boolean = try {
        val p = encoded.split('$')
        val iterations = p[1].toInt()
        val salt = Base64.getDecoder().decode(p[2]) // accepts padded and unpadded
        val expected = Base64.getDecoder().decode(p[3])
        if (p.size != 4 || p[0] != "pbkdf2-sha256" || iterations !in 1..MAX_ITERATIONS ||
            salt.isEmpty() || expected.isEmpty()
        ) {
            false
        } else {
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
            val actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            MessageDigest.isEqual(actual, expected)
        }
    } catch (_: Exception) {
        false
    }
}
