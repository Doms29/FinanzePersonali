package it.domss.finanzepersonali

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustmentsTest {
    private val today = LocalDate.parse("2026-12-24")
    private val data = FinanceData(
        accounts = listOf(json("id" to "a", "name" to "Contanti", "opening_balance" to 100.0, "currency" to "EUR"), json("id" to "b", "name" to "Banca", "opening_balance" to 0.0, "currency" to "USD")),
        transactions = listOf(
            json("id" to "1", "type" to "expense", "amount" to 30.0, "account_id" to "a", "occurred_on" to "2026-12-01"),
            json("id" to "2", "type" to "transfer", "amount" to 20.0, "account_id" to "a", "to_account_id" to "b", "occurred_on" to "2026-12-24"),
            json("id" to "3", "type" to "income", "amount" to 999.0, "account_id" to "a", "occurred_on" to "2026-12-25"),
        ),
    )

    @Test fun adjustmentBringsTheBalanceToTheRealOne() {
        for (actual in listOf(35.5, 80.0, -10.0)) {
            val payload = adjustmentPayload(data, "a", actual, today)!!
            assertTrue(isAdjustment(payload))
            assertTrue(payload.d("amount") > 0)
            val after = data.copy(transactions = data.transactions + payload)
            assertEquals(actual, accountBalance(after, after.accounts[0], today), 1e-9)
        }
    }

    @Test fun nothingToSaveWhenAlreadyAligned() = assertNull(adjustmentPayload(data, "a", 50.0, today))

    @Test fun adjustmentUsesTheAccountCurrency() = assertEquals("USD", adjustmentPayload(data, "b", 5.0, today)!!.s("currency"))

    @Test fun adjustmentsAreNotStatistics() =
        assertEquals(listOf("1", "2", "3"), withoutAdjustments(data.transactions + adjustmentPayload(data, "a", 0.0, today)!!).map { it.s("id") })

    @Test fun csvMarksAdjustments() {
        val csv = FinanceBackup.transactionsCsv(data.copy(transactions = listOf(adjustmentPayload(data, "a", 0.0, today)!!)))
        assertTrue(csv.contains("\"Rettifica in diminuzione\";\"Rettifica saldo\""))
    }
}
