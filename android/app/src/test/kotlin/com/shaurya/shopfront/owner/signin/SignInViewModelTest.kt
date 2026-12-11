package com.shaurya.shopfront.owner.signin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.data.Cipherer
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.AuthInterceptor
import com.shaurya.shopfront.data.net.UserDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SignInViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var api: Api
    private lateinit var creds: CredentialStore
    private lateinit var modes: ModeStore
    private val source = FakeSource()

    private class FakeCipherer : Cipherer {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()
        override fun decrypt(data: ByteArray) = data.reversedArray()
    }

    private class FakeSource : GoogleIdTokenSource {
        val asked = mutableListOf<Boolean>()
        var result: Result<String> = Result.success("g_token")
        override suspend fun idToken(authorizedOnly: Boolean): Result<String> {
            asked += authorizedOnly
            return result
        }
    }

    private val me = """{"id":"u1","email":"a@b.c","display_name":"Papa","role":"OWNER","status":"ACTIVE"}"""
    private fun err(code: String) = """{"error":{"code":"$code","message":"m"}}"""

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        server = MockWebServer().also { it.start() }
        creds = CredentialStore(ds("c"), FakeCipherer(), CoroutineScope(SupervisorJob() + Dispatchers.IO))
        api = Retrofit.Builder().baseUrl(server.url("/api/v1/"))
            .client(OkHttpClient.Builder().addInterceptor(AuthInterceptor(creds)).build())
            .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
            .build().create(Api::class.java)
        modes = ModeStore(ds("m"))
    }

    @After fun tearDown() { Dispatchers.resetMain(); server.shutdown() }

    private fun ds(n: String): DataStore<Preferences> = PreferenceDataStoreFactory.create { tmp.newFile("$n.preferences_pb") }
    private var resumed = 0
    private fun vm() = SignInViewModel(api, creds, modes, source) { resumed++ }
    private fun enqueue(code: Int, body: String) { server.enqueue(MockResponse().setResponseCode(code).setBody(body)) }

    /** Real IO threads (credential load, OkHttp) resume on the test dispatcher: poll until [cond] holds. */
    private fun TestScope.await(cond: () -> Boolean) {
        for (i in 1..150) { runCurrent(); if (cond()) return; Thread.sleep(20) }
        runCurrent()
    }

    private fun TestScope.settle(vm: SignInViewModel) = await { vm.ui.value.stage != Stage.Loading }
    private fun TestScope.refreshed(vm: SignInViewModel) { settle(vm); await { vm.refreshJob?.isCompleted == true } }
    private fun TestScope.idle(vm: SignInViewModel) = await { !vm.ui.value.busy }

    private fun TestScope.signedOutVm(): SignInViewModel = vm().also { settle(it) }

    @Test fun activeGoesToCatalogAndSavesSessionAndOwnerMode() = runTest(dispatcher) {
        val v = signedOutVm()
        assertEquals(Stage.SignIn, v.ui.value.stage)
        enqueue(200, """{"session_token":"s_abc","user":$me}""")
        v.signIn(); idle(v)
        assertEquals(Stage.Catalog, v.ui.value.stage)
        assertEquals(listOf(false), source.asked)
        assertEquals("s_abc", creds.currentToken())
        assertEquals("u1", creds.state.value!!.me!!.id)
        assertEquals(Mode.OWNER, modes.mode.first())
        assertEquals(1, resumed)
    }

    @Test fun pendingGoesToWaiting() = runTest(dispatcher) {
        val v = signedOutVm()
        enqueue(403, err("pending_approval"))
        v.signIn(); idle(v)
        assertEquals(Stage.Waiting, v.ui.value.stage)
        assertNull(creds.currentToken())
        assertEquals(0, resumed)
    }

    @Test fun disabledGoesToDisabled() = runTest(dispatcher) {
        val v = signedOutVm()
        enqueue(403, err("disabled"))
        v.signIn(); idle(v)
        assertEquals(Stage.Disabled, v.ui.value.stage)
    }

    @Test fun networkFailureShowsRetryableError() = runTest(dispatcher) {
        val v = signedOutVm()
        server.shutdown()
        v.signIn(); idle(v)
        assertEquals(Stage.SignIn, v.ui.value.stage)
        assertEquals(SignInError.Network, v.ui.value.error)
        assertFalse(v.ui.value.busy)
        // Retry calls the picker again.
        v.retry(); runCurrent()
        assertEquals(listOf(false, false), source.asked)
    }

    @Test fun cancelReturnsToIdleWithoutError() = runTest(dispatcher) {
        val v = signedOutVm()
        source.result = Result.failure(SignInCancelled())
        v.signIn(); runCurrent()
        assertEquals(Stage.SignIn, v.ui.value.stage)
        assertNull(v.ui.value.error)
        assertFalse(v.ui.value.busy)
        assertEquals(0, server.requestCount)
    }

    @Test fun notConfiguredIsReported() = runTest(dispatcher) {
        val v = signedOutVm()
        source.result = Result.failure(SignInNotConfigured())
        v.signIn(); runCurrent()
        assertEquals(SignInError.NotConfigured, v.ui.value.error)
    }

    @Test fun checkAgainUsesAuthorizedOnlyAndLocksForTenSeconds() = runTest(dispatcher) {
        val v = signedOutVm()
        enqueue(403, err("pending_approval"))
        v.signIn(); idle(v)
        assertEquals(Stage.Waiting, v.ui.value.stage)

        enqueue(403, err("pending_approval"))
        v.checkAgain(); idle(v)
        assertEquals(listOf(false, true), source.asked)
        assertTrue(v.ui.value.checkLocked)
        v.checkAgain(); runCurrent() // ignored while locked
        assertEquals(2, source.asked.size)

        advanceTimeBy(9_900); runCurrent()
        assertTrue(v.ui.value.checkLocked)
        advanceTimeBy(200); runCurrent()
        assertFalse(v.ui.value.checkLocked)

        enqueue(200, """{"session_token":"s_ok","user":$me}""")
        v.checkAgain(); idle(v)
        assertEquals(listOf(false, true, true), source.asked)
        assertEquals(Stage.Catalog, v.ui.value.stage)
    }

    @Test fun launchWithSessionRefreshesMe() = runTest(dispatcher) {
        creds.saveSession("s_old", UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE"))
        enqueue(200, """{"id":"u1","email":"a@b.c","display_name":"Papa","role":"ADMIN","status":"ACTIVE"}""")
        val v = vm(); refreshed(v)
        assertEquals(Stage.Catalog, v.ui.value.stage)
        assertEquals("ADMIN", creds.state.value!!.me!!.role)
        assertEquals("Bearer s_old", server.takeRequest().getHeader("Authorization"))
        assertEquals(1, resumed)
    }

    @Test fun launchMe401ClearsSessionAndGoesToSignIn() = runTest(dispatcher) {
        creds.saveSession("s_old", UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE"))
        enqueue(401, err("unauthenticated"))
        val v = vm(); refreshed(v)
        assertEquals(Stage.SignIn, v.ui.value.stage)
        assertNull(creds.currentToken())
        assertEquals(0, resumed)
    }

    @Test fun launchMe403PendingGoesToWaiting() = runTest(dispatcher) {
        creds.saveSession("s_old", UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE"))
        enqueue(403, err("pending_approval"))
        val v = vm(); refreshed(v)
        assertEquals(Stage.Waiting, v.ui.value.stage)
    }

    @Test fun launchMeNetworkFailureKeepsCachedState() = runTest(dispatcher) {
        creds.saveSession("s_old", UserDto("u1", "a@b.c", "Papa", "OWNER", "ACTIVE"))
        server.shutdown()
        val v = vm(); refreshed(v)
        assertEquals(Stage.Catalog, v.ui.value.stage)
        assertEquals("s_old", creds.currentToken())
        assertNotNull(creds.state.value!!.me)
        assertEquals(0, resumed)
    }
}
