package it.domss.finanzepersonali

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Inserimento guidato, uso senza rete, ordinamento automatico e colori. */
class EntryDraftTest {
    private val day = LocalDate.parse("2026-12-25")
    private val data = FinanceData(
        accounts = listOf(json("id" to "r", "name" to "Revolut", "currency" to "EUR"), json("id" to "c", "name" to "Contanti", "currency" to "EUR"), json("id" to "u", "name" to "Dollari", "currency" to "USD")),
        categories = listOf(json("id" to "f", "name" to "Cibo e bar", "kind" to "expense"), json("id" to "b", "name" to "Bar e snack", "kind" to "expense", "parent_id" to "f"), json("id" to "ut", "name" to "Utenze e abbonamenti", "kind" to "expense")),
    )

    @Test fun asksOnlyWhatIsMissingAndNeverPicksTheAccount() {
        val d = EntryDraft(amount = "12,5", date = day)
        assertNull(d.accountId)
        assertEquals("Scegli il conto.", d.problem(data))
        assertEquals(EntryStep.ACCOUNT, d.after(EntryStep.AMOUNT))
        assertEquals(EntryStep.CATEGORY, d.copy(accountId = "c").after(EntryStep.AMOUNT))
        assertEquals(EntryStep.SUMMARY, d.copy(accountId = "c", categoryId = "b").after(EntryStep.AMOUNT))
        assertEquals(EntryStep.SUMMARY, d.copy(accountId = NO_ACCOUNT, categoryId = "b").after(EntryStep.AMOUNT))
        assertEquals(EntryStep.ACCOUNT, d.copy(type = "transfer", accountId = "r").after(EntryStep.AMOUNT))
        assertEquals(EntryStep.SUMMARY, withdrawalDraft(data, null)!!.copy(amount = "50").after(EntryStep.AMOUNT))
    }

    @Test fun buildsTheRowToSave() {
        val p = EntryDraft(amount = "1.250,50", accountId = "c", categoryId = "b", date = day).payload(data)
        assertEquals(1250.5, p.d("amount"), 0.0); assertEquals("Bar e snack", p.s("description")); assertEquals("Bar e snack", p.s("category")); assertEquals("b", p.s("category_id"))
        assertEquals("c", p.s("account_id")); assertEquals("2026-12-25", p.s("occurred_on")); assertFalse(p.has("splits")); assertFalse(p.has("person_debt_id"))
        assertEquals("USD", EntryDraft(amount = "1", accountId = "u").payload(data).s("currency"))
        assertTrue(EntryDraft(amount = "1", accountId = NO_ACCOUNT).payload(data).get("account_id").isJsonNull)
    }

    @Test fun checksTransfersAndSplits() {
        val t = EntryDraft(type = "transfer", amount = "5", accountId = "r", toAccountId = "c", date = day)
        assertNull(t.problem(data)); assertEquals("Verso Contanti", t.payload(data).s("description")); assertTrue(t.payload(data).get("category").isJsonNull)
        assertEquals("I due conti devono avere la stessa valuta.", t.copy(toAccountId = "u").problem(data))
        val split = EntryDraft(amount = "10", accountId = "c", splits = listOf(SplitRow("Bar e snack", "6"), SplitRow("Cibo e bar", "3")))
        assertNotNull(split.problem(data))
        assertNull(split.copy(splits = listOf(SplitRow("Bar e snack", "6"), SplitRow("Cibo e bar", "4"))).problem(data))
    }

    @Test fun editingKeepsEverythingAndRepeatingStartsFresh() {
        val tx = json("id" to "x", "type" to "expense", "amount" to 8, "description" to "Pizza", "account_id" to "c", "category_id" to "f", "category" to "Cibo e bar", "occurred_on" to "2026-12-01", "receipt_path" to "a.jpg", "notes" to "ciao")
        val e = EntryDraft.edit(tx)
        assertEquals("x", e.id); assertEquals("8", e.amount); assertEquals("a.jpg", e.receiptPath); assertEquals("ciao", e.payload(data).s("notes"))
        val r = EntryDraft.repeat(tx, day)
        assertNull(r.id); assertEquals(day, r.date); assertEquals("", r.receiptPath); assertEquals("c", r.accountId)
    }

    @Test fun pendingMovementsAreShownOnceAndSentClean() {
        val server = FinanceData(transactions = listOf(json("id" to "1", "occurred_on" to "2026-12-24", "created_at" to "a")))
        val waiting = newMovement(json("description" to "Offline", "amount" to 3, "occurred_on" to "2026-12-25"), "me")
        val shown = withPending(server, listOf(waiting, json("id" to "1", "occurred_on" to "2026-12-24")))
        assertEquals(listOf(waiting.s("id"), "1"), shown.transactions.map { it.s("id") }); assertTrue(isPending(shown.transactions[0]))
        assertEquals("me", waiting.s("user_id")); assertFalse(forServer(shown.transactions[0]).has(PENDING_FIELD))
        assertEquals(waiting.s("id"), newMovement(waiting, "me").s("id"))
    }

    @Test fun organizeProposesOnlySensibleChanges() {
        fun tx(id: String, text: String, category: String? = null) = json("id" to id, "description" to text, "amount" to 1, "type" to "expense", "category_id" to category)
        val rows = reclassify(data.copy(transactions = listOf(tx("1", "Caffè"), tx("2", "Spesa", "ut"), tx("3", "Netflix", "ut"), tx("4", "Caffè", "b"), tx("5", "Zio Pino"))))
        assertEquals(listOf(Triple("1", "Bar e snack", true), Triple("2", "Spesa", false), Triple("3", "Abbonamenti", true)), rows.map { Triple(it.tx.s("id"), it.name, it.preset) })
    }

    @Test fun palettesStayReadable() {
        fun ratio(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float { val l = listOf(a, b).map { it.red.lin() * .2126f + it.green.lin() * .7152f + it.blue.lin() * .0722f + .05f }.sorted(); return l[1] / l[0] }
        for (accent in listOf(0xFFA8F06A, 0xFF8D83FF, 0xFFF3E76B, 0xFFE8EDF5, 0xFF102040, 0xFFD96B87)) for (dark in listOf(true, false)) for (oled in listOf(true, false)) {
            val p = buildPalette(dark, oled, androidx.compose.ui.graphics.Color(accent))
            for ((a, b) in listOf(p.onInk to p.ink, p.onInk to p.panel, p.muted to p.panel, p.muted to p.ink, p.accent to p.panel, p.onAccent to p.accent, p.onHero to p.hero, p.onHeroMuted to p.hero, p.danger to p.panel, p.warning to p.panel))
                assertTrue("$accent scuro=$dark oled=$oled: ${ratio(a, b)}", ratio(a, b) >= 4.4f)
        }
        assertEquals(androidx.compose.ui.graphics.Color.Black, buildPalette(true, true, androidx.compose.ui.graphics.Color(0xFFA8F06A)).ink)
        assertEquals(buildPalette(false, false, androidx.compose.ui.graphics.Color.Red), buildPalette(false, true, androidx.compose.ui.graphics.Color.Red))
    }
    private fun Float.lin() = if (this <= .04045f) this / 12.92f else Math.pow((this + .055) / 1.055, 2.4).toFloat()
}
