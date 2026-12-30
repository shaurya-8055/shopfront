package com.shaurya.shopfront.owner.admin

import com.shaurya.shopfront.R
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.parseApiError
import com.shaurya.shopfront.data.net.BannerDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy

/** Any route a test does not override fails loudly. */
private val noApi = Proxy.newProxyInstance(Api::class.java.classLoader, arrayOf(Api::class.java)) { _, m, _ ->
    error("unexpected call ${m.name}")
} as Api

@OptIn(ExperimentalCoroutinesApi::class)
class PostersViewModelTest {
    private fun banner(id: String, position: Int, active: Boolean = true) =
        BannerDto(id, "sha$id", id, "NONE", position = position, active = active)

    private inner class Fake : Api by noApi {
        var list = listOf(banner("b", 1), banner("a", 0), banner("c", 2))
        val patches = mutableListOf<Triple<String, String, String>>() // id, key, body
        val deletes = mutableListOf<Pair<String, String>>()
        var offline = false
        var patchStatus = 200

        override suspend fun banners(): Response<List<BannerDto>> {
            if (offline) throw IOException("offline")
            return Response.success(list)
        }

        override suspend fun patchBanner(id: String, key: String, body: JsonObject): Response<BannerDto> {
            patches += Triple(id, key, body.toString())
            if (offline) throw IOException("offline")
            if (patchStatus != 200) return Response.error(
                patchStatus,
                """{"error":{"code":"too_many_banners","message":"At most 10 posters can be on at once. Turn one off first."}}""".toResponseBody(),
            )
            return Response.success(list.first { it.id == id }.copy(active = "false" !in body.toString()))
        }

        override suspend fun deleteBanner(id: String, key: String): Response<Unit> {
            deletes += id to key
            if (offline) throw IOException("offline")
            return Response.success(204, null as Unit?)
        }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun loaded(f: Fake) = PostersViewModel(f).also { it.load() }
    private fun PostersViewModel.ids() = banners!!.map { it.id }

    @Test fun loadListsPostersInPositionOrder() {
        assertEquals(listOf("a", "b", "c"), loaded(Fake()).ids())
    }

    @Test fun loadOfflineSaysOffline() {
        val v = loaded(Fake().apply { offline = true })
        assertEquals(AdminErr.Offline, v.error)
        assertNull(v.banners)
    }

    @Test fun movingPastAnEndSendsNothing() {
        val f = Fake(); val v = loaded(f)
        v.move("a", -1)
        v.move("c", 1)
        assertTrue(f.patches.isEmpty())
    }

    @Test fun moveSendsTheNewPositionAndReloads() {
        val f = Fake(); val v = loaded(f)
        f.list = listOf(banner("b", 0), banner("a", 1), banner("c", 2))
        v.move("b", -1)
        assertEquals("b", f.patches.single().first)
        assertEquals("""{"position":0}""", f.patches.single().third)
        assertEquals(listOf("b", "a", "c"), v.ids())
    }

    @Test fun switchingOffUpdatesTheRow() {
        val f = Fake(); val v = loaded(f)
        v.setActive("b", false)
        assertEquals("""{"active":false}""", f.patches.single().third)
        assertEquals(false, v.banners!!.first { it.id == "b" }.active)
    }

    @Test fun tooManyActiveShowsTheServerCodeAndTheNextTryUsesAFreshKey() {
        val f = Fake().apply { patchStatus = 409 }; val v = loaded(f)
        v.setActive("a", true)
        assertEquals(AdminErr.Server(409, "too_many_banners"), v.error)
        v.retry()
        assertNotEquals(f.patches[0].second, f.patches[1].second)
    }

    @Test fun aNetworkFailureKeepsTheKeyForTheRetry() {
        val f = Fake(); val v = loaded(f)
        f.offline = true
        v.setActive("a", false)
        v.delete("c")
        f.offline = false
        v.setActive("a", false)
        v.delete("c")
        assertEquals(f.patches[0].second, f.patches[1].second)
        assertEquals(f.deletes[0].second, f.deletes[1].second)
    }

    @Test fun aNewSwitchForgetsTheKeptKeyOfTheOppositeOne() {
        val f = Fake(); val v = loaded(f)
        f.offline = true
        v.setActive("a", false) // reply lost, key kept
        f.offline = false
        v.setActive("a", true)
        v.setActive("a", false) // a new intent: the old key would only replay the old reply
        assertNotEquals(f.patches[0].second, f.patches[2].second)
    }

    @Test fun errorsNameAGoneLinkAndOtherBadFields() {
        fun res(body: String) = adminErrRes(ApiResult.Http(422, parseApiError(body)).err() as AdminErr.Server)
        assertEquals(R.string.admin_err_link_gone, res("""{"error":{"code":"validation","message":"m","field":"link_id"}}"""))
        assertEquals(R.string.admin_err_check_form, res("""{"error":{"code":"validation","message":"m","field":"title"}}"""))
        assertNull(res("""{"error":{"code":"boom","message":"m"}}"""))
    }

    @Test fun deleteRemovesTheRow() {
        val f = Fake(); val v = loaded(f)
        v.delete("b")
        assertEquals("b", f.deletes.single().first)
        assertEquals(listOf("a", "c"), v.ids())
        assertNull(v.error)
    }
}
