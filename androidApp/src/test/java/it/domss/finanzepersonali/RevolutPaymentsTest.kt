package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RevolutPaymentsTest {
    private fun event(type: String, amount: Double, merchant: String, date: String, key: String = "k", at: Long = 0L, pocket: String? = null) =
        ParsedPayment(type, amount, "EUR", merchant, pocket).let { PaymentEvent(paymentId(key, at, it), key, type, amount, "EUR", merchant, pocket, date, at) }
    private fun rule(id: String, description: String, amount: Double, type: String, due: String, active: Boolean = true) =
        json("id" to id, "description" to description, "amount" to amount, "type" to type, "next_due" to due, "active" to active, "account_id" to "rev")
    private val categories = listOf(json("id" to "c1", "name" to "Spesa", "kind" to "expense"), json("id" to "c2", "name" to "Lavoro", "kind" to "income"))

    // Testi reali delle notifiche di Revolut.
    @Test fun readsPayments() {
        assertEquals(ParsedPayment("expense", 1.0, "EUR", "guns.lol", null), parseRevolutNotification("guns.lol", "🛍 Paid €1 at guns.lol\n⚠️ EUR Balance: €0"))
        assertEquals(ParsedPayment("expense", 21.96, "EUR", "Claude", "Umazing"), parseRevolutNotification("Claude", "🛍 Paid €21.96 at Claude\n⚠️ Umazing Balance: €0"))
        assertEquals(ParsedPayment("expense", 21.96, "EUR", "Claude", "Umazing"), parseRevolutNotification("Claude", "🛍 Paid €21.96 at Claude ⚠️ Umazing Balance: €0"))
        assertEquals(ParsedPayment("expense", 3.5, "EUR", "Bar Roma", null), parseRevolutNotification("", "Paid €3.50 at Bar  Roma"))
    }

    // Testo nuovo di Revolut (fine dicembre 2026), con importi e negozi inventati.
    @Test fun readsTheNewSpentWording() {
        val shop = ParsedPayment("expense", 42.5, "EUR", "Negozio", null)
        for (text in listOf("🛍 You spent €42.50\nEUR balance: €7.50", "🛍️ You spent €42.50 EUR balance: €7.50", "🛍 You spent €42.50\n⚠️ EUR balance: €0", "You spent €42.50.", "You spent €42.50"))
            assertEquals(text, shop, parseRevolutNotification("Negozio", text))
        assertEquals(ParsedPayment("expense", 1200.0, "EUR", "Negozio", "Vacanze"), parseRevolutNotification("Negozio", "🛍 You spent €1,200\nVacanze balance: €10"))
        assertNull(parseRevolutNotification("Your week", "You spent €200 this week"))
        assertNull(parseRevolutNotification("Your week", "You spent €200 this week\nTap to see more"))
        assertNull(parseRevolutNotification("Payment declined ❌", "You spent €5\nEUR balance: €1"))
    }

    @Test fun readsIncomeWithEnglishThousands() {
        assertEquals(ParsedPayment("income", 1200.0, "EUR", "Azienda Di Prova Srl", null), parseRevolutNotification("You received €1,200", "Payment received from Azienda  Di Prova Srl. Tap for details"))
        assertEquals(1234567.89, parseEnglishAmount("1,234,567.89")!!, 1e-9)
        for (bad in listOf("12,50", "1.200,00", "1,20", "0", "")) assertNull(bad, parseEnglishAmount(bad))
    }

    @Test fun ignoresEverythingElse() {
        assertNull(parseRevolutNotification("Payment declined ❌", "Your €9.39 payment to Cloud failed due to low balance. Add money and try again"))
        assertNull(parseRevolutNotification("Payment declined ❌", "Your €1 payment to guns.lol failed due to low balance. Add money and try again"))
        assertNull(parseRevolutNotification("Verify a payment", "You’re making an online card payment of €21.96 to ANTHROPIC IRELAND. Tap to verify"))
        assertNull(parseRevolutNotification("Refund", "You got €5 back from Shop"))
        assertNull(parseRevolutNotification("Shop", "Paid £5 at Shop"))
    }

    @Test fun sameNotificationOnceButTwoCoffeesStayTwo() {
        val first = event("expense", 1.2, "Bar", "2026-12-24", "k1", 1_000)
        assertTrue(alreadySeen(listOf(first), first))
        assertTrue(alreadySeen(listOf(first), event("expense", 1.2, "Bar", "2026-12-24", "k1", 30_000)))
        assertFalse(alreadySeen(listOf(first), event("expense", 1.2, "Bar", "2026-12-24", "k2", 30_000)))
        assertFalse(alreadySeen(listOf(first), event("expense", 1.2, "Bar", "2026-12-24", "k1", 600_000)))
    }

    @Test fun earlySalaryMatchesThePlannedOne() {
        val data = FinanceData(recurring = listOf(rule("r1", "Stipendio", 1250.0, "income", "2026-12-27"), rule("r2", "Affitto", 600.0, "expense", "2026-12-27")))
        val proposal = proposePayment(event("income", 1200.0, "Azienda", "2026-12-23"), data, "rev")
        assertEquals("r1", (proposal as PaymentProposal.Planned).rule.s("id"))
        assertTrue(proposePayment(event("income", 50.0, "Marco", "2026-12-23"), data, "rev") is PaymentProposal.New)
        assertTrue(proposePayment(event("income", 1200.0, "Azienda", "2026-12-10"), data, "rev") is PaymentProposal.New)
        assertTrue(proposePayment(event("income", 1200.0, "Azienda", "2026-12-23"), data, "altro-conto") is PaymentProposal.New)
        assertTrue(proposePayment(event("income", 1200.0, "Azienda", "2026-12-23"), data.copy(recurring = listOf(rule("r1", "Stipendio", 1250.0, "income", "2026-12-27", active = false))), "rev") is PaymentProposal.New)
    }

    @Test fun subscriptionsNeedSameAmountOrSimilarName() {
        val data = FinanceData(recurring = listOf(rule("r1", "Abbonamento Claude", 20.0, "expense", "2026-12-25")))
        assertTrue(proposePayment(event("expense", 21.96, "Claude", "2026-12-23"), data, "rev") is PaymentProposal.Planned)
        assertTrue(proposePayment(event("expense", 21.96, "Pizzeria", "2026-12-23"), data, "rev") is PaymentProposal.New)
    }

    @Test fun warnsWhenProbablyAlreadyRecorded() {
        val manual = json("id" to "t1", "type" to "expense", "amount" to 9.5, "account_id" to "rev", "occurred_on" to "2026-12-23", "description" to "Pranzo")
        val generated = json("id" to "t2", "type" to "income", "amount" to 1250.0, "account_id" to "rev", "occurred_on" to "2026-12-27", "description" to "Stipendio", "recurring_rule_id" to "r1")
        val notified = json("id" to "t3", "type" to "expense", "amount" to 1.2, "account_id" to "rev", "occurred_on" to "2026-12-24", "description" to "Bar", "external_id" to PAYMENT_ID_PREFIX + "x")
        val data = FinanceData(transactions = listOf(manual, generated, notified))
        assertTrue(proposePayment(event("expense", 9.5, "Trattoria", "2026-12-24"), data, "rev") is PaymentProposal.Duplicate)
        assertTrue(proposePayment(event("income", 1200.0, "Azienda", "2026-12-28"), data, "rev") is PaymentProposal.Duplicate)
        assertTrue("secondo caffè", proposePayment(event("expense", 1.2, "Bar", "2026-12-24"), data, "rev") is PaymentProposal.New)
    }

    @Test fun remembersTheCategoryOfTheShop() {
        val old = json("id" to "t", "type" to "expense", "amount" to 5.0, "account_id" to "rev", "occurred_on" to "2026-11-01", "description" to "ESSELUNGA ", "category" to "Spesa")
        val data = FinanceData(transactions = listOf(old), categories = categories)
        val e = event("expense", 23.4, "Esselunga", "2026-12-24", pocket = "Umazing")
        assertEquals("Spesa", suggestCategory(e, data, emptyMap()))
        assertNull(suggestCategory(event("expense", 1.0, "Bar", "2026-12-24"), data, emptyMap()))
        assertEquals("Spesa", suggestCategory(event("expense", 1.0, "Bar", "2026-12-24"), data, mapOf("expense|bar" to "Spesa")))
        assertNull("categoria eliminata", suggestCategory(e, data.copy(categories = emptyList()), emptyMap()))
        val payload = paymentPayload(e, data, "rev", "Spesa")
        assertEquals("c1", payload.s("category_id"))
        assertEquals("Revolut · Umazing", payload.s("source_label"))
        assertTrue(payload.s("external_id").length in 8..200)
    }
}
