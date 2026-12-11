package com.shaurya.shopfront.owner.admin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.data.db.BulkHistoryEntity
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.BulkApplyDto
import com.shaurya.shopfront.data.net.BulkLineDto
import com.shaurya.shopfront.data.net.BulkPriceBody
import com.shaurya.shopfront.data.net.UndoDto
import com.shaurya.shopfront.data.net.call
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the bulk screen reads and writes: the admin API (direct, online only) and this phone's 24 h list (C7). */
interface BulkData {
    fun categories(): Flow<List<CategoryEntity>>
    fun recent(): Flow<List<BulkHistoryEntity>>
    suspend fun preview(key: String, body: BulkPriceBody): ApiResult<List<BulkLineDto>>
    suspend fun apply(key: String, body: BulkPriceBody): ApiResult<BulkApplyDto>
    suspend fun undoPreview(id: String): ApiResult<UndoDto>
    suspend fun undo(id: String, key: String): ApiResult<UndoDto>
    suspend fun save(row: BulkHistoryEntity)
    suspend fun forget(bulkId: String)
}

class ApiBulkData @Inject constructor(private val api: Api, private val dao: CatalogDao, private val misc: MiscDao) : BulkData {
    override fun categories() = dao.categories(includeHidden = true)
    override fun recent() = misc.recentBulks(System.currentTimeMillis() - DAY_MS)
    override suspend fun preview(key: String, body: BulkPriceBody) = call { api.bulkPreview(key, body) }
    override suspend fun apply(key: String, body: BulkPriceBody) = call { api.bulkApply(key, body) }
    override suspend fun undoPreview(id: String) = call { api.bulkUndoPreview(id) }
    override suspend fun undo(id: String, key: String) = call { api.bulkUndo(id, key) }
    override suspend fun save(row: BulkHistoryEntity) = misc.insertBulk(row)
    override suspend fun forget(bulkId: String) = misc.deleteBulk(bulkId)
    private companion object { const val DAY_MS = 24L * 60 * 60 * 1000 }
}

@Module @InstallIn(SingletonComponent::class)
abstract class BulkModule { @Binds abstract fun data(impl: ApiBulkData): BulkData }

const val ADD_RUPEES = "ADD_RUPEES"
const val ADD_PERCENT = "ADD_PERCENT"

/** An undo the admin is looking at: [preview] says what would be reverted and kept; [key] is minted when it is shown. */
data class UndoView(val bulkId: String, val preview: UndoDto, val key: String)

/** What the last finished action said. */
sealed interface BulkOutcome {
    /** [previewed] is how many lines the admin confirmed; if [changed] differs the screen says so. */
    data class Applied(val changed: Int, val previewed: Int) : BulkOutcome
    data class Undone(val result: UndoDto) : BulkOutcome
}

@HiltViewModel
class BulkPriceViewModel @Inject constructor(private val data: BulkData) : ViewModel() {
    val categories = data.categories()
    val recent = data.recent()

    var categoryId by mutableStateOf<String?>(null); private set
    var mode by mutableStateOf(ADD_RUPEES); private set
    var amountText by mutableStateOf(""); private set
    var roundTo by mutableStateOf(100); private set

    /** The previewed request and its lines; null until a preview has loaded, and again after any input changes. */
    var preview by mutableStateOf<List<BulkLineDto>?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<AdminErr?>(null); private set
    var outcome by mutableStateOf<BulkOutcome?>(null); private set
    var undo by mutableStateOf<UndoView?>(null); private set

    private var previewed: BulkPriceBody? = null
    private var applyKey: String? = null
    private var lastAction: (() -> Unit)? = null
    private val keys = IntentKeys()

    /** Whole number, above 0. The mode only adds; a price cut is not offered. */
    val amount: Long? get() = amountText.toLongOrNull()?.takeIf { it > 0 && it <= if (mode == ADD_RUPEES) 1_000_000 else 1000 }
    val canPreview get() = categoryId != null && amount != null && !busy
    val canConfirm get() = preview != null && !busy

