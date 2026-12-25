package it.domss.finanzepersonali

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendingWidgetTest {
    private val now = LocalDateTime.of(2026, 12, 9, 18, 0)
    private val data = FinanceData(
        accounts = listOf(json("id" to "c", "name" to "Contanti", "opening_balance" to 100), json("id" to "r", "name" to "Revolut", "opening_balance" to 500)),
        transactions = listOf("2026-12-01", "2026-12-05").map { json("id" to it, "description" to "Caffè", "amount" to 1.2, "type" to "expense", "occurred_on" to it, "account_id" to "c", "category" to "Bar") },
    )
    private fun event(id: String, amount: Double, merchant: String) = PaymentEvent(id, "k", "expense", amount, "EUR", merchant, null, "2026-12-09", 1L)
    private fun state(allowance: Allowance, d: FinanceData = data, events: List<PaymentEvent> = emptyList()) = widgetState(d, allowance, "EUR", emptyList(), events, null, emptyMap(), now)

    @Test fun showsBalancesAndFrequentExpenses() {
        val s = state(Allowance(597.6, 400.0, "2026-12-27", 197.6))
        assertEquals(400.0, s.available!!, 0.0); assertEquals("", s.note)
        assertEquals("c", s.cash!!.id); assertEquals(97.6, s.cash!!.balance, 1e-9); assertEquals("r", s.card!!.id)
        assertEquals(listOf(WidgetExpense("Caffè", 1.2, "EUR", "c", "Contanti", "Bar", null)), s.frequent)
    }

    @Test fun onlyPaymentsWithoutDoubtsAreAddedFromTheWidget() {
        val recorded = json("id" to "x", "description" to "Conad", "amount" to 20, "type" to "expense", "occurred_on" to "2026-12-09", "account_id" to "r")
        val s = state(Allowance(1.0, 1.0, null, 0.0), data.copy(transactions = data.transactions + recorded), listOf(event("a", 7.5, "Bar Roma"), event("b", 20.0, "CONAD")))
        assertTrue(s.payments.first { it.id == "a" }.direct)
        assertFalse(s.payments.first { it.id == "b" }.direct)
    }

    @Test fun explainsWhatIsMissing() {
        assertEquals("Aggiungi lo stipendio come ricorrenza", state(Allowance(500.0, null, null, null)).note)
        assertEquals("Manca il cambio EUR/USD: apri l’app", state(Allowance(null, null, null, null)).note)
    }

    @Test fun updatedLabelShowsDateOnlyWhenNotToday() {
        val now = LocalDateTime.of(2026, 12, 9, 18, 0)
        assertEquals("Aggiornato alle 09:05", widgetUpdatedLabel(LocalDateTime.of(2026, 12, 9, 9, 5), now))
        assertEquals("Aggiornato il 08/12 alle 23:40", widgetUpdatedLabel(LocalDateTime.of(2026, 12, 8, 23, 40), now))
    }
}
