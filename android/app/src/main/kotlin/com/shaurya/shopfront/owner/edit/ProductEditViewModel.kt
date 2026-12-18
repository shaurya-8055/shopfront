package com.shaurya.shopfront.owner.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.camera.BARCODE_PATTERN
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductWithPhotos
import com.shaurya.shopfront.data.net.patchOf
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject

/** What the edit screen reads and writes. Writes go to [CatalogRepository], the only write path; reads come from the DAO. */
interface ProductEditData {
    fun product(id: String): Flow<ProductWithPhotos?>
    fun categories(): Flow<List<CategoryEntity>>
    suspend fun byBarcode(code: String): ProductEntity?
    suspend fun createProduct(
        categoryId: String, nameEn: String, pricePaise: Long, unit: String, nameHi: String?, searchAliases: String?,
        packSize: String?, mrpPaise: Long?, barcode: String?, stockQty: Int?, isFeatured: Boolean, isHidden: Boolean,
    ): String
    suspend fun patchProduct(id: String, patch: JsonObject)
    suspend fun setPrice(id: String, newPaise: Long)
    suspend fun addPhotos(id: String, shots: List<ProcessedShot>)
    suspend fun deletePhoto(photoId: String)
}

class RepoEditData @Inject constructor(private val dao: CatalogDao, private val repo: CatalogRepository) : ProductEditData {
    override fun product(id: String) = dao.product(id)
    override fun categories() = dao.categories(includeHidden = true)
    override suspend fun byBarcode(code: String) = dao.byBarcode(code, includeHidden = true)
    override suspend fun createProduct(
        categoryId: String, nameEn: String, pricePaise: Long, unit: String, nameHi: String?, searchAliases: String?,
        packSize: String?, mrpPaise: Long?, barcode: String?, stockQty: Int?, isFeatured: Boolean, isHidden: Boolean,
    ) = repo.createProduct(categoryId, nameEn, pricePaise, unit, nameHi, searchAliases, packSize, mrpPaise, barcode, stockQty, isFeatured, isHidden)
    override suspend fun patchProduct(id: String, patch: JsonObject) = repo.patchProduct(id, patch)
    override suspend fun setPrice(id: String, newPaise: Long) = repo.setPrice(id, newPaise)
    override suspend fun addPhotos(id: String, shots: List<ProcessedShot>) = repo.addPhotos(id, shots)
    override suspend fun deletePhoto(photoId: String) = repo.deletePhoto(photoId)
}

@Module @InstallIn(SingletonComponent::class)
abstract class EditModule { @Binds abstract fun data(impl: RepoEditData): ProductEditData }

const val MAX_PHOTOS = 4

data class EditForm(
    val name: String = "", val nameHi: String = "", val aliases: String = "", val packSize: String = "",
    val mrp: String = "", val barcode: String = "", val stock: String = "", val unit: SaleUnit = SaleUnit.PIECE,
    val categoryId: String? = null, val price: String = "", val featured: Boolean = false, val hidden: Boolean = false,
)

private fun String.orNull() = trim().ifEmpty { null }

@HiltViewModel
class ProductEditViewModel @Inject constructor(private val data: ProductEditData) : ViewModel() {
    var form by mutableStateOf(EditForm()); private set
    var photos by mutableStateOf<List<PhotoEntity>>(emptyList()); private set
    /** Set when a scanned code belongs to another product: the screen opens it instead. */
    var openProduct by mutableStateOf<String?>(null); private set
    var saved by mutableStateOf(false); private set
    /** Set when a photo add failed; the screen shows it. */
    var error by mutableStateOf<String?>(null); private set
    var saving by mutableStateOf(false); private set

    val categories: StateFlow<List<CategoryEntity>> =
        data.categories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var original: ProductEntity? = null
    private var loaded = false
    private var shots by mutableStateOf(emptyList<ProcessedShot>()) // photos taken for a product that is not saved yet
    var isNew by mutableStateOf(true); private set
    val pendingShots get() = shots.size

    /** Once per view model (the screen keys it by product). [id] null starts an empty form. */
    fun load(id: String?) {
        if (loaded) return
        loaded = true
        if (id == null) return
        viewModelScope.launch {
            // Photos keep flowing in (an add, or a sync) so the slot count never goes stale; the form fills once.
            data.product(id).collect { row ->
                if (row == null) return@collect
                if (original == null) { original = row.product; isNew = false; form = row.product.toForm() }
                photos = row.photos
            }
        }
    }

