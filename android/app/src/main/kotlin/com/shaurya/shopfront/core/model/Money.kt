package com.shaurya.shopfront.core.model

object Money {
    private fun suffix(unit: SaleUnit, hindi: Boolean): String = when (unit) {
        SaleUnit.PIECE -> ""
        SaleUnit.METRE -> if (hindi) " / मीटर" else " / metre"
        SaleUnit.SHEET -> if (hindi) " / शीट" else " / sheet"
        SaleUnit.PACK -> if (hindi) " / पैक" else " / pack"
        SaleUnit.DOZEN -> if (hindi) " / दर्जन" else " / dozen"
        SaleUnit.KG -> if (hindi) " / किलो" else " / kg"
    }

    // Indian grouping by hand: JVM NumberFormat(en_IN) gives 100,000. Last 3 digits, then pairs.
    private fun group(n: Long): String {
        val s = n.toString()
        if (s.length <= 3) return s
        val head = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        return head + "," + s.takeLast(3)
    }

    fun format(paise: Long, unit: SaleUnit, hindi: Boolean): String {
        val rupees = group(paise / 100)
        val p = paise % 100
        val amount = if (p == 0L) rupees else "$rupees.${p.toString().padStart(2, '0')}"
        return "₹$amount" + suffix(unit, hindi)
    }

    fun showMrp(price: Long, mrp: Long?): Boolean = mrp != null && mrp > price
}
