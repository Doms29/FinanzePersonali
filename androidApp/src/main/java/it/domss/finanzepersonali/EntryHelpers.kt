package it.domss.finanzepersonali

import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Aiuti per l'inserimento: una riga di testo, spese frequenti, doppioni, aumenti.
 * Stesse regole del sito (src/lib/entryHelpers.ts), verificate da shared-tests/version-3.json.
 */
internal data class QuickEntry(val amount: Double, val type: String, val description: String, val accountId: String?, val date: LocalDate)

private val SPACES = Regex("\\s+")
private fun norm(value: String) = value.lowercase(Locale.ITALIAN).replace(SPACES, " ").trim()
internal fun cents(value: Double): Long = Math.round(value * 100)

private val AMOUNT = Regex("(?<=\\s)([+-]?)(?:€\\s?)?(\\d{1,3}(?:\\.\\d{3})+(?:,\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)\\s?(?:€|euro)?(?=\\s)", RegexOption.IGNORE_CASE)
private val GROUPED = Regex("^\\d{1,3}(\\.\\d{3})+(,\\d{1,2})?$")

/**
 * "12 pizza contanti", "pizza 12,50 revolut ieri", "+30 regalo". Serve un solo importo.
 * Il conto si riconosce dal nome (o dalla sua prima parola); se manca resta da scegliere.
 */
internal fun parseQuickEntry(text: String, accounts: List<JsonObject>, today: LocalDate): QuickEntry? {
    var rest = " " + text.replace(SPACES, " ").trim() + " "
    val match = AMOUNT.findAll(rest).toList().singleOrNull() ?: return null
    val (sign, raw) = match.destructured
    val amount = (if (GROUPED.matches(raw)) raw.replace(".", "") else raw).replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 } ?: return null
    rest = rest.replaceRange(match.range, " ")

    fun take(pattern: String): Boolean {
        val regex = Regex("(?<=\\s)$pattern(?=\\s)", RegexOption.IGNORE_CASE)
        val found = regex.find(rest) ?: return false
        rest = rest.replaceRange(found.range, " ")
        return true
    }
    var type = if (sign == "+") "income" else "expense"
    if (take("(?:entrata|ricevuto|ricevuti)")) type = "income" else take("(?:uscita|speso|pagato)")

    val date = when {
        take("(?:l['’]altro ieri|altroieri)") -> today.minusDays(2)
        take("ieri") -> today.minusDays(1)
        else -> { take("oggi"); today }
    }
    val accountId = accounts.flatMap { a -> norm(a.s("name")).let { listOf(it, it.substringBefore(' ')) }.map { a.s("id") to it } }
        .filter { it.second.length >= 3 }.sortedByDescending { it.second.length }
        .firstOrNull { (_, name) -> take("(?:(?:in|con|da|su)\\s)?${Regex.escape(name)}") }?.first
    return QuickEntry(amount, type, rest.replace(SPACES, " ").trim().replaceFirstChar { it.uppercase(Locale.ITALIAN) }, accountId, date)
}

/** Uscite ripetute a mano negli ultimi 90 giorni, uguali per nome, importo e conto (almeno due volte). */
internal fun frequentExpenses(transactions: List<JsonObject>, today: LocalDate, max: Int = 6): List<JsonObject> {
    val from = today.minusDays(90).toString()
    return transactions.filter {
        it.s("type") == "expense" && !isAdjustment(it) && it.s("recurring_rule_id").isEmpty() && it.get("splits")?.isJsonArray != true &&
            it.s("account_id").isNotEmpty() && it.s("occurred_on") >= from && it.s("occurred_on") <= today.toString()
    }.groupBy { Triple(norm(it.s("description")), cents(it.d("amount")), it.s("account_id")) }.values.filter { it.size >= 2 }
        .map { group -> group.size to group.maxBy { it.s("occurred_on") } }
        .sortedWith(compareByDescending<Pair<Int, JsonObject>> { it.first }.thenByDescending { it.second.s("occurred_on") }.thenBy { norm(it.second.s("description")) })
        .take(max).map { it.second }
}

/** Movimento già presente con stesso tipo, conto, importo, giorno e nome. */
internal fun findDuplicate(transactions: List<JsonObject>, next: JsonObject, ignoreId: String? = null): JsonObject? = transactions.firstOrNull {
    it.s("id") != ignoreId.orEmpty() && !isAdjustment(it) && it.s("type") == next.s("type") && it.s("account_id") == next.s("account_id") &&
        it.s("occurred_on") == next.s("occurred_on") && cents(it.d("amount")) == cents(next.d("amount")) && norm(it.s("description")) == norm(next.s("description"))
}

/**
 * Importo di prima, se un pagamento mensile è aumentato: gli ultimi due pagamenti con lo stesso nome
 * erano uguali tra loro e a circa un mese di distanza, e quello nuovo costa almeno 0,50 in più.
 */
internal fun previousPrice(transactions: List<JsonObject>, description: String, type: String, amount: Double, date: LocalDate): Double? {
    if (type != "expense") return null
    val past = transactions.filter { it.s("type") == "expense" && !isAdjustment(it) && it.s("occurred_on") < date.toString() && norm(it.s("description")) == norm(description) }
        .sortedByDescending { it.s("occurred_on") }
    if (past.size < 2 || cents(past[0].d("amount")) != cents(past[1].d("amount"))) return null
    fun monthly(from: String, to: String) = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)) in 25..36 }.getOrDefault(false)
    if (!monthly(past[1].s("occurred_on"), past[0].s("occurred_on")) || !monthly(past[0].s("occurred_on"), date.toString())) return null
    return past[0].d("amount").takeIf { cents(amount) - cents(it) >= 50 }
}
