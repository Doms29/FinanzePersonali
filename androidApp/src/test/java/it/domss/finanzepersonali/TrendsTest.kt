package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Test

/** Stessi casi di tests/trends.test.mjs del sito. */
class TrendsTest {
    private fun tx(date: String, type: String, amount: Double, category: String? = null) = TrendTx(type, amount, date, category)

    @Test fun lastTwelveMonthsAcrossTheYear() {
        assertEquals("2025-12", previousMonth("2026-01"))
        val months = lastMonths("2026-03", 12)
        assertEquals(12, months.size)
        assertEquals("2025-04", months.first())
        assertEquals("2026-03", months.last())
    }

    @Test fun incomeAndExpensePerMonth() {
        val rows = monthlyIncomeExpense(listOf(
            tx("2026-02-01", "income", 1500.0), tx("2026-02-03", "expense", 700.0), tx("2026-02-10", "transfer", 999.0),
            tx("2026-03-05", "expense", 40.0), tx("2025-01-05", "expense", 999.0)), listOf("2026-02", "2026-03"))
        assertEquals(listOf(MonthTotals("2026-02", 1500.0, 700.0), MonthTotals("2026-03", 0.0, 40.0)), rows)
    }

    @Test fun balanceAtTheEndOfEachMonth() {
        val rows = monthEndBalances(1000.0, listOf(
            tx("2025-12-20", "expense", 100.0), tx("2026-01-31", "income", 500.0),
            tx("2026-02-01", "expense", 200.0), tx("2026-02-15", "transfer", 999.0)), listOf("2026-01", "2026-02", "2026-03"))
        assertEquals(listOf(MonthBalance("2026-01", 1400.0), MonthBalance("2026-02", 1200.0), MonthBalance("2026-03", 1200.0)), rows)
    }

    @Test fun categoriesComparedWithPreviousMonth() {
        val txs = listOf(
            tx("2026-03-01", "expense", 300.0, "Spesa"), tx("2026-02-01", "expense", 250.0, "Spesa"),
            tx("2026-03-02", "expense", 50.0, "Svago"), tx("2026-02-02", "expense", 80.0, " Svago "),
            tx("2026-02-03", "expense", 20.0, null), tx("2026-03-04", "income", 999.0, "Spesa"),
            tx("2026-03-05", "expense", 10.0, "A"), tx("2026-03-06", "expense", 5.0, "B"))
        assertEquals(listOf(
            CategoryComparison("Spesa", 300.0, 250.0), CategoryComparison("Svago", 50.0, 80.0),
            CategoryComparison("A", 10.0, 0.0), CategoryComparison("B", 5.0, 0.0), CategoryComparison("Senza categoria", 0.0, 20.0),
        ), categoryComparison(txs, "2026-03", 10))
        val folded = categoryComparison(txs, "2026-03", 2)
        assertEquals(listOf("Spesa", "Svago", "Altre categorie"), folded.map { it.category })
        assertEquals(CategoryComparison("Altre categorie", 15.0, 20.0), folded[2])
    }

    @Test fun italianMonthLabels() {
        assertEquals("dic 26", monthLabel("2026-12"))
        assertEquals("gen", monthLabel("2026-01", withYear = false))
    }
}
