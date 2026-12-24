package it.domss.finanzepersonali

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Esegue i casi di prova condivisi con il sito (cartella shared-tests/ nella radice del repository):
 * se il calcolo Android diverge da quello del sito, questi test falliscono prima della pubblicazione.
 */
class SharedFixturesTest {
    private fun load(name: String): List<JsonObject> {
        val file = listOf(File("../shared-tests/$name"), File("shared-tests/$name")).first { it.exists() }
        return JsonParser.parseString(file.readText()).asJsonObject.getAsJsonArray("cases").map { it.asJsonObject }
    }
    private fun JsonObject.str(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString
    private fun JsonObject.num(key: String): Double? = get(key)?.takeUnless { it.isJsonNull }?.asDouble
    private fun JsonObject.int(key: String): Int? = get(key)?.takeUnless { it.isJsonNull }?.asInt
    private fun JsonElement.objects() = asJsonArray.map { it.asJsonObject }
    private fun near(expected: Double?, actual: Double?, label: String) {
        if (expected == null) { assertNull(label, actual); return }
        assertNotNull(label, actual)
        assertEquals(label, expected, actual!!, 1e-6)
    }

    @Test fun upcomingRulesForAlignBalance() {
        val c = JsonParser.parseString(listOf(File("../shared-tests/upcoming-rules.json"), File("shared-tests/upcoming-rules.json")).first { it.exists() }.readText()).asJsonObject
        val actual = upcomingRules(c.get("recurring").objects(), c.str("account")!!, LocalDate.parse(c.str("today")))
        assertEquals(c.getAsJsonArray("expected").map { it.asString }, actual.map { it.s("id") })
    }

    @Test fun recurringDates() {
        for (c in load("recurring-dates.json")) {
            val actual = nextRecurringDate(LocalDate.parse(c.str("from")), c.str("frequency")!!, c.int("day"), c.int("interval"))
            assertEquals(c.str("name"), c.str("expected"), actual.toString())
        }
    }

    @Test fun budgets() {
        for (c in load("budgets.json")) {
            val name = c.str("name")
            val lines = calculateBudgetProgress(
                c.get("budgets").objects().map { BudgetInput(it.str("id")!!, it.str("category_id")!!, it.num("amount")!!, it.str("currency")!!) },
                c.get("categories").objects().associate { it.str("id")!! to it.str("name")!! },
                c.get("transactions").objects().map { BudgetTx(it.str("type")!!, it.num("amount")!!, it.str("currency")!!, it.str("occurred_on")!!, it.str("category_id"), it.str("category")) },
                c.str("month")!!, c.num("eurToUsd"),
            )
            val expected = c.get("expected").objects()
            assertEquals("$name: ordine", expected.map { it.str("id") }, lines.map { it.budget.id })
            lines.zip(expected).forEach { (line, e) ->
                assertEquals("$name: categoria", e.str("categoryName"), line.categoryName)
                assertEquals("$name: stato", e.str("status"), line.status.name.lowercase())
                near(e.num("spent"), line.spent, "$name: speso")
                near(e.num("remaining"), line.remaining, "$name: restante")
                near(e.num("ratio"), line.ratio, "$name: quota")
            }
        }
    }

    @Test fun trends() {
        for (c in load("trends.json")) {
            val name = c.str("name")
            val txs = c.get("transactions").objects().map { TrendTx(it.str("type")!!, it.num("amount")!!, it.str("occurred_on")!!, it.str("category"), isAdjustment(it)) }
            val expected = c.getAsJsonObject("expected")
            val months = lastMonths(c.str("endMonth")!!, c.int("count")!!)
            assertEquals("$name: mesi", expected.getAsJsonArray("months").map { it.asString }, months)
            assertEquals("$name: saldi", expected.getAsJsonArray("balances").map { it.asDouble }, monthEndBalances(c.num("opening")!!, txs, months).map { it.balance })
            assertEquals("$name: totali", expected.get("totals").objects().map { MonthTotals(it.str("month")!!, it.num("income")!!, it.num("expense")!!) }, monthlyIncomeExpense(txs, months))
            assertEquals("$name: categorie", expected.get("categories").objects().map { CategoryComparison(it.str("category")!!, it.num("current")!!, it.num("previous")!!) },
                categoryComparison(txs, c.str("endMonth")!!, c.int("maxCategories")!!))
        }
    }

    @Test fun moneyFormat() {
        for (c in load("money-format.json")) {
            assertEquals(c.str("name"), c.str("expected"), money(c.num("amount")!!, c.str("currency")!!))
        }
    }

    @Test fun transactionFilters() {
        val file = listOf(File("../shared-tests/transaction-filters.json"), File("shared-tests/transaction-filters.json")).first { it.exists() }
        val root = JsonParser.parseString(file.readText()).asJsonObject
        val rows = root.get("transactions").objects()
        for (c in root.get("cases").objects()) {
            val f = c.getAsJsonObject("filters")
            val filters = TxFilters(f.str("search") ?: "", f.str("type") ?: "all", f.str("account") ?: "all", f.str("month") ?: "all", f.str("category") ?: "all")
            assertEquals(c.str("name"), c.getAsJsonArray("expected").map { it.asString }, filterTransactions(rows, filters).map { it.s("id") })
        }
    }

    @Test fun splitCategories() {
        for (c in load("split-categories.json")) {
            val parts = splitParts(c.getAsJsonObject("transaction")).map { Triple(it.str("category"), it.str("category_id"), it.d("amount")) }
            val expected = c.get("expected").objects().map { Triple(it.str("category"), it.str("category_id"), it.d("amount")) }
            assertEquals(c.str("name"), expected, parts)
        }
    }

    @Test fun balanceAdjustment() {
        for (c in load("balance-adjustment.json")) {
            val actual = parseBalance(c.str("input")!!)
            near(c.num("actual"), actual, "${c.str("name")}: saldo letto")
            if (actual != null) near(c.num("difference"), balanceDifference(c.num("current")!!, actual), "${c.str("name")}: differenza")
        }
    }

    @Test fun spendingAllowance() {
        for (c in load("spending-allowance.json")) {
            val name = c.str("name")
            val data = FinanceData(
                accounts = c.get("accounts").objects(),
                transactions = c.get("transactions").objects(),
                recurring = c.get("recurring").objects(),
            )
            val result = calculateAllowance(data, "EUR", null, LocalDate.parse(c.str("today")))
            val expected = c.getAsJsonObject("expected")
            near(expected.num("balance"), result.balance, "$name: saldo")
            near(expected.num("amount"), result.available, "$name: puoi spendere")
            assertEquals("$name: prossimo stipendio", expected.str("nextIncomeDate"), result.payday)
            if (expected.num("amount") != null) near(expected.num("reserved"), result.reserved, "$name: riservato")
        }
    }
}
