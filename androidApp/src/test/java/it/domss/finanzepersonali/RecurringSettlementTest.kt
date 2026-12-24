package it.domss.finanzepersonali

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringSettlementTest {
    private val salary = json("id" to "r1", "description" to "Stipendio", "type" to "income", "amount" to 1500.0, "next_due" to "2026-12-27")

    @Test fun recordSendsRealDateAndAmount() {
        val p = settlePayload(salary, SettleChoice.Record(LocalDate.parse("2026-12-24"), 1620.5))
        assertEquals("2026-12-27", p.s("p_due"))
        assertTrue(p.b("p_record"))
        assertEquals("2026-12-24", p.s("p_date"))
        assertEquals(1620.5, p.d("p_amount"), 1e-9)
    }

    @Test fun skipSendsNoMovement() {
        val p = settlePayload(salary, SettleChoice.Skip)
        assertFalse(p.b("p_record", true))
        assertTrue(p.get("p_date").isJsonNull && p.get("p_amount").isJsonNull)
    }

    @Test fun messageTellsWhatHappened() {
        assertEquals("Stipendio: questa volta non verrà aggiunto. Prossima data: 27/01/2027.", settleMessage(salary, SettleChoice.Skip, "2027-01-27"))
        assertEquals("Stipendio: questa volta non verrà aggiunto. La ricorrenza è finita.", settleMessage(salary, SettleChoice.Skip, null))
    }

    @Test fun labelsAreClear() {
        assertEquals("Nuova ricorrenza", entryTitle("Ricorrenze", true))
        assertEquals("Modifica conto", entryTitle("Conti", false))
        assertEquals("Uscite", categoryKindLabel("expense"))
        assertEquals("Ogni 1 mese", recurringIntervalLabel("monthly", "1"))
        assertEquals("↔ 5,00 €", signedAmount("transfer", "5,00 €"))
    }
}
