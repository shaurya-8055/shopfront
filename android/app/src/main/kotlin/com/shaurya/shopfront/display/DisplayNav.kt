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
import com.shaurya.shopfront.data.db.ProductWithPhotos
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
    onScan: (() -> Unit)? = null,
) {
    val hindi = isHindi()
    val timer = remember { IdleTimer(elapsed) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(now()) }
    var idle by remember { mutableStateOf(IdleState.Active) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = now()
            idle = timer.state(onDetail = openId != null)
            if (idle != IdleState.Active) { openId = null; vm.reset() } // next customer starts clean
            delay(1_000)
        }
    }
    BackHandler(enabled = openId != null) { openId = null }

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
        val selected by vm.category.collectAsState()
        val categories by vm.categories.collectAsState()
        val featured by vm.featured.collectAsState()
        val lastSuccess by vm.lastSuccessAt.collectAsState()
        val products = vm.products.collectAsLazyPagingItems()
        HomeScreen(
            query, { vm.query.value = it }, categories, selected, { vm.category.value = it },
            featured, products, lastSuccess, nowMs, hindi, disconnected,
            onOpen = { openId = it }, onToggleLanguage = onToggleLanguage, onScan = onScan,
        )
        openId?.let { id ->
            val loaded by remember(id) { vm.product(id).map { Loaded(it) } }.collectAsState(null)
            val l = loaded
            if (l?.item != null) DetailScreen(l.item, hindi) { openId = null }
            else if (l != null) LaunchedEffect(l) { openId = null } // deleted by a sync meanwhile
        }
        if (idle == IdleState.Slideshow) {
            val slides by vm.slideshow.collectAsState()
            IdleSlideshow(slides, hindi)
        }
    }
}
