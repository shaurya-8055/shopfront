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

    /** The most a price may be: Rs 10,00,000. */
    const val MAX_PAISE = 100_000_000L
    private val RUPEES = Regex("(\\d{1,9})(\\.\\d{1,2})?")

    /** Typed rupees to paise: at most 2 decimals, above 0 and at most [MAX_PAISE]; null otherwise. */
    fun parse(text: String): Long? {
        val m = RUPEES.matchEntire(text.trim()) ?: return null
        val paise = m.groupValues[1].toLong() * 100 + m.groupValues[2].drop(1).padEnd(2, '0').toLong()
        return paise.takeIf { it in 1..MAX_PAISE }
    }

    /** Paise as the text a price field holds: "49.5" becomes "49.50", whole rupees have no decimals. */
    fun plain(paise: Long): String = if (paise % 100 == 0L) (paise / 100).toString() else "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"

    fun showMrp(price: Long, mrp: Long?): Boolean = mrp != null && mrp > price

    /** Percent off, as the website shows it (integer division); 0 when there is no offer. */
    fun offPercent(price: Long, mrp: Long?): Int = if (mrp != null && price > 0 && mrp > price) ((mrp - price) * 100 / mrp).toInt() else 0
}
