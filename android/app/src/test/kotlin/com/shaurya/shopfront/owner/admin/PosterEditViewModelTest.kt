package com.shaurya.shopfront.owner.admin

import android.graphics.Bitmap
import com.shaurya.shopfront.camera.EncodedImage
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.BannerDto
import com.shaurya.shopfront.data.net.CreateBannerBody
import com.shaurya.shopfront.data.net.MediaPutDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy
import java.security.MessageDigest

private val noApi = Proxy.newProxyInstance(Api::class.java.classLoader, arrayOf(Api::class.java)) { _, m, _ ->
    error("unexpected call ${m.name}")
} as Api

@OptIn(ExperimentalCoroutinesApi::class)
class PosterEditViewModelTest {
    private val webp = "RIFF....WEBPVP8 fake".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(webp).joinToString("") { "%02x".format(it) }
    private val tooMany = """{"error":{"code":"too_many_banners","message":"At most 10 posters can be on at once. Turn one off first."}}"""

    private inner class Fake : Api by noApi {
        val puts = mutableListOf<Pair<String, ByteArray>>()
        val creates = mutableListOf<Pair<String, CreateBannerBody>>() // key, body
        val patches = mutableListOf<Pair<String, String>>() // id, body
        var putOffline = false
        var createStatus = 201
        var list = listOf(BannerDto("b1", "s1", "Diwali", "CATEGORY", "c1", "Bottles", 0, true))

        override suspend fun putMedia(sha: String, key: String, body: RequestBody): Response<MediaPutDto> {
            puts += sha to Buffer().also(body::writeTo).readByteArray()
            if (putOffline) throw IOException("offline")
            return Response.success(201, MediaPutDto(sha, 20))
        }

        override suspend fun createBanner(key: String, body: CreateBannerBody): Response<BannerDto> {
            creates += key to body
            if (createStatus != 201) return Response.error(createStatus, tooMany.toResponseBody())
            return Response.success(201, BannerDto("n1", body.sha, body.title, body.linkKind, body.linkId, null, 1, true))
        }

        override suspend fun banners(): Response<List<BannerDto>> = Response.success(list)

        override suspend fun patchBanner(id: String, key: String, body: JsonObject): Response<BannerDto> {
            patches += id to body.toString()
            return Response.success(list.first { it.id == id })
        }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(f: Fake, id: String? = null) = PosterEditViewModel(f, { error("no catalogue in this test") }).also { it.load(id) }
    private fun PosterEditViewModel.saveImage() = save { EncodedImage(1200, webp, sha) }

    /** A Bitmap without its (stubbed) constructor: the view model only holds it, never draws it, in these tests. */
    private fun bitmap(): Bitmap {
        val u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return u.javaClass.getMethod("allocateInstance", Class::class.java).invoke(u, Bitmap::class.java) as Bitmap
    }

    @Test fun saveWithNoLinkUploadsThenCreatesWithoutALinkId() {
        val f = Fake(); val v = vm(f)
        v.editTitle("  Diwali sale  ")
        v.saveImage()
        assertEquals(sha, f.puts.single().first)
        assertTrue(webp.contentEquals(f.puts.single().second))
        assertEquals(CreateBannerBody(sha, "Diwali sale", "NONE", null), f.creates.single().second)
        assertTrue(v.saved)
    }

    @Test fun saveWithACategorySendsItsId() {
        val f = Fake(); val v = vm(f)
        v.linkCategory("c1", "Bottles")
        v.saveImage()
        val body = f.creates.single().second
        assertEquals("CATEGORY", body.linkKind)
        assertEquals("c1", body.linkId)
    }

    @Test fun choosingCategoryWithoutPickingOneCannotSave() {
        val f = Fake(); val v = vm(f)
        v.setKind("CATEGORY")
        assertFalse(v.linkReady)
        v.saveImage()
        assertTrue(f.puts.isEmpty())
    }

    @Test fun titleIsCappedAt80() {
        val v = vm(Fake())
        v.editTitle("x".repeat(100))
        assertEquals(80, v.title.length)
    }

    @Test fun uploadFailureKeepsTheFormAndShowsTheError() {
        val f = Fake().apply { putOffline = true }; val v = vm(f)
        v.editTitle("Diwali")
        v.saveImage()
        assertEquals(AdminErr.Offline, v.error)
        assertEquals("Diwali", v.title)
        assertTrue(f.creates.isEmpty())
        assertFalse(v.saved)
        assertFalse(v.busy)
    }

    @Test fun anImageTooLargeForTwoMegabytesSaysSoAndSendsNothing() {
        val f = Fake(); val v = vm(f)
        v.save { null }
        assertTrue(v.tooLarge)
        assertTrue(f.puts.isEmpty())
    }

    @Test fun tooManyPostersShowsTheServerCodeAndTheRetryUsesAFreshKey() {
        val f = Fake().apply { createStatus = 409 }; val v = vm(f)
        v.saveImage()
        assertEquals(AdminErr.Server(409, "too_many_banners"), v.error)
        assertFalse(v.saved)
        v.saveImage()
        assertNotEquals(f.creates[0].first, f.creates[1].first)
    }

    @Test fun backOnADirtyFormAsksFirst() {
        val v = vm(Fake())
        v.editTitle("x")
        v.back()
        assertTrue(v.askDiscard)
        assertFalse(v.closed)
        v.keepEditing()
        assertFalse(v.askDiscard)
        v.back(); v.discard()
        assertTrue(v.closed)
    }

    @Test fun backOnACleanFormCloses() {
        val v = vm(Fake())
        v.back()
        assertFalse(v.askDiscard)
        assertTrue(v.closed)
    }

    @Test fun aSavedPosterLetsGoOfItsPicture() {
        val v = vm(Fake())
        v.pickImage { bitmap() }
        assertNotNull(v.source)
        v.saveImage()
        assertTrue(v.saved)
        assertNull(v.source)
    }

    @Test fun discardingLetsGoOfThePicture() {
        val v = vm(Fake())
        v.pickImage { bitmap() }
        v.back()
        assertTrue(v.askDiscard)
        v.discard()
        assertTrue(v.closed)
        assertNull(v.source)
    }

    @Test fun releaseDropsThePicture() {
        val v = vm(Fake())
        v.pickImage { bitmap() }
        v.release()
        assertNull(v.source)
    }

    @Test fun aRenderThatFailsOrRunsOutOfMemorySaysTooLargeInsteadOfCrashing() {
        for (boom in listOf<suspend () -> EncodedImage?>({ throw IllegalStateException("compress failed") }, { throw OutOfMemoryError() })) {
            val f = Fake(); val v = vm(f)
            v.save(boom)
            assertTrue(v.tooLarge)
            assertFalse(v.busy)
            assertTrue(f.puts.isEmpty())
        }
    }

    @Test fun backAndDiscardWaitWhileASaveIsRunning() {
        val gate = CompletableDeferred<Unit>()
        val f = Fake(); val v = vm(f)
        v.editTitle("Diwali")
        v.save { gate.await(); EncodedImage(1200, webp, sha) }
        assertTrue(v.busy)
        v.back()
        assertFalse(v.askDiscard)
        v.discard()
        assertFalse(v.closed)
        gate.complete(Unit)
        assertTrue(v.saved)
        assertEquals(1, f.creates.size)
    }

    @Test fun editLoadsThePosterAndIsCleanUntilChanged() {
        val v = vm(Fake(), "b1")
        assertEquals("Diwali", v.title)
        assertEquals("CATEGORY", v.linkKind)
        assertEquals("Bottles", v.linkLabel)
        assertFalse(v.dirty)
        v.switchActive(false)
        assertTrue(v.dirty)
    }

    @Test fun editClearingTheLinkSendsLinkKindNoneOnly() {
        val f = Fake(); val v = vm(f, "b1")
        v.setKind("NONE")
        v.save { error("edit never renders") }
        assertEquals("b1" to """{"link_kind":"NONE"}""", f.patches.single())
        assertTrue(v.saved)
    }

    @Test fun editSendsOnlyWhatChanged() {
        val f = Fake(); val v = vm(f, "b1")
        v.editTitle("Holi")
        v.linkProduct("p9", "Milton bottle")
        v.save { null }
        assertEquals("""{"title":"Holi","link_kind":"PRODUCT","link_id":"p9"}""", f.patches.single().second)
    }

    @Test fun editWithNoChangesJustCloses() {
        val f = Fake(); val v = vm(f, "b1")
        v.save { null }
        assertTrue(f.patches.isEmpty())
        assertTrue(v.saved)
        assertNull(v.error)
    }
}
