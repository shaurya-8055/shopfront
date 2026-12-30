package com.shaurya.shopfront.owner

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.CreateProductBody
import com.shaurya.shopfront.data.net.ProductDto
import com.shaurya.shopfront.owner.attention.AttentionViewModel
import com.shaurya.shopfront.owner.catalog.CatalogViewModel
import com.shaurya.shopfront.sync.CatalogRefresher
import com.shaurya.shopfront.owner.category.CategoryEditViewModel
import com.shaurya.shopfront.owner.edit.ProductEditViewModel
import com.shaurya.shopfront.owner.edit.RepoEditData
import com.shaurya.shopfront.owner.history.PriceHistoryViewModel
import com.shaurya.shopfront.sync.CreateProduct
import com.shaurya.shopfront.sync.RoomOutboxStore
import com.shaurya.shopfront.sync.SetPrice
import com.shaurya.shopfront.sync.decodeOp
import com.shaurya.shopfront.sync.encode
import com.shaurya.shopfront.sync.toEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.LocalDate
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

/**
 * Owner screens against in-memory Room and a fake API that never answers (the phone is offline), except
 * `GET /products/{id}` when [serverRow] is set: "keep theirs" refetches the server's row. Runs on CI's emulator.
 */
class OwnerFlowsTest {
    @get:Rule val rule = createComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: AppDatabase
    private lateinit var repo: CatalogRepository
    private lateinit var api: Api
    private var serverRow: ProductDto? = null

