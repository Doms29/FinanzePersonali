package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Finestra "Allinea saldo": si scrive il saldo reale e si vede la differenza prima di confermare. */
@Composable
internal fun AlignBalanceDialog(data: FinanceData, account: JsonObject, busy: Boolean, error: String, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    val currency = account.s("currency", "EUR")
    val balance = accountBalance(data, account)
    var text by remember(account.s("id")) { mutableStateOf("") }
    val actual = parseBalance(text)
    val difference = actual?.let { balanceDifference(balance, it) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = Panel,
        title = { Text("Allinea saldo · ${account.s("name")}", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Per l’app hai ${money(balance, currency)}. Scrivi quanto hai davvero: la differenza viene registrata come rettifica e non conta in entrate, uscite e budget.", color = Muted, fontSize = 13.sp)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Saldo reale di oggi ($currency)") }, placeholder = { Text("Es. 1.240,50") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), isError = text.isNotBlank() && actual == null, singleLine = true)
                Text(when {
                    text.isNotBlank() && actual == null -> "Scrivi un importo, per esempio 1.240,50."
                    difference == null -> "Differenza: —"
                    difference == 0.0 -> "Il saldo è già corretto."
                    else -> "Differenza: ${if (difference > 0) "+" else "−"}${money(abs(difference), currency)}"
                }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                upcomingRules(data.recurring, account.s("id")).forEach { rule ->
                    Text("In arrivo: ${rule.s("description")}, ${money(rule.d("amount"), currency)}, il ${formatDate(rule.s("next_due"))}. Se è già nel saldo che scrivi, poi vai in Altro → Ricorrenze e tocca “${settleLabel(rule.s("type"))}” → “Sì, è già nel mio saldo”: così non verrà contato due volte.", color = Color(0xFFFFD08A), fontSize = 13.sp)
                }
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF8288), fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { actual?.let(onSave) }, enabled = !busy && difference != null && difference != 0.0) { Text(if (busy) "Salvataggio…" else "Allinea") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annulla", color = Muted) } },
    )
}
