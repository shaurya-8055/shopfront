package com.shaurya.shopfront.owner.attention

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.OutboxDao
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.sync.SetPrice
import com.shaurya.shopfront.sync.decodeOp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject

/** What a `price_conflict` refusal says, read from its extras: the server's current price, who set it and when. */
data class PriceConflict(val currentPaise: Long, val by: String, val at: String, val minePaise: Long)

fun priceConflict(a: AttentionEntity): PriceConflict? {
    if (a.reason != "price_conflict") return null
    val mine = (decodeOp(a.payload) as? SetPrice)?.newPaise ?: return null
    val extra = runCatching { ApiJson.parseToJsonElement(a.details).jsonObject }.getOrNull() ?: return null
    val current = extra["current_price_paise"]?.jsonPrimitive?.longOrNull ?: return null
    return PriceConflict(current, extra["changed_by"]?.jsonPrimitive?.contentOrNull.orEmpty(), extra["changed_at"]?.jsonPrimitive?.contentOrNull.orEmpty(), mine)
}

/** The `field` extra of a 422 `validation`, if there is one. */
fun validationField(a: AttentionEntity): String? =
    runCatching { ApiJson.parseToJsonElement(a.details).jsonObject["field"]?.jsonPrimitive?.contentOrNull }.getOrNull()

data class AttentionRow(val entry: AttentionEntity, val productName: String?)

@HiltViewModel
class AttentionViewModel @Inject constructor(
    outbox: OutboxDao,
    private val dao: CatalogDao,
    private val repo: CatalogRepository,
) : ViewModel() {
    val rows: StateFlow<List<AttentionRow>> = outbox.attention()
        .map { list -> list.map { AttentionRow(it, it.productId?.let { id -> dao.productById(id)?.nameEn }) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val foreign = MutableStateFlow(0)
    /** True after an action could not finish (it needs the internet): the screen says so. */
    val failed = MutableStateFlow(false)

    fun refreshForeign() { viewModelScope.launch { foreign.value = repo.foreignActorCount() } }

    private fun run(block: suspend () -> Boolean) {
        viewModelScope.launch { failed.value = !block(); refreshForeign() }
    }

    fun keepTheirs(opId: String) = run { repo.resolvePriceConflict(opId, keepTheirs = true) }
    fun setMine(opId: String) = run { repo.resolvePriceConflict(opId, keepTheirs = false) }
    fun discard(opId: String) = run { repo.discardAttention(opId) }
    fun retry(row: AttentionEntity) = run { decodeOp(row.payload)?.let { repo.retryAttention(row.opId, it) } ?: false }
    fun discardForeign() = run { repo.discardForeign() }
}

@Composable
fun AttentionScreen(vm: AttentionViewModel, onBack: () -> Unit) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val foreign by vm.foreign.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    var confirmForeign by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshForeign() }

    Surface(Modifier.fillMaxSize()) {
      Column {
        GradientTopBar(stringResource(R.string.attention_title))
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Notes and the foreign card scroll with the list, so large type never pushes Back off screen.
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (failed) item { Text(stringResource(R.string.attention_failed), color = MaterialTheme.colorScheme.error) }
                if (foreign > 0) item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.attention_foreign, foreign))
                            OutlinedButton(onClick = { confirmForeign = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.attention_discard_foreign))
                            }
                        }
                    }
                }
                if (rows.isEmpty() && foreign == 0) item { Text(stringResource(R.string.attention_empty)) }
                items(rows, key = { it.entry.opId }) { AttentionCard(it, vm) }
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_back)) }
        }
      }
    }
    if (confirmForeign) AlertDialog(
        onDismissRequest = { confirmForeign = false },
        text = { Text(stringResource(R.string.attention_discard_foreign_confirm, foreign)) },
        confirmButton = { TextButton(onClick = { confirmForeign = false; vm.discardForeign() }) { Text(stringResource(R.string.attention_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmForeign = false }) { Text(stringResource(R.string.owner_cancel)) } },
    )
}

private val PIECE = SaleUnit.PIECE

/** The edit-form label for a field the server named, or null for one the owner never sees. */
internal fun fieldLabel(field: String): Int? = when (field) {
    "name_en", "name" -> R.string.owner_name
    "name_hi" -> R.string.owner_name_hi
    "category_id" -> R.string.owner_category
    "price_paise", "new_paise" -> R.string.owner_price
    "mrp_paise" -> R.string.owner_mrp
    "pack_size" -> R.string.owner_pack_size
    "stock_qty" -> R.string.owner_stock
    "search_aliases" -> R.string.owner_aliases
    "barcode" -> R.string.owner_barcode
    else -> null
}

@Composable
private fun AttentionCard(row: AttentionRow, vm: AttentionViewModel) {
    val a = row.entry
    val conflict = priceConflict(a)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            row.productName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            if (conflict != null) {
                val theirs = Money.format(conflict.currentPaise, PIECE, false)
                val mine = Money.format(conflict.minePaise, PIECE, false)
                Text(stringResource(R.string.attention_price_conflict, theirs, conflict.by, formatWhen(conflict.at), mine))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.keepTheirs(a.opId) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.attention_keep, theirs))
                    }
                    OutlinedButton(onClick = { vm.setMine(a.opId) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.attention_set, mine))
                    }
                }
            } else {
                val retryable = a.reason !in setOf("duplicate_barcode", "validation", "deleted", "not_found", "price_conflict")
                Text(
                    when (a.reason) {
                        "duplicate_barcode" -> stringResource(R.string.attention_duplicate_barcode)
                        // Field names and reason codes are the server's words: name the form field, or say it plainly.
                        "validation" -> validationField(a)?.let(::fieldLabel)?.let { stringResource(R.string.attention_validation_field, stringResource(it)) }
                            ?: stringResource(R.string.attention_validation)
                        "deleted" -> stringResource(R.string.attention_deleted)
                        "not_found" -> stringResource(R.string.attention_not_found)
                        else -> stringResource(R.string.attention_generic)
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.discard(a.opId) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.attention_discard)) }
                    if (retryable) Button(onClick = { vm.retry(a) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.attention_retry)) }
                }
            }
        }
    }
}
