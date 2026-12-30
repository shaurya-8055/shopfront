package com.shaurya.shopfront.owner.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.FtsQuery
import com.shaurya.shopfront.data.db.OutboxDao
import com.shaurya.shopfront.data.db.ProductWithCover
import com.shaurya.shopfront.sync.CatalogRefresher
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
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CatalogViewModel @Inject constructor(
    private val dao: CatalogDao,
    outbox: OutboxDao,
    private val repo: CatalogRepository,
    private val refresher: CatalogRefresher = CatalogRefresher {},
) : ViewModel() {
    val query = MutableStateFlow("")
    val category = MutableStateFlow<String?>(null)

    val categories: StateFlow<List<CategoryEntity>> =
        dao.categories(includeHidden = true).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Browsing pages through Room; a search runs the FTS query and shows the (short) match list as one page. */
    val products: Flow<PagingData<ProductWithCover>> = combine(query, category) { q, c -> q to c }
        .flatMapLatest { (q, c) ->
            val fts = FtsQuery.from(q)
            if (q.isBlank()) Pager(PagingConfig(pageSize = 30)) { dao.pagingProducts(c, includeHidden = true) }.flow
            else (fts?.let { dao.search(it, includeHidden = true) } ?: flowOf(emptyList()))
                .map { rows -> PagingData.from(rows.filter { c == null || it.product.categoryId == c }) }
        }
        .cachedIn(viewModelScope)

    private val foreign = MutableStateFlow(0)

    /** Refused ops plus entries queued by another account (rule 17): the red badge. */
    val attentionCount: StateFlow<Int> = combine(outbox.attention(), foreign) { rows, f -> rows.size + f }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun refreshForeign() { viewModelScope.launch { foreign.value = repo.foreignActorCount() } }

    fun setPrice(id: String, paise: Long) { viewModelScope.launch { repo.setPrice(id, paise) } }

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    /** Pull the server's catalogue into Room: on app open and on pull-to-refresh (design section 8). */
    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            try { refresher.refresh() } finally { _refreshing.value = false }
        }
    }
}
