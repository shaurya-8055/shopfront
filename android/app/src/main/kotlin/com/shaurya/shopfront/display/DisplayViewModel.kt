package com.shaurya.shopfront.display

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.FtsQuery
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.db.ProductWithCover
import com.shaurya.shopfront.data.db.ProductWithPhotos
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/** Browse, search and detail for the shop tablet. Everything reads Room, so it works with no network. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DisplayViewModel @Inject constructor(
    private val dao: CatalogDao,
    misc: MiscDao,
    private val taps: TapCounter,
) : ViewModel() {
    val query = MutableStateFlow("")
    val category = MutableStateFlow<String?>(null)

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val categories: StateFlow<List<CategoryEntity>> = dao.categories(includeHidden = false).state(emptyList())
    val featured: StateFlow<List<ProductWithCover>> = dao.featured().state(emptyList())
    val slideshow: StateFlow<List<ProductWithCover>> = dao.slideshow(SLIDES, includeHidden = false).state(emptyList())
    val lastSuccessAt: StateFlow<Long?> = misc.syncStateFlow().map { it?.lastSuccessAt }.state(null)

    /** Browsing pages through Room; a search runs the FTS query and shows the (short) match list as one page. */
    val products: Flow<PagingData<ProductWithCover>> = combine(query, category) { q, c -> q to c }
        .flatMapLatest { (q, c) ->
            if (q.isBlank()) {
                Pager(PagingConfig(pageSize = 30, enablePlaceholders = false)) { dao.pagingProducts(c, includeHidden = false) }.flow
            } else {
                (FtsQuery.from(q)?.let { dao.search(it, includeHidden = false) } ?: flowOf(emptyList()))
                    .map { rows -> PagingData.from(rows.filter { c == null || it.product.categoryId == c }) }
            }
        }
        .cachedIn(viewModelScope)

    fun product(id: String): Flow<ProductWithPhotos?> = dao.product(id)

    /** The visible product with this barcode (scan), or null. */
    suspend fun idForBarcode(code: String): String? = dao.byBarcode(code, includeHidden = false)?.id

    /** A customer opened a product's detail. */
    fun recordTap(productId: String) {
        viewModelScope.launch { taps.record(productId, Instant.now()) }
    }

    /** Back to a clean Home for the next customer. */
    fun reset() {
        query.value = ""
        category.value = null
    }

    private companion object { const val SLIDES = 30 }
}
