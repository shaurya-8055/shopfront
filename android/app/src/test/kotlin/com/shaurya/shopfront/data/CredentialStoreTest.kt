package com.shaurya.shopfront.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.shaurya.shopfront.data.net.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CredentialStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val me = UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE")

    private class Rev : Cipherer {
        var broken = false
        var failEncryptOnce = false
        var resets = 0
        override fun reset() { resets++ }
        override fun encrypt(plain: ByteArray): ByteArray {
            if (failEncryptOnce) { failEncryptOnce = false; error("keystore hiccup") }
            return plain.reversedArray()
        }
        override fun decrypt(data: ByteArray): ByteArray = if (broken) error("key lost") else data.reversedArray()
    }

    private fun store(c: Cipherer, ds: DataStore<Preferences>) =
        CredentialStore(ds, c, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    @Test fun roundTripEncryptedAtRestAndClear() = runBlocking {
        val f = tmp.newFile("c.preferences_pb")
        val s = store(Rev(), PreferenceDataStoreFactory.create { f })
        s.saveSession("s_secret", me)
        s.saveDevice("d1", "d_secret", "pbkdf2-sha256\$1\$a\$b")
        assertEquals("s_secret", s.currentToken())
        assertEquals(me, s.state.value!!.me)
        assertEquals("d1", s.state.value!!.deviceId)
        assertFalse(String(f.readBytes()).contains("s_secret"))
        s.clear()
        assertNull(s.currentToken()); assertNull(s.state.value!!.me)
    }

    @Test fun undecryptableValuesReadAsAbsent() = runBlocking {
        val f = tmp.newFile("d.preferences_pb")
        val c = Rev()
        val ds = PreferenceDataStoreFactory.create { f }
        store(c, ds).saveSession("s_x", me)
        c.broken = true
        val fresh = store(c, ds)
        fresh.ready()
        assertNull(fresh.currentToken()); assertNull(fresh.state.first()!!.me)
    }

    @Test fun encryptFailureResetsKeyAndRetriesOnce() = runBlocking {
        val c = Rev().apply { failEncryptOnce = true }
        val s = store(c, PreferenceDataStoreFactory.create { tmp.newFile("e.preferences_pb") })
        s.saveSession("s_ok", me)
        assertEquals(1, c.resets); assertEquals("s_ok", s.currentToken())
    }

    @Test fun decryptFailureSignsOutAndRemovesStaleKeys() = runBlocking {
        val c = Rev()
        val ds = PreferenceDataStoreFactory.create { tmp.newFile("f.preferences_pb") }
        store(c, ds).saveSession("s_x", me)
        c.broken = true
        val fresh = store(c, ds)
        fresh.ready()
        assertNull(fresh.currentToken())
        kotlinx.coroutines.withTimeout(5000) { ds.data.first { p -> p.asMap().keys.none { it.name.startsWith("cred_") } } }
        Unit
    }

    @Test fun toStringRedactsSecrets() {
        val t = Creds("s_secret", "d_secret", "id1", "pbkdf2-hash", me).toString()
        assertFalse(t.contains("s_secret")); assertFalse(t.contains("d_secret")); assertFalse(t.contains("pbkdf2-hash"))
    }
}