    fun edit(change: (EditForm) -> EditForm) { form = change(form) }

    /** The owner chose to stay on this form after scanning another product's code. */
    fun stayHere() { openProduct = null }

    /** True once the form differs from what was loaded (or from empty), or photos wait for a new product: leaving would lose them. */
    val dirty get() = !saved && (form != (original?.toForm() ?: EditForm()) || shots.isNotEmpty())

    private val priceOk get() = Money.parse(form.price) != null
    private val mrpOk get() = form.mrp.isBlank() || Money.parse(form.mrp) != null
    private val stockOk get() = form.stock.isBlank() || form.stock.trim().toIntOrNull()?.let { it >= 0 } == true
    val barcodeOk get() = form.barcode.isBlank() || BARCODE_PATTERN.matches(form.barcode.trim())
    val canSave get() = form.name.isNotBlank() && form.categoryId != null && priceOk && mrpOk && stockOk && barcodeOk && !saving

    /** A scan. Invalid values are ignored (C15); a code another product already has opens that product. */
    fun onBarcode(code: String) {
        if (!BARCODE_PATTERN.matches(code)) return
        viewModelScope.launch {
            val owner = data.byBarcode(code)
            if (owner != null && owner.id != original?.id) openProduct = owner.id else edit { it.copy(barcode = code) }
        }
    }

    /** The repository puts a new photo in the lowest free position, so a removed photo frees its slot. */
    val photoRoom get() = MAX_PHOTOS - if (isNew) shots.size else photos.size

    fun onShots(new: List<ProcessedShot>) {
        val take = new.take(photoRoom.coerceAtLeast(0))
        if (take.isEmpty()) return
        val id = original?.id
        if (id == null) { shots = shots + take; return }
        viewModelScope.launch {
            try { data.addPhotos(id, take) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "photo" }
        }
    }

    fun removePhoto(photoId: String) {
        viewModelScope.launch {
            try { data.deletePhoto(photoId) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "photo" }
        }
    }

    fun save() {
        if (!canSave) return
        saving = true
        viewModelScope.launch {
            val f = form
            val price = Money.parse(f.price)!!
            val o = original
            if (o == null) {
                val id = data.createProduct(
                    f.categoryId!!, f.name.trim(), price, f.unit.name, f.nameHi.orNull(), f.aliases.orNull(), f.packSize.orNull(),
                    f.mrp.orNull()?.let(Money::parse), f.barcode.orNull(), f.stock.orNull()?.toInt(), f.featured, f.hidden,
                )
                if (shots.isNotEmpty()) data.addPhotos(id, shots)
            } else {
                val patch = diff(o, f)
                if (patch.isNotEmpty()) data.patchProduct(o.id, patch)
                if (price != o.pricePaise) data.setPrice(o.id, price)
            }
            saved = true
        }
    }

    /** Only the fields that changed; a cleared optional field is null, which the server reads as "clear it" (S8). */
    private fun diff(o: ProductEntity, f: EditForm): JsonObject {
        val fields = ArrayList<Pair<String, Any?>>()
        fun <T> field(key: String, old: T, new: T) { if (old != new) fields += key to new }
        field("category_id", o.categoryId, f.categoryId)
        field("name_en", o.nameEn, f.name.trim())
        field("name_hi", o.nameHi, f.nameHi.orNull())
        field("search_aliases", o.searchAliases, f.aliases.orNull())
        field("unit", o.unit, f.unit.name)
        field("pack_size", o.packSize, f.packSize.orNull())
        field("mrp_paise", o.mrpPaise, f.mrp.orNull()?.let(Money::parse))
        field("barcode", o.barcode, f.barcode.orNull())
        field("stock_qty", o.stockQty, f.stock.orNull()?.toInt())
        field("is_featured", o.isFeatured, f.featured)
        field("is_hidden", o.isHidden, f.hidden)
        return patchOf(*fields.toTypedArray())
    }
}

internal fun ProductEntity.toForm() = EditForm(
    nameEn, nameHi.orEmpty(), searchAliases.orEmpty(), packSize.orEmpty(), mrpPaise?.let(Money::plain).orEmpty(),
    barcode.orEmpty(), stockQty?.toString().orEmpty(), SaleUnit.entries.firstOrNull { it.name == unit } ?: SaleUnit.PIECE,
    categoryId, Money.plain(pricePaise), isFeatured, isHidden,
)
