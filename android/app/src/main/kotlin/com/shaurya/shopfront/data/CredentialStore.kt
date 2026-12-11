package com.shaurya.shopfront.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Encrypts one value. Output carries everything decrypt needs (IV + ciphertext). */
interface Cipherer {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(data: ByteArray): ByteArray
    /** Discard the key so the next encrypt makes a fresh one. */
    fun reset() {}
}

/** AES-256-GCM, key in the Android Keystore, random 12-byte IV per value, output = IV + ciphertext. */
class KeystoreCipherer(private val alias: String = "shopfront_creds") : Cipherer {
    @Synchronized private fun key(): java.security.Key {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(alias, null)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    @Synchronized override fun reset() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    override fun decrypt(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_LEN)) }
        return c.doFinal(data, IV_LEN, data.size - IV_LEN)
    }

    private companion object { const val IV_LEN = 12 }
}

data class Creds(
    val sessionToken: String? = null,
    val deviceToken: String? = null,
    val deviceId: String? = null,
    val pinHash: String? = null,
    val me: UserDto? = null,
) {
    override fun toString() = "Creds(session=${sessionToken != null}, device=${deviceToken != null}, deviceId=$deviceId, pin=${pinHash != null}, me=${me?.id})"
}

/**
 * Credentials in DataStore, each value encrypted separately. A value that fails to decrypt
 * (e.g. the Keystore key was lost) reads as absent. [state] is null until the first load.
 */
@Singleton
class CredentialStore(
    private val store: DataStore<Preferences>,
    private val cipher: Cipherer,
    scope: CoroutineScope,
) {
    @Inject constructor(store: DataStore<Preferences>) :
        this(store, KeystoreCipherer(), CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val cache = MutableStateFlow<Creds?>(null)
    val state: StateFlow<Creds?> = cache

    // Never dies: a read error counts as signed out, so ready() cannot hang.
    // Any value that fails to decrypt means the key is gone: drop every cred_* key (signed out).
    init {
        scope.launch {
            store.data.catch { emit(emptyPreferences()) }.collect { p ->
                cache.value = decode(p)
                if (undecryptable(p)) runCatching { store.edit { e -> ALL.forEach { e.remove(it) } } }
            }
        }
    }

    private fun undecryptable(p: Preferences) =
        ALL.any { p[it] != null && dec(p, it) == null }

    /** Called on the OkHttp thread: memory only. Null until loaded (call [ready] at startup). */
    fun currentToken(): String? = cache.value?.let { it.sessionToken ?: it.deviceToken }

    suspend fun ready() { cache.first { it != null } }

    suspend fun saveSession(token: String, me: UserDto) = write(SESSION kv token, ME kv json(me))

    suspend fun saveMe(me: UserDto) = write(ME kv json(me))

    suspend fun saveDevice(id: String, token: String, pinHash: String) =
        write(DEVICE_ID kv id, DEVICE_TOKEN kv token, PIN_HASH kv pinHash)

    suspend fun clear() {
        store.edit { p -> ALL.forEach { p.remove(it) } }
        cache.value = decode(store.data.first())
    }

    private suspend fun write(vararg kv: Pair<Preferences.Key<String>, String>) {
        store.edit { p -> kv.forEach { (k, v) -> p[k] = enc(v) } }
        cache.value = decode(store.data.first())
    }

    private infix fun Preferences.Key<String>.kv(v: String) = Pair(this, v)

    private fun json(me: UserDto) = ApiJson.encodeToString(UserDto.serializer(), me)

    private fun enc(v: String): String {
        val bytes = try {
            cipher.encrypt(v.toByteArray())
        } catch (_: Exception) {
            cipher.reset() // lost or invalidated key: make a new one and retry once; a second failure surfaces
            cipher.encrypt(v.toByteArray())
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun dec(p: Preferences, k: Preferences.Key<String>): String? = p[k]?.let {
        try { String(cipher.decrypt(Base64.getDecoder().decode(it))) } catch (_: Exception) { null }
    }

    private fun decode(p: Preferences) = Creds(
        sessionToken = dec(p, SESSION),
        deviceToken = dec(p, DEVICE_TOKEN),
        deviceId = dec(p, DEVICE_ID),
        pinHash = dec(p, PIN_HASH),
        me = dec(p, ME)?.let { runCatching { ApiJson.decodeFromString(UserDto.serializer(), it) }.getOrNull() },
    )

    private companion object {
        val SESSION = stringPreferencesKey("cred_session_token")
        val DEVICE_TOKEN = stringPreferencesKey("cred_device_token")
        val DEVICE_ID = stringPreferencesKey("cred_device_id")
        val PIN_HASH = stringPreferencesKey("cred_pin_hash")
        val ME = stringPreferencesKey("cred_me")
        val ALL = listOf(SESSION, DEVICE_TOKEN, DEVICE_ID, PIN_HASH, ME)
    }
}
