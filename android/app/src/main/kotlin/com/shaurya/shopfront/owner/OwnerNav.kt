package com.shaurya.shopfront.owner

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.shaurya.shopfront.data.Creds
import kotlinx.coroutines.flow.StateFlow
import com.shaurya.shopfront.owner.admin.AdminGateViewModel
import com.shaurya.shopfront.owner.admin.AdminHome
import com.shaurya.shopfront.owner.admin.BulkPriceScreen
import com.shaurya.shopfront.owner.admin.BulkPriceViewModel
import com.shaurya.shopfront.owner.admin.DevicesScreen
import com.shaurya.shopfront.owner.admin.DevicesViewModel
import com.shaurya.shopfront.owner.admin.PosterEditScreen
import com.shaurya.shopfront.owner.admin.PosterEditViewModel
import com.shaurya.shopfront.owner.admin.PostersScreen
import com.shaurya.shopfront.owner.admin.PostersViewModel
import com.shaurya.shopfront.owner.admin.StatsScreen
import com.shaurya.shopfront.owner.admin.StatsViewModel
import com.shaurya.shopfront.owner.admin.UsersScreen
import com.shaurya.shopfront.owner.admin.UsersViewModel
import com.shaurya.shopfront.owner.admin.isAdmin
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    data object Admin : Route("admin")
    data object AdminBulk : Route("adminbulk")
    data object AdminUsers : Route("adminusers")
    data object AdminDevices : Route("admindevices")
    data object AdminStats : Route("adminstats")
    data object AdminPosters : Route("adminposters")
    data class PosterEdit(val bannerId: String?) : Route("posteredit/${bannerId.orEmpty()}")

    companion object {
        fun parse(entry: String): Route {
            val (head, arg) = entry.substringBefore('#').split("/", limit = 2).let { it[0] to it.getOrNull(1)?.ifEmpty { null } }
            return when (head) {
                "edit" -> ProductEdit(arg)
                "category" -> CategoryEdit(arg)
                "history" -> PriceHistory(arg ?: "")
                "attention" -> Attention
                "admin" -> Admin
                "adminbulk" -> AdminBulk
                "adminusers" -> AdminUsers
                "admindevices" -> AdminDevices
                "adminstats" -> AdminStats
                "adminposters" -> AdminPosters
                "posteredit" -> PosterEdit(arg)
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
    credsState: StateFlow<Creds?> = hiltViewModel<AdminGateViewModel>().state,
) {
    val creds = credsState.collectAsStateWithLifecycle().value
    val credsLoaded = creds != null // until then we cannot tell, so a restored admin route is neither shown nor popped
    val admin = isAdmin(creds)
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
            onAdmin = if (admin) ({ push(Route.Admin) }) else null,
        )
        is Route.ProductEdit -> ProductEditScreen(editVm(top), r.productId, onClose = ::pop, onOpenProduct = { replaceTop(Route.ProductEdit(it)) })
        is Route.CategoryEdit -> CategoryEditScreen(categoryVm(top), r.categoryId, onClose = ::pop)
        is Route.PriceHistory -> PriceHistoryScreen(historyVm(), r.productId, onBack = ::pop)
        Route.Attention -> AttentionScreen(attentionVm, onBack = ::pop)
        // Admin screens: once credentials have loaded, a non-admin who lands here is sent back (the server also refuses them).
        Route.Admin, Route.AdminBulk, Route.AdminUsers, Route.AdminDevices, Route.AdminStats, Route.AdminPosters, is Route.PosterEdit -> if (!admin) {
            LaunchedEffect(top, credsLoaded) { if (credsLoaded) pop() }
        } else when (r) {
            Route.Admin -> AdminHome(::pop, { push(Route.AdminBulk) }, { push(Route.AdminUsers) }, { push(Route.AdminDevices) }, { push(Route.AdminStats) }, { push(Route.AdminPosters) })
            Route.AdminBulk -> BulkPriceScreen(hiltViewModel<BulkPriceViewModel>(key = top), ::pop)
            Route.AdminUsers -> UsersScreen(hiltViewModel<UsersViewModel>(key = top), ::pop)
            Route.AdminDevices -> DevicesScreen(hiltViewModel<DevicesViewModel>(key = top), ::pop)
            Route.AdminPosters -> PostersScreen(hiltViewModel<PostersViewModel>(key = top), ::pop, onAdd = { push(Route.PosterEdit(null)) }, onEdit = { push(Route.PosterEdit(it)) })
            // After a save the list comes back on top and loads again, so it shows the change.
            is Route.PosterEdit -> PosterEditScreen(hiltViewModel<PosterEditViewModel>(key = top), r.bannerId, onClose = ::pop)
            else -> StatsScreen(hiltViewModel<StatsViewModel>(key = top), ::pop)
        }
    }
}
