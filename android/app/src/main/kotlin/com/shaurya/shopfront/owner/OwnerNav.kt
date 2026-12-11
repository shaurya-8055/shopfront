package com.shaurya.shopfront.owner

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.shaurya.shopfront.owner.attention.AttentionScreen
import com.shaurya.shopfront.owner.attention.AttentionViewModel
import com.shaurya.shopfront.owner.catalog.CatalogScreen
import com.shaurya.shopfront.owner.catalog.CatalogViewModel
import com.shaurya.shopfront.owner.category.CategoryEditScreen
import com.shaurya.shopfront.owner.category.CategoryEditViewModel
import com.shaurya.shopfront.owner.edit.ProductEditScreen
import com.shaurya.shopfront.owner.edit.ProductEditViewModel
import com.shaurya.shopfront.owner.history.PriceHistoryScreen
import com.shaurya.shopfront.owner.history.PriceHistoryViewModel

/** Owner screens. [key] is what survives rotation; ids never contain `/`. */
sealed class Route(val key: String) {
    data object Catalog : Route("catalog")
    data class ProductEdit(val productId: String?) : Route("edit/${productId.orEmpty()}")
    data class CategoryEdit(val categoryId: String?) : Route("category/${categoryId.orEmpty()}")
    data class PriceHistory(val productId: String) : Route("history/$productId")
    data object Attention : Route("attention")

    companion object {
        fun parse(entry: String): Route {
            val (head, arg) = entry.substringBefore('#').split("/", limit = 2).let { it[0] to it.getOrNull(1)?.ifEmpty { null } }
            return when (head) {
                "edit" -> ProductEdit(arg)
                "category" -> CategoryEdit(arg)
                "history" -> PriceHistory(arg ?: "")
                "attention" -> Attention
                else -> Catalog
            }
        }
    }
}

/** The signed-in owner's screens: a plain back stack (no navigation library) that survives rotation. */
@Composable
fun OwnerNav(
    catalogVm: CatalogViewModel = hiltViewModel(),
    attentionVm: AttentionViewModel = hiltViewModel(),
    // The entry key is unique per visit, so a screen opened again starts with a fresh view model.
    editVm: @Composable (String) -> ProductEditViewModel = { hiltViewModel(key = it) },
    categoryVm: @Composable (String) -> CategoryEditViewModel = { hiltViewModel(key = it) },
    historyVm: @Composable () -> PriceHistoryViewModel = { hiltViewModel() },
) {
    var stack by rememberSaveable { mutableStateOf(listOf(Route.Catalog.key)) }
    var visits by rememberSaveable { mutableIntStateOf(0) }
    fun entry(r: Route) = "${r.key}#${visits++}"
    fun push(r: Route) { stack = stack + entry(r) }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun replaceTop(r: Route) { stack = stack.dropLast(1) + entry(r) }
    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    when (val r = Route.parse(top)) {
        Route.Catalog -> CatalogScreen(
            catalogVm,
            onAdd = { push(Route.ProductEdit(null)) },
            onEdit = { push(Route.ProductEdit(it)) },
            onHistory = { push(Route.PriceHistory(it)) },
            onAttention = { push(Route.Attention) },
            onCategory = { push(Route.CategoryEdit(it)) },
        )
        is Route.ProductEdit -> ProductEditScreen(editVm(top), r.productId, onClose = ::pop, onOpenProduct = { replaceTop(Route.ProductEdit(it)) })
        is Route.CategoryEdit -> CategoryEditScreen(categoryVm(top), r.categoryId, onClose = ::pop)
        is Route.PriceHistory -> PriceHistoryScreen(historyVm(), r.productId, onBack = ::pop)
        Route.Attention -> AttentionScreen(attentionVm, onBack = ::pop)
    }
}
