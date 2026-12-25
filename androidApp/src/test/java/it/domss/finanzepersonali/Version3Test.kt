package it.domss.finanzepersonali

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regole della versione 3.0: stessi casi del sito (shared-tests/version-3.json). */
class Version3Test {
    private val c = JsonParser.parseString(listOf(File("../shared-tests/version-3.json"), File("shared-tests/version-3.json")).first { it.exists() }.readText()).asJsonObject
    private fun JsonElement.rows() = asJsonArray.map { it.asJsonObject }
    private fun JsonObject.text(key: String) = get(key)?.takeUnless { it.isJsonNull }?.asString
    private fun JsonObject.day(key: String) = LocalDate.parse(s(key))
    private val categories = c.get("categories").rows()

    @Test fun groups() = c.get("groupByMain").rows().forEach { k ->
        val actual = groupByMain(k.get("parts").rows().map { CategoryPart(it.d("amount"), it.text("category_id"), it.text("category")) }, categories)
        val expected = k.get("expected").rows().map { e -> CategoryGroup(e.text("id"), e.s("name"), e.d("amount"), e.getAsJsonArray("children").map { CategorySlice(null, it.asJsonArray[0].asString, it.asJsonArray[1].asDouble) }) }
        assertEquals(k.s("name"), expected, actual.map { g -> g.copy(children = g.children.map { it.copy(id = null) }) })
    }

    @Test fun catalog() = c.get("catalogMatch").rows().forEach { assertEquals(it.s("text") + " " + it.s("type"), it.text("expected"), catalogMatch(it.s("text"), it.s("type"))) }

    @Test fun suggestions() = c.get("suggestCategory").rows().forEach { assertEquals(it.s("name"), it.text("expected"), suggestCategoryId(it.s("text"), it.s("type"), categories, it.get("history").rows())) }

    @Test fun quickEntry() {
        val q = c.getAsJsonObject("quickEntry")
        for (k in q.get("cases").rows()) {
            val expected = k.get("expected").takeUnless { it.isJsonNull }?.asJsonObject?.let { QuickEntry(it.d("amount"), it.s("type"), it.s("description"), it.text("account_id"), it.day("occurred_on")) }
            assertEquals(k.s("text"), expected, parseQuickEntry(k.s("text"), q.get("accounts").rows(), q.day("today")))
        }
    }

    @Test fun frequentAndDuplicates() {
        val f = c.getAsJsonObject("frequent")
        assertEquals(f.getAsJsonArray("expected").map { it.asString }, frequentExpenses(f.get("transactions").rows(), f.day("today")).map { it.s("id") })
        c.get("duplicates").rows().forEach { assertEquals(it.s("name"), it.text("expected"), findDuplicate(f.get("transactions").rows(), it.getAsJsonObject("next"))?.s("id")) }
    }

    @Test fun priceIncrease() = c.get("previousPrice").rows().forEach { k ->
        val past = k.getAsJsonArray("past").mapIndexed { i, p -> json("id" to "$i", "description" to "Musica", "type" to "expense", "account_id" to "r", "occurred_on" to p.asJsonArray[0].asString, "amount" to p.asJsonArray[1].asDouble) }
        assertEquals(k.s("name"), k.get("expected").takeUnless { it.isJsonNull }?.asDouble, previousPrice(past, "musica", "expense", k.d("amount"), k.day("date")))
    }

    @Test fun difference() {
        val d = c.getAsJsonObject("difference")
        for (k in d.get("cases").rows()) {
            val r = findDifference("c", k.d("current"), k.d("actual"), d.get("transactions").rows(), d.day("today"))
            assertEquals(k.s("name"), k.d("difference"), r.difference, 0.0)
            assertEquals(k.s("since"), r.since)
            assertEquals(k.s("name"), k.getAsJsonArray("suspects").map { Triple(it.asJsonArray[0].asString, it.asJsonArray[1].asString, it.asJsonArray[2].asDouble) }, r.suspects.map { Triple(it.tx.s("id"), it.reason.name.lowercase(), it.left) })
            assertEquals(d.getAsJsonArray("rows").map { it.asString }, r.rows.map { it.s("id") })
        }
    }

