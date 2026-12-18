package com.shaurya.shopfront.owner.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.kit.GradientTopBar
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.PriceChangeDto
import com.shaurya.shopfront.data.net.call
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface HistoryState {
    data object Loading : HistoryState
    /** No network (S8): history is never cached on the phone. */
    data object Offline : HistoryState
    data object Failed : HistoryState
    data class Loaded(val rows: List<PriceChangeDto>) : HistoryState
}

@HiltViewModel
class PriceHistoryViewModel @Inject constructor(private val api: Api) : ViewModel() {
    private val _state = MutableStateFlow<HistoryState>(HistoryState.Loading)
    val state: StateFlow<HistoryState> = _state

    fun load(productId: String) {
        _state.value = HistoryState.Loading
        viewModelScope.launch {
            _state.value = when (val r = call { api.priceHistory(productId) }) {
                is ApiResult.Ok -> HistoryState.Loaded(r.value)
                is ApiResult.Network -> HistoryState.Offline
                else -> HistoryState.Failed
            }
        }
    }
}

@Composable
fun PriceHistoryScreen(vm: PriceHistoryViewModel, productId: String, onBack: () -> Unit) {
    LaunchedEffect(productId) { vm.load(productId) }
    val state by vm.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
      Column {
        GradientTopBar(stringResource(R.string.price_history_title))
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val s = state) {
                HistoryState.Loading -> CircularProgressIndicator()
                HistoryState.Offline, HistoryState.Failed -> {
                    Text(stringResource(if (s == HistoryState.Offline) R.string.price_history_offline else R.string.price_history_failed))
                    Button(onClick = { vm.load(productId) }) { Text(stringResource(R.string.price_retry)) }
                }
                is HistoryState.Loaded -> if (s.rows.isEmpty()) Text(stringResource(R.string.price_history_empty)) else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(s.rows, key = { it.id }) { r ->
                        val new = Money.format(r.newPaise, SaleUnit.PIECE, false)
                        val line = r.oldPaise?.let { stringResource(R.string.price_history_change, Money.format(it, SaleUnit.PIECE, false), new) }
                            ?: stringResource(R.string.price_history_start, new)
                        // One group per change, so the gap between entries is the only gap that shows.
                        Column {
                            Text(line, style = MaterialTheme.typography.titleMedium)
                            val at = formatWhen(r.changedAt)
                            Text(r.changedByName?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.price_history_by, it, at) } ?: at, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_back)) }
        }
      }
    }
}
