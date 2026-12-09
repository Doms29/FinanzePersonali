package it.domss.finanzepersonali

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendingWidgetTest {
    @Test fun showsAmountAndPayday() {
        val c = widgetContent(Allowance(balance = 8000.0, available = 6382.0, payday = "2026-12-27", reserved = 1618.0), "EUR", fxMissing = false)
        assertEquals("6.382,00 €", c.amount)
        assertEquals("fino al 27/12", c.detail)
        assertFalse(c.negative)
    }

    @Test fun negativeAmountIsFlagged() {
        val c = widgetContent(Allowance(balance = 100.0, available = -250.5, payday = "2027-01-05", reserved = 350.5), "EUR", fxMissing = false)
        assertEquals("-250,50 €", c.amount)
        assertTrue(c.negative)
    }

    @Test fun withoutPaydayAsksForSalaryRecurring() {
        val c = widgetContent(Allowance(balance = 500.0, available = 500.0, payday = null, reserved = null), "USD", fxMissing = false)
        assertEquals("500,00 USD", c.amount)
        assertEquals("Aggiungi lo stipendio come ricorrenza", c.detail)
    }

    @Test fun missingExchangeRateHidesTheAmount() {
        val c = widgetContent(Allowance(balance = null, available = null, payday = null, reserved = null), "EUR", fxMissing = true)
        assertEquals("—", c.amount)
        assertFalse(c.negative)
    }

    @Test fun updatedLabelShowsDateOnlyWhenNotToday() {
        val now = LocalDateTime.of(2026, 12, 9, 18, 0)
        assertEquals("Aggiornato alle 09:05", widgetUpdatedLabel(LocalDateTime.of(2026, 12, 9, 9, 5), now))
        assertEquals("Aggiornato il 08/12 alle 23:40", widgetUpdatedLabel(LocalDateTime.of(2026, 12, 8, 23, 40), now))
    }
}
