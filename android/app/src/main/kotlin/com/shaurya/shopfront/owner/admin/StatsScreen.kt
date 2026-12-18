package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.kit.EmptyOrLoading
import com.shaurya.shopfront.data.db.CutoutMetricEntity
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.TopProductDto
import com.shaurya.shopfront.data.net.call
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** This phone's cut-out numbers (C11: per phone only). Timings cover runs that finished; percentages are of all runs. */
data class CutoutStats(val runs: Int, val medianMs: Long?, val p90Ms: Long?, val touchedUpPct: Int, val failedPct: Int)

fun cutoutStats(rows: List<CutoutMetricEntity>): CutoutStats? {
    if (rows.isEmpty()) return null
    val ms = rows.filter { !it.failed }.map { it.millis }.sorted()
    val median = when {
        ms.isEmpty() -> null
        ms.size % 2 == 1 -> ms[ms.size / 2]
        else -> (ms[ms.size / 2 - 1] + ms[ms.size / 2]) / 2
    }
    val p90 = ms.takeIf { it.isNotEmpty() }?.let { it[Math.ceil(0.9 * it.size).toInt() - 1] }
    fun pct(n: Int) = Math.round(100.0 * n / rows.size).toInt()
    return CutoutStats(rows.size, median, p90, pct(rows.count { it.touchedUp }), pct(rows.count { it.failed }))
}

@HiltViewModel
class StatsViewModel @Inject constructor(private val api: Api, private val misc: MiscDao) : ViewModel() {
    var top by mutableStateOf<List<TopProductDto>?>(null); private set
    var cutout by mutableStateOf<CutoutStats?>(null); private set
    var error by mutableStateOf<AdminErr?>(null); private set

    fun load() {
        viewModelScope.launch {
            cutout = cutoutStats(misc.cutoutMetrics())
            val r = call { api.topProducts(7) }
            error = r.err()
            if (r is ApiResult.Ok) top = r.value
        }
    }
}

@Composable
fun StatsScreen(vm: StatsViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    AdminScaffold(stringResource(R.string.admin_stats), onBack) {
        vm.error?.let { AdminErrorBox(it, vm::load) }
        LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
            item { Text(stringResource(R.string.admin_stats_cutout), style = MaterialTheme.typography.titleMedium) }
            item {
                val c = vm.cutout
                if (c == null) Text(stringResource(R.string.admin_stats_cutout_none)) else Column {
                    Text(stringResource(R.string.admin_stats_runs, c.runs))
                    c.medianMs?.let { Text(stringResource(R.string.admin_stats_median, it)) }
                    c.p90Ms?.let { Text(stringResource(R.string.admin_stats_p90, it)) }
                    Text(stringResource(R.string.admin_stats_touched, c.touchedUpPct))
                    Text(stringResource(R.string.admin_stats_failed, c.failedPct))
                }
            }
            item { Text(stringResource(R.string.admin_stats_top), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium) }
            val top = vm.top
            if (top == null && vm.error == null) item { EmptyOrLoading(loading = true, emptyText = "") }
            if (top != null && top.isEmpty()) item { Text(stringResource(R.string.admin_stats_none)) }
            items(top.orEmpty(), key = { it.productId }) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(it.nameEn, Modifier.weight(1f))
                    Text(stringResource(R.string.admin_stats_taps, it.count.toInt()))
                }
            }
        }
    }
}