    private fun str(id: Int, vararg args: Any) = ctx.getString(id, *args)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        api = Proxy.newProxyInstance(Api::class.java.classLoader, arrayOf(Api::class.java)) { _, m, _ ->
            val row = serverRow
            // A suspend fun may return its value directly. Anything else suspends for good: no network.
            if (m.name == "product" && row != null) Response.success(row) else COROUTINE_SUSPENDED
        } as Api
        repo = CatalogRepository(db, api, RoomOutboxStore(db), { "A" }, {}, { "Me" })
        runBlocking {
            db.catalogDao().upsertCategories(listOf(CategoryEntity("c1", "Stationery", null, 0, "TILES", false, 1, false, "t", null, null)))
        }
    }

    // No db.close(): screen view models keep reading flows after the test ends, and closing races them
    // ("connection pool has been closed"). The in-memory database goes with the test process.

    private fun product(price: Long = 5000) = ProductEntity(
        "P", "c1", "Blue pen", null, null, price, "PIECE", null, null, null, null, false, false, 1, false, "2026-01-01T00:00:00Z", "u1", "Mummy",
    )

    // View models are built outside composition (lint: ViewModelConstructorInComposable); one per screen entry.
    private val editVms = HashMap<String, ProductEditViewModel>()
    private val categoryVms = HashMap<String, CategoryEditViewModel>()
    private fun newEdit() = ProductEditViewModel(RepoEditData(db.catalogDao(), repo))
    private fun newCategory() = CategoryEditViewModel(db.catalogDao(), repo)

    private fun show(refresher: CatalogRefresher = CatalogRefresher {}) {
        val catalog = CatalogViewModel(db.catalogDao(), db.outboxDao(), repo, refresher)
        val attention = AttentionViewModel(db.outboxDao(), db.catalogDao(), repo)
        val history = PriceHistoryViewModel(api)
        rule.setContent {
            OwnerNav(
                catalogVm = catalog,
                attentionVm = attention,
                editVm = { key -> editVms.getOrPut(key, ::newEdit) },
                categoryVm = { key -> categoryVms.getOrPut(key, ::newCategory) },
                historyVm = { history },
                credsState = MutableStateFlow(null), // no sign-in in these tests: not admin, and Hilt is not available here
            )
        }
    }

    private fun seedConflict() = runBlocking {
        db.catalogDao().upsertProducts(listOf(product(price = 6000))) // my unsent price shows locally
        val at = LocalDate.now(IST).atTime(10, 0).atZone(IST).toInstant().toString()
        val op = SetPrice("P", 6000, 5000)
        db.outboxDao().insertAttention(
            AttentionEntity("op1", "SetPrice", "P", "P", "price_conflict",
                """{"current_price_paise":5500,"changed_by":"Papa","changed_at":"$at"}""", op.encode(), 0, "A"),
        )
    }

    /** Room and flows load off the main thread: wait for the node before touching or asserting on it. */
    private fun waitText(text: String) =
        rule.waitUntil(timeoutMillis = 5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun openAttention() {
        rule.onNodeWithContentDescription(str(R.string.owner_attention_badge_desc, 1)).performClick()
    }

    @Test fun openingTheCatalogueDownloadsItFromTheServer() {
        var pulls = 0
        show(refresher = { pulls++; db.catalogDao().upsertProducts(listOf(product())) }) // stands in for the server pull
        waitText("Blue pen")
        assertEquals(1, pulls)
    }

    @Test fun addingAProductWithoutPhotosShowsItAtOnceWhileOffline() {
        show()
        waitText(str(R.string.owner_add_product))
        rule.onNodeWithText(str(R.string.owner_add_product)).performClick()
        waitText(str(R.string.owner_name))
        rule.onNodeWithText(str(R.string.owner_name)).performTextInput("Gel pen")
        waitText("Stationery") // the category chips come from Room
        rule.onNodeWithText("Stationery").performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.owner_price)).performScrollTo().performTextInput("49.50")
        rule.onNodeWithText(str(R.string.owner_save)).performClick()
        waitText("Gel pen")
        waitText(Money.format(4950, SaleUnit.PIECE, false))
        rule.onNodeWithText(Money.format(4950, SaleUnit.PIECE, false)).assertExists()
        val queued = runBlocking { db.outboxDao().pending().mapNotNull { decodeOp(it.payload) } }
        assertEquals(4950L, (queued.single() as CreateProduct).body.pricePaise)
    }

    @Test fun priceChangesFromTheRowThroughTheSheet() {
        runBlocking { db.catalogDao().upsertProducts(listOf(product())) }
        show()
        waitText("Blue pen")
        rule.onNodeWithText("Blue pen").performClick()
        waitText(str(R.string.price_hint))
        rule.onNodeWithText(str(R.string.price_hint)).performTextReplacement("60")
        waitText(str(R.string.price_save))
        rule.onNodeWithText(str(R.string.price_save)).performClick()
        rule.waitUntil(10_000) { runBlocking { db.catalogDao().productById("P")?.pricePaise } == 6000L }
        val op = runBlocking { db.outboxDao().pending().single() }
        assertEquals(SetPrice("P", 6000, basePaise = 5000), decodeOp(op.payload))
        assertEquals("Me", runBlocking { db.catalogDao().productById("P")!!.updatedByName }) // C9: the editor, not the previous one
    }

    @Test fun priceConflictReadsInIstAndSetMineRequeuesAgainstTheirPrice() {
        seedConflict()
        show()
        rule.waitUntil(timeoutMillis = 5_000) { rule.onAllNodesWithContentDescription1().isNotEmpty() }
        openAttention()
        waitText("Price was changed to ₹55 by Papa at 10:00. Keep ₹55 or set ₹60?")
        rule.onNodeWithText("Price was changed to ₹55 by Papa at 10:00. Keep ₹55 or set ₹60?").assertExists()
        waitText("Set ₹60")
        rule.onNodeWithText("Set ₹60").performClick()
        rule.waitUntil(10_000) { runBlocking { db.outboxDao().attentionList().isEmpty() } }
        val queued = runBlocking { db.outboxDao().pending().single() }
        assertEquals(SetPrice("P", 6000, basePaise = 5500), decodeOp(queued.payload))
    }

    @Test fun keepTheirsDropsMyEditAndTakesTheServersPrice() {
        seedConflict()
        serverRow = ProductDto("P", "c1", "Blue pen", null, null, 5500, "PIECE", null, null, null, null, false, false, 9, false, "2026-12-10T04:30:00Z", "u2", "Papa")
        show()
        rule.waitUntil(timeoutMillis = 5_000) { rule.onAllNodesWithContentDescription1().isNotEmpty() }
        openAttention()
        waitText("Keep ₹55")
        rule.onNodeWithText("Keep ₹55").performClick()
        rule.waitUntil(10_000) { runBlocking { db.outboxDao().attentionList().isEmpty() } }
        assertEquals(5500L, runBlocking { db.catalogDao().productById("P")!!.pricePaise })
        assertTrue(runBlocking { db.outboxDao().pending().isEmpty() })
    }

    @Test fun unsentEditsFromAnotherAccountCountInTheBadgeAndCanBeDiscarded() {
        runBlocking {
            val op = CreateProduct(CreateProductBody("X", "c1", "Other's pen", 100))
            db.outboxDao().insert(op.toEntry("opB", 0, "B"))
        }
        show()
        rule.waitUntil(timeoutMillis = 5_000) { rule.onAllNodesWithContentDescription1().isNotEmpty() }
        openAttention()
        waitText(str(R.string.attention_foreign, 1)) // the count is read off the main thread
        rule.onNodeWithText(str(R.string.attention_foreign, 1)).assertExists()
        rule.onNodeWithText(str(R.string.attention_discard_foreign)).performClick()
        waitText(str(R.string.attention_confirm))
        rule.onNodeWithText(str(R.string.attention_confirm)).performClick()
        rule.waitUntil(timeoutMillis = 5_000) { runBlocking { db.outboxDao().pending().isEmpty() } }
        waitText(str(R.string.attention_empty))
        rule.onNodeWithText(str(R.string.attention_empty)).assertExists()
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithContentDescription1() =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(str(R.string.owner_attention_badge_desc, 1))).fetchSemanticsNodes()
}
