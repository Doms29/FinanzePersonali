package it.domss.finanzepersonali

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationChecksTest {
    private val today = LocalDate.parse("2026-12-09")
    private fun item(date: String, desc: String, amount: Double, income: Boolean = false, currency: String = "EUR") = UpcomingItem(LocalDate.parse(date), desc, amount, currency, income)
    private val sameCurrency: (Double, String) -> Double? = { a, c -> if (c == "EUR") a else null }
    private val fmt: (Double, String) -> String = { a, c -> String.format(java.util.Locale.ROOT, "%.2f %s", a, c) }
    private val all = NotificationKind.values().toSet()
    private fun budget(id: String, status: BudgetStatus, spent: Double, amount: Double = 100.0) =
        BudgetLine(BudgetInput(id, "c$id", amount, "EUR"), "Cat $id", spent, amount - spent, spent / amount, status)

    @Test fun monthEndCountsOnlyTheRestOfThisMonth() {
        val items = listOf(item("2026-12-09", "oggi", 999.0), item("2026-12-10", "Affitto", 700.0), item("2026-12-27", "Stipendio", 1500.0, income = true), item("2027-01-01", "Gennaio", 999.0))
        assertEquals(1000.0 - 700.0 + 1500.0, projectMonthEndBalance(1000.0, items, today, sameCurrency)!!, 0.001)
        assertNull(projectMonthEndBalance(1000.0, listOf(item("2026-12-20", "USD", 10.0, currency = "USD")), today, sameCurrency))
        assertNull(projectMonthEndBalance(null, items, today, sameCurrency))
    }

    @Test fun remindsTomorrowsDueItemsOnce() {
        val items = listOf(item("2026-12-10", "Affitto", 700.0), item("2026-12-10", "Netflix", 13.0), item("2026-12-11", "Dopodomani", 5.0))
        val plan = planNotifications(today, items, 100.0, emptyList(), all, emptySet(), fmt, "EUR")
        assertEquals(1, plan.size)
        assertEquals("due_2026-12-10", plan[0].key)
        assertEquals("Domani hai 2 scadenze", plan[0].title)
        assertTrue(plan[0].text.contains("Affitto −700.00 EUR"))
        assertTrue(planNotifications(today, items, 100.0, emptyList(), all, setOf("due_2026-12-10"), fmt, "EUR").isEmpty())
    }

    @Test fun warnsAboutNegativeMonthEndOncePerMonth() {
        val plan = planNotifications(today, emptyList(), -50.0, emptyList(), all, emptySet(), fmt, "EUR")
        assertEquals(listOf("negative_2026-12"), plan.map { it.key })
        assertTrue(planNotifications(today, emptyList(), -50.0, emptyList(), all, setOf("negative_2026-12"), fmt, "EUR").isEmpty())
        assertTrue(planNotifications(today, emptyList(), 10.0, emptyList(), all, emptySet(), fmt, "EUR").isEmpty())
    }

    @Test fun warnsAboutBudgetsAtEightyPercentAndWhenOver() {
        val lines = listOf(budget("ok", BudgetStatus.OK, 10.0), budget("w", BudgetStatus.WARNING, 85.0), budget("o", BudgetStatus.OVER, 120.0))
        val plan = planNotifications(today, emptyList(), null, lines, all, emptySet(), fmt, "EUR")
        assertEquals(listOf("budget_w_2026-12_warning", "budget_o_2026-12_over"), plan.map { it.key })
        assertEquals("Budget superato: Cat o", plan[1].title)
        // Dopo l'avviso all'80% arriva comunque quello di superamento.
        val later = planNotifications(today, emptyList(), null, listOf(budget("w", BudgetStatus.OVER, 110.0)), all, setOf("budget_w_2026-12_warning"), fmt, "EUR")
        assertEquals(listOf("budget_w_2026-12_over"), later.map { it.key })
    }

    @Test fun respectsDisabledKinds() {
        val plan = planNotifications(today, listOf(item("2026-12-10", "Affitto", 700.0)), -1.0, listOf(budget("o", BudgetStatus.OVER, 120.0)), setOf(NotificationKind.BUDGET), emptySet(), fmt, "EUR")
        assertEquals(listOf(NotificationKind.BUDGET), plan.map { it.kind })
    }
}
