package com.shaurya.shopfront.display

import com.shaurya.shopfront.data.db.ProductEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class CounterLine(val id: String, val nameEn: String, val nameHi: String?, val pricePaise: Long, val unit: String, val qty: Int)

/** The items the customer is buying at the counter. In memory only: never saved or sent. */
class CounterList {
    private val _lines = MutableStateFlow<List<CounterLine>>(emptyList())
    val lines: StateFlow<List<CounterLine>> = _lines

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count

    private val _totalPaise = MutableStateFlow(0L)
    val totalPaise: StateFlow<Long> = _totalPaise

    fun add(p: ProductEntity) {
        val cur = _lines.value
        publish(
            if (cur.none { it.id == p.id }) {
                cur + CounterLine(p.id, p.nameEn, p.nameHi, p.pricePaise, p.unit, 1)
            } else {
                cur.map {
                    if (it.id != p.id) it
                    else it.copy(nameEn = p.nameEn, nameHi = p.nameHi, pricePaise = p.pricePaise, unit = p.unit, qty = minOf(it.qty + 1, MAX_QTY))
                }
            },
        )
    }

    /** qty <= 0 removes the line; qty above [MAX_QTY] is capped. */
    fun setQty(id: String, qty: Int) {
        publish(
            if (qty <= 0) _lines.value.filterNot { it.id == id }
            else _lines.value.map { if (it.id == id) it.copy(qty = minOf(qty, MAX_QTY)) else it },
        )
    }

    fun qtyOf(id: String): Int = _lines.value.firstOrNull { it.id == id }?.qty ?: 0

    fun clear() = publish(emptyList())

    private fun publish(list: List<CounterLine>) {
        _lines.value = list
        _count.value = list.sumOf { it.qty }
        _totalPaise.value = list.sumOf { it.pricePaise * it.qty }
    }

    private companion object { const val MAX_QTY = 99 }
}
