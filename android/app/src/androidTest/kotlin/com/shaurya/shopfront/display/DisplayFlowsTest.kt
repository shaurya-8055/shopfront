package com.shaurya.shopfront.display

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.PhotoModelMapper
import com.shaurya.shopfront.core.photoModel
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.SyncStateEntity
import com.shaurya.shopfront.ui.theme.ShopfrontTheme
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Display screens against seeded in-memory Room. No network anywhere: the API is never touched, and
 * time is a fake clock the test moves. Runs on CI's emulator (not run locally).
 */
class DisplayFlowsTest {
    @get:Rule val rule = createComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: AppDatabase
    private var clock = 1_800_000_000_000L // fake "now" in ms
    private fun str(id: Int, vararg a: Any) = ctx.getString(id, *a)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
    }

    // No db.close(): screen view models keep reading flows after the test ends, and closing races them
    // ("connection pool has been closed"). The in-memory database goes with the test process.

    private fun product(id: String, name: String, cat: String = "c1", price: Long = 5000, mrp: Long? = null, featured: Boolean = false) =
        ProductEntity(id, cat, name, null, null, price, "PIECE", null, mrp, null, null, featured, false, 1, false, "2026-01-01T00:00:00Z", null, null)

    private fun seed(lastSuccessMinutesAgo: Long? = null) = runBlocking {
        db.catalogDao().upsertCategories(listOf(
            CategoryEntity("c1", "Stationery", null, 0, "TILES", false, 1, false, "t", null, null),
            CategoryEntity("c2", "Rates", null, 1, "PRICE_LIST", false, 1, false, "t", null, null),
        ))
        db.catalogDao().upsertProducts(listOf(
            product("p1", "Blue pen"),
            product("p2", "Pencil"),
            product("p3", "Notebook", price = 5000, mrp = 6000),
            product("p4", "Gold marker", featured = true),
            product("p5", "Chart paper", cat = "c2", price = 12000),
        ))
        if (lastSuccessMinutesAgo != null) {
            db.miscDao().setSyncState(SyncStateEntity(0, 1, clock - lastSuccessMinutesAgo * 60_000))
        }
    }

    private fun show() {
        val vm = DisplayViewModel(db.catalogDao(), db.miscDao(), TapCounter(RoomTapStore(db.miscDao())))
        rule.setContent { ShopfrontTheme { DisplayNav(vm, now = { clock }, onToggleLanguage = {}) } }
    }

    // Size-proof helpers: a phone-sized emulator shows only a few grid items, so every item is scrolled to first.
    private fun revealed(text: String, container: String): Boolean = try {
        rule.onNodeWithTag(container).performScrollToNode(hasText(text))
        true
    } catch (_: AssertionError) {
        false
    } catch (_: IllegalStateException) {
        false
    }
    private fun waitForItem(text: String, container: String = "grid") = rule.waitUntil(10_000) { revealed(text, container) }
    private fun waitForTag(tag: String, present: Boolean = true) =
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() == present }
    private fun waitText(text: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun openNotebook() {
        waitForItem("Notebook")
        rule.onNodeWithText("Notebook").performClick()
        waitForTag("detail")
    }

    @Test fun homeShowsCategoriesAndProducts(): Unit = runBlocking {
        seed()
        show()
        // Featured is the grid's first item: check it before scrolling the grid moves it off screen and disposes it.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("featured").fetchSemanticsNodes().size == 1 } // Gold marker
        waitForItem("Stationery", "chips")
        waitForItem("Rates", "chips")
        waitForItem("Blue pen")
        waitForItem("Notebook")
    }

    @Test fun homeShowsBrowseFromHomeQr(): Unit = runBlocking {
        seed()
        show()
        waitForTag("browse-qr")
        rule.onNodeWithTag("browse-qr").assertExists()
        rule.onNodeWithText(str(R.string.display_browse_home)).assertIsDisplayed()
    }

    // The grid is keyed by product id: a row a sync adds in the middle shows, and the others stay.
    @Test fun aProductAddedBySyncAppearsInTheGrid(): Unit = runBlocking {
        seed()
        show()
        waitForItem("Notebook")
        db.catalogDao().upsertProducts(listOf(product("p6", "Eraser")))
        waitForItem("Eraser")
        waitForItem("Notebook")
        waitForItem("Blue pen")
    }

    @Test fun searchingPenFilters(): Unit = runBlocking {
        seed()
        show()
        waitForItem("Notebook")
        rule.onNode(hasSetTextAction()).performTextInput("pen")
        rule.waitUntil(10_000) { revealed("Pencil", "grid") && !revealed("Notebook", "grid") }
        waitForItem("Blue pen")
    }

    @Test fun tappingAProductOpensDetail(): Unit = runBlocking {
        seed()
        show()
        openNotebook()
        waitText(str(R.string.display_ask_counter))
        waitText(str(R.string.display_mrp, "₹60")) // MRP above the price is shown
    }

    @Test fun sixtySecondsIdleOnDetailReturnsHome(): Unit = runBlocking {
        seed()
        show()
        openNotebook()
        clock += 61_000
        waitForTag("detail", present = false)
        rule.onAllNodesWithTag("slideshow").assertCountEquals(0)
        waitForItem("Blue pen")
    }

    @Test fun ninetySecondsIdleShowsSlideshowAndATouchReturnsHome(): Unit = runBlocking {
        seed()
        show()
        openNotebook()
        clock += 91_000
        waitForTag("slideshow")
        waitForTag("detail", present = false)
        rule.onRoot().performTouchInput { click() }
        waitForTag("slideshow", present = false)
        waitForItem("Blue pen")
    }

    @Test fun priceListCategoryRendersRowsNotTiles(): Unit = runBlocking {
        seed()
        show()
        waitForItem("Rates", "chips")
        rule.onNodeWithText("Rates").performClick()
        waitForTag("row")
        rule.onAllNodesWithTag("tile").assertCountEquals(0)
        waitForItem("₹120")
        waitForItem("Chart paper")
    }

    @Test fun lastUpdatedChipShowsOnlyWhenOlderThan30Minutes(): Unit = runBlocking {
        seed(lastSuccessMinutesAgo = 31)
        show()
        rule.waitUntil(10_000) { chipCount() == 1 }
    }

    @Test fun lastUpdatedChipHiddenAt29MinutesThenAppearsAt31(): Unit = runBlocking {
        seed(lastSuccessMinutesAgo = 29)
        show()
        waitForItem("Notebook")
        rule.waitForIdle()
        assertEquals(0, chipCount())
        clock += 2 * 60_000 // now 31 min old: proves the value was loaded and was only hidden for being fresh
        rule.waitUntil(10_000) { chipCount() == 1 }
    }

    private fun chipCount() = rule.onAllNodesWithText(str(R.string.display_updated, "").trim(), substring = true).fetchSemanticsNodes().size

    /** S11: a photo already in Coil's disk cache renders while every network call fails. */
    @Test fun preCachedImageRendersWithTheNetworkOff(): Unit = runBlocking {
        val sha = "a".repeat(64)
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val dir = File(ctx.cacheDir, "t11-img-${System.nanoTime()}").also { it.mkdirs() }
        val disk = DiskCache.Builder().directory(dir.toOkioPath()).maxSizeBytes(10L * 1024 * 1024).build()
        var online = true
        val calls = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            if (!online) throw IOException("offline")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Cache-Control", "public, max-age=31536000, immutable")
                .body(png.toResponseBody("image/webp".toMediaType())).build()
        }.build()
        fun loader() = ImageLoader.Builder(ctx)
            .components { add(PhotoModelMapper()); add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .diskCache(disk).build()

        // What PrefetchWorker does while online.
        val warm = loader().execute(
            ImageRequest.Builder(ctx).data(photoModel(ctx, sha)).memoryCachePolicy(CachePolicy.DISABLED).build(),
        )
        assertTrue("warm-up failed: $warm", warm is SuccessResult)

        online = false
        calls.set(0)
        val offlineLoader = loader() // fresh memory cache: only the disk cache can answer
        val shown = AtomicBoolean(false)
        rule.setContent {
            CompositionLocalProvider(LocalProductImageLoader provides offlineLoader) {
                ProductImage(sha, "pen", Modifier.size(64.dp), onSuccess = { shown.set(true) })
            }
        }
        rule.waitUntil(10_000) { shown.get() }
        assertEquals("the image came over the network", 0, calls.get())
        dir.deleteRecursively()
    }

    // A tap is counted at the open, so recreating the activity (rotation, language toggle) with Detail showing must not recount.
    @Test fun recreatingWithDetailOpenCountsTheTapOnce(): Unit = runBlocking {
        seed()
        val vm = DisplayViewModel(db.catalogDao(), db.miscDao(), TapCounter(RoomTapStore(db.miscDao())))
        val restore = StateRestorationTester(rule)
        restore.setContent { ShopfrontTheme { DisplayNav(vm, now = { clock }, onToggleLanguage = {}) } }
        openNotebook()
        rule.waitUntil(10_000) { runBlocking { db.miscDao().tapCounts() }.isNotEmpty() }
        restore.emulateSavedInstanceStateRestore()
        waitForTag("detail") // openId was restored: Detail is showing again
        rule.waitForIdle(); Thread.sleep(500) // give a wrongly re-run effect time to write
        val rows = db.miscDao().tapCounts()
        assertEquals(1, rows.size); assertEquals("p3", rows[0].productId); assertEquals(1, rows[0].count)
    }

    @Test fun addToListShowsTheBarAndTheList(): Unit = runBlocking {
        seed(); show(); waitForItem("Notebook")
        rule.onNodeWithContentDescription(str(R.string.display_add_cd, "Notebook")).performClick()
        waitForTag("counter-bar")
        rule.onNodeWithTag("counter-bar").performClick()
        waitForTag("counter-list")
        rule.onNodeWithTag("counter-list").assert(hasAnyDescendant(hasText("Notebook")))
        rule.onNodeWithText(str(R.string.display_clear_list)).performClick()
        // Clear asks first: "No" keeps the list, "Yes" empties it.
        rule.onNodeWithText(str(R.string.display_clear_no)).performClick()
        rule.onNodeWithTag("counter-list").assert(hasAnyDescendant(hasText("Notebook")))
        rule.onNodeWithText(str(R.string.display_clear_list)).performClick()
        rule.onNodeWithText(str(R.string.display_clear_yes)).performClick()
        waitForTag("counter-list", present = false); waitForTag("counter-bar", present = false)
    }
    @Test fun slideshowClearsAnOpenCounterList(): Unit = runBlocking {
        seed(); show(); waitForItem("Notebook")
        rule.onNodeWithContentDescription(str(R.string.display_add_cd, "Notebook")).performClick()
        waitForTag("counter-bar")
        rule.onNodeWithTag("counter-bar").performClick(); waitForTag("counter-list")
        clock += 91_000
        waitForTag("slideshow")
        rule.onRoot().performTouchInput { click() }
        waitForTag("slideshow", present = false)
        rule.onAllNodesWithTag("counter-list").assertCountEquals(0); rule.onAllNodesWithTag("counter-bar").assertCountEquals(0)
    }
    @Test fun onOfferChipShowsOnlyOffers(): Unit = runBlocking {
        seed(); show(); waitForItem("Blue pen")
        waitForItem(str(R.string.display_filter_offer))
        rule.onNodeWithText(str(R.string.display_filter_offer)).performScrollTo().performClick()
        rule.waitUntil(10_000) { revealed("Notebook", "grid") && !revealed("Blue pen", "grid") } // Notebook ₹50, MRP ₹60
    }
    @Test fun hiddenSelectedCategoryFallsBackToAll(): Unit = runBlocking {
        seed(); show(); waitForItem("Rates", "chips"); rule.onNodeWithText("Rates").performClick(); waitForTag("row")
        db.catalogDao().upsertCategories(listOf(CategoryEntity("c2", "Rates", null, 1, "PRICE_LIST", true, 2, false, "t", null, null)))
        waitForTag("featured") // Trending is back, so the selection fell back to All; checked before scrolling disposes it
        waitForItem("Blue pen") // grid shows All again
        rule.onAllNodesWithTag("row").assertCountEquals(0)
    }

    @Test fun detailAddsToTheList(): Unit = runBlocking {
        seed(); show(); openNotebook()
        rule.onNodeWithText(str(R.string.display_add_to_list)).performClick()
        rule.onNodeWithText(str(R.string.display_back)).performClick()
        waitForTag("counter-bar")
    }
}
