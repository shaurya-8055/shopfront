package com.shaurya.shopfront.display

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.paging.compose.collectAsLazyPagingItems
import com.shaurya.shopfront.R
import com.shaurya.shopfront.data.db.ProductWithPhotos
import com.shaurya.shopfront.ui.kit.categoryIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

private class Loaded(val item: ProductWithPhotos?)

/** Home, detail and the idle slideshow. [now] is the clock (milliseconds) so tests can move time. */
@Composable
fun DisplayNav(
    vm: DisplayViewModel,
    now: () -> Long,
    /** Monotonic clock for the idle timer (wall-clock changes must not trigger a slideshow). Tests pass the same fake. */
    elapsed: () -> Long = now,
    onToggleLanguage: () -> Unit,
    disconnected: Boolean = false,
) {
    val hindi = isHindi()
    val timer = remember { IdleTimer(elapsed) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(now()) }
    var idle by remember { mutableStateOf(IdleState.Active) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var showList by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = now()
            idle = timer.state(onDetail = openId != null)
            if (idle != IdleState.Active) { openId = null; scanning = false; vm.reset() } // next customer starts clean
            if (idle == IdleState.Slideshow) { showList = false; vm.counter.clear() } // the counter list goes with the customer; ReturnHome keeps it
            delay(1_000)
        }
    }
    BackHandler(enabled = openId != null) { openId = null }
    BackHandler(enabled = showList) { showList = false }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial) // watch only; never consume
                    timer.onTouch()
                    idle = IdleState.Active
                }
            }
        },
    ) {
        val query by vm.query.collectAsState()
        val selected by vm.selectedCategory.collectAsState()
        val categories by vm.categories.collectAsState()
        val featured by vm.featured.collectAsState()
        val lastSuccess by vm.lastSuccessAt.collectAsState()
        val products = vm.products.collectAsLazyPagingItems()
        val counts by vm.categoryCounts.collectAsState()
        val heroCount by vm.heroCount.collectAsState()
        val filter by vm.filter.collectAsState()
        val sort by vm.sort.collectAsState()
        val lines by vm.counter.lines.collectAsState()
        val listCount by vm.counter.count.collectAsState()
        val listTotal by vm.counter.totalPaise.collectAsState()
        val qty = remember(lines) { lines.associate { it.id to it.qty } } // read from the collected lines so tiles recompose
        LaunchedEffect(listCount) { if (listCount == 0) showList = false } // stepping the last line to 0 closes the list
        HomeScreen(
            query, { vm.query.value = it }, categories, selected, { vm.category.value = it },
            featured, products, lastSuccess, nowMs, hindi, disconnected,
            onOpen = { vm.recordTap(it); openId = it }, // count at the open, not in composition: recreation must not recount
            onToggleLanguage = onToggleLanguage,
            counts = counts, heroCount = heroCount,
            filter = filter, onFilter = { vm.filter.value = it },
            sort = sort, onSort = { vm.sort.value = it },
            qtyOf = { qty[it] ?: 0 }, onAdd = vm.counter::add, onSetQty = vm.counter::setQty,
            listCount = listCount, listTotalPaise = listTotal, onShowList = { showList = true },
            onScan = { scanning = true },
        )
        if (showList && lines.isNotEmpty()) {
            CounterSheet(lines, listTotal, hindi, vm.counter::setQty, onClear = vm.counter::clear, onClose = { showList = false })
        }
        openId?.let { id ->
            val loaded by remember(id) { vm.product(id).map { Loaded(it) } }.collectAsState(null)
            val l = loaded
            if (l?.item != null) {
                val icon = categories.firstOrNull { it.id == l.item.product.categoryId }?.let { categoryIcon(it.nameEn) } ?: R.drawable.fluent_memo
                DetailScreen(l.item, hindi, { openId = null }, qty[id] ?: 0, { vm.counter.add(l.item.product) }, { vm.counter.setQty(id, it) }, icon)
            }
            else if (l != null) LaunchedEffect(l) { openId = null } // deleted by a sync meanwhile
        }
        if (scanning) {
            ScanScreen(vm::idForBarcode, onFound = { vm.recordTap(it); scanning = false; openId = it }, onClose = { scanning = false })
        }
        if (idle == IdleState.Slideshow) {
            val slides by vm.slideshow.collectAsState()
            IdleSlideshow(slides, hindi)
        }
    }
}