    @Test fun spending() {
        c.get("perDay").rows().forEach { assertEquals(it.d("expected"), perDay(it.d("amount"), it.day("today"), it.day("next")), 0.0) }
        c.get("afford").rows().forEach { assertEquals(Affordability(it.d("left"), it.d("perDay"), AffordLevel.valueOf(it.s("level").uppercase())), canAfford(it.d("available"), it.d("price"), LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-11"))) }
    }

    @Test fun recurring() {
        c.get("instalments").rows().forEach { k ->
            val expected = k.get("expected").takeUnless { it.isJsonNull }?.asJsonObject?.let { Instalments(it.d("count").toInt(), it.d("total"), it.day("last")) }
            assertEquals(k.s("name"), expected, instalmentsLeft(k.getAsJsonObject("rule")))
            if (expected != null) assertEquals(expected.last, endDateForInstalments(k.getAsJsonObject("rule"), expected.count))
        }
        c.get("spread").rows().forEach { k ->
            assertEquals(k.s("name"), k.d("expected"), setAside(k.getAsJsonObject("rule"), k.day("today"), k.day("next")), 0.0)
            assertEquals(k.s("name"), k.get("share").takeUnless { it.isJsonNull }?.asDouble, monthlyShare(k.getAsJsonObject("rule")))
        }
    }

    @Test fun debts() = c.get("debts").rows().forEach { k ->
        val e = k.getAsJsonObject("expected")
        assertEquals(k.s("name"), DebtProgress(e.d("paid"), e.d("left"), e.b("done")), debtProgress(k.getAsJsonObject("debt"), c.get("debtTransactions").rows()))
    }

    @Test fun plan() {
        val mine = listOf(json("id" to "1", "name" to "Utenze e abbonamenti", "kind" to "expense"), json("id" to "3", "name" to "Stipendio", "kind" to "income"))
        val plan = planCategories(mine)
        assertEquals(listOf(CategoryRename("1", "Utenze e abbonamenti", "Casa e utenze")), plan.rename)
        assertEquals("Casa e utenze", plan.create.first { it.name == "Abbonamenti" }.parent)
        val done = planCategories(emptyList()).create.map { json("id" to it.name, "name" to it.name, "kind" to it.kind, "parent_id" to it.parent) }
        assertEquals(CategoryPlan(emptyList(), emptyList()), planCategories(done))
        assertEquals(3, categoryTree(done, "income").size)
        assertEquals("food" to "#E8833A", catalogStyle("Cibo e bar"))
        assertNull(catalogStyle("Inventata"))
    }

    @Test fun familyInBudgetAndFilter() {
        fun tx(id: String, category: String?, name: String, amount: Double) = json("id" to id, "description" to id, "amount" to amount, "type" to "expense", "occurred_on" to "2026-03-02", "category_id" to category, "category" to name)
        val rows = listOf(tx("a", "out", "Fuori casa", 10.0), tx("b", "food", "Cibo e bar", 5.0), tx("c", null, "bar e snack", 2.0), tx("d", "mine", "Mia", 50.0))
        val data = FinanceData(categories = categories, transactions = rows, budgets = listOf(json("id" to "x", "category_id" to "food", "amount" to 100), json("id" to "y", "category_id" to "out", "amount" to 100)))
        assertEquals(listOf("x" to 17.0, "y" to 10.0), budgetLinesFor(data, "2026-03", null).map { it.budget.id to it.spent })
        assertEquals(listOf("a", "b"), filterTransactions(rows, TxFilters(category = "food"), categories).map { it.s("id") })
    }

    @Test fun allowanceKeepsSetAside() {
        val rule = c.get("spread").rows()[0].getAsJsonObject("rule").deepCopy().apply { addProperty("id", "bollo") }
        val pay = json("id" to "pay", "description" to "Stipendio", "type" to "income", "amount" to 1000, "frequency" to "monthly", "next_due" to "2026-07-27", "active" to true, "day_of_month" to 27)
        val data = FinanceData(accounts = listOf(json("id" to "c", "opening_balance" to 500)), recurring = listOf(rule, pay))
        val a = calculateAllowance(data, "EUR", null, LocalDate.parse("2026-07-02"))
        assertEquals(179.51, a.setAside, 0.0); assertEquals(320.49, a.available!!, 1e-9)
    }

    @Test fun reminders() {
        val day = LocalDate.parse("2026-03-08")
        assertTrue(isCashCheckDue(null, day)); assertTrue(isCashCheckDue(day.minusDays(7), day)); assertTrue(!isCashCheckDue(day.minusDays(6), day))
        assertEquals(29L, trashDaysLeft(day.minusDays(1), day)); assertEquals(0L, trashDaysLeft(day.minusDays(60), day))
    }
}
