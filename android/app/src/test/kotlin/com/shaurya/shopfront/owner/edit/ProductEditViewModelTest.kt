package com.shaurya.shopfront.owner.edit

import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductWithPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import com.shaurya.shopfront.data.db.PhotoEntity
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun photo(pos: Int) = PhotoEntity("ph$pos", "P1", pos, "s", "s", "s", 1, 1, "t", 1, false, "t", null)

@OptIn(ExperimentalCoroutinesApi::class)
class ProductEditViewModelTest {
    private class Fake(val existing: ProductEntity? = null, val byCode: ProductEntity? = null) : ProductEditData {
        val created = mutableListOf<Map<String, Any?>>()
        val patches = mutableListOf<JsonObject>()
        val prices = mutableListOf<Long>()
        val photos = mutableListOf<List<ProcessedShot>>()
        val state = MutableStateFlow(existing?.let { ProductWithPhotos(it, emptyList()) })
        var failAdd = false
        override fun product(id: String): Flow<ProductWithPhotos?> = state
        override fun categories(): Flow<List<CategoryEntity>> = flowOf(emptyList())
        override suspend fun byBarcode(code: String) = byCode?.takeIf { it.barcode == code }
        override suspend fun createProduct(
            categoryId: String, nameEn: String, pricePaise: Long, unit: String, nameHi: String?, searchAliases: String?,
            packSize: String?, mrpPaise: Long?, barcode: String?, stockQty: Int?, isFeatured: Boolean, isHidden: Boolean,
        ): String {
            created += mapOf("category" to categoryId, "name" to nameEn, "price" to pricePaise, "barcode" to barcode, "mrp" to mrpPaise)
            return "new1"
        }
        override suspend fun patchProduct(id: String, patch: JsonObject) { patches += patch }
        override suspend fun setPrice(id: String, newPaise: Long) { prices += newPaise }
        override suspend fun addPhotos(id: String, shots: List<ProcessedShot>) {
            if (failAdd) error("repository refused")
            val cur = state.value!!
            // like the repository: the lowest free positions, at most 4
            val free = (0 until 4) - cur.photos.map { it.position }.toSet()
            require(shots.size <= free.size) { "a product holds at most 4 photos" }
            photos += shots
            state.value = cur.copy(photos = cur.photos + shots.indices.map { photo(free[it]) })
        }
        val deleted = mutableListOf<String>()
        override suspend fun deletePhoto(photoId: String) {
            deleted += photoId
            val cur = state.value!!
            state.value = cur.copy(photos = cur.photos.filter { it.id != photoId })
        }
    }

    private fun shot() = ProcessedShot(emptyMap(), emptyMap(), 1, 1, false, 0)

