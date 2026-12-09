package it.domss.finanzepersonali

import java.util.Locale

/** Stesse regole di src/lib/budgets.ts (calculateBudgetProgress) del sito. */
data class BudgetInput(val id: String, val categoryId: String, val amount: Double, val currency: String)
data class BudgetTx(val type: String, val amount: Double, val currency: String, val occurredOn: String, val categoryId: String?, val category: String?)
enum class BudgetStatus { OK, WARNING, OVER }
data class BudgetLine(
    val budget: BudgetInput,
    val categoryName: String,
    /** Speso nel mese nella valuta del budget; null se manca il cambio per convertire. */
    val spent: Double?,
    val remaining: Double?,
    /** Quota usata (1.0 = 100%); null se non calcolabile. */
    val ratio: Double?,
    val status: BudgetStatus,
)

const val BUDGET_WARNING_RATIO = 0.8

private fun convert(amount: Double, from: String, to: String, eurToUsd: Double?): Double? {
    if (from == to) return amount
    val rate = eurToUsd?.takeIf { it > 0 } ?: return null
    return if (from == "EUR") amount * rate else amount / rate
}

private fun sameName(a: String, b: String) = a.trim().lowercase(Locale.ITALIAN) == b.trim().lowercase(Locale.ITALIAN)

/**
 * Avanzamento dei budget nel mese indicato (AAAA-MM).
 * [categories] associa l'id della categoria al suo nome.
 */
fun calculateBudgetProgress(
    budgets: List<BudgetInput>,
    categories: Map<String, String>,
    transactions: List<BudgetTx>,
    month: String,
    eurToUsd: Double?,
): List<BudgetLine> {
    val monthExpenses = transactions.filter { it.type == "expense" && it.occurredOn.startsWith(month) }
    return budgets.map { budget ->
        val categoryName = categories[budget.categoryId]
        var spent: Double? = 0.0
        for (t in monthExpenses) {
            val matches = if (!t.categoryId.isNullOrBlank()) t.categoryId == budget.categoryId
            else categoryName != null && !t.category.isNullOrBlank() && sameName(t.category, categoryName)
            if (!matches) continue
            val converted = convert(t.amount, t.currency, budget.currency, eurToUsd)
            if (converted == null) { spent = null; break }
            spent = spent!! + converted
        }
        val ratio = spent?.takeIf { budget.amount > 0 }?.let { it / budget.amount }
        val status = when {
            ratio == null -> BudgetStatus.OK
            ratio > 1.0 -> BudgetStatus.OVER
            ratio >= BUDGET_WARNING_RATIO -> BudgetStatus.WARNING
            else -> BudgetStatus.OK
        }
        BudgetLine(budget, categoryName ?: "Categoria eliminata", spent, spent?.let { budget.amount - it }, ratio, status)
    }.sortedWith(compareByDescending<BudgetLine> { it.ratio ?: -1.0 }.thenBy { it.categoryName.lowercase(Locale.ITALIAN) })
}
