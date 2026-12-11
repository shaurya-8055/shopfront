package com.shaurya.shopfront.owner.admin

import com.shaurya.shopfront.data.db.BulkHistoryEntity
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.BulkApplyDto
import com.shaurya.shopfront.data.net.BulkLineDto
import com.shaurya.shopfront.data.net.BulkPriceBody
import com.shaurya.shopfront.data.net.KeptDto
import com.shaurya.shopfront.data.net.UndoDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BulkPriceViewModelTest {
    private class Fake : BulkData {
        val previews = mutableListOf<Pair<String, BulkPriceBody>>()
        val applies = mutableListOf<Pair<String, BulkPriceBody>>()
        val undos = mutableListOf<Pair<String, String>>()
        val saved = mutableListOf<BulkHistoryEntity>()
        val forgotten = mutableListOf<String>()
        var lines = listOf(BulkLineDto("p1", "Pen", 1000, 1100), BulkLineDto("p2", "Ink", 2000, 2100))
        var applyResult: ApiResult<BulkApplyDto> = ApiResult.Ok(BulkApplyDto("b1", 2))
        var undoResult = UndoDto(1, listOf(KeptDto("p2", "Ink", "Papa")))
        override fun categories(): Flow<List<CategoryEntity>> =
            flowOf(listOf(CategoryEntity("c1", "Pens", null, 0, "TILES", false, 1, false, "t", null, null)))
        override fun recent(): Flow<List<BulkHistoryEntity>> = flowOf(emptyList())
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        override suspend fun preview(key: String, body: BulkPriceBody): ApiResult<List<BulkLineDto>> {
            previews += key to body
            gate?.await()
            return ApiResult.Ok(lines)
        }
        override suspend fun apply(key: String, body: BulkPriceBody): ApiResult<BulkApplyDto> { applies += key to body; return applyResult }
        override suspend fun undoPreview(id: String): ApiResult<UndoDto> = ApiResult.Ok(undoResult)
        override suspend fun undo(id: String, key: String): ApiResult<UndoDto> { undos += id to key; return ApiResult.Ok(undoResult) }
        override suspend fun save(row: BulkHistoryEntity) { saved += row }
        override suspend fun forget(bulkId: String) { forgotten += bulkId }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun ready(f: Fake) = BulkPriceViewModel(f).also { it.pickCategory("c1"); it.setAmount("5"); it.pickRound(500) }

    @Test fun confirmIsDisabledUntilAPreviewHasLoaded() {
        val v = ready(Fake())
        assertFalse(v.canConfirm)
        v.loadPreview()
        assertTrue(v.canConfirm)
    }

    @Test fun changingTheAmountClearsThePreview() {
        val v = ready(Fake())
        v.loadPreview()
        v.setAmount("6")
        assertNull(v.preview)
        assertFalse(v.canConfirm)
    }

    @Test fun applySendsExactlyThePreviewedRequest() {
        val f = Fake(); val v = ready(f)
        v.loadPreview()
        v.confirm()
        assertEquals(1, f.applies.size)
        assertEquals(f.previews.single().second, f.applies.single().second)
        assertEquals(BulkPriceBody("c1", ADD_RUPEES, 5, 500), f.applies.single().second)
        assertEquals("b1", f.saved.single().bulkId)
        assertEquals(BulkOutcome.Applied(2, 2), v.outcome)
    }

    @Test fun undoResultListsTheKeptItems() {
        val f = Fake(); val v = ready(f)
        v.showUndo("b1")
        assertEquals("Ink", v.undo!!.preview.kept.single().name)
        v.confirmUndo()
        assertEquals(listOf("Ink"), (v.outcome as BulkOutcome.Undone).result.kept.map { it.name })
        assertEquals(listOf("b1"), f.forgotten)
    }

    @Test fun everyPreviewGetsAFreshKeyAndARetriedApplyReusesItsKey() {
        val f = Fake(); val v = ready(f)
        v.loadPreview(); v.loadPreview()
        assertNotEquals(f.previews[0].first, f.previews[1].first)
        f.applyResult = ApiResult.Network(IOException())
        v.confirm()
        assertEquals(AdminErr.Offline, v.error)
        assertTrue(v.canConfirm) // still previewed, so Retry is possible
        f.applyResult = ApiResult.Ok(BulkApplyDto("b1", 3))
        v.retry()
        assertEquals(f.applies[0].first, f.applies[1].first)
        assertEquals(BulkOutcome.Applied(3, 2), v.outcome) // the screen shows the 3 vs 2 mismatch
    }

    @Test fun amountMustBeAPositiveWholeNumberWithinTheServerRange() {
        val v = ready(Fake())
        v.setAmount("2.5"); assertEquals(25L, v.amount) // non-digits are dropped, never sent as a fraction
        v.setAmount(""); assertNull(v.amount); assertFalse(v.canPreview)
        v.setAmount("0"); assertNull(v.amount)
        v.pickMode(ADD_PERCENT); v.setAmount("1001"); assertNull(v.amount)
        v.setAmount("1000"); assertEquals(1000L, v.amount)
    }

    @Test fun aPreviewAfterANetworkErrorMintsANewApplyKey(): Unit {
        val f = Fake(); val v = ready(f)
        v.loadPreview()
        f.applyResult = ApiResult.Network(IOException())
        v.confirm()
        v.loadPreview() // same inputs again
        f.applyResult = ApiResult.Ok(BulkApplyDto("b1", 2))
        v.confirm()
        assertEquals(2, f.applies.size)
        assertNotEquals(f.applies[0].first, f.applies[1].first)
    }

    @Test fun aSlowPreviewNeverOverwritesNewerInput(): Unit {
        val f = Fake(); val v = ready(f)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        f.gate = gate
        v.loadPreview()          // preview(5) is now in flight
        v.setAmount("6")         // the admin changes the amount
        gate.complete(Unit)      // the old answer arrives
        assertNull(v.preview)
        assertFalse(v.canConfirm)
        assertEquals(5L, f.previews.single().second.amount)
    }

    @Test fun summaryRoundTripsWithoutAnyLanguage(): Unit {
        val s = BulkPriceViewModel.encodeSummary(BulkPriceBody("c1", ADD_PERCENT, 10, 500), 7)
        assertEquals(BulkSummary(ADD_PERCENT, 10, 5, 7), decodeSummary(s))
        assertNull(decodeSummary("garbage"))
    }
}