    private fun inputsChanged() { preview = null; previewed = null; applyKey = null; error = null; outcome = null }
    fun pickCategory(id: String) { categoryId = id; inputsChanged() }
    fun pickMode(m: String) { mode = m; inputsChanged() }
    fun setAmount(t: String) { amountText = t.filter(Char::isDigit).take(7); inputsChanged() }
    fun pickRound(r: Int) { roundTo = r; inputsChanged() }

    private fun run(action: () -> Unit) { lastAction = action; action() }
    fun retry() { lastAction?.invoke() }

    fun loadPreview() = run {
        val body = BulkPriceBody(categoryId ?: return@run, mode, amount ?: return@run, roundTo)
        viewModelScope.launch {
            busy = true; error = null; outcome = null
            // A fresh key per preview: a reused one would replay an older amount's lines.
            val r = data.preview(java.util.UUID.randomUUID().toString(), body)
            busy = false
            if (r is ApiResult.Ok) {
                preview = r.value; previewed = body
                applyKey = keys.keyFor("apply:" + body.hashCode()) // minted when the confirmed preview is shown
            } else error = r.err()
        }
    }

    /** Sends exactly the previewed request with the key minted for it. A network failure keeps both for the retry. */
    fun confirm() = run {
        val body = previewed ?: return@run
        val key = applyKey ?: return@run
        val lines = preview?.size ?: 0
        viewModelScope.launch {
            busy = true; error = null
            val r = data.apply(key, body)
            busy = false
            when (r) {
                is ApiResult.Ok -> {
                    keys.done("apply:" + body.hashCode())
                    val name = categoryName(body.categoryId)
                    data.save(BulkHistoryEntity(r.value.bulkId, body.categoryId, name, summary(body, r.value.changed), System.currentTimeMillis()))
                    inputsChanged()
                    outcome = BulkOutcome.Applied(r.value.changed, lines)
                }
                is ApiResult.Network -> error = AdminErr.Offline
                else -> { // the server answered: its reply is final for this key, so start over from a new preview
                    keys.done("apply:" + body.hashCode())
                    error = r.err(); preview = null; previewed = null; applyKey = null
                }
            }
        }
    }

    private var names: Map<String, String> = emptyMap()
    init { viewModelScope.launch { categories.collect { l -> names = l.associate { it.id to it.nameEn } } } }
    private fun categoryName(id: String) = names[id] ?: id

    fun showUndo(bulkId: String) = run {
        viewModelScope.launch {
            busy = true; error = null; outcome = null
            val r = data.undoPreview(bulkId)
            busy = false
            if (r is ApiResult.Ok) undo = UndoView(bulkId, r.value, keys.keyFor("undo:$bulkId")) else failUndo(bulkId, r)
        }
    }

    fun cancelUndo() { undo = null }

    fun confirmUndo() = run {
        val u = undo ?: return@run
        viewModelScope.launch {
            busy = true; error = null
            val r = data.undo(u.bulkId, u.key)
            busy = false
            if (r is ApiResult.Ok) {
                keys.done("undo:${u.bulkId}")
                data.forget(u.bulkId)
                undo = null; outcome = BulkOutcome.Undone(r.value)
            } else failUndo(u.bulkId, r)
        }
    }

    private suspend fun failUndo(bulkId: String, r: ApiResult<*>) {
        error = r.err()
        if (r is ApiResult.Network) return
        keys.done("undo:$bulkId"); undo = null
        val code = (r as? ApiResult.Http)?.error?.code
        if (code == "already_undone" || code == "undo_expired" || (r as? ApiResult.Http)?.status == 404) data.forget(bulkId)
    }

    fun dismissOutcome() { outcome = null }

    companion object {
        fun summary(b: BulkPriceBody, changed: Int): String {
            val amt = if (b.mode == ADD_RUPEES) "+₹${b.amount}" else "+${b.amount}%"
            return "$amt, round ₹${Money.plain(b.roundTo.toLong())}, $changed items"
        }
    }
}
