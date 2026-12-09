package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Stessi casi di tests/budgets.test.mjs del sito. */
class BudgetsTest {
    private val categories = mapOf("spesa" to "Spesa", "svago" to "Svago")
    private fun tx(amount: Double, type: String = "expense", currency: String = "EUR", date: String = "2026-12-05", categoryId: String? = "spesa", category: String? = "Spesa") =
        BudgetTx(type, amount, currency, date, categoryId, category)

    @Test fun sumsOnlyTheCategoryExpensesOfTheMonth() {
        val line = calculateBudgetProgress(
            listOf(BudgetInput("b1", "spesa", 300.0, "EUR")), categories,
            listOf(tx(100.0), tx(50.0), tx(999.0, date = "2026-11-30"), tx(999.0, categoryId = "svago", category = "Svago"), tx(999.0, type = "income")),
            "2026-12", null).single()
        assertEquals(150.0, line.spent!!, 0.001)
        assertEquals(150.0, line.remaining!!, 0.001)
        assertEquals(0.5, line.ratio!!, 0.001)
        assertEquals(BudgetStatus.OK, line.status)
        assertEquals("Spesa", line.categoryName)
    }

    @Test fun countsLegacyMovementsByCategoryName() {
        val line = calculateBudgetProgress(listOf(BudgetInput("b1", "spesa", 100.0, "EUR")), categories,
            listOf(tx(30.0, categoryId = null, category = " spesa "), tx(20.0, categoryId = null, category = "Svago")), "2026-12", null).single()
        assertEquals(30.0, line.spent!!, 0.001)
    }

    @Test fun marksWarningAndOverLimit() {
        val lines = calculateBudgetProgress(
            listOf(BudgetInput("warn", "spesa", 100.0, "EUR"), BudgetInput("over", "svago", 50.0, "EUR")), categories,
            listOf(tx(80.0), tx(60.0, categoryId = "svago", category = "Svago")), "2026-12", null)
        assertEquals(listOf("over" to BudgetStatus.OVER, "warn" to BudgetStatus.WARNING), lines.map { it.budget.id to it.status })
        assertEquals(-10.0, lines[0].remaining!!, 0.001)
    }

    @Test fun convertsCurrenciesAndSuspendsWithoutRate() {
        val budgets = listOf(BudgetInput("b1", "spesa", 100.0, "EUR"))
        val movements = listOf(tx(50.0), tx(55.0, currency = "USD"))
        val withRate = calculateBudgetProgress(budgets, categories, movements, "2026-12", 1.1).single()
        assertEquals(100.0, withRate.spent!!, 0.001)
        assertEquals(BudgetStatus.WARNING, withRate.status)
        val withoutRate = calculateBudgetProgress(budgets, categories, movements, "2026-12", null).single()
        assertNull(withoutRate.spent)
        assertNull(withoutRate.ratio)
    }

    @Test fun keepsBudgetsOfDeletedCategories() {
        val line = calculateBudgetProgress(listOf(BudgetInput("b1", "gone", 10.0, "EUR")), categories, listOf(tx(5.0)), "2026-12", null).single()
        assertEquals("Categoria eliminata", line.categoryName)
        assertEquals(0.0, line.spent!!, 0.001)
    }
}
