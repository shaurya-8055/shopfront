package com.shaurya.shopfront.owner.edit

import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductWithPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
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

@OptIn(ExperimentalCoroutinesApi::class)
class ProductEditViewModelTest {
    private class Fake(val existing: ProductEntity? = null, val byCode: ProductEntity? = null) : ProductEditData {
        val created = mutableListOf<Map<String, Any?>>()
        val patches = mutableListOf<JsonObject>()
        val prices = mutableListOf<Long>()
        val photos = mutableListOf<List<ProcessedShot>>()
        override fun product(id: String): Flow<ProductWithPhotos?> = flowOf(existing?.let { ProductWithPhotos(it, emptyList()) })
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
        override suspend fun addPhotos(id: String, shots: List<ProcessedShot>) { photos += shots }
    }

    private fun product(barcode: String? = null, nameHi: String? = "हिं") = ProductEntity(
        "P1", "c1", "Pen", nameHi, null, 1000, "PIECE", null, null, barcode, null, false, false, 1, false, "t", null, null,
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(f: Fake, id: String? = null) = ProductEditViewModel(f).also { it.load(id) }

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
}
