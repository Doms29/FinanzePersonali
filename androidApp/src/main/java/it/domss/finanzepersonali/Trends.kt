package it.domss.finanzepersonali

/** Serie mensili per i grafici del Report. Stesse regole di src/lib/trends.ts del sito. */
data class TrendTx(val type: String, val amount: Double, val occurredOn: String, val category: String?, val isAdjustment: Boolean = false)
data class MonthTotals(val month: String, val income: Double, val expense: Double)
data class MonthBalance(val month: String, val balance: Double)
data class CategoryComparison(val category: String, val current: Double, val previous: Double)

fun previousMonth(month: String): String {
    val (y, m) = month.split("-").map { it.toInt() }
    return if (m == 1) "${y - 1}-12" else "$y-${(m - 1).toString().padStart(2, '0')}"
}

fun lastMonths(end: String, count: Int = 12): List<String> {
    val out = ArrayDeque(listOf(end))
    while (out.size < count) out.addFirst(previousMonth(out.first()))
    return out.toList()
}

fun monthlyIncomeExpense(txs: List<TrendTx>, months: List<String>): List<MonthTotals> {
    val income = HashMap<String, Double>(); val expense = HashMap<String, Double>()
    val wanted = months.toSet()
    for (t in txs) {
        val m = t.occurredOn.take(7)
        if (m !in wanted || t.type == "transfer" || t.isAdjustment) continue
        if (t.type == "income") income[m] = (income[m] ?: 0.0) + t.amount else expense[m] = (expense[m] ?: 0.0) + t.amount
    }
    return months.map { MonthTotals(it, income[it] ?: 0.0, expense[it] ?: 0.0) }
}

/** Saldo complessivo all'ultimo giorno di ogni mese; i giroconti tra conti si annullano. */
fun monthEndBalances(opening: Double, txs: List<TrendTx>, months: List<String>): List<MonthBalance> {
    val sorted = txs.filter { it.type != "transfer" }.sortedBy { it.occurredOn }
    var balance = opening
    var i = 0
    return months.map { month ->
        val last = "$month-31"
        while (i < sorted.size && sorted[i].occurredOn <= last) {
            balance += if (sorted[i].type == "income") sorted[i].amount else -sorted[i].amount
            i++
        }
        MonthBalance(month, balance)
    }
}

/** Uscite per categoria nel mese e nel precedente; oltre [maxRows] confluiscono in "Altre categorie". */
fun categoryComparison(txs: List<TrendTx>, month: String, maxRows: Int = 6): List<CategoryComparison> {
    val prev = previousMonth(month)
    val map = LinkedHashMap<String, CategoryComparison>()
    for (t in txs) {
        if (t.type != "expense" || t.isAdjustment) continue
        val m = t.occurredOn.take(7)
        if (m != month && m != prev) continue
        val category = t.category?.trim().takeUnless { it.isNullOrEmpty() } ?: "Senza categoria"
        val row = map[category] ?: CategoryComparison(category, 0.0, 0.0)
        map[category] = if (m == month) row.copy(current = row.current + t.amount) else row.copy(previous = row.previous + t.amount)
    }
    val collator = java.text.Collator.getInstance(java.util.Locale.ITALIAN)
    val rows = map.values.sortedWith(compareByDescending<CategoryComparison> { it.current }.thenByDescending { it.previous }.thenComparator { a, b -> collator.compare(a.category, b.category) })
    if (rows.size <= maxRows) return rows
    val rest = rows.drop(maxRows)
    return rows.take(maxRows) + CategoryComparison("Altre categorie", rest.sumOf { it.current }, rest.sumOf { it.previous })
}

private val MONTHS_IT = listOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic")

fun monthLabel(month: String, withYear: Boolean = true): String {
    val (y, m) = month.split("-").map { it.toInt() }
    return if (withYear) "${MONTHS_IT[m - 1]} ${y.toString().takeLast(2)}" else MONTHS_IT[m - 1]
}