    private fun product(barcode: String? = null, nameHi: String? = "हिं") = ProductEntity(
        "P1", "c1", "Pen", nameHi, null, 1000, "PIECE", null, null, barcode, null, false, false, 1, false, "t", null, null,
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(f: Fake, id: String? = null) = ProductEditViewModel(f).also { it.load(id) }

    @Test fun dirtyOnlyWhenTheFormDiffersFromWhatWasLoaded() {
        val v = vm(Fake(existing = product()), "P1")
        assertFalse(v.dirty) // loaded and untouched: Back leaves without asking
        v.edit { it.copy(name = "Gel pen") }
        assertTrue(v.dirty)
        v.edit { it.copy(name = "Pen") }
        assertFalse(v.dirty) // typed back to the original
    }

    @Test fun aNewProductIsDirtyOnceTypedIntoOrGivenPhotosAndCleanAfterSave() {
        val withPhoto = vm(Fake())
        assertFalse(withPhoto.dirty)
        withPhoto.onShots(listOf(shot()))
        assertTrue(withPhoto.dirty) // the photo would be lost
        val v = vm(Fake())
        v.edit { it.copy(name = "Pen", categoryId = "c1", price = "5") }
        assertTrue(v.dirty)
        v.save()
        assertFalse(v.dirty) // saved: closing must not ask
    }

    @Test fun saveIsDisabledUntilNameCategoryAndPriceAreSet() {
        val v = vm(Fake())
        assertFalse(v.canSave)
        v.edit { it.copy(name = "Pen") }
        assertFalse(v.canSave)
        v.edit { it.copy(categoryId = "c1") }
        assertFalse(v.canSave)
        v.edit { it.copy(price = "49.50") }
        assertTrue(v.canSave)
        v.edit { it.copy(price = "49.555") }
        assertFalse(v.canSave) // more than 2 decimals
        v.edit { it.copy(price = "1000000.01") }
        assertFalse(v.canSave) // over Rs 10,00,000
    }

    @Test fun aPriceTypedAs49Point50IsFortyNineFiftyPaise() {
        val f = Fake()
        val v = vm(f)
        v.edit { it.copy(name = "Pen", categoryId = "c1", price = "49.50") }
        v.save()
        assertEquals(4950L, f.created.single()["price"])
        assertTrue(v.saved)
    }

    @Test fun anInvalidBarcodeBlocksSaveAndBlankIsFine() {
        val v = vm(Fake())
        v.edit { it.copy(name = "Pen", categoryId = "c1", price = "5", barcode = "has space") }
        assertFalse(v.canSave)
        v.edit { it.copy(barcode = "abc") }
        assertFalse(v.canSave) // under 4 characters
        v.edit { it.copy(barcode = "8901-ABC") }
        assertTrue(v.canSave)
        v.edit { it.copy(barcode = "") }
        assertTrue(v.canSave)
    }

    @Test fun editingOnlyTheNamePatchesWithoutAPrice() {
        val f = Fake(existing = product())
        val v = vm(f, "P1")
        v.edit { it.copy(name = "Pen blue") }
        v.save()
        assertEquals(listOf("name_en"), f.patches.single().keys.toList())
        assertTrue(f.prices.isEmpty())
    }

    @Test fun editingOnlyThePriceSetsPriceAndSendsNoPatch() {
        val f = Fake(existing = product())
        val v = vm(f, "P1")
        v.edit { it.copy(price = "12.5") }
        v.save()
        assertEquals(listOf(1250L), f.prices)
        assertTrue(f.patches.isEmpty())
    }

    @Test fun clearingAnOptionalFieldSendsNull() {
        val f = Fake(existing = product())
        val v = vm(f, "P1")
        v.edit { it.copy(nameHi = "") }
        v.save()
        assertEquals(JsonNull, f.patches.single()["name_hi"])
    }

    @Test fun scanningAnExistingCodeOpensThatProductInsteadOfCreating() {
        val f = Fake(byCode = product(barcode = "8901234").copy(id = "P9"))
        val v = vm(f)
        v.onBarcode("8901234")
        assertEquals("P9", v.openProduct)
        assertEquals("", v.form.barcode)
        assertTrue(f.created.isEmpty())
    }

    @Test fun scanningANewCodeFillsTheFieldAndAnInvalidScanIsIgnored() {
        val v = vm(Fake())
        v.onBarcode("http://x y")
        assertEquals("", v.form.barcode)
        assertNull(v.openProduct)
        v.onBarcode("8901234")
        assertEquals("8901234", v.form.barcode)
    }

    @Test fun aSecondBatchIsCappedByTheSlotsLeft() {
        val f = Fake(existing = product())
        val v = vm(f, "P1")
        v.onShots(List(3) { shot() })
        assertEquals(1, v.photoRoom)
        v.onShots(List(2) { shot() }) // only one fits
        assertEquals(4, f.state.value!!.photos.size)
        assertEquals(0, v.photoRoom)
        assertNull(v.error)
    }

    @Test fun removingAPhotoFreesItsSlotSoAddingWorksAgain() {
        val f = Fake(existing = product())
        f.state.value = f.state.value!!.copy(photos = List(4) { photo(it) })
        val v = vm(f, "P1")
        assertEquals(0, v.photoRoom)
        v.removePhoto("ph1") // a middle one: positions 0, 2, 3 remain
        assertEquals(listOf("ph1"), f.deleted)
        assertEquals(3, v.photos.size)
        assertEquals(1, v.photoRoom)
        v.onShots(listOf(shot()))
        assertEquals(1, f.photos.size)
    }

    @Test fun aRepositoryFailureShowsAMessageInsteadOfCrashing() {
        val f = Fake(existing = product()).also { it.failAdd = true }
        val v = vm(f, "P1")
        v.onShots(listOf(shot()))
        assertTrue(v.error != null)
    }
}
