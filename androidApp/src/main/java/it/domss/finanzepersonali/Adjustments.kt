package it.domss.finanzepersonali

import com.google.gson.JsonObject
import java.time.LocalDate
import kotlin.math.abs

/**
 * "Allinea saldo": rettifica che porta il saldo calcolato di un conto a quello reale.
 * Stesse regole del sito (src/lib/balanceAdjustment.ts), verificate da shared-tests/balance-adjustment.json.
 * Le rettifiche contano nei saldi, ma non in entrate/uscite, categorie e budget.
 */
internal const val ADJUSTMENT_DESCRIPTION = "Rettifica saldo"

internal fun isAdjustment(tx: JsonObject): Boolean = tx.b("is_adjustment")

/** Movimenti che contano nelle statistiche: tutti tranne le rettifiche. */
internal fun withoutAdjustments(rows: List<JsonObject>): List<JsonObject> = rows.filterNot(::isAdjustment)

private val GROUPED_BALANCE = Regex("^-?\\d{1,3}(\\.\\d{3})+(,\\d{1,2})?$")
private val PLAIN_BALANCE = Regex("^-?\\d+([.,]\\d{1,2})?$")

/** "1240", "1240,50", "1240.50", "1.240" e "1.240,50"; può essere negativo. null se non valido. */
internal fun parseBalance(input: String): Double? {
    val value = input.filterNot { it.isWhitespace() || it == '€' || it == '$' }.replace('−', '-')
    val grouped = GROUPED_BALANCE.matches(value)
    if (!grouped && !PLAIN_BALANCE.matches(value)) return null
    return (if (grouped) value.replace(".", "") else value).replace(',', '.').toDouble()
}

/** Differenza da registrare, arrotondata al centesimo: positiva se sul conto ci sono più soldi del previsto. */
internal fun balanceDifference(current: Double, actual: Double): Double =
    (Math.round(actual * 100) - Math.round(current * 100)) / 100.0

/** Saldo del conto fino a [today]: saldo iniziale più i movimenti registrati (rettifiche comprese). */
internal fun accountBalance(data: FinanceData, account: JsonObject, today: LocalDate = LocalDate.now()): Double {
    val id = account.s("id")
    return account.d("opening_balance") + data.transactions.sumOf { tx ->
        when {
            tx.s("occurred_on") > today.toString() -> 0.0
            tx.s("type") == "transfer" && tx.s("account_id") == id -> -tx.d("amount")
            tx.s("type") == "transfer" && tx.s("to_account_id") == id -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "income" -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "expense" -> -tx.d("amount")
            else -> 0.0
        }
    }
}

/** Movimento di rettifica da salvare; null se il saldo è già quello reale. */
internal fun adjustmentPayload(data: FinanceData, accountId: String, actual: Double, today: LocalDate = LocalDate.now()): JsonObject? {
    val account = data.accounts.firstOrNull { it.s("id") == accountId } ?: error("Conto non trovato: aggiorna i dati e riprova.")
    val difference = balanceDifference(accountBalance(data, account, today), actual)
    if (difference == 0.0) return null
    return json(
        "account_id" to accountId, "description" to ADJUSTMENT_DESCRIPTION, "amount" to abs(difference),
        "type" to if (difference > 0) "income" else "expense", "currency" to account.s("currency", "EUR"),
        "occurred_on" to today.toString(), "is_adjustment" to true,
    )
}
